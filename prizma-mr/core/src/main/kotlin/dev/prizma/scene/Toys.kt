package dev.prizma.scene

import dev.prizma.core.Layout
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Рисунок в воздухе: ленты-трубки по следу пальцев. */
class Sketch {
    class Stroke(val color: Int, val radius: Float) {
        val points = ArrayList<Vec3>()
        var closed = false
        /** Меняется при каждой новой точке: рендеру пора обновить сетку. */
        var version = 0
    }

    val strokes = ArrayList<Stroke>()
    private val active = HashMap<Int, Stroke>()

    fun step(pointer: Int, at: Vec3?, color: Int, radius: Float) {
        val s = active[pointer]
        if (at == null) {
            if (s != null) {
                active.remove(pointer)
                s.closed = true
                s.version++
                if (s.points.size < 2) strokes.remove(s)
            }
            return
        }
        val cur = s ?: Stroke(color, radius).also { active[pointer] = it; strokes += it; trim() }
        val last = cur.points.lastOrNull()
        if (last == null || distance(last, at) >= STEP) {
            // Срез угла между соседними точками убирает дрожь руки.
            if (cur.points.size >= 2) {
                val i = cur.points.size - 1
                cur.points[i] = cur.points[i - 1] * 0.25f + cur.points[i] * 0.5f + at * 0.25f
            }
            cur.points += at
            cur.version++
            if (cur.points.size >= MAX_POINTS) { active.remove(pointer); cur.closed = true }
        }
    }

    fun undo() { strokes.lastOrNull()?.let { s -> strokes.remove(s); active.values.remove(s) } }
    fun clear() { strokes.clear(); active.clear() }

    private fun trim() { while (strokes.size > MAX_STROKES) strokes.removeAt(0) }

    /**
     * Рисунок строкой, с точностью до миллиметра. Хранится относительно своей середины и того, с какой стороны на него
     * смотрели: потом его можно поставить перед человеком где угодно.
     */
    fun save(head: Pose): String {
        val done = strokes.filter { it.points.size > 1 }
        if (done.isEmpty()) return ""
        val from = frame(head, middle(done)).inverse()
        return done.joinToString("\n") { s ->
            "${s.color} ${(s.radius * 100000).roundToInt()} " + s.points.joinToString(" ") { val p = from.transform(it); "${(p.x * 1000).roundToInt()} ${(p.y * 1000).roundToInt()} ${(p.z * 1000).roundToInt()}" }
        }
    }

    /** Ставит сохранённый рисунок перед человеком: чем он больше, тем дальше. */
    fun load(text: String, head: Pose) {
        clear()
        for (line in text.split('\n')) {
            val n = line.split(' ').map { it.toIntOrNull() ?: Int.MAX_VALUE }
            if (n.size < 8 || (n.size - 2) % 3 != 0 || n.any { it == Int.MAX_VALUE }) continue
            val s = Stroke(n[0], (n[1] / 100000f).coerceIn(0.001f, 0.05f))
            for (i in 2 until minOf(n.size, 2 + MAX_POINTS * 3) step 3) s.points += Vec3(n[i] / 1000f, n[i + 1] / 1000f, n[i + 2] / 1000f)
            s.closed = true
            strokes += s
        }
        trim()
        if (strokes.isEmpty()) return
        val size = strokes.maxOf { s -> s.points.maxOf { it.length } }
        val l = Layout.level(head)
        val to = Pose(l.rot, l.pos + l.forward * (size * 1.5f + 0.35f).coerceIn(0.75f, 2.5f) - Vec3.UP * 0.05f)
        for (s in strokes) for (i in s.points.indices) s.points[i] = to.transform(s.points[i])
    }

    private fun middle(list: List<Stroke>): Vec3 {
        val all = list.flatMap { it.points }
        return Vec3((all.minOf { it.x } + all.maxOf { it.x }) / 2, (all.minOf { it.y } + all.maxOf { it.y }) / 2, (all.minOf { it.z } + all.maxOf { it.z }) / 2)
    }

    private fun frame(head: Pose, at: Vec3): Pose {
        val d = Vec3(at.x - head.pos.x, 0f, at.z - head.pos.z)
        return Pose(if (d.length > 0.1f) Quat.facing(-d.normalized()) else Layout.level(head).rot, at)
    }

