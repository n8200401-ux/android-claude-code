package dev.prizma.scene

import dev.prizma.chess.Board
import dev.prizma.chess.Move
import dev.prizma.chess.Piece
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** Указатель для сцен: рука, взгляд с кнопкой или палец на экране. */
class ScenePointer(
    val id: Int,
    val ray: Ray,
    val press: Boolean,
    /** Точка между пальцами, если это рука. */
    val pinch: Vec3? = null,
    /** Кончик указательного пальца, если это рука. */
    val tip: Vec3? = null,
    /** Луч упёрся в окно: сцена его не трогает. */
    val blocked: Boolean = false,
)

/** Фигура на доске или рядом с ней. Координаты в системе доски, в метрах. */
class Token(var piece: Int, var pos: Vec3) {
    var target = pos; internal set
    var square = -1; internal set
    internal var from = pos
    internal var t = 1f
    internal var landed = false
    val moving get() = t < 1f

    internal fun go(to: Vec3) {
        if (distance(to, target) < 1e-5f && t >= 1f && distance(pos, to) < 1e-5f) return
        from = pos
        target = to
        t = 0f
    }
}

/**
 * Доска на столе. Система координат: центр верхней плоскости, Y вверх, белые сидят со стороны +Z.
 * Поле 8x8 окружено рамкой в полклетки, за рамку доску можно двигать.
 */
class ChessTable(var pose: Pose, size: Float) {
    var size = size
        set(v) { val k = v / field; field = v; rescale(k) }
    val cell get() = size / 9f

    val tokens = ArrayList<Token>()
    var held: Token? = null; private set
    private var heldBy = -1
    private var heldNear = false
    private var grabShift = Vec3.ZERO
    private var pressSquare = -1
    private var travelled = false

    var selected = -1; private set
    var hover = -1; private set
    var targets: List<Move> = emptyList(); private set
    var hoverFrame = false; private set
    var movingBoard = false; private set
    private var boardShift = Vec3.ZERO
    private var boardBy = -1

    /** Пешка дошла до края и ждёт выбора фигуры. */
    var promotion: Move? = null; private set
    var promotionHover = -1; private set
    private val pressed = HashMap<Int, Boolean>()

    /** Чужая фигура в руке соперника: клетка и место в метрах доски. */
    var remoteDrag: Pair<Int, Vec3>? = null

    fun squareCenter(s: Int, y: Float = 0f) = Vec3((s % 8 - 3.5f) * cell, y, (3.5f - s / 8) * cell)

    fun squareAt(x: Float, z: Float): Int {
        val f = floor(x / cell + 4f).toInt()
        val r = floor(4f - z / cell).toInt()
        return if (f in 0..7 && r in 0..7) r * 8 + f else -1
    }

    fun pieceHeight(piece: Int) = cell * HEIGHT[abs(piece)]

    /**
     * Приводит фигуры к позиции. Каждая уже стоящая фигура переезжает на ближайшее подходящее место,
     * поэтому одинаково плавно выглядят ход, рокировка, взятие, возврат хода и новая партия.
     */
    fun sync(board: Board) {
        val need = HashMap<Int, Int>()
        for (s in 0..63) if (board.cells[s] != 0) need[s] = board.cells[s]
        val free = ArrayList<Token>()
        for (t in tokens) {
            if (t.square >= 0 && need[t.square] == t.piece) need.remove(t.square) else free += t
        }
        if (tokens.isEmpty()) {
            for ((s, p) in need) tokens += Token(p, squareCenter(s)).also { it.square = s }
            return
        }
        for ((s, p) in need.entries.sortedBy { it.key }) {
            val c = squareCenter(s)
            val match = free.filter { it.piece == p }.minByOrNull { distance(it.pos, c) + (if (it.square < 0) 9f else 0f) }
                // Превращение: пешка с соседней клетки становится новой фигурой. И обратно при возврате хода.
                ?: free.filter { it.piece * p > 0 }.minByOrNull { distance(it.pos, c) }
            val token = match ?: Token(p, Vec3(c.x, cell * 3, c.z)).also { tokens += it }
            free.remove(match)
            token.piece = p
            token.square = s
            token.go(c)
        }
        for (t in free) t.square = -1
        tray()
        if (held?.square == -1) drop()
        selected = -1
        targets = emptyList()
    }

