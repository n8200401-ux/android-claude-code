package dev.prizma.mr.scene

import android.opengl.GLES30
import dev.prizma.audio.Melody
import dev.prizma.audio.Timbre
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.mr.Keys
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.model
import dev.prizma.scene.Lesson
import dev.prizma.scene.Piano
import dev.prizma.scene.Sparks
import kotlin.math.cos
import kotlin.math.sin

/** Пианино на столе. Играют пальцем по столу, щипком издалека или касанием экрана; ноты показывают, что нажать. */
class PianoScene(stage: Stage) : Scene(stage) {
    enum class Mode(val title: String) { FREE("Играть"), LEARN("Учить"), LISTEN("Слушать") }

    private val keys = Keys(stage.prefs.sounds).start()
    /** На экране телефона боком места в ширину много: клавиши крупнее, пальцу проще попасть. */
    private var scale = 1f
    private var pose = put(stage.head)
    /** Какую клавишу держит указатель. */
    private val held = HashMap<Int, Int>()
    private val glow = FloatArray(128)
    private val down = FloatArray(128)
    private val auto = HashMap<Int, Float>()
    private val wrong = FloatArray(128)
    private val sparks = Sparks(500)
    private val points = Mesh(FloatArray(8), intArrayOf(3, 4, 1), null, GLES30.GL_POINTS)
    private var time = 0f
    private var verdict = ""
    private var said = 0f
    @Volatile var names = true
    @Volatile var lesson: Lesson? = null; private set
    @Volatile var mode = Mode.FREE; private set
    @Volatile var song: Melody = Melody.TWINKLE; private set
    override val twoTouches get() = true
    override val dim get() = 0.8f

    fun timbre(t: Timbre) { keys.timbre = t }
    fun set(m: Mode, s: Melody = song) { mode = m; song = s; verdict = ""; said = 0f; auto.clear(); lesson = if (m == Mode.FREE) null else Lesson(s, m == Mode.LISTEN) }
    override val focus get() = pose.pos
    override fun recenter(head: Pose) { pose = put(head) }
    private fun put(head: Pose): Pose { scale = if (sideways) 1.35f else 1f; return onTable(head, 0.55f * scale) }

    /** Клавиши чуть шире настоящих: пальцу в очках так проще попасть. */
    private val W get() = 0.034f * scale
    private val DEEP get() = 0.15f * scale
    private val TOP get() = 0.022f * scale
    private val LANE get() = 0.36f * scale
    private val FALL get() = 0.115f * scale

    private fun x(midi: Int) = (Piano.x(midi) - Piano.WIDTH / 2) * W
    /** Точка на клавише, за которую её нажимают. */
    internal fun spot(midi: Int) = pose.transform(Vec3(x(midi), TOP, DEEP / 2 - DEEP * if (Melody.black(midi)) 0.7f else 0.2f))
    private fun keyAt(l: Vec3) = Piano.at(l.x / W + Piano.WIDTH / 2, (DEEP / 2 - l.z) / DEEP)

    private fun strike(midi: Int, volume: Float = 0.9f) {
        keys.strike(midi, volume)
        glow[midi] = 1f
        val c = COLORS[midi % 12]
        repeat(16) { sparks.confetti(pose.transform(Vec3(x(midi), TOP, -DEEP / 2)), 1, 0.22f) }
        sparks.sparks.takeLast(16).let { l -> sparks.sparks.removeAll(l.toSet()); for (s in l) sparks.sparks += Sparks.Spark(s.pos, s.vel, c, 0.006f, 0.7f, 2f, 0.4f, true) }
    }

