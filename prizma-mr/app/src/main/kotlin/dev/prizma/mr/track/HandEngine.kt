package dev.prizma.mr.track

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import dev.prizma.mr.Prefs
import dev.prizma.core.HandObservation
import dev.prizma.core.Joint
import dev.prizma.core.Side
import dev.prizma.core.YuvFrame
import java.util.concurrent.atomic.AtomicBoolean

class HandResult(val hands: List<HandObservation>, val frame: CameraFrame)

/** Откуда берутся руки. */
interface HandSource {
    val idle: Boolean
    val failed: Boolean
    val status: String
    val costMs: Float
    fun submit(image: YuvFrame, frame: CameraFrame)
    fun poll(): HandResult?
    fun close()
}

/** Распознавание кистей в отдельном потоке. Всегда берётся самый свежий кадр, очередь не копится. */
class HandEngine(context: Context) : HandSource {
    private val app = context.applicationContext
    private val thread = HandlerThread("hands").also { it.start() }
    private val handler = Handler(thread.looper)
    private val busy = AtomicBoolean(true)
    private var model: HandLandmarker? = null
    private var bitmap: Bitmap? = null
    private var argb = IntArray(0)
    private var stamp = 0L
    @Volatile private var ready: HandResult? = null
    @Volatile override var costMs = 0f; private set
    @Volatile override var status = "Загружаю распознавание рук"; private set
    @Volatile override var failed = false; private set

    override val idle get() = !busy.get()

    init {
        // Модель на видеокарте привязана к потоку, в котором создана.
        handler.post {
            // На части телефонов драйвер видеокарты роняет всё приложение, и поймать это нельзя. Поэтому попытка
            // записывается заранее: две неудачи подряд, и дальше руки считает процессор.
            val prefs = Prefs(app)
            val gpu = prefs.gpuTries < 2
            if (gpu) prefs.gpuTries++
            trying = gpu
            model = (if (gpu) create(Delegate.GPU) else null) ?: run { calm(); create(Delegate.CPU) }
            if (model == null) { failed = true; status = "Распознавание рук не запустилось" }
            busy.set(false)
        }
    }

    private fun create(d: Delegate): HandLandmarker? = try {
        val o = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").setDelegate(d).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.55f)
            .setMinHandPresenceConfidence(0.55f)
            .setMinTrackingConfidence(0.5f)
            .build()
        HandLandmarker.createFromOptions(app, o).also { status = if (d == Delegate.GPU) "Руки: видеокарта" else "Руки: процессор" }
    } catch (e: Throwable) {
        Log.w("Prizma", "Руки на $d не запустились", e)
        null
    }

    /** Кадр уже скопирован, его буфер не тронут до окончания обработки. */
    override fun submit(image: YuvFrame, frame: CameraFrame) {
        if (model == null || !busy.compareAndSet(false, true)) return
        handler.post {
            try {
                ready = process(image, frame)
            } catch (e: Throwable) {
                Log.e("Prizma", "Сбой распознавания рук", e)
                model = create(Delegate.CPU)
                if (model == null) failed = true
            } finally {
                busy.set(false)
            }
        }
    }

    private var trying = false
    private var proven = 0

    /** Видеокарта справилась (или её уже не трогают): счётчик неудач обнуляется. */
    private fun calm() { if (trying) { trying = false; Prefs(app).gpuTries = 0 } }

    override fun poll(): HandResult? = ready.also { if (it != null) ready = null }

    private fun process(y: YuvFrame, frame: CameraFrame): HandResult {
        val t0 = SystemClock.elapsedRealtimeNanos()
        var b = bitmap
        if (b == null || b.width != y.width || b.height != y.height) {
            b = Bitmap.createBitmap(y.width, y.height, Bitmap.Config.ARGB_8888)
            bitmap = b
            argb = IntArray(y.width * y.height)
        }
        y.toArgb(argb)
        b.setPixels(argb, 0, y.width, 0, 0, y.width, y.height)
        stamp = maxOf(stamp + 1, frame.timeNs / 1_000_000)
        if (trying && ++proven > 20) calm()
        val r = model!!.detectForVideo(BitmapImageBuilder(b).build(), stamp)
        val out = ArrayList<HandObservation>(2)
        for (i in r.landmarks().indices) {
            val px = FloatArray(Joint.COUNT * 2)
            val m = FloatArray(Joint.COUNT * 3)
            r.landmarks()[i].forEachIndexed { j, p -> px[j * 2] = p.x() * y.width; px[j * 2 + 1] = p.y() * y.height }
            r.worldLandmarks()[i].forEachIndexed { j, p -> m[j * 3] = p.x(); m[j * 3 + 1] = p.y(); m[j * 3 + 2] = p.z() }
            val h = r.handedness()[i][0]
            out += HandObservation(if (h.categoryName() == "Left") Side.LEFT else Side.RIGHT, h.score(), px, m)
        }
        val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6f
        costMs = if (costMs == 0f) ms else costMs * 0.9f + ms * 0.1f
        return HandResult(out, frame)
    }

    override fun close() {
        handler.post { calm(); try { model?.close() } catch (_: Throwable) {}; model = null }
        thread.quitSafely()
    }
}
