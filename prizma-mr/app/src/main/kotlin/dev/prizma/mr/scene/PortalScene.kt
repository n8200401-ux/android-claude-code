package dev.prizma.mr.scene

import dev.prizma.audio.Ambient
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.Doorway
import dev.prizma.scene.MeshBuilder
import kotlin.math.cos
import kotlin.math.sin

/** Дверь в другой мир. В неё можно заглянуть, обойти её кругом и войти. */
class PortalScene(stage: Stage) : Scene(stage) {
    enum class World(val title: String, val sound: Ambient.Kind) { SEA("Море", Ambient.Kind.SEA), ALIEN("Чужая планета", Ambient.Kind.WIND), NORTH("Сияние", Ambient.Kind.NIGHT), REEF("Риф", Ambient.Kind.DEEP) }

    private val door = Doorway()
    private var pose = Pose.IDENTITY
    private val hole: Mesh
    private val frame = MeshBuilder().apply { doorFrame(this) }.build().upload()
    var world = World.SEA; private set
    /** Круговой снимок вместо нарисованного мира. */
    private var photo = 0
    private var closed = false

    fun go(w: World) { Gl.deleteTexture(photo); photo = 0; world = w }

    fun photo(f: java.io.File) = Thread {
        val b = try { android.graphics.BitmapFactory.decodeFile(f.path) } catch (_: OutOfMemoryError) { null }
        stage.gl { if (!closed) { if (b == null) stage.toast("Снимок не открылся") else { Gl.deleteTexture(photo); photo = Gl.bitmapTexture(b) } } }
    }.start()

    /** Мир за дверью. Середина снимка видна сразу, как только дверь открылась. */
    private fun beyond(p: Painter, from: Vec3, turn: Quat) {
        if (photo == 0) { p.world(world.ordinal, from, turn); return }
        val f = -base.normal
        p.panorama(photo, Painter.FULL, 2 * kotlin.math.PI.toFloat(), -kotlin.math.atan2(f.x, -f.z))
    }
    private var open = 0f

    /** Как мир повёрнут относительно комнаты: закат виден сразу, как только открылась дверь. */
    private var base = Pose.IDENTITY
    private var glide = 0f
    private var start = Pose.IDENTITY
    private var side = 1f
    override val away get() = door.inside

    init {
        // Проём: полоса треугольников от порога до свода.
        val out = Doorway.outline(24)
        val v = FloatArray((out.size + 1) * 5)
        fun put(i: Int, x: Float, y: Float) { v[i * 5] = x; v[i * 5 + 1] = y }
        put(0, 0f, Doorway.H / 2)
        for ((i, p) in out.withIndex()) put(i + 1, p.first, p.second)
        val idx = ShortArray(out.size * 3)
        for (i in out.indices) { idx[i * 3] = 0; idx[i * 3 + 1] = (i + 1).toShort(); idx[i * 3 + 2] = ((i + 1) % out.size + 1).toShort() }
        hole = Mesh(v, intArrayOf(3, 2), idx)
        put(stage.head)
    }

    private fun doorFrame(b: MeshBuilder) {
        val o = Doorway.outline(24)
        val c = o.map { (x, y) -> Vec3(x, y, 0f) }
        for (i in 0 until c.size - 1) {
            // Рамка из коротких брусков вдоль проёма, порог остаётся открытым.
            val a = c[i]; val d = c[i + 1]
            val along = (d - a).normalized()
            val n = Vec3(along.y, -along.x, 0f) * 0.035f
            val z = Vec3(0f, 0f, 0.03f)
            b.quad(a + z, d + z, d + n + z, a + n + z); b.quad(a + n - z, d + n - z, d - z, a - z)
            b.quad(a + n + z, d + n + z, d + n - z, a + n - z); b.quad(a - z, d - z, d + z, a + z)
        }
    }