    override fun update(t: Tick) {
        time += t.dt
        keys.alive()
        sparks.step(t.dt)
        val i = pose.inverse()
        for (p in t.free()) {
            val tip = p.tip?.let(i::transform)
            // Палец лёг на стол поверх клавиши: это удобнее щипка, но видно не всякой камере.
            val finger = tip?.takeIf { it.y < TOP + (if (p.id in held) 0.022f else 0.010f) && it.y > -0.07f }?.let(::keyAt)
            val o = i.transform(p.ray.origin); val d = i.rotate(p.ray.dir)
            val k = if (d.y < -0.02f) (TOP - o.y) / d.y else -1f
            val far = if (k > 0) keyAt(o + d * k) else null
            if (far != null && !p.blocked) { t.aims[p.id] = p.ray.at(k); t.taken += p.id }
            val key = finger ?: far?.takeIf { p.press && (!p.blocked || p.id in held) }
            val was = held[p.id]
            if (finger != null || p.press && was != null) t.taken += p.id
            if (key == was) continue
            if (was != null) { held -= p.id; if (held.values.none { it == was }) keys.damp(was) }
            if (key != null) {
                held[p.id] = key
                strike(key)
                when (lesson?.press(key)) { -1 -> wrong[key] = 1f; else -> {} }
            }
        }
        for (id in held.keys.toList()) if (t.pointers.none { it.id == id }) held.remove(id)?.let(keys::damp)

        lesson?.let { l ->
            for (n in l.step(t.dt)) { strike(n.midi, 0.8f); auto[n.midi] = n.length * 0.85f }
            if (l.done && said <= 0f && verdict.isEmpty()) {
                if (l.listen) lesson = Lesson(song, true) else { verdict = l.verdict; said = 6f; stage.sounds.play(Sounds.Id.CHIME); sparks.confetti(pose.transform(Vec3(0f, 0.1f, -DEEP)), 60, 0.6f) }
            }
        }
        if (said > 0) { said -= t.dt; if (said <= 0) set(mode) }
        for (m in auto.keys.toList()) { val v = auto.getValue(m) - t.dt; if (v <= 0) { auto -= m; keys.damp(m) } else auto[m] = v }
        for (m in Piano.LOW..Piano.HIGH) {
            val on = held.containsValue(m) || m in auto
            down[m] += ((if (on) 1f else 0f) - down[m]) * minOf(1f, t.dt * 30)
            glow[m] = if (on) maxOf(glow[m] - t.dt, 0.6f) else (glow[m] - t.dt * 3).coerceAtLeast(0f)
            wrong[m] = (wrong[m] - t.dt * 2.5f).coerceAtLeast(0f)
        }
    }

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun c(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * k).toInt().coerceIn(0, 255) shl s
        return c(16) or c(8) or c(0) or (255 shl 24)
    }

    override fun draw(p: Painter, eye: Eye) {
        val up = pose.rotate(Vec3.UP)
        val body = (pose * Pose(Quat.IDENTITY, Vec3(0f, 0.004f, -0.006f))).model(Piano.WIDTH * W + 0.03f, 0.008f, DEEP + 0.035f)
        p.shadowsBegin(); p.shadow(p.box, body, up, up dot pose.pos, 0.3f); p.shadowsEnd()
        p.lit(p.box, body, 0xFF15171F.toInt(), gloss = 0.9f)
        val want = lesson?.wanted?.midi
        val pulse = 0.55f + 0.35f * sin(time * 7)
        fun paint(m: Int, base: Int): Pair<Int, Float> {
            val c = COLORS[m % 12]
            val k = maxOf(glow[m] * 0.8f, if (m == want) pulse else 0f)
            return if (wrong[m] > 0) mix(base, 0xE23B46, wrong[m]) to 0.3f * wrong[m] else mix(base, c, k) to 0.5f * k
        }
        for (m in Piano.WHITE) {
            val (c, e) = paint(m, 0xF6F4EE)
            p.lit(p.box, (pose * Pose(Quat.axisAngle(Vec3.RIGHT, 0.035f * down[m]), Vec3(x(m), (TOP + 0.008f) / 2 - 0.0025f * down[m], 0f))).model(W * 0.955f, TOP - 0.008f, DEEP), c, gloss = 0.6f, emit = e)
        }
        for (m in Piano.BLACK) {
            val (c, e) = paint(m, 0x22242C)
            val len = DEEP * (1 - Piano.BLACK_FROM)
            p.lit(p.box, (pose * Pose(Quat.axisAngle(Vec3.RIGHT, 0.04f * down[m]), Vec3(x(m), TOP + 0.005f - 0.004f * down[m], -DEEP / 2 + len / 2))).model(W * Piano.BLACK_HALF * 2, 0.012f, len), c, gloss = 0.9f, emit = e)
        }
        p.blend(true)
        val flat = pose.rot * Painter.FLAT
        if (names) for (m in Piano.WHITE) p.label(p.text(Piano.name(m), 0xFF5A6072.toInt(), size = 40f, plain = true), Pose(flat, pose.transform(Vec3(x(m), TOP + 0.0012f - 0.004f * down[m], DEEP * 0.385f))), 0.016f * scale)
        lesson?.let { lane(p, eye, it) }
        if (sparks.sparks.isNotEmpty()) { points.update(fire(), null); p.dots(points, true) }
        if (said > 0) { val at = pose.transform(Vec3(0f, 0.16f, -DEEP)); p.label(p.text(verdict, size = 72f), Pose(Quat.facing(eye.pose.pos - at), at), 0.045f, minOf(1f, said)) }
        p.blend(false)
    }

    /** Дорожка встаёт за клавишами с наклоном назад, ноты съезжают по ней вниз. */
    private fun lane(p: Painter, eye: Eye, l: Lesson) {
        val tilt = Quat.axisAngle(Vec3.RIGHT, -LEAN)
        val base = pose * Pose(tilt, Vec3(0f, TOP, -DEEP / 2 - 0.006f))
        fun on(x: Float, y: Float, z: Float) = base * Pose(Quat.IDENTITY, Vec3(x, y, z))
        p.lit(p.box, on(0f, LANE / 2, -0.004f).model(Piano.WIDTH * W, LANE, 0.003f), 0xFF0E1220.toInt(), gloss = 0f, emit = 0.4f, alpha = 0.72f)
        for (m in Piano.WHITE) if (m % 12 == 0 || m % 12 == 5) p.lit(p.box, on(x(m) - W / 2, LANE / 2, -0.001f).model(0.0012f, LANE, 0.001f), 0xFF55608A.toInt(), emit = 0.8f, alpha = 0.55f)
        for ((i, n) in l.song.notes.withIndex()) {
            if (l.played(i) && (l.listen && n.at + n.length < l.time || !l.listen)) continue
            val a = maxOf(0f, (n.at - l.time) * FALL)
            val b = minOf(LANE, (n.at + n.length * 0.92f - l.time) * FALL)
            if (a > LANE || b - a < 0.002f) continue
            val black = Melody.black(n.midi)
            p.solid { p.lit(p.box, on(x(n.midi), (a + b) / 2, 0.004f).model(W * if (black) 0.56f else 0.82f, b - a, 0.007f), COLORS[n.midi % 12] or (255 shl 24), gloss = 0.5f, emit = if (a <= 0f) 0.75f else 0.35f) }
        }
        val name = pose.transform(Vec3(0f, TOP + LANE * cos(LEAN) + 0.03f, -DEEP / 2 - LANE * sin(LEAN)))
        p.label(p.text(l.song.title, size = 60f), Pose(Quat.facing(eye.pose.pos - name), name), 0.030f, 0.9f)
    }

    private fun fire(): FloatArray {
        val o = FloatArray(sparks.sparks.size * 8)
        for ((i, s) in sparks.sparks.withIndex()) {
            val k = i * 8
            o[k] = s.pos.x; o[k + 1] = s.pos.y; o[k + 2] = s.pos.z
            for (c in 0..2) o[k + 3 + c] = (s.color shr (16 - 8 * c) and 255) / 255f
            o[k + 6] = minOf(1f, (1 - s.age / s.life) * 1.6f); o[k + 7] = minOf(s.size, 0.012f)
        }
        return o
    }

    override fun stop() { keys.stop(); points.delete() }

    private companion object {
        const val LEAN = 0.55f
        val COLORS = intArrayOf(0xFF5A5F, 0xFF7A4F, 0xFF9B3D, 0xFFB83A, 0xFFD84A, 0x5CD97A, 0x3CCBA0, 0x43B4FF, 0x4F8CFF, 0x7C6BFF, 0xA766FF, 0xE866D8)
    }
}
