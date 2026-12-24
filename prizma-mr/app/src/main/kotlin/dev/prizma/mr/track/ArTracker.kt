package dev.prizma.mr.track

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import android.util.Log
import com.google.ar.core.AugmentedImage
import com.google.ar.core.AugmentedImageDatabase
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import dev.prizma.core.Intrinsics
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame
import dev.prizma.mr.gl.Gl
import java.util.EnumSet

fun com.google.ar.core.Pose.toCore() = Pose(Quat(qx(), qy(), qz(), qw()), Vec3(tx(), ty(), tz()))
fun Pose.toAr() = com.google.ar.core.Pose(floatArrayOf(pos.x, pos.y, pos.z), floatArrayOf(rot.x, rot.y, rot.z, rot.w))

/** Полное отслеживание через Google ARCore: место в комнате, пол, столы, стены. */
class ArTracker(private val context: Context) : Tracker {
    override val sixDof = true
    override val name = "ARCore"
    override var textureId = 0; private set
    private val session = Session(context)
    override val sensorOrientation: Int
    private var frame: Frame? = null
    private var last: CameraFrame? = null
    private var active = false
    private var reuse: YuvFrame? = null
    private var grabbed = 0L
    private var planesAt = 0L
    override var surfaces: List<Surface> = emptyList(); private set
    override var marker: Pose? = null; private set
    override var hint: String? = null; private set
    override var light = 1f; private set
    private val depthOn: Boolean
    private var depthMm = ShortArray(0)
    private var depthW = 0
    private var depthH = 0
    private var depthAt = 0L
    override val depth: ((Float, Float) -> Float)? get() = if (depthW > 0) ::depthOf else null

    init {
        chooseCamera()
        val c = Config(session)
        c.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
        c.focusMode = Config.FocusMode.AUTO
        c.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
        c.lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY
        depthOn = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        if (depthOn) c.depthMode = Config.DepthMode.AUTOMATIC
        try {
            val db = AugmentedImageDatabase(session)
            context.assets.open("marker.png").use { db.addImage("board", BitmapFactory.decodeStream(it), MARKER_WIDTH) }
            c.augmentedImageDatabase = db
        } catch (e: Exception) {
            Log.w("Prizma", "метка недоступна", e)
        }
        session.configure(c)
        val m = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        sensorOrientation = m.getCameraCharacteristics(session.cameraConfig.cameraId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
    }

    /** Чем чаще кадры, тем меньше отстаёт картинка. При равной частоте берётся чёткость до Full HD. */
    private fun chooseCamera() {
        val f = CameraConfigFilter(session)
        f.facingDirection = CameraConfig.FacingDirection.BACK
        f.targetFps = EnumSet.of(CameraConfig.TargetFps.TARGET_FPS_30, CameraConfig.TargetFps.TARGET_FPS_60)
        val best = session.getSupportedCameraConfigs(f).maxByOrNull {
            val w = it.textureSize.width
            it.fpsRange.upper * 10_000 + (if (w in 1200..2000) 5000 + w else 0) - (if (it.imageSize.width < 640) 3000 else it.imageSize.width / 2)
        }
        if (best != null) session.cameraConfig = best
    }

    private val hasFlash = m0(context)
    private fun m0(c: Context) = (c.getSystemService(Context.CAMERA_SERVICE) as CameraManager).getCameraCharacteristics(session.cameraConfig.cameraId).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

    override fun torch(on: Boolean) {
        if (!hasFlash) return
        try {
            session.configure(session.config.apply { flashMode = if (on) Config.FlashMode.TORCH else Config.FlashMode.OFF })
        } catch (e: Exception) {
            Log.w("Prizma", "фонарик", e)
        }
    }

    override fun createGl() {
        textureId = Gl.externalTexture()
        session.setCameraTextureName(textureId)
    }

    override fun resume() {
        if (active) return
        session.resume()
        active = true
    }

    override fun pause() {
        if (!active) return
        active = false
        session.pause()
    }

    override fun close() {
        pause()
        session.close()
    }

    override fun setDisplay(rotation: Int, width: Int, height: Int) = session.setDisplayGeometry(rotation, width, height)

    override fun update(): CameraFrame? {
        if (!active || textureId == 0) return last
        val f = try {
            session.update()
        } catch (e: Exception) {
            Log.w("Prizma", "ARCore", e)
            return last
        }
        frame = f
        if (f.timestamp == 0L) return last
        val cam = f.camera
        val tracking = cam.trackingState == TrackingState.TRACKING
        val prev = last
        val time = Frames.toSensorClock(f.androidCameraTimestamp.takeIf { it != 0L } ?: f.timestamp)
        if (prev == null || prev.timeNs != time) {
            last = CameraFrame(cam.pose.toCore(), time, intrinsics(cam.imageIntrinsics), FloatArray(3), FloatArray(3), tracking).also { map(f, it) }
        }
        hint = if (tracking) null else when (cam.trackingFailureReason) {
            TrackingFailureReason.INSUFFICIENT_LIGHT -> "Темно: включи свет"
            TrackingFailureReason.EXCESSIVE_MOTION -> "Слишком быстро: двигайся плавнее"
            TrackingFailureReason.INSUFFICIENT_FEATURES -> "Посмотри на что-нибудь с деталями, не на голую стену"
            TrackingFailureReason.CAMERA_UNAVAILABLE -> "Камеру заняло другое приложение"
            else -> "Осмотрись вокруг: запоминаю комнату"
        }
        if (tracking) {
            val l = f.lightEstimate
            if (l.state == com.google.ar.core.LightEstimate.State.VALID) light += ((0.55f + l.pixelIntensity).coerceIn(0.6f, 1.15f) - light) * 0.05f
            for (i in f.getUpdatedTrackables(AugmentedImage::class.java)) {
                if (i.trackingState == TrackingState.TRACKING && i.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING) marker = i.centerPose.toCore()
            }
        }
        val now = SystemClock.elapsedRealtime()
        if (now - planesAt > 400) { planesAt = now; readPlanes() }
        if (depthOn && tracking && now - depthAt > 90) { depthAt = now; readDepth(f) }
        if (!tracking) depthW = 0
        return last
    }

    /** Карта глубины 16 бит, миллиметры. Лежит в координатах текстуры камеры. */
    private fun readDepth(f: Frame) {
        try {
            f.acquireDepthImage16Bits().use { img ->
                val p = img.planes[0]
                val b = p.buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                if (depthMm.size != img.width * img.height) depthMm = ShortArray(img.width * img.height)
                for (y in 0 until img.height) for (x in 0 until img.width) depthMm[y * img.width + x] = b.getShort(y * p.rowStride + x * p.pixelStride)
                depthW = img.width
                depthH = img.height
            }
        } catch (_: Exception) {
            // Первые секунды глубины ещё нет.
        }
    }

    private fun depthOf(x: Float, y: Float): Float {
        val c = last ?: return 0f
        val u = c.texU[0] * x + c.texU[1] * y + c.texU[2]
        val v = c.texV[0] * x + c.texV[1] * y + c.texV[2]
        if (u < 0f || v < 0f || u > 1f || v > 1f) return 0f
        val mm = depthMm[(v * (depthH - 1)).toInt() * depthW + (u * (depthW - 1)).toInt()].toInt() and 0xFFFF
        return if (mm < 120 || mm > 15000) 0f else mm / 1000f
    }

    private fun intrinsics(i: com.google.ar.core.CameraIntrinsics): Intrinsics {
        val f = i.focalLength
        val p = i.principalPoint
        val d = i.imageDimensions
        return Intrinsics(f[0], f[1], p[0], p[1], d[0], d[1])
    }

    /** Кадр для рук и видео на экране обрезаны по-разному. Связь между ними линейная, её дают три точки. */
    private fun map(f: Frame, c: CameraFrame) {
        val out = FloatArray(6)
        f.transformCoordinates2d(Coordinates2d.IMAGE_NORMALIZED, floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), Coordinates2d.TEXTURE_NORMALIZED, out)
        c.texU[0] = out[2] - out[0]; c.texU[1] = out[4] - out[0]; c.texU[2] = out[0]
        c.texV[0] = out[3] - out[1]; c.texV[1] = out[5] - out[1]; c.texV[2] = out[1]
    }