    /** Съеденные фигуры стоят рядами по бокам доски, как на настоящем столе. */
    private fun tray() {
        for (side in intArrayOf(1, -1)) {
            val out = tokens.filter { it.square < 0 && it.piece * side > 0 }.sortedBy { -abs(it.piece) }
            for ((i, t) in out.withIndex()) {
                val along = (i % 8 - 3.5f) * cell * 0.8f
                val away = size / 2 + cell * (0.7f + 0.8f * (i / 8))
                t.go(Vec3(away * side, 0f, along))
            }
        }
    }

    private fun rescale(k: Float) {
        for (t in tokens) {
            t.pos = Vec3(t.pos.x * k, t.pos.y * k, t.pos.z * k)
            t.from = t.pos
            t.target = t.target * k
            t.t = 1f
            t.pos = t.target
        }
    }

    /** Двигает анимацию. Возвращает, сколько фигур встало на место: по этому щёлкает звук. */
    fun animate(dt: Float): Int {
        var landed = 0
        for (t in tokens) {
            if (t === held) continue
            val drag = remoteDrag
            if (drag != null && t.square == drag.first) {
                t.pos = lerp(t.pos, drag.second, (dt * 12).coerceAtMost(1f))
                t.from = t.pos
                t.t = 0f
                continue
            }
            if (t.t >= 1f) continue
            t.t = (t.t + dt / 0.38f).coerceAtMost(1f)
            val e = t.t * t.t * (3 - 2 * t.t)
            val d = hypot(t.target.x - t.from.x, t.target.z - t.from.z)
            val lift = (cell * 0.5f + d * 0.25f) * sin(e * Math.PI.toFloat()) * (if (d < 1e-4f) 0f else 1f)
            t.pos = lerp(t.from, t.target, e) + Vec3.UP * lift
            if (t.t >= 1f) { t.pos = t.target; landed++ }
        }
        return landed
    }

    /**
     * Обрабатывает указатели. [legal] это разрешённые сейчас ходы, пустой список, если ход не наш.
     * Возвращает сделанный ход.
     */
    fun step(pointers: List<ScenePointer>, legal: List<Move>, head: Pose, mySide: Int, surfaces: List<Surface>): Move? {
        var result: Move? = null
        hover = -1
        hoverFrame = false
        promotionHover = -1
        if (pointers.none { it.id == heldBy }) drop()
        if (pointers.none { it.id == boardBy }) { boardBy = -1; movingBoard = false }
        pressed.keys.retainAll(pointers.map { it.id }.toSet())
        if (promotion != null && legal.none { it.from == promotion!!.from && it.to == promotion!!.to }) promotion = null

        for (p in pointers) {
            val was = pressed[p.id] ?: false
            pressed[p.id] = p.press
            val start = p.press && !was
            val end = !p.press && was
            when {
                p.id == boardBy -> if (p.press) moveBoard(p, head, mySide, surfaces) else { boardBy = -1; movingBoard = false }
                p.id == heldBy -> {
                    carry(p)
                    if (end) result = put(legal) ?: result
                }
                p.blocked -> {}
                promotion != null -> result = choose(p, start) ?: result
                heldBy < 0 -> result = begin(p, start, end, legal, head) ?: result
            }
        }
        return result
    }

    private fun local(v: Vec3) = pose.inverse().transform(v)

