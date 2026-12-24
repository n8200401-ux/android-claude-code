package dev.prizma.mr.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.scene.Cat
import dev.prizma.scene.Fitting
import dev.prizma.scene.Furniture
import dev.prizma.scene.Item
import dev.prizma.scene.Piece
import dev.prizma.scene.hit
import kotlin.math.atan2

/** Примерка мебели в настоящий размер. Вещь ведут по полу лучом, вторая рука или второй палец поворачивает. */
class FittingScene(stage: Stage) : Scene(stage) {
    val fit = Fitting()
    @Volatile var sizes = true
    /** Растёт при каждом изменении выбранной вещи: пульт обновляет подписи. */
    @Volatile var version = 0; private set

    private class Look(var mesh: Mesh, var version: Int)

    private val looks = HashMap<Item, Look>()
    private var held: Item? = null
    private var by = -1
    private var grab = Vec3.ZERO
    private var reach = 1f
    private var other = -1
    private var twist = 0f
    private val press = HashMap<Int, Boolean>()
    private var hot: Item? = null

    init {
        fit.floor = floorY(stage.tracker?.surfaces.orEmpty(), stage.head)
        fit.walls = stage.tracker?.surfaces.orEmpty()
        val (at, yaw) = ahead(1f)
        if (stage.prefs.fitting.isNotEmpty()) fit.load(stage.prefs.fitting, Vec3(stage.head.pos.x, 0f, stage.head.pos.z), yaw)
        if (fit.items.isEmpty()) fit.add(Piece.SOFA, at + (at - stage.head.pos).let { Vec3(it.x, 0f, it.z) } * 1.9f, yaw)
        fit.chosen = fit.items.last()
    }

    /** Место перед человеком и поворот лицом к нему. */
    private fun ahead(far: Float): Pair<Vec3, Float> {
        val h = beside(stage.head)
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        return h.pos + f * far to atan2(-f.x, -f.z)
    }

    private fun save() {
        val (_, yaw) = ahead(1f)
        stage.prefs.fitting = fit.save(Vec3(stage.head.pos.x, 0f, stage.head.pos.z), yaw)
    }

    fun add(piece: Piece) {
        val (at, yaw) = ahead(1.6f + maxOf(piece.w, piece.h) * 0.0055f + piece.d / 200f)
        fit.add(piece, at, yaw); version++
        stage.sounds.play(Sounds.Id.TAKE); save()
    }

    fun change(block: (Fitting, Item) -> Unit) { fit.chosen?.let { block(fit, it); version++; stage.sounds.play(Sounds.Id.TICK); save() } }
    fun clear() { fit.items.clear(); fit.chosen = null; version++; save() }

    override fun recenter(head: Pose) {
        val s = fit.save(Vec3(head.pos.x, 0f, head.pos.z), 0f)
        val (at, _) = ahead(1.9f)
        // Вся расстановка переезжает так, чтобы её середина была перед глазами.
        if (fit.items.isEmpty()) return
        val mid = fit.items.fold(Vec3.ZERO) { a, i -> a + i.pos } * (1f / fit.items.size)
        for (i in fit.items) i.pos += Vec3(at.x - mid.x, 0f, at.z - mid.z)
        if (s.isNotEmpty()) save()
    }

    override val focus get() = (fit.chosen ?: fit.items.firstOrNull())?.let { it.pos + Vec3.UP * (it.h / 2) }
    override val twoTouches get() = held != null

    private fun ground(r: Ray): Vec3? { val k = if (r.dir.y < -0.02f) (fit.floor - r.origin.y) / r.dir.y else return null; return r.at(k).takeIf { k < 14f } }

