package dev.prizma.core

import kotlin.math.hypot

/** Кисть в кадре для вырезания поверх окон и для рельефа. */
class HandCut(val px: FloatArray, val depth: Float) {
    val size get() = hypot(px[0] - px[Joint.MIDDLE_MCP * 2], px[1] - px[Joint.MIDDLE_MCP * 2 + 1]).coerceAtLeast(8f)
}

/**
 * Рельеф комнаты для двух глаз. Камера одна, и если показать её кадр плоским, стол и руки окажутся не на той
 * глубине, где стоят шахматы и окна. Поэтому кадр натягивается на сетку, у которой каждый узел отодвинут
 * на расстояние до настоящего предмета. Хранится 1/расстояние: её можно честно усреднять.
 */
class Relief(val cols: Int = 32, val rows: Int = 24) {
    private val n = (cols + 1) * (rows + 1)
    val inv = FloatArray(n) { 1f / FAR }
    private val raw = FloatArray(n)
    private val tmp = FloatArray(n)

    /**
     * [measured] даёт расстояние вдоль взгляда для точки кадра (доли 0..1) или 0, если неизвестно.
     */
    fun update(camera: Pose, k: Intrinsics, surfaces: List<Surface>, measured: ((Float, Float) -> Float)?, hands: List<HandCut>, dt: Float) {
        val planes = surfaces.map { Plane(it, camera) }
        var i = 0
        for (r in 0..rows) for (c in 0..cols) {
            val u = c.toFloat() / cols
            val v = r.toFloat() / rows
            var d = measured?.invoke(u, v) ?: 0f
            if (d <= 0f) {
                val x = (u * k.width - k.cx) / k.fx
                val y = -(v * k.height - k.cy) / k.fy
                for (p in planes) {
                    val t = p.hit(x, y)
                    if (t > 0f && (d <= 0f || t < d)) d = t
                }
            }
            raw[i++] = 1f / (if (d <= 0f) FAR else d.coerceIn(NEAR, FAR * 2))
        }
        blur(raw, tmp)
        blur(tmp, raw)
        val a = (dt * 6f).coerceIn(0f, 1f)
        for (j in 0 until n) tmp[j] = lerp(tmp0(j), raw[j], a)
        System.arraycopy(tmp, 0, ground, 0, n)
        if (hands.isEmpty()) { System.arraycopy(ground, 0, inv, 0, n); return }
        i = 0
        for (r in 0..rows) for (c in 0..cols) {
            var value = ground[i]
            val x = c.toFloat() / cols * k.width
            val y = r.toFloat() / rows * k.height
            for (h in hands) {
                val s = h.size
                var best = Float.MAX_VALUE
                for (q in 0 until Joint.COUNT) best = minOf(best, hypot(h.px[q * 2] - x, h.px[q * 2 + 1] - y))
                val t = ((best / s - 0.45f) / 0.6f).coerceIn(0f, 1f)
                value = lerp(1f / h.depth.coerceAtLeast(NEAR), value, t * t * (3 - 2 * t))
            }
            inv[i++] = value
        }
    }

    private val ground = FloatArray(n) { 1f / FAR }
    private fun tmp0(j: Int) = ground[j]

    private fun blur(src: FloatArray, dst: FloatArray) {
        val w = cols + 1
        for (r in 0..rows) for (c in 0..cols) {
            var s = 0f
            var m = 0
            for (y in maxOf(0, r - 1)..minOf(rows, r + 1)) for (x in maxOf(0, c - 1)..minOf(cols, c + 1)) { s += src[y * w + x]; m++ }
            dst[r * w + c] = s / m
        }
    }

    /** Плоскость комнаты в системе камеры. */
    private class Plane(s: Surface, camera: Pose) {
        private val surface = s
        private val local = camera.inverse() * s.pose
        private val back = local.inverse()
        private val normal = local.rotate(Vec3.UP)
        private val dist = local.pos dot normal

        fun hit(x: Float, y: Float): Float {
            val d = Vec3(x, y, -1f)
            val den = d dot normal
            if (den > -0.02f) return 0f
            val t = dist / den
            if (t <= 0f) return 0f
            val p = back.transform(d * t)
            return if (surface.contains(p.x, p.z)) t else 0f
        }
    }

    companion object {
        const val FAR = 2.2f
        const val NEAR = 0.18f
    }
}
