package dev.prizma.mr.track

import android.media.Image
import android.os.SystemClock
import dev.prizma.core.Intrinsics
import dev.prizma.core.Pose
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame

/** Один кадр камеры вместе с местом, откуда он снят. */
class CameraFrame(
    /** Положение камеры в комнате в момент съёмки. */
    val pose: Pose,
    /** Время съёмки по часам датчиков. */
    val timeNs: Long,
    /** Параметры для кадра, в котором ищутся руки. Видео на экране описывается через них же. */
    val k: Intrinsics,
    /** Перевод координат кадра (0..1) в координаты текстуры: u = xu*x + yu*y + cu, так же v. */
    val texU: FloatArray,
    val texV: FloatArray,
    val tracking: Boolean,
)

/** Привязка к месту: при уточнении карты комнаты ARCore сдвигает её сам. */
interface Anchor {
    val pose: Pose?
    fun release()
}

/** Источник картинки камеры и положения головы. Методы вызываются из потока рендера. */
interface Tracker {
    /** Телефон чувствует не только поворот, но и шаги по комнате. */
    val sixDof: Boolean
    val name: String
    val textureId: Int

    /** Поворот датчика камеры относительно корпуса: обычно 90. */
    val sensorOrientation: Int

    fun createGl()
    fun resume()
    fun pause()
    fun close()
    fun setDisplay(rotation: Int, width: Int, height: Int)
    fun update(): CameraFrame?

    /** Свежий кадр для распознавания рук или null. */
    fun grabImage(): Pair<YuvFrame, CameraFrame>?

    val surfaces: List<Surface>
    fun hit(ray: Ray): Vec3?
    fun anchor(pose: Pose): Anchor?

    /** Положение печатной метки для общей доски, если она видна. */
    val marker: Pose? get() = null

    /** Подсказка человеку, если картинка не ловится. */
    val hint: String? get() = null
    val light: Float get() = 1f

    /** Фонарик телефона. Камерой уже владеет слежение, поэтому включать его может только оно. */
    fun torch(on: Boolean) {}

    /** Измеренное расстояние вдоль взгляда по точке кадра (доли 0..1), 0 если неизвестно. null: телефон не умеет. */
    val depth: ((Float, Float) -> Float)? get() = null
}

object Frames {
    /** Камера может отмечать время по часам с учётом сна или без него. Датчики всегда с учётом. */
    fun toSensorClock(t: Long): Long {
        val boot = SystemClock.elapsedRealtimeNanos()
        val mono = System.nanoTime()
        return if (kotlin.math.abs(boot - t) <= kotlin.math.abs(mono - t)) t else t + (boot - mono)
    }

    fun copy(img: Image, reuse: YuvFrame?): YuvFrame {
        val f = if (reuse != null && reuse.width == img.width && reuse.height == img.height) reuse else YuvFrame(img.width, img.height)
        plane(img.planes[0], f.width, f.height, f.y)
        plane(img.planes[1], (f.width + 1) / 2, (f.height + 1) / 2, f.u)
        plane(img.planes[2], (f.width + 1) / 2, (f.height + 1) / 2, f.v)
        return f
    }

    private var row = ByteArray(0)

    private fun plane(p: Image.Plane, w: Int, h: Int, out: ByteArray) {
        val b = p.buffer.duplicate()
        val start = b.position()
        val step = p.pixelStride
        val need = (w - 1) * step + 1
        if (row.size < need) row = ByteArray(need)
        for (y in 0 until h) {
            b.position(start + y * p.rowStride)
            if (step == 1) {
                b.get(out, y * w, minOf(w, b.remaining()))
            } else {
                b.get(row, 0, minOf(need, b.remaining()))
                var o = y * w
                var i = 0
                while (i < need) { out[o++] = row[i]; i += step }
            }
        }
    }
}
