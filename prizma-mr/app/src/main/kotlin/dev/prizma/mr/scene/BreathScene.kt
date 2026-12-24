package dev.prizma.mr.scene

import dev.prizma.audio.Ambient
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.scene.Breath
import kotlin.math.cos
import kotlin.math.sin

/** Цветок из светящихся шаров раскрывается на вдохе и складывается на выдохе. */
class BreathScene(stage: Stage) : Scene(stage) {
    @Volatile var mode = Breath.CALM
        set(v) { field = v; stage.gl { time = 0f; step = -1 } }
    /** Сколько минут дышать. 0: пока не надоест. */
    @Volatile var minutes = 3
        set(v) { field = v; stage.gl { total = 0f; done = false } }
    private var time = 0f
    private var total = 0f
    private var step = -1
    private var done = false
    private var at = Vec3.ZERO
    private var spin = 0f
    override val dim get() = 0.38f

    init { at = put(stage.head) }

    /** Чуть выше взгляда: снизу висит пульт. */
    private fun put(h: Pose): Vec3 {
        val f = if (stage.prefs.stereo) Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() } else h.forward
        return h.pos + f * 1.5f + h.rotate(Vec3.UP) * (0.12f * minOf(1f, stage.viewY / 0.45f))
    }

    override val focus get() = at
    override fun recenter(head: Pose) { at = put(head) }

    override fun update(t: Tick) {
        // Цветок лениво плывёт за взглядом, чтобы не держать голову неподвижно.
        val want = put(t.head)
        if ((want - at).length > 0.45f) at = lerp(at, want, minOf(1f, t.dt * 0.8f))
        spin += t.dt * 0.12f
        if (!done) { time += t.dt; total += t.dt }
        val m = mode.at(time)
        if (m.step != step) { step = m.step; if (!done) stage.sounds.play(Sounds.Id.TICK, 0.35f, if (step == 0) 0.8f else 0.55f) }
        // Прибой набегает вместе с дыханием.
        stage.ambience.world(Ambient.Kind.SEA, 0.10f + 0.28f * m.open)
        if (!done && minutes > 0 && total > minutes * 60 && m.step == 0) { done = true; stage.sounds.play(Sounds.Id.CHIME, 0.5f); stage.toast("Готово. Как ты?", 3f) }
    }

    override fun draw(p: Painter, eye: Eye) {
        val m = if (done) mode.at(0f) else mode.at(time)
        val o = 0.25f + 0.75f * m.open
        val face = Pose(Quat.facing(eye.pose.pos - at), at)
        p.blend(true)
        p.shape(Painter.SOFT, face, 1.5f * o, 1.5f * o, BLUE, 0.75f * o, 0.30f)
        for (i in 0 until PETALS) {
            val a = spin + i * 6.2831853f / PETALS
            val r = 0.155f * o
            val c = face.transform(Vec3(cos(a) * r, sin(a) * r, 0.002f * i))
            p.lit(p.sphere, Pose(face.rot, c).model(0.155f * o), if (i % 2 == 0) BLUE else GREEN, style = Style.GLASS, gloss = 0.5f, emit = 0.45f, alpha = 0.26f)
        }
        p.shape(Painter.SOFT, Pose(face.rot, face.transform(Vec3(0f, 0f, 0.1f))), 0.34f * o, 0.34f * o, -1, 0.17f * o, 0.35f)
        val front = Pose(face.rot, face.transform(Vec3(0f, 0f, 0.26f)))
        if (!done) {
            p.label(p.text(m.what, -1, 0, 60f), Pose(front.rot, front.transform(Vec3(0f, 0.022f, 0f))), 0.075f)
            p.label(p.text("${m.left}", -1, 0, 60f), Pose(front.rot, front.transform(Vec3(0f, -0.045f, 0f))), 0.065f, 0.8f)
        }
        p.blend(false)
    }

    override fun stop() { stage.ambience.world(null, 0f) }

    private companion object { const val PETALS = 6; val BLUE = 0xFF58B4FF.toInt(); val GREEN = 0xFF58E0C0.toInt() }
}