    /** Куда указывает указатель: клетка и признак «вплотную». */
    private fun aim(p: ScenePointer, own: Set<Int>): Aim? {
        val pinch = p.pinch?.let(::local)
        if (pinch != null && pinch.y in -cell * 0.6f..cell * 2.6f && abs(pinch.x) < size / 2 + cell * 0.4f && abs(pinch.z) < size / 2 + cell * 0.4f) {
            val near = own.minByOrNull { hypot(squareCenter(it).x - pinch.x, squareCenter(it).z - pinch.z) }
            if (near != null) {
                val c = squareCenter(near)
                if (hypot(c.x - pinch.x, c.z - pinch.z) < cell * 0.75f) return Aim(near, pinch.x, pinch.z, true)
            }
            return Aim(squareAt(pinch.x, pinch.z), pinch.x, pinch.z, true)
        }
        val o = local(p.ray.origin)
        val d = pose.rot.inverse().rotate(p.ray.dir)
        val ground = if (d.y > -0.02f) null else (-o.y / d.y).takeIf { it > 0 }?.let { Vec3(o.x + d.x * it, 0f, o.z + d.z * it) }
        // Фигура уже выбрана: клетка её хода важнее чужой макушки, которая загораживает эту клетку.
        if (ground != null && selected >= 0) squareAt(ground.x, ground.z).let { s ->
            if (targets.any { it.to == s }) return Aim(s, ground.x, ground.z, false)
        }
        // Сначала фигуры: целятся обычно в саму фигуру, а не в клетку под ней.
        var best: Aim? = null
        var bestT = Float.MAX_VALUE
        for (t in tokens) {
            if (t.square !in own || t.moving) continue
            val hit = hitColumn(o, d, t.pos, cell * 0.38f, pieceHeight(t.piece)) ?: continue
            if (hit < bestT) { bestT = hit; best = Aim(t.square, t.pos.x, t.pos.z, false) }
        }
        if (best != null) return best
        if (ground == null || abs(ground.x) > size / 2 || abs(ground.z) > size / 2) return null
        return Aim(squareAt(ground.x, ground.z), ground.x, ground.z, false)
    }

    private class Aim(val square: Int, val x: Float, val z: Float, val near: Boolean)

    private fun begin(p: ScenePointer, start: Boolean, end: Boolean, legal: List<Move>, head: Pose): Move? {
        val own = legal.mapTo(HashSet()) { it.from }
        val aiming = if (selected >= 0) own + targets.map { it.to } else own
        val a = aim(p, aiming)
        if (a == null) {
            if (start && selected >= 0) { selected = -1; targets = emptyList() }
            return null
        }
        if (a.square < 0) {
            hoverFrame = true
            if (start) grabBoard(p, a)
            return null
        }
        hover = a.square
        if (!start) return null
        val chosen = targets.filter { it.to == a.square }
        if (selected >= 0 && chosen.isNotEmpty()) return finish(chosen)
        val token = tokens.firstOrNull { it.square == a.square && a.square in own }
        if (token == null) { selected = -1; targets = emptyList(); return null }
        held = token
        heldBy = p.id
        heldNear = a.near
        pressSquare = a.square
        travelled = false
        selected = a.square
        targets = legal.filter { it.from == a.square }
        grabShift = if (a.near) token.pos - local(p.pinch!!) else token.pos - Vec3(a.x, 0f, a.z)
        carry(p)
        return null
    }

    private fun carry(p: ScenePointer) {
        val t = held ?: return
        val at = if (heldNear && p.pinch != null) {
            // Вплотную фигура точно следует за пальцами, но не проваливается сквозь доску.
            (local(p.pinch) + grabShift).let { Vec3(it.x, it.y.coerceAtLeast(0f), it.z) }
        } else {
            val o = local(p.ray.origin)
            val d = pose.rot.inverse().rotate(p.ray.dir)
            if (d.y > -0.02f) return
            val k = -o.y / d.y
            if (k <= 0) return
            val lim = size / 2 + cell
            Vec3((o.x + d.x * k).coerceIn(-lim, lim), 0f, (o.z + d.z * k).coerceIn(-lim, lim)) + grabShift + Vec3.UP * (if (travelled) cell * 0.45f else 0f)
        }
        val c = squareCenter(t.square)
        if (hypot(at.x - c.x, at.z - c.z) > cell * 0.35f || at.y > cell * 0.6f) travelled = true
        t.pos = if (travelled || heldNear) lerp(t.pos, at, 0.6f) else c
        val s = squareAt(at.x, at.z)
        hover = s
    }

