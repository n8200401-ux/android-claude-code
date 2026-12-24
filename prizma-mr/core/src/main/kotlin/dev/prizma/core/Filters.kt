package dev.prizma.core

import kotlin.math.PI

/**
 * Фильтр One Euro: сильно сглаживает, пока рука почти неподвижна, и почти не отстаёт на быстром движении.
 * [minCutoff] задаёт сглаживание в покое (Гц), [beta] насколько быстро фильтр «отпускает» при скорости.
 */
class OneEuroVec3(private val minCutoff: Float, private val beta: Float, private val dCutoff: Float = 1.5f) {
    private var value: Vec3? = null
    private var speed = Vec3.ZERO
    private var last = 0L

    fun reset() {
        value = null
        speed = Vec3.ZERO
    }

    fun filter(v: Vec3, timeNs: Long, steadiness: Float = 1f): Vec3 {
        val prev = value
        val dt = (timeNs - last) * 1e-9f
        last = timeNs
        if (prev == null || dt > 0.5f || dt < 0f) {
            speed = Vec3.ZERO
            value = v
            return v
        }
        if (dt == 0f) return prev
        speed = lerp(speed, (v - prev) * (1 / dt), alpha(dCutoff, dt))
        val cutoff = minCutoff * steadiness + beta * speed.length
        return lerp(prev, v, alpha(cutoff, dt)).also { value = it }
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val r = 2 * PI.toFloat() * cutoff * dt
        return r / (r + 1)
    }
}

/**
 * История поворотов телефона по гироскопу. Кадр камеры доходит до глаз с задержкой 50–100 мс,
 * и по истории видно, на сколько голова успела повернуться с момента съёмки.
 */
class ImuHistory(private val capacity: Int = 512) {
    private val times = LongArray(capacity)
    private val rots = arrayOfNulls<Quat>(capacity)
    private var count = 0L
    private var gyro = Vec3.ZERO

    val isEmpty get() = count == 0L

    @Synchronized
    fun addRotation(timeNs: Long, rot: Quat) {
        if (count > 0 && timeNs <= times[idx(count - 1)]) return
        times[idx(count)] = timeNs
        rots[idx(count)] = rot
        count++
    }

    /** Угловая скорость в системе камеры, рад/с. */
    @Synchronized
    fun setGyro(omega: Vec3) {
        gyro = omega
    }

    /** Поворот в момент [timeNs]. После последнего замера достраивается по гироскопу, но не дальше 60 мс. */
    @Synchronized
    fun at(timeNs: Long): Quat? {
        if (count == 0L) return null
        val newest = count - 1
        val oldest = maxOf(0L, count - capacity)
        val tn = times[idx(newest)]
        if (timeNs >= tn) {
            val dt = ((timeNs - tn) * 1e-9f).coerceAtMost(0.06f)
            return (rots[idx(newest)]!! * Quat.fromRotationVector(gyro * dt)).normalized()
        }
        if (timeNs <= times[idx(oldest)]) return rots[idx(oldest)]
        var lo = oldest
        var hi = newest
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (times[idx(mid)] <= timeNs) lo = mid else hi = mid
        }
        val a = times[idx(lo)]
        val b = times[idx(hi)]
        return Quat.slerp(rots[idx(lo)]!!, rots[idx(hi)]!!, (timeNs - a).toFloat() / (b - a))
    }

    /** Насколько повернулась голова между двумя моментами, в системе камеры на момент [from]. */
    fun delta(from: Long, to: Long): Quat {
        val a = at(from) ?: return Quat.IDENTITY
        val b = at(to) ?: return Quat.IDENTITY
        return (a.inverse() * b).normalized()
    }

    private fun idx(i: Long) = (i % capacity).toInt()
}