    override fun update(t: Tick) {
        val floor = floorY(t.surfaces, t.head)
        if (kotlin.math.abs(floor - fit.floor) > 0.002f) { for (i in fit.items) i.pos += Vec3.UP * (floor - fit.floor); fit.floor = floor }
        fit.walls = t.surfaces
        hot = null
        for (p in t.free()) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            val now = held
            if (now != null && p.id == by) { t.taken += p.id; if (p.press) drag(now, p.ray, t) else drop(); continue }
            if (now != null && p.press && (other < 0 || other == p.id)) {
                // Второй указатель крутит вещь вокруг первого.
                val a = ground(p.ray) ?: continue
                val angle = atan2(a.x - now.pos.x, a.z - now.pos.z)
                if (other == p.id) { val d = Cat.wrap(angle - twist); if (kotlin.math.abs(d) < 0.8f) fit.turn(now, d) }
                other = p.id; twist = angle; t.taken += p.id; t.aims[p.id] = a
                continue
            }
            if (other == p.id) other = -1
            if (p.blocked) continue
            val (i, k) = fit.items.mapNotNull { i -> i.cast(p.ray)?.let { i to it } }.minWithOrNull(compareBy({ if (it.first.piece.flat) 1 else 0 }, { it.second })) ?: continue
            t.aims[p.id] = p.ray.at(k); t.taken += p.id; hot = i
            if (p.press && !was && held == null) {
                held = i; by = p.id; fit.chosen = i; version++
                val g = ground(p.ray)
                grab = if (i.piece.hangs || g == null) Vec3.ZERO else i.pos - g
                reach = k
                stage.sounds.play(Sounds.Id.TAKE, 0.6f)
            }
        }
        press.keys.retainAll(t.pointers.map { it.id }.toSet())
        if (held != null && t.pointers.none { it.id == by }) drop()
        if (other >= 0 && t.pointers.none { it.id == other }) other = -1
        for (i in looks.keys.toList()) if (i !in fit.items) looks.remove(i)!!.mesh.delete()
    }

    private fun drop() { held = null; by = -1; other = -1; stage.sounds.play(Sounds.Id.KNOCK, 0.6f, 0.8f); save() }

    private fun drag(i: Item, r: Ray, t: Tick) {
        if (i.piece.hangs) {
            val wall = t.surfaces.filter { kotlin.math.abs(it.normal.y) < 0.35f }.mapNotNull { s -> s.hit(r)?.let { s to it } }.minByOrNull { distance(it.second, r.origin) }
            if (wall != null) { fit.hang(i, wall.second, wall.first); reach = distance(wall.second, r.origin); return }
            val at = r.at(reach)
            i.pos = at - Vec3.UP * (i.h / 2); i.yaw = atan2(t.head.pos.x - at.x, t.head.pos.z - at.z)
            return
        }
        val g = ground(r) ?: return
        fit.slide(i, g + Vec3(grab.x, 0f, grab.z))
    }

    override fun draw(p: Painter, eye: Eye) {
        for (i in fit.items) {
            val l = looks[i]
            if (l == null || l.version != i.version) { l?.mesh?.delete(); val m = Furniture.mesh(i); looks[i] = Look(Mesh(m.vertices, intArrayOf(3, 3, 4), m.indices), i.version) }
        }
        p.shadowsBegin()
        for (i in fit.items) if (!i.piece.flat && !i.piece.hangs) p.shadow(looks[i]!!.mesh, i.pose.model(1f), Vec3.UP, fit.floor + 0.012f, 0.32f)
        p.shadowsEnd()
        for (i in fit.items) p.lit(looks[i]!!.mesh, i.pose.model(1f), -1, style = Style.TINT, gloss = if (i.piece == Piece.FRIDGE || i.piece == Piece.WARDROBE || i.piece == Piece.TV) 0.4f else 0.12f, bias = 0.1f)

        hot?.let { if (it !== fit.chosen) frame(p, it, 0x80FFFFFF.toInt(), 0.35f, eye) }
        val c = fit.chosen ?: return
        val bad = fit.clashes(c)
        frame(p, c, if (bad) Stage.RED else Stage.AMBER, 1f, eye)
        if (!sizes) return
        val m = c.pose; val x = c.w / 2; val z = c.d / 2
        // Размеры пишутся на тех рёбрах, которые ближе к глазам.
        val e = m.inverse().transform(eye.pose.pos); val sx = if (e.x > 0) 1f else -1f; val sz = if (e.z > 0) 1f else -1f
        tag(p, eye, m.transform(Vec3(0f, if (c.piece.hangs) 0f else 0.02f, sz * z)), size(c.w), bad)
        if (!c.piece.hangs) tag(p, eye, m.transform(Vec3(sx * x, 0.02f, 0f)), size(c.d), bad)
        if (!c.piece.flat) tag(p, eye, m.transform(Vec3(-sx * x, c.h / 2, sz * z)), if (c.piece == Piece.TV) "${c.inches}″" else size(c.h), bad)
        for (g in fit.gaps(c)) if (g.length > 0.03f) { line(p, g.from, g.to, 0xFF5C9DFF.toInt(), eye); tag(p, eye, lerp(g.from, g.to, 0.5f), size(g.length), false, 0xFF5C9DFF.toInt()) }
    }

    private fun size(m: Float) = (m * 100).let { Math.round(it) }.let { if (it < 100) "$it см" else "%d,%02d м".format(it / 100, it % 100) }

    private fun line(p: Painter, a: Vec3, b: Vec3, color: Int, eye: Eye) {
        val d = b - a; val l = d.length
        if (l < 0.002f) return
        val y = d * (1 / l); val x = (y cross (if (kotlin.math.abs(y.y) > 0.9f) Vec3.RIGHT else Vec3.UP)).normalized()
        val mid = lerp(a, b, 0.5f); val r = (0.0022f * distance(mid, eye.pose.pos)).coerceIn(0.002f, 0.012f)
        p.lit(p.box, Pose(Quat.fromBasis(x, y, x cross y), mid).model(r, l, r), color, emit = 0.9f, bias = 0.1f)
    }

    private fun frame(p: Painter, i: Item, color: Int, share: Float, eye: Eye) {
        val h = if (i.piece.flat) 0.012f else i.h; val m = i.pose
        val c = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (x, z) -> Vec3(x * i.w / 2, 0f, z * i.d / 2) }
        // Уголки вместо целой рамки: мебель видно, а границы понятны.
        fun edge(a: Vec3, b: Vec3) { val k = minOf(0.5f, 0.14f / (b - a).length.coerceAtLeast(0.01f)) * share; line(p, m.transform(a), m.transform(lerp(a, b, k)), color, eye); line(p, m.transform(b), m.transform(lerp(b, a, k)), color, eye) }
        for (k in 0..3) for (y in if (i.piece.flat) floatArrayOf(h) else floatArrayOf(0.004f, h)) edge(c[k] + Vec3.UP * y, c[(k + 1) % 4] + Vec3.UP * y)
        if (!i.piece.flat) for (k in 0..3) edge(c[k], c[k] + Vec3.UP * h)
    }

    private fun tag(p: Painter, eye: Eye, at: Vec3, s: String, bad: Boolean, color: Int = Stage.AMBER) {
        val far = distance(at, eye.pose.pos)
        val near = at + (eye.pose.pos - at).normalized() * 0.06f
        p.blend(true)
        p.label(p.text(s, 0xFF12172A.toInt(), if (bad) Stage.RED else color), Pose(Quat.facing(eye.pose.pos - near), near), 0.042f * far.coerceIn(0.5f, 5f))
        p.blend(false)
    }

    override fun stop() { save(); for (l in looks.values) l.mesh.delete() }
}