    private fun put(legal: List<Move>): Move? {
        val t = held ?: return null
        val s = squareAt(t.pos.x, t.pos.z)
        val moves = legal.filter { it.from == t.square && it.to == s }
        val tapped = !travelled && s == pressSquare
        release()
        if (moves.isNotEmpty()) return finish(moves)
        if (!tapped) { selected = -1; targets = emptyList() }
        return null
    }

    private fun finish(moves: List<Move>): Move? {
        selected = -1
        targets = emptyList()
        if (moves.size > 1) {
            promotion = moves[0].copy(promotion = 0)
            return null
        }
        return moves[0]
    }

    private fun release() {
        held?.let { it.from = it.pos; it.target = squareCenter(it.square); it.t = 0f }
        held = null
        heldBy = -1
    }

    private fun drop() {
        if (held != null) { release(); selected = -1; targets = emptyList() }
        heldBy = -1
    }

    /** Четыре фигуры на выбор парят над клеткой превращения. */
    fun promotionSpot(i: Int): Vec3 {
        val m = promotion ?: return Vec3.ZERO
        val c = squareCenter(m.to)
        val x = (c.x / cell).coerceIn(-2f, 2f) * cell
        return Vec3(x + (i - 1.5f) * cell * 1.15f, cell * 2.4f, c.z)
    }

    private fun choose(p: ScenePointer, start: Boolean): Move? {
        val m = promotion ?: return null
        val o = local(p.ray.origin)
        val d = pose.rot.inverse().rotate(p.ray.dir)
        val pinch = p.pinch?.let(::local)
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0..3) {
            val spot = promotionSpot(i)
            val near = pinch != null && distance(pinch, spot + Vec3.UP * (cell * 0.7f)) < cell
            val far = hitColumn(o, d, spot, cell * 0.55f, cell * 1.7f)
            val score = if (near) 0f else far ?: continue
            if (score < bestD) { bestD = score; best = i }
        }
        if (best >= 0) promotionHover = best
        if (!start || best < 0) return null
        promotion = null
        return m.copy(promotion = PROMOTIONS[best])
    }

    private fun grabBoard(p: ScenePointer, a: Aim) {
        boardBy = p.id
        movingBoard = true
        boardShift = if (a.near) pose.pos - p.pinch!! else pose.pos - pose.transform(Vec3(a.x, 0f, a.z))
    }

    private fun moveBoard(p: ScenePointer, head: Pose, mySide: Int, surfaces: List<Surface>) {
        val flat = surfaces.filter { it.normal.y > 0.9f }
        val pos = if (p.pinch != null && distance(p.pinch + boardShift, pose.pos) < 0.5f) {
            val free = p.pinch + boardShift
            val under = flat.mapNotNull { s -> s.heightAt(free)?.takeIf { abs(it - free.y) < 0.07f } }.minByOrNull { abs(it - free.y) }
            if (under != null) Vec3(free.x, under, free.z) else free
        } else {
            val hit = flat.mapNotNull { it.hit(p.ray) }.minByOrNull { distance(it, p.ray.origin) }
                ?: planeHit(p.ray, pose.pos.y) ?: return
            Vec3(hit.x + boardShift.x, hit.y, hit.z + boardShift.z)
        }
        val away = Vec3(pos.x - head.pos.x, 0f, pos.z - head.pos.z)
        if (away.length > 6f) return
        val rot = if (away.length < 0.15f) pose.rot else Quat.facing(-away * mySide.toFloat())
        pose = Pose(Quat.slerp(pose.rot, rot, 0.25f), lerp(pose.pos, pos, 0.35f))
    }

    private fun planeHit(r: Ray, y: Float): Vec3? {
        if (r.dir.y > -0.05f) return null
        val k = (y - r.origin.y) / r.dir.y
        return if (k > 0) r.at(k) else null
    }

    companion object {
        val PROMOTIONS = intArrayOf(Piece.QUEEN, Piece.ROOK, Piece.BISHOP, Piece.KNIGHT)

        /** Высота фигур в клетках, пропорции турнирных фигур Стаунтона. */
        val HEIGHT = floatArrayOf(0f, 0.92f, 1.16f, 1.30f, 1.02f, 1.55f, 1.75f)

        /** Пересечение луча со стоящим цилиндром. Возвращает расстояние вдоль луча. */
        internal fun hitColumn(o: Vec3, d: Vec3, base: Vec3, radius: Float, height: Float): Float? {
            val steps = 6
            var best: Float? = null
            for (i in 0..steps) {
                val c = base + Vec3.UP * (height * i / steps)
                val k = (c - o) dot d
                if (k > 0 && distance(o + d * k, c) < radius && (best == null || k < best)) best = k
            }
            return best
        }

        /** Куда поставить доску: на ближайшую горизонтальную поверхность перед человеком или в воздух на уровне стола. */
        fun place(head: Pose, side: Int, surfaces: List<Surface>, size: Float): Pose {
            val f = head.forward
            val flat = Vec3(f.x, 0f, f.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
            val want = head.pos + flat * 0.6f
            val table = surfaces.filter { it.normal.y > 0.9f && it.pose.pos.y < head.pos.y - 0.2f && it.pose.pos.y > head.pos.y - 1.1f }
                .mapNotNull { s -> s.nearest(want, size / 2 + 0.01f)?.let { it to distance(Vec3(it.x, want.y, it.z), want) } }
                .filter { it.second < 1.2f }
                .minByOrNull { it.second }?.first
            val pos = table ?: Vec3(want.x, head.pos.y - 0.42f, want.z)
            val away = Vec3(pos.x - head.pos.x, 0f, pos.z - head.pos.z).let { if (it.length < 0.05f) flat else it }
            return Pose(Quat.facing(-away * side.toFloat()), pos)
        }
    }
}