    private fun put(h: Pose) {
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.15f) Vec3.FORWARD else it.normalized() }
        val at = h.pos + f * 1.7f
        val floor = stage.tracker?.surfaces.orEmpty().filter { it.normal.y > 0.9f && it.pose.pos.y < h.pos.y - 0.6f }.minOfOrNull { it.pose.pos.y } ?: (h.pos.y - 1.45f)
        pose = Pose(Quat.facing(-f), Vec3(at.x, floor, at.z))
        base = pose
        door.inside = false
        door.reset()
        glide = 0f
    }

    override val focus get() = if (door.inside) null else pose.pos + Vec3.UP
    override fun recenter(head: Pose) = put(head)

    /** Войти или выйти, не вставая: дверь сама проезжает сквозь человека. */
    fun pass() {
        if (glide > 0f) return
        val h = stage.head
        val l = pose.inverse().transform(h.pos)
        side = if (l.z >= 0) 1f else -1f
        // Сначала дверь встаёт прямо перед человеком.
        val f = Vec3(h.forward.x, 0f, h.forward.z).normalized()
        val at = h.pos + f * 1.5f
        pose = Pose(Quat.facing(-f * side), Vec3(at.x, pose.pos.y, at.z))
        door.reset()
        start = pose
        glide = 0.001f
        stage.sounds.play(Sounds.Id.CHIME, 0.6f, 0.7f)
    }

    val inside get() = door.inside

    override fun update(t: Tick) {
        open = lerp(open, 1f, (t.dt * 3f).coerceAtMost(1f))
        if (glide > 0f) {
            glide = (glide + t.dt / 1.6f).coerceAtMost(1f)
            val k = glide * glide * (3 - 2 * glide)
            val f = start.rotate(Vec3(0f, 0f, side))
            pose = Pose(start.rot, start.pos + f * (3.2f * k))
            if (glide >= 1f) glide = 0f
        }
        if (door.step(pose.inverse().transform(t.head.pos))) stage.sounds.play(Sounds.Id.CHIME, 0.5f, if (door.inside) 1.2f else 0.8f)
        val near = (t.head.pos - pose.transform(Vec3(0f, 1.2f, 0f))).length
        stage.ambience.world(if (photo != 0) null else world.sound, if (door.inside) 0.9f else (0.9f / (1 + near * near)).coerceIn(0f, 0.6f))
    }

    private val shape get() = Pose(pose.rot, pose.pos).model(open.coerceAtLeast(0.02f), 1f, 1f)

    override fun backdrop(p: Painter, eye: Eye, room: () -> Unit) {
        // Мир стоит на том же полу и не двигается вместе с дверью.
        val turn = base.rot.inverse()
        val at = turn.rotate(eye.pose.pos - base.pos)
        val from = Vec3(at.x, at.y.coerceAtLeast(0.2f), at.z)
        if (door.inside) { beyond(p, from, turn); p.through(hole, shape, room) } else p.through(hole, shape) { beyond(p, from, turn) }
    }

    override fun draw(p: Painter, eye: Eye) {
        p.lit(frame, shape, FRAME[world.ordinal], emit = 0.85f, gloss = 0.6f)
        p.blend(true)
        for (i in 0 until 14) {
            // Искры вылетают из проёма.
            val s = i * 1.7f
            val k = ((p.time * 0.16f + i * 0.0714f) % 1f)
            val at = pose.transform(Vec3(sin(s) * 0.4f + sin(p.time * 0.8f + s) * 0.1f, 0.3f + 1.5f * ((i * 0.37f) % 1f) + k * 0.25f, (if (i % 2 == 0) 1 else -1) * k * (0.5f + 0.3f * cos(s))))
            p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - at), at), 0.045f, 0.045f, FRAME[world.ordinal], 0.022f, 0.8f * open * sin(k * 3.14159f))
        }
        p.blend(false)
    }

    override fun stop() { closed = true; Gl.deleteTexture(photo); hole.delete(); frame.delete(); stage.ambience.world(null, 0f) }

    private companion object { val FRAME = intArrayOf(0xFFFFB066.toInt(), 0xFFFF7D8A.toInt(), 0xFF62F0B0.toInt(), 0xFF5CD0FF.toInt()) }
}