    companion object {
        const val STEP = 0.005f
        const val MAX_POINTS = 800
        const val MAX_STROKES = 200
        const val SIDES = 6

        /** Сетка трубки: по 6 чисел на вершину (место и нормаль), треугольники полосами между кольцами. */
        fun tube(points: List<Vec3>, radius: Float): Pair<FloatArray, ShortArray> {
            val n = points.size
            if (n < 2) return FloatArray(0) to ShortArray(0)
            val v = FloatArray((n * SIDES + 2) * 6)
            val idx = ShortArray(((n - 1) * SIDES * 2 + SIDES * 2) * 3)
            var up = Vec3.UP
            var k = 0
            fun put(p: Vec3, m: Vec3) { v[k++] = p.x; v[k++] = p.y; v[k++] = p.z; v[k++] = m.x; v[k++] = m.y; v[k++] = m.z }
            for (i in 0 until n) {
                val t = (points[minOf(i + 1, n - 1)] - points[maxOf(i - 1, 0)]).normalized()
                // Перенос рамки вдоль линии без скручивания.
                var side = up cross t
                if (side.length < 1e-3f) side = Vec3.RIGHT cross t
                if (side.length < 1e-3f) side = Vec3(0f, 0f, 1f) cross t
                side = side.normalized()
                up = (t cross side).normalized()
                val r = radius * (if (i == 0 || i == n - 1) 0.55f else 1f)
                for (s in 0 until SIDES) {
                    val a = s * 2 * PI.toFloat() / SIDES
                    val m = side * cos(a) + up * sin(a)
                    put(points[i] + m * r, m)
                }
            }
            put(points[0], (points[0] - points[1]).normalized())
            put(points[n - 1], (points[n - 1] - points[n - 2]).normalized())
            var q = 0
            fun tri(a: Int, b: Int, c: Int) { idx[q++] = a.toShort(); idx[q++] = b.toShort(); idx[q++] = c.toShort() }
            for (i in 0 until n - 1) for (s in 0 until SIDES) {
                val a = i * SIDES + s
                val b = i * SIDES + (s + 1) % SIDES
                tri(a, b, a + SIDES)
                tri(b, b + SIDES, a + SIDES)
            }
            for (s in 0 until SIDES) {
                tri(n * SIDES, (s + 1) % SIDES, s)
                tri(n * SIDES + 1, (n - 1) * SIDES + s, (n - 1) * SIDES + (s + 1) % SIDES)
            }
            return v to idx
        }
    }
}

/** Рулетка: отрезки между двумя отмеченными точками. */
class Ruler {
    class Segment(val a: Vec3, var b: Vec3) { val length get() = distance(a, b) }

    val segments = ArrayList<Segment>()
    var current: Segment? = null; private set
    var cursor: Vec3? = null; private set
    private var was = false

    /** Первое нажатие ставит начало, второе конец. Протянул и отпустил тоже работает. */
    fun step(at: Vec3?, press: Boolean) {
        cursor = at
        val start = press && !was
        val end = !press && was
        was = press
        if (at == null) return
        val c = current
        c?.b = at
        when {
            start && c == null -> current = Segment(at, at)
            (start && c != null) || (end && c != null && c.length > 0.05f) -> {
                if (c.length > 0.004f) { segments += c; if (segments.size > 12) segments.removeAt(0) }
                current = null
            }
        }
    }

    fun undo() { if (current != null) current = null else segments.removeLastOrNull() }
    fun clear() { segments.clear(); current = null }

    companion object {
        fun format(m: Float) = when {
            m < 1f -> "${String.format(java.util.Locale.ROOT, "%.1f", m * 100).replace('.', ',')} см"
            else -> "${String.format(java.util.Locale.ROOT, "%.2f", m).replace('.', ',')} м"
        }
    }
}

/** Игра «Лопни шарик»: шарики всплывают вокруг, их протыкают пальцем, лучом или касанием экрана. */
class Balloons(private val random: Random = Random.Default) {
    class Balloon(var pos: Vec3, val radius: Float, val color: Int, val rise: Float, val phase: Float, val gold: Boolean) {
        var popped = -1f
    }

