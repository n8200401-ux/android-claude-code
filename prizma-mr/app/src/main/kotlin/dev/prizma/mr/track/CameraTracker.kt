package dev.prizma.mr.track

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface as AndroidSurface
import dev.prizma.core.Intrinsics
import dev.prizma.core.Pace
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame
import dev.prizma.mr.gl.Gl

/**
 * Запасной вариант для телефонов без ARCore: обычная камера и датчики поворота. Окна держатся в комнате
 * при поворотах головы, шаги не отслеживаются.
 */
class CameraTracker(private val context: Context, private val imu: () -> ImuSource) : Tracker {
    override val sixDof = false
    override val name = "Камера и гироскоп"
    override var textureId = 0; private set

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraId: String?
    override val sensorOrientation: Int
    private val preview: Size
    private val small: Size
    private val k: Intrinsics
    private var fps = Range(30, 30)

    private var texture: SurfaceTexture? = null
    private var reader: ImageReader? = null
    private var screen: AndroidSurface? = null
    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    private var device: CameraDevice? = null
    @Volatile private var fresh = false
    @Volatile private var running = false
    @Volatile override var hint: String? = null; private set
    private var last: CameraFrame? = null
    private var reuse: YuvFrame? = null
    private var grabbed = 0L

    init {
        val ids = manager.cameraIdList
        cameraId = ids.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK } ?: ids.firstOrNull()
        val c = cameraId?.let { manager.getCameraCharacteristics(it) }
        sensorOrientation = c?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val map = c?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val array = c?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val aspect = if (array != null) array.width().toFloat() / array.height() else 4f / 3
        // Формат как у самого датчика: так обзор камеры самый широкий.
        fun pick(list: Array<Size>?, best: Int): Size {
            val all = list?.toList().orEmpty().ifEmpty { listOf(Size(640, 480)) }
            val same = all.filter { kotlin.math.abs(it.width.toFloat() / it.height - aspect) < 0.03f }.ifEmpty { all }
            return same.minByOrNull { kotlin.math.abs(it.width - best) }!!
        }
        preview = pick(map?.getOutputSizes(SurfaceTexture::class.java), 1440)
        small = pick(map?.getOutputSizes(ImageFormat.YUV_420_888), 640)
        c?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.filter { it.upper >= 30 && it.upper <= 60 }
            ?.maxByOrNull { it.lower * 100 + it.upper }?.let { fps = it }
        val focal = c?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
        val phys = c?.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val ratio = if (focal != null && phys != null && phys.width > 0.5f && focal / phys.width in 0.3f..3f) focal / phys.width else 0.75f
        k = Intrinsics(ratio * small.width, ratio * small.width, small.width / 2f, small.height / 2f, small.width, small.height)
    }

    override fun createGl() {
        textureId = Gl.externalTexture()
        texture = SurfaceTexture(textureId).apply {
            setDefaultBufferSize(preview.width, preview.height)
            setOnFrameAvailableListener { fresh = true }
        }
        if (running) open()
    }

    override fun resume() {
        running = true
        if (texture != null) open()
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun open() {
        val id = cameraId ?: run { hint = "Камера не найдена"; return }
        if (thread != null) return
        val t = HandlerThread("camera").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        val r = ImageReader.newInstance(small.width, small.height, ImageFormat.YUV_420_888, 4)
        // Кадры забираются всегда, даже если руки выключены или распознавание занято: полная очередь останавливает
        // камеру целиком, и комната на экране замирает.
        r.setOnImageAvailableListener({ src ->
            val i = try { src.acquireLatestImage() } catch (_: IllegalStateException) { null }
            if (i != null) { arrived(i.timestamp); if (running) newest.getAndSet(i)?.close() else i.close() }
        }, h)
        reader = r
        val target = AndroidSurface(texture).also { screen = it }
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    device = d
                    hint = null
                    if (running) start(d, target, r, h) else d.close()
                }

                override fun onDisconnected(d: CameraDevice) { d.close(); device = null; hint = "Камеру заняло другое приложение" }
                override fun onError(d: CameraDevice, error: Int) { d.close(); device = null; hint = "Камера не отвечает (ошибка $error)" }
            }, h)
        } catch (e: Exception) {
            Log.e("Prizma", "камера", e)
            hint = "Камера недоступна"
        }
    }

    private fun start(d: CameraDevice, target: AndroidSurface, r: ImageReader, h: Handler) {
        val done = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (!running) return
                try {
                    val q = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                    q.addTarget(target)
                    q.addTarget(r.surface)
                    q.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
                    q.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    // Стабилизация двигает картинку сама и спорит с датчиками поворота.
                    q.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                    request = q
                    capture = s
                    flash(q)
                    pace = Pace()
                    stream(h)
                } catch (e: Exception) {
                    Log.w("Prizma", "камера закрылась раньше", e)
                }
            }

            override fun onConfigureFailed(s: CameraCaptureSession) { hint = "Камера не запустилась" }
        }
        try {
            d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(target), OutputConfiguration(r.surface)), { h.post(it) }, done))
        } catch (e: Exception) {
            Log.w("Prizma", "сеанс камеры", e)
        }
    }

    private val newest = java.util.concurrent.atomic.AtomicReference<android.media.Image?>()
    private var request: CaptureRequest.Builder? = null
    private var capture: CameraCaptureSession? = null
    @Volatile private var lit = false

    // Темп камеры. Всё это живёт в потоке камеры.
    private var pace = Pace()
    private var beat = 0L

    private val progress = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, result: TotalCaptureResult) {
            if (!running || s !== capture) return
            val now = SystemClock.elapsedRealtimeNanos()
            beat = now
            val back = pace.done(result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return, now)
            if (back) handler?.let(::stream) else if (q.tag === SINGLE && pace.slow) single()
        }

        override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, failure: CaptureFailure) {
            if (running && s === capture && q.tag === SINGLE && pace.slow) handler?.postDelayed(::single, 50)
        }
    }

    /** Обычный поток: камера сама снимает кадр за кадром. */
    private fun stream(h: Handler) {
        val q = request ?: return
        try {
            q.setTag(null)
            capture?.setRepeatingRequest(q.build(), progress, h)
        } catch (e: Exception) {
            Log.w("Prizma", "поток камеры", e)
        }
    }

    /** Один кадр. Следующий закажет сам, когда этот будет готов. */
    private fun single() {
        val q = request ?: return
        try {
            q.setTag(SINGLE)
            capture?.capture(q.build(), progress, handler)
        } catch (e: Exception) {
            Log.w("Prizma", "кадр камеры", e)
        }
    }

    private fun arrived(taken: Long) {
        val now = SystemClock.elapsedRealtimeNanos()
        if (!running || !pace.frame(taken, now)) return
        Log.w("Prizma", "Телефон не успевает за камерой, кадры по одному")
        try { capture?.stopRepeating() } catch (e: Exception) { Log.w("Prizma", "остановка потока", e) }
        beat = now
        repeat(AHEAD) { single() }
        handler?.postDelayed(::watch, 2000)
    }

    /** Если сообщение о готовом кадре всё же потерялось, цепочка начинается заново. */
    private fun watch() {
        if (!running || !pace.slow) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (now - beat > 2_000_000_000L) { beat = now; single() }
        handler?.postDelayed(::watch, 2000)
    }

    private fun flash(q: CaptureRequest.Builder) = q.set(CaptureRequest.FLASH_MODE, if (lit) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)

    override fun torch(on: Boolean) {
        lit = on
        val q = request ?: return
        try {
            flash(q)
            // Кадры по одному возьмут новую вспышку сами.
            if (!pace.slow) capture?.setRepeatingRequest(q.build(), progress, handler ?: return)
        } catch (e: Exception) {
            Log.w("Prizma", "фонарик", e)
        }
    }

    @Synchronized
    override fun pause() {
        running = false
        request = null
        val old = capture
        capture = null
        try { old?.close() } catch (e: Exception) { Log.w("Prizma", "закрытие камеры", e) }
        device?.close()
        device = null
        newest.getAndSet(null)?.close()
        reader?.close()
        reader = null
        screen?.release()
        screen = null
        handler = null
        thread?.quitSafely()
        thread = null
    }

    override fun close() {
        pause()
        texture?.release()
        texture = null
    }

    override fun setDisplay(rotation: Int, width: Int, height: Int) {}

    override fun update(): CameraFrame? {
        val t = texture ?: return null
        if (fresh) {
            fresh = false
            t.updateTexImage()
            val time = Frames.toSensorClock(t.timestamp)
            last = CameraFrame(neck(imu().history.at(time) ?: Quat.IDENTITY), time, k, U, V, true)
        }
        return last ?: CameraFrame(neck(imu().history.at(SystemClock.elapsedRealtimeNanos()) ?: Quat.IDENTITY), SystemClock.elapsedRealtimeNanos(), k, U, V, false)
    }

    /** Глаза впереди шеи, поэтому при повороте головы немного смещаются. Мелочь, но комната выглядит объёмнее. */
    private fun neck(q: Quat) = Pose(q, q.rotate(EYES) - EYES)

    override fun grabImage(): Pair<YuvFrame, CameraFrame>? {
        val img = newest.getAndSet(null) ?: return null
        img.use {
            if (it.timestamp == grabbed) return null
            grabbed = it.timestamp
            val f = Frames.copy(it, reuse).also { y -> reuse = y }
            val time = Frames.toSensorClock(it.timestamp)
            return f to CameraFrame(neck(imu().history.at(time) ?: Quat.IDENTITY), time, k, U, V, true)
        }
    }

    override val surfaces: List<Surface> = emptyList()
    override fun hit(ray: Ray): Vec3? = null
    override fun anchor(pose: Pose): Anchor? = null

    private companion object {
        val U = floatArrayOf(1f, 0f, 0f)
        val V = floatArrayOf(0f, 1f, 0f)
        val EYES = Vec3(0f, 0.09f, -0.09f)

        /** Метка кадра, заказанного отдельно, и сколько таких кадров в пути. */
        val SINGLE = Any()
        const val AHEAD = 3
    }
}