/** Точка пересечения луча с поверхностью в мире. */
fun Surface.hit(r: Ray): Vec3? {
    val den = r.dir dot normal
    if (den > -0.05f) return null
    val k = ((pose.pos - r.origin) dot normal) / den
    if (k <= 0.02f || k > 12f) return null
    val w = r.at(k)
    val l = pose.inverse().transform(w)
    return if (contains(l.x, l.z)) w else null
}

/** Высота поверхности под точкой. */
fun Surface.heightAt(p: Vec3): Float? = hit(Ray(Vec3(p.x, pose.pos.y + 3f, p.z), Vec3(0f, -1f, 0f)))?.y

/**
 * Ближайшая к [p] по горизонтали точка поверхности, вокруг которой помещается предмет радиусом [half].
 * Если предмет не помещается целиком, берётся место, где он свисает меньше всего.
 */
fun Surface.nearest(p: Vec3, half: Float = 0f): Vec3? {
    if (polygon.size < 6) return null
    val local = pose.inverse().transform(Vec3(p.x, pose.pos.y, p.z))
    val xs = polygon.indices step 2
    val x0 = xs.minOf { polygon[it] }; val x1 = xs.maxOf { polygon[it] }
    val z0 = xs.minOf { polygon[it + 1] }; val z1 = xs.maxOf { polygon[it + 1] }
    var best: Vec3? = null
    var cost = Float.MAX_VALUE
    fun test(x: Float, z: Float) {
        if (!contains(x, z)) return
        var out = 0
        if (half > 0f) for (i in 0..7) if (!contains(x + half * RIM[i * 2], z + half * RIM[i * 2 + 1])) out++
        val c = kotlin.math.hypot(x - local.x, z - local.z) + out * 10f
        if (c < cost) { cost = c; best = Vec3(x, 0f, z) }
    }
    test(local.x, local.z)
    for (i in 0..16) for (j in 0..16) test(lerp(x0, x1, i / 16f), lerp(z0, z1, j / 16f))
    return best?.let(pose::transform)
}

private val RIM = floatArrayOf(-1f, -1f, 0f, -1f, 1f, -1f, 1f, 0f, 1f, 1f, 0f, 1f, -1f, 1f, -1f, 0f)