    val balloons = ArrayList<Balloon>()
    var score = 0; private set
    var combo = 0; private set
    var timeLeft = 0f; private set
    var running = false; private set
    private var sinceSpawn = 0f
    private var sincePop = 9f
    private var clock = 0f
    private val pressed = HashMap<Int, Boolean>()

    fun start() {
        balloons.clear()
        score = 0; combo = 0
        timeLeft = ROUND
        running = true
        sinceSpawn = 1f
        clock = 0f
    }

    fun stop() { running = false }

    /** Возвращает, сколько шариков лопнуло за кадр. */
    fun step(dt: Float, head: Vec3, forward: Vec3, pointers: List<ScenePointer>): Int {
        clock += dt
        sincePop += dt
        if (sincePop > 1.6f) combo = 0
        if (running) {
            timeLeft -= dt
            sinceSpawn += dt
            val pace = 0.9f - 0.45f * (1 - timeLeft / ROUND)
            if (sinceSpawn > pace && balloons.size < 14) { sinceSpawn = 0f; spawn(head, forward) }
            if (timeLeft <= 0f) { timeLeft = 0f; running = false }
        }
        for (b in balloons) {
            if (b.popped >= 0) { b.popped += dt; continue }
            b.pos = b.pos + Vec3(sin(clock * 1.3f + b.phase) * 0.04f, b.rise, cos(clock + b.phase) * 0.03f) * dt
        }
        balloons.removeAll { it.popped > 0.25f || it.pos.y > head.y + 1.6f }

        var hits = 0
        for (p in pointers) {
            val start = p.press && !(pressed[p.id] ?: false)
            pressed[p.id] = p.press
            val live = balloons.filter { it.popped < 0 }
            val touched = p.tip?.let { t -> live.firstOrNull { distance(it.pos, t) < it.radius + 0.015f } }
            val aimed = if (start && !p.blocked) aim(p.ray, live) else null
            val b = touched ?: aimed ?: continue
            b.popped = 0f
            hits++
            if (sincePop < 1.6f) combo++ else combo = 1
            sincePop = 0f
            if (running) score += (if (b.gold) 5 else 1) * minOf(1 + combo / 4, 4)
        }
        return hits
    }

    private fun aim(r: Ray, live: List<Balloon>) = live.filter {
        val k = (it.pos - r.origin) dot r.dir
        k > 0 && distance(r.at(k), it.pos) < it.radius + 0.01f + k * 0.012f
    }.minByOrNull { distance(it.pos, r.origin) }

    private fun spawn(head: Vec3, forward: Vec3) {
        val flat = Vec3(forward.x, 0f, forward.z).let { if (it.length < 0.1f) Vec3.FORWARD else it.normalized() }
        val a = (random.nextFloat() - 0.5f) * 1.5f
        val dir = Vec3(flat.x * cos(a) - flat.z * sin(a), 0f, flat.x * sin(a) + flat.z * cos(a))
        // Половина на расстоянии вытянутой руки, половина дальше, для луча.
        val dist = if (random.nextBoolean()) 0.5f + random.nextFloat() * 0.25f else 0.9f + random.nextFloat() * 1.2f
        val gold = random.nextInt(9) == 0
        balloons += Balloon(
            head + dir * dist - Vec3.UP * (0.55f + random.nextFloat() * 0.2f), if (gold) 0.055f else 0.075f + random.nextFloat() * 0.035f,
            random.nextInt(6), (if (gold) 0.34f else 0.18f) + random.nextFloat() * 0.12f, random.nextFloat() * 6f, gold,
        )
    }

    companion object { const val ROUND = 60f }
}

/** Баскетбольное кольцо: мяч засчитан, если прошёл сквозь него сверху вниз. */
class Hoop(var pos: Vec3, val radius: Float) {
    var score = 0
    private val above = HashSet<Any>()

    fun check(ball: Any, p: Vec3, held: Boolean): Boolean {
        val flat = hypot(p.x - pos.x, p.z - pos.z)
        if (held) { above.remove(ball); return false }
        if (p.y > pos.y && flat < radius * 1.6f) { above += ball; return false }
        if (p.y <= pos.y && ball in above) {
            above.remove(ball)
            if (flat < radius && pos.y - p.y < 0.25f) { score++; return true }
        }
        if (abs(p.y - pos.y) > 1.5f) above.remove(ball)
        return false
    }
}

