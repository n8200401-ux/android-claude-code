package dev.prizma.mr.scene

import android.util.Log
import dev.prizma.core.Pose
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.track.CameraFrame
import dev.prizma.scan.Codes
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Ищет QR и штрихкоды на кадрах камеры и обводит найденное прямо в комнате. */
class ScanScene(stage: Stage) : Scene(stage), FrameTaker {
    /** Последнее найденное. Остаётся, пока не найдётся другое. */
    @Volatile var found: Codes.Found? = null; private set
    @Volatile var changed: (() -> Unit)? = null
    private val reader = Codes.Reader()
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var luma = ByteArray(0)
    @Volatile private var closed = false

    /** Углы кода в комнате и сколько секунд назад его видели. */
    @Volatile private var frame: List<Vec3> = emptyList()
    private var age = 9f

    override val idle get() = !busy.get()

    override fun take(image: YuvFrame, f: CameraFrame) {
        if (closed || !busy.compareAndSet(false, true)) return
        // Кадр скоро перепишут следующим, поэтому яркость копируется сразу.
        if (luma.size != image.y.size) luma = ByteArray(image.y.size)
        image.y.copyInto(luma)
        val w = image.width; val h = image.height
        worker.execute {
            try { reader.read(luma, w, h)?.let { seen(it, f, w, h) } } catch (e: RuntimeException) { Log.w("Prizma", "сканер", e) } finally { busy.set(false) }
        }
    }

    private fun seen(c: Codes.Found, f: CameraFrame, w: Int, h: Int) {
        val sx = f.k.width / w.toFloat(); val sy = f.k.height / h.toFloat()
        val at = c.corners.map { (x, y) -> f.pose.transform(Vec3((x * sx - f.k.cx) / f.k.fx, -(y * sy - f.k.cy) / f.k.fy, -1f) * FAR) }
        val new = found?.text != c.text
        stage.gl { frame = at; age = 0f }
        if (new) { found = c; stage.sounds.play(Sounds.Id.CHIME, 0.7f, 1.3f); changed?.invoke() }
    }

    fun forget() { found = null; changed?.invoke() }

    override fun update(t: Tick) { age += t.dt }

    override fun draw(p: Painter, eye: Eye) {
        val a = (1 - (age - 0.6f) / 0.5f).coerceIn(0f, 1f)
        val c = frame
        if (a <= 0f || c.size < 2) return
        p.blend(true)
        // Рамка чуть шире кода.
        val mid = c.fold(Vec3.ZERO) { s, v -> s + v } * (1f / c.size)
        val o = c.map { mid + (it - mid) * 1.35f }
        for (i in o.indices) if (o.size > 2 || i == 0) p.beam(o[i], o[(i + 1) % o.size], 0.012f, 0xFFFFB454.toInt(), a)
        for (v in o) p.shape(Painter.SOFT, Pose(stage.head.rot, v), 0.03f, 0.03f, 0xFFFFB454.toInt(), 0.012f, a)
        p.blend(false)
    }

    override fun stop() { closed = true; worker.shutdown() }

    private companion object { const val FAR = 0.7f }
}

/** Кому, кроме распознавания рук, нужны кадры камеры. */
interface FrameTaker {
    val idle: Boolean
    fun take(image: YuvFrame, f: CameraFrame)
}
