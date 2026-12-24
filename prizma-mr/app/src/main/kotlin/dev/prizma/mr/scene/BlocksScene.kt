package dev.prizma.mr.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.scene.Blocks
import dev.prizma.scene.Cell
import kotlin.random.Random

/** Высота пола: самая низкая плоскость под ногами, а если её ещё не нашли, то по росту. */
fun floorY(surfaces: List<Surface>, head: Pose) = surfaces.filter { it.normal.y > 0.9f && it.pose.pos.y < head.pos.y - 0.6f }.minOfOrNull { it.pose.pos.y } ?: (head.pos.y - 1.45f)

/** Строительство из кубиков: на столе, на полу или в полный рост, чтобы войти внутрь. */
class BlocksScene(stage: Stage) : Scene(stage) {
    enum class Size(val title: String, val cell: Float) { TABLE("Стол", 0.022f), FLOOR("Пол", 0.05f), LIFE("В рост", 0.25f) }
    private class Chip(var pos: Vec3, var vel: Vec3, val color: Int, val spin: Vec3, var age: Float = 0f)

    val blocks = Blocks()
    @Volatile var tool = Blocks.Tool.PUT
    @Volatile var color = 3
    @Volatile var size = Size.TABLE
        set(v) { field = v; stage.gl { pose = put(stage.head) } }
    @Volatile var slot = 0; private set
    private var pose = Pose.IDENTITY
    private val hands = HashMap<Int, Blocks.Hand>()
    private val hovers = HashMap<Int, Blocks.Hit>()
    private val chips = ArrayList<Chip>()
    private val mesh = Mesh(blocks.mesh(), PARTS, null)
    private val plate: Mesh
    private var drawn = -1

    init {
        slot = stage.prefs.blockSlot.coerceIn(0, SLOTS - 1)
        blocks.load(slots()[slot])
        pose = put(stage.head)
        val h = Blocks.N / 2f
        fun v(x: Float, z: Float) = listOf(x, 0f, z, 0f, 1f, 0f, 0.55f, 0.60f, 0.75f, 1f)
        plate = Mesh((v(-h, h) + v(h, h) + v(h, -h) + v(-h, h) + v(h, -h) + v(-h, -h)).toFloatArray(), PARTS, null)
    }

    private fun slots() = (stage.prefs.blocks.split('\n') + List(SLOTS) { "" }).take(SLOTS)
    private fun keep() { stage.prefs.blocks = slots().toMutableList().also { it[slot] = blocks.save() }.joinToString("\n") }

    fun open(i: Int) { keep(); slot = i; stage.prefs.blockSlot = i; hands.clear(); blocks.load(slots()[i]) }
    fun sample(name: String) { blocks.begin(); blocks.all { c, _ -> blocks[c] = 0 }; Blocks.sample(name).all { c, v -> blocks[c] = v }; blocks.end(); keep(); stage.sounds.play(Sounds.Id.CHIME, 0.5f) }
    fun undo() { if (blocks.undo()) keep() }