    private fun readPlanes() {
        surfaces = session.getAllTrackables(Plane::class.java).filter {
            it.trackingState == TrackingState.TRACKING && it.subsumedBy == null && it.type != Plane.Type.HORIZONTAL_DOWNWARD_FACING && it.extentX * it.extentZ > 0.04f
        }.map {
            val b = it.polygon
            b.rewind()
            Surface(it.centerPose.toCore(), FloatArray(b.remaining()).also(b::get))
        }
    }

    override fun grabImage(): Pair<YuvFrame, CameraFrame>? {
        val f = frame ?: return null
        val c = last ?: return null
        if (!c.tracking || c.timeNs == grabbed) return null
        return try {
            f.acquireCameraImage().use {
                grabbed = c.timeNs
                Frames.copy(it, reuse).also { y -> reuse = y } to c
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun hit(ray: Ray): Vec3? {
        val f = frame ?: return null
        if (f.camera.trackingState != TrackingState.TRACKING) return null
        return try {
            f.hitTest(floatArrayOf(ray.origin.x, ray.origin.y, ray.origin.z), 0, floatArrayOf(ray.dir.x, ray.dir.y, ray.dir.z), 0)
                .firstOrNull { h ->
                    when (val t = h.trackable) {
                        is Plane -> t.isPoseInPolygon(h.hitPose) && t.subsumedBy == null
                        is DepthPoint -> true
                        is Point -> t.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                        else -> false
                    }
                }?.hitPose?.toCore()?.pos
        } catch (_: Exception) {
            null
        }
    }

    override fun anchor(pose: Pose): Anchor? {
        if (frame?.camera?.trackingState != TrackingState.TRACKING) return null
        val a = try { session.createAnchor(pose.toAr()) } catch (_: Exception) { return null }
        return object : Anchor {
            override val pose get() = if (a.trackingState == TrackingState.TRACKING) a.pose.toCore() else null
            override fun release() = a.detach()
        }
    }

    companion object {
        /** Ширина напечатанной метки в метрах. */
        const val MARKER_WIDTH = 0.16f
    }
}