/** Планеты: настоящие периоды и порядок, но сжатые расстояния и размеры, чтобы система поместилась в комнате. */
class Planet(val name: String, val orbitAu: Float, val radiusKm: Float, val periodDays: Float, val spinHours: Float, val fact: String, val colorA: Int, val colorB: Int, val bands: Float, val ring: Boolean = false) {
    /** Радиус орбиты в долях размера модели. Степень 0.38 сжимает разницу расстояний с 78 раз до 5. */
    val orbit get() = 0.17f + 0.83f * ((orbitAu.pow(0.38f) - 0.387f.pow(0.38f)) / (30.07f.pow(0.38f) - 0.387f.pow(0.38f)))
    val size get() = 0.007f + 0.03f * (radiusKm / 71492f).pow(0.55f)

    fun position(days: Float): Vec3 {
        val a = 2 * PI.toFloat() * (days / periodDays + orbitAu * 0.37f)
        return Vec3(cos(a) * orbit, 0f, -sin(a) * orbit)
    }

    companion object {
        val ALL = listOf(
            Planet("Меркурий", 0.387f, 2440f, 87.97f, 1407.6f, "Год длится 88 земных суток", 0x9C8E82, 0x6B5F57, 0f),
            Planet("Венера", 0.723f, 6052f, 224.7f, -5832.5f, "Самая горячая: около 465 °C", 0xE8C98A, 0xC79A55, 3f),
            Planet("Земля", 1.0f, 6371f, 365.26f, 23.9f, "Наш дом. До Солнца 150 млн км", 0x2C6FBF, 0x3E9A5A, 0f),
            Planet("Марс", 1.524f, 3390f, 686.98f, 24.6f, "Здесь самая высокая гора: 22 км", 0xC4603A, 0x8A3D25, 0f),
            Planet("Юпитер", 5.203f, 71492f, 4332.6f, 9.9f, "Тяжелее всех остальных планет вместе", 0xD9B38C, 0xA8714A, 9f),
            Planet("Сатурн", 9.537f, 60268f, 10759.2f, 10.7f, "Кольца из льда и камней", 0xE6D2A3, 0xC4A46C, 7f, ring = true),
            Planet("Уран", 19.19f, 25559f, 30688.5f, -17.2f, "Вращается лёжа на боку", 0x9ADBE0, 0x7CC4CF, 2f),
            Planet("Нептун", 30.07f, 24764f, 60182f, 16.1f, "Ветры до 2000 км/ч", 0x3F66D9, 0x2A49A8, 4f),
        )
    }
}

/** Проём с аркой. Следит, когда человек проходит сквозь него. Координаты двери: порог в нуле, проём в плоскости XY. */
class Doorway {
    var inside = false
    private var last: Vec3? = null

    fun reset() { last = null }

    /** [at]: голова в координатах двери. Возвращает true в момент перехода. */
    fun step(at: Vec3): Boolean {
        val was = last
        last = at
        if (was == null || (was.z > 0) == (at.z > 0)) return false
        val k = was.z / (was.z - at.z)
        val x = was.x + (at.x - was.x) * k
        val y = was.y + (at.y - was.y) * k
        // Пройти мимо двери тоже можно: тогда ничего не меняется.
        if (kotlin.math.abs(x) > W / 2 || y !in 0f..H) return false
        inside = !inside
        return true
    }

    companion object {
        const val W = 1.05f
        const val H = 2.15f

        /** Обход проёма: от левого порога через свод до правого. */
        fun outline(steps: Int): List<Pair<Float, Float>> {
            val r = W / 2
            val out = ArrayList<Pair<Float, Float>>()
            out += -r to 0f
            for (i in 0..steps) { val a = Math.PI * (1 - i.toDouble() / steps); out += (r * kotlin.math.cos(a)).toFloat() to (H - r + r * kotlin.math.sin(a)).toFloat() }
            out += r to 0f
            return out
        }
    }
}
