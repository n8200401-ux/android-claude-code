package dev.prizma.mr.scene

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import dev.prizma.core.EyeFov
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.angleBetween
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Target
import dev.prizma.mr.gl.model
import dev.prizma.scene.Sphere
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Круговой снимок места: собрать, поворачиваясь по точкам, и потом оказаться внутри него. */
class SphereScene(stage: Stage) : Scene(stage) {
    enum class State { IDLE, SHOOT, WAIT, LOOK }

    @Volatile var state = State.IDLE; private set(v) { field = v; changed?.invoke() }
    /** Пульт перерисовывается сразу, как только что-то поменялось. */
    @Volatile var changed: (() -> Unit)? = null
    /** Открытый снимок. */
    @Volatile var file: File? = null; private set
    private var plan: Sphere? = null
    val left get() = plan?.left ?: 0
    val total get() = plan?.dots?.size ?: 0

    private var old: Target? = null
    private var new: Target? = null
    private var last: Quat? = null
    private var seenAt = 0L
    private var painted = 0f
    private var speed = 0f
    private var clock = 0f
    private var texture = 0
    private var turn = 0f
    private var closed = false

    override val away get() = state == State.LOOK

    fun start() {
        free()
        plan = Sphere(stage.yawOf(stage.head))
        old = Target(W, H).also { it.wipe() }; new = Target(W, H).also { it.wipe() }
        last = null; painted = 0f; state = State.SHOOT
    }

    fun cancel() { free(); state = if (texture != 0) State.LOOK else State.IDLE }

    /** Собирает то, что уже снято. Несмотренные места затягиваются соседними красками. */
    fun finish() {
        val from = old ?: return
        val p = stage.paint
        val marks = Target(W, H, mips = true)
        p.marks(from.texture, marks)
        // Кадры больше не нужны: память освобождается до того, как понадобится под готовую картинку.
        free()
        state = State.WAIT
        stage.picture(W, H, Eye(0, Pose.IDENTITY, EyeFov(-1f, 1f, -1f, 1f)), { it.seal(marks.texture) }) { b -> keep(b) }
        marks.delete()
    }

    private fun free() { old?.delete(); new?.delete(); old = null; new = null; plan = null }

    /** Не в потоке рендера. */
    private fun keep(b: Bitmap) {
        val name = System.currentTimeMillis()
        var f: File? = null
        try {
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, 90, out)
            val bytes = Sphere.mark(out.toByteArray(), b.width, b.height)
            f = File(dir(stage).apply { mkdirs() }, "$name.jpg").apply { writeBytes(bytes) }
            // По числу 360 в имени снимок узнаёт и своя галерея.
            stage.activity.export("Prizma_360_$name.jpg") { it.write(bytes) }
        } catch (e: Exception) { Log.w("Prizma", "сфера", e) }
        stage.gl { if (!closed) { show(b, f); stage.sounds.play(Sounds.Id.CHIME); stage.toast("Готово. Снимок есть и в галерее", 2.5f) } }
    }

    fun open(f: File) {
        state = State.WAIT
        Thread {
            val b = try { BitmapFactory.decodeFile(f.path) } catch (_: OutOfMemoryError) { null }
            stage.gl { if (!closed) { if (b != null) show(b, f) else { state = State.IDLE; stage.toast("Снимок не открылся") } } }
        }.start()
    }

    private fun show(b: Bitmap, f: File?) {
        Gl.deleteTexture(texture)
        texture = Gl.bitmapTexture(b)
        file = f; turn = -stage.yawOf(stage.head); state = State.LOOK
    }

    /** Выйти из снимка обратно в комнату. */
    fun leave() { Gl.deleteTexture(texture); texture = 0; file = null; state = State.IDLE }

    override fun recenter(head: Pose) { turn = -stage.yawOf(head) }

    override fun update(t: Tick) {
        clock += t.dt
        val s = plan ?: return
        val f = stage.view ?: return
        if (f.timeNs == seenAt) return
        val before = last
        val dt = if (before == null) 0f else ((f.timeNs - seenAt) * 1e-9f).coerceIn(0.001f, 0.2f)
        // Насколько быстро крутится голова: и вбок, и вокруг взгляда.
        speed = if (before == null) 9f else maxOf(angleBetween(before.rotate(Vec3.FORWARD), f.pose.forward), angleBetween(before.rotate(Vec3.UP), f.pose.rotate(Vec3.UP))) / dt
        last = f.pose.rot; seenAt = f.timeNs; painted += dt
        val a = old ?: return; val b = new ?: return
        if (speed < 0.9f && painted > 0.1f) {
            painted = 0f
            stage.paint.stitch(a.texture, b, f, stage.tracker?.textureId ?: return, s.yaw)
            old = b; new = a
        }
        if (s.look(f.pose.forward, speed, dt)) {
            stage.sounds.play(Sounds.Id.POP, 0.7f, 0.8f + 0.6f * (1 - s.left / s.dots.size.toFloat()))
            if (s.done) finish()
        }
    }

    override fun backdrop(p: Painter, eye: Eye, room: () -> Unit) { if (state == State.LOOK) p.panorama(texture, Painter.FULL, 2 * PI.toFloat(), turn) }

    override fun draw(p: Painter, eye: Eye) {
        val s = plan ?: return
        if (state != State.SHOOT) return
        val h = stage.head
        val next = s.next(h.forward)
        for (d in s.dots) {
            if (d.done) continue
            val r = 0.028f * (if (d === next) 1.25f + 0.2f * sin(clock * 5f) else 1f) * (1 - 0.8f * d.held / Sphere.HOLD).coerceAtLeast(0.2f)
            p.lit(p.sphere, Pose(h.rot, h.pos + d.dir * FAR).model(r), if (d === next) 0xFFFFB454.toInt() else 0xFFE8ECF6.toInt(), emit = 0.85f)
        }
        p.blend(true)
        p.shape(Painter.CURSOR, Pose(h.rot, h.pos + h.forward * (FAR * 0.98f)), 0.16f, 0.16f, if (speed < Sphere.CALM) 0xFF56E0A8.toInt() else 0xFFFF6B6B.toInt())
        // Чёрточка от круга ведёт к следующей точке, пока та не рядом.
        if (next != null && angleBetween(h.forward, next.dir) > 0.2f) {
            val v = next.dir - h.forward * (next.dir dot h.forward)
            if (v.length > 0.02f) { val c = h.pos + h.forward * (FAR * 0.98f); val u = v.normalized(); p.beam(c + u * 0.11f, c + u * 0.30f, 0.022f, 0xFFFFB454.toInt(), 1f) }
        }
        // Снимок растёт на глазах.
        old?.let {
            val w = minOf(0.62f, stage.viewX * 1.5f); val up = minOf(0.36f, stage.viewY * 1.25f * 0.93f - w / 4)
            p.panel(Pose(h.rot, h.transform(Vec3(0f, up, -1.25f))), w, w / 2, it.texture, 0.012f, 1f, Painter.FULL, 0f)
        }
        p.blend(false)
    }

    override fun stop() { closed = true; free(); Gl.deleteTexture(texture) }

    companion object {
        const val W = 3200
        const val H = 1600
        private const val FAR = 1.6f
        fun dir(stage: Stage) = File(stage.activity.filesDir, "spheres")
        /** Снимки, новые впереди. */
        fun all(stage: Stage): List<File> = dir(stage).listFiles().orEmpty().filter { it.name.endsWith(".jpg") }.sortedByDescending { it.name }
    }
}
