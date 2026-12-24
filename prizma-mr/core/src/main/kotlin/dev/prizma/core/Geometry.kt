package dev.prizma.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Система координат везде одна, как в OpenGL и ARCore: X вправо, Y вверх, взгляд вдоль -Z.
 * Длины в метрах, время в наносекундах монотонных часов.
 */

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length get() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val l = length
        return if (l < 1e-9f) FORWARD else this * (1f / l)
    }

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
    }
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
fun lerp(a: Vec3, b: Vec3, t: Float) = Vec3(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t))
fun distance(a: Vec3, b: Vec3) = (a - b).length

/** Угол между направлениями в радианах. */
fun angleBetween(a: Vec3, b: Vec3): Float = acos((a.normalized() dot b.normalized()).coerceIn(-1f, 1f))

fun Float.toRad() = this * (PI.toFloat() / 180f)
fun Float.toDeg() = this * (180f / PI.toFloat())

data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Quat) = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    )

    fun inverse() = Quat(-x, -y, -z, w)

    fun rotate(v: Vec3): Vec3 {
        val u = Vec3(x, y, z)
        val t = (u cross v) * 2f
        return v + t * w + (u cross t)
    }

    fun normalized(): Quat {
        val l = sqrt(x * x + y * y + z * z + w * w)
        return if (l < 1e-9f) IDENTITY else Quat(x / l, y / l, z / l, w / l)
    }

    /** Полный угол поворота в радианах, 0..PI. */
    val angle get() = 2f * acos(abs(w).coerceAtMost(1f))

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun axisAngle(axis: Vec3, rad: Float): Quat {
            val a = axis.normalized()
            val s = sin(rad / 2)
            return Quat(a.x * s, a.y * s, a.z * s, cos(rad / 2))
        }

        /** Поворот из вектора, у которого направление это ось, а длина это угол. */
        fun fromRotationVector(v: Vec3): Quat {
            val a = v.length
            return if (a < 1e-7f) IDENTITY else axisAngle(v, a)
        }

        fun fromBasis(x: Vec3, y: Vec3, z: Vec3): Quat {
            val tr = x.x + y.y + z.z
            val q = when {
                tr > 0 -> {
                    val s = sqrt(tr + 1f) * 2
                    Quat((y.z - z.y) / s, (z.x - x.z) / s, (x.y - y.x) / s, s / 4)
                }
                x.x > y.y && x.x > z.z -> {
                    val s = sqrt(1f + x.x - y.y - z.z) * 2
                    Quat(s / 4, (y.x + x.y) / s, (z.x + x.z) / s, (y.z - z.y) / s)
                }
                y.y > z.z -> {
                    val s = sqrt(1f + y.y - x.x - z.z) * 2
                    Quat((y.x + x.y) / s, s / 4, (z.y + y.z) / s, (z.x - x.z) / s)
                }
                else -> {
                    val s = sqrt(1f + z.z - x.x - y.y) * 2
                    Quat((z.x + x.z) / s, (z.y + y.z) / s, s / 4, (x.y - y.x) / s)
                }
            }
            return q.normalized()
        }

        /** Поворот окна, лицевая сторона (+Z) которого смотрит вдоль [normal], без крена. */
        fun facing(normal: Vec3): Quat {
            val z = normal.normalized()
            val side = Vec3.UP cross z
            val x = if (side.length < 1e-3f) Vec3.RIGHT else side.normalized()
            return fromBasis(x, z cross x, z)
        }

        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            var d = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            val e = if (d < 0) Quat(-b.x, -b.y, -b.z, -b.w) else b
            d = abs(d)
            if (d > 0.9995f) {
                return Quat(lerp(a.x, e.x, t), lerp(a.y, e.y, t), lerp(a.z, e.z, t), lerp(a.w, e.w, t)).normalized()
            }
            val th = acos(d)
            val s = sin(th)
            val p = sin((1 - t) * th) / s
            val q = sin(t * th) / s
            return Quat(a.x * p + e.x * q, a.y * p + e.y * q, a.z * p + e.z * q, a.w * p + e.w * q)
        }
    }
}

data class Pose(val rot: Quat, val pos: Vec3) {
    fun transform(p: Vec3) = rot.rotate(p) + pos
    fun rotate(v: Vec3) = rot.rotate(v)
    operator fun times(o: Pose) = Pose((rot * o.rot).normalized(), transform(o.pos))
    fun inverse(): Pose {
        val r = rot.inverse()
        return Pose(r, r.rotate(-pos))
    }

    val forward get() = rot.rotate(Vec3.FORWARD)
    val right get() = rot.rotate(Vec3.RIGHT)
    val up get() = rot.rotate(Vec3.UP)
    val normal get() = rot.rotate(Vec3(0f, 0f, 1f))

    /** Матрица 4x4 по столбцам, как её ждёт OpenGL. */
    fun toMatrix(m: FloatArray = FloatArray(16)): FloatArray {
        val (x, y, z, w) = rot
        m[0] = 1 - 2 * (y * y + z * z); m[1] = 2 * (x * y + z * w); m[2] = 2 * (x * z - y * w); m[3] = 0f
        m[4] = 2 * (x * y - z * w); m[5] = 1 - 2 * (x * x + z * z); m[6] = 2 * (y * z + x * w); m[7] = 0f
        m[8] = 2 * (x * z + y * w); m[9] = 2 * (y * z - x * w); m[10] = 1 - 2 * (x * x + y * y); m[11] = 0f
        m[12] = pos.x; m[13] = pos.y; m[14] = pos.z; m[15] = 1f
        return m
    }

    companion object {
        val IDENTITY = Pose(Quat.IDENTITY, Vec3.ZERO)
    }
}

data class Ray(val origin: Vec3, val dir: Vec3) {
    fun at(t: Float) = origin + dir * t
}

object Mat4 {
    fun multiply(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        for (c in 0..3) for (r in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + r] * b[c * 4 + k]
            out[c * 4 + r] = s
        }
        return out
    }

    /** Проекция по тангенсам углов обзора. Границы могут быть несимметричными. */
    fun frustum(left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float, m: FloatArray = FloatArray(16)): FloatArray {
        m.fill(0f)
        m[0] = 2f / (right - left)
        m[5] = 2f / (top - bottom)
        m[8] = (right + left) / (right - left)
        m[9] = (top + bottom) / (top - bottom)
        m[10] = -(far + near) / (far - near)
        m[11] = -1f
        m[14] = -2f * far * near / (far - near)
        return m
    }
}

/** Внутренние параметры камеры в пикселях. Ось Y изображения направлена вниз. */
data class Intrinsics(val fx: Float, val fy: Float, val cx: Float, val cy: Float, val width: Int, val height: Int) {
    /** Точка в системе камеры (OpenGL) для пикселя на заданной глубине. */
    fun unproject(u: Float, v: Float, depth: Float) = Vec3((u - cx) / fx * depth, -(v - cy) / fy * depth, -depth)

    fun projectU(p: Vec3) = fx * p.x / -p.z + cx
    fun projectV(p: Vec3) = -fy * p.y / -p.z + cy
}