    /** Постройка разлетается на кубики. Отмена собирает её обратно. */
    fun boom() {
        if (blocks.count == 0) return
        val share = minOf(1f, MAX_CHIPS / blocks.count.toFloat())
        chips.clear()
        blocks.all { c, v ->
            if (Random.nextFloat() < share) {
                val at = Vec3(c.x + 0.5f - Blocks.N / 2f, c.y + 0.5f, c.z + 0.5f - Blocks.N / 2f)
                val out = Vec3(at.x + Random.nextFloat() - 0.5f, at.y * 0.4f + 3f, at.z + Random.nextFloat() - 0.5f).normalized()
                chips += Chip(at, out * (14f + 16f * Random.nextFloat()), v, Vec3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f) * 14f)
            }
        }
        blocks.clear()
        keep()
        stage.sounds.play(Sounds.Id.BOOM)
    }

    private fun put(head: Pose): Pose {
        val h = beside(head)
        val w = Blocks.N * size.cell
        val s = stage.tracker?.surfaces.orEmpty()
        if (size == Size.TABLE) return onTable(head, w)
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        // В полный рост человек стоит у края площадки: домик рядом, и в него можно зайти.
        val at = h.pos + f * (w / 2 + if (size == Size.LIFE) -0.6f else 0.75f)
        return Pose(Quat.facing(-f), Vec3(at.x, floorY(s, h), at.z))
    }

    override val focus get() = pose.pos
    override fun recenter(head: Pose) { pose = put(head) }

    private fun local(r: Ray): Ray { val i = pose.inverse(); return Ray(i.transform(r.origin) * (1 / size.cell), i.rotate(r.dir)) }
    internal fun world(v: Vec3) = pose.transform(v * size.cell)

    override fun update(t: Tick) {
        hovers.clear()
        for (p in t.free()) {
            val h = hands.getOrPut(p.id) { Blocks.Hand(blocks) }
            if (p.blocked && !h.busy) continue
            val r = local(p.ray)
            val was = h.busy
            val n = h.step(r, p.press, tool, color)
            val hit = blocks.cast(r)
            if (hit != null || h.busy) t.taken += p.id
            if (hit != null) { t.aims[p.id] = p.ray.at(hit.distance * size.cell); if (p.id < Stage.TOUCH) hovers[p.id] = hit }
            if (n > 0) stage.sounds.play(if (tool == Blocks.Tool.CUT) Sounds.Id.POP else Sounds.Id.KNOCK, 0.6f, (if (tool == Blocks.Tool.CUT) 0.9f else 1.5f) + 0.2f * Random.nextFloat())
            if (was && !h.busy) keep()
        }
        for (id in hands.keys.toList()) if (t.pointers.none { it.id == id }) { val h = hands.remove(id)!!; if (h.busy) { h.step(Ray(Vec3.ZERO, Vec3.UP), false, tool, color); keep() } }
        for (c in chips) {
            c.age += t.dt
            c.vel -= Vec3(0f, 40f * t.dt, 0f)
            c.pos += c.vel * t.dt
            if (c.pos.y < 0.5f && c.vel.y < 0) { c.pos = Vec3(c.pos.x, 0.5f, c.pos.z); c.vel = Vec3(c.vel.x * 0.6f, -c.vel.y * 0.35f, c.vel.z * 0.6f) }
        }
        chips.removeAll { it.age > 2.2f }
    }

    override fun draw(p: Painter, eye: Eye) {
        if (drawn != blocks.version) { drawn = blocks.version; mesh.update(blocks.mesh(), null) }
        val m = pose.model(size.cell)
        // Полупрозрачная площадка: видно, где кончается место для стройки.
        p.blend(true)
        p.lit(plate, m, -1, style = Style.BLOCK, gloss = 0f, alpha = 0.34f, bias = 0.25f)
        p.blend(false)
        val n = pose.rotate(Vec3.UP)
        if (blocks.count > 0 && size != Size.LIFE) { p.shadowsBegin(); p.shadow(mesh, m, n, n dot pose.pos, 0.30f); p.shadowsEnd() }
        p.lit(mesh, m, -1, style = Style.BLOCK, gloss = 0.45f, bias = if (size == Size.TABLE) -0.03f else 0.1f)
        for (c in chips) {
            val k = minOf(1f, (2.2f - c.age) * 3)
            p.lit(p.box, Pose(pose.rot * Quat.axisAngle(c.spin.normalized(), c.spin.length * c.age), world(c.pos)).model(size.cell * k), Blocks.COLORS[c.color] or (255 shl 24), emit = if (c.color == Blocks.LAMP) 0.9f else 0f)
        }
        p.blend(true)
        for ((_, h) in hovers) {
            val c: Cell = if (tool == Blocks.Tool.PUT) h.next else h.cell
            if (!blocks.inside(c)) continue
            val at = world(Vec3(c.x + 0.5f - Blocks.N / 2f, c.y + 0.5f, c.z + 0.5f - Blocks.N / 2f))
            val tint = when (tool) { Blocks.Tool.CUT -> Stage.RED; else -> Blocks.COLORS[color] or (255 shl 24) }
            p.lit(p.box, Pose(pose.rot, at).model(size.cell * if (tool == Blocks.Tool.PUT) 0.98f else 1.06f), tint, emit = 0.5f, alpha = 0.45f)
        }
        p.blend(false)
    }

    override fun stop() { keep(); mesh.delete(); plate.delete() }

    companion object {
        const val SLOTS = 4
        private const val MAX_CHIPS = 180
        private val PARTS = intArrayOf(3, 3, 4)
    }
}
