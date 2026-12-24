package dev.prizma.mr.gl

import android.opengl.GLES30.*
import dev.prizma.core.HandCut
import dev.prizma.core.Intrinsics
import dev.prizma.core.Joint
import dev.prizma.core.Pose
import dev.prizma.core.Relief
import dev.prizma.core.Surface
import kotlin.math.hypot

/** Сетка, на которую натягивается видео с камеры. За краями кадра есть запас, чтобы не было чёрной рамки. */
class RoomMesh {
    private val relief = Relief()
    private val us = axis(relief.cols)
    private val vs = axis(relief.rows)
    private val data = FloatArray(us.size * vs.size * 3)
    private val mesh: Mesh

    init {
        val idx = ArrayList<Short>()
        val w = us.size
        for (r in 0 until vs.size - 1) for (c in 0 until w - 1) {
            val a = r * w + c
            for (i in intArrayOf(a, a + w, a + 1, a + 1, a + w, a + w + 1)) idx += i.toShort()
        }
        mesh = Mesh(data, intArrayOf(3), idx.toShortArray())
    }

    private fun axis(n: Int) = floatArrayOf(-1.2f, -0.35f) + FloatArray(n + 1) { it.toFloat() / n } + floatArrayOf(1.35f, 2.2f)

    /** Без очков оба глаза смотрят из одной точки, и глубина ничего не меняет. */
    fun flat(k: Intrinsics): Mesh = fill(k) { _, _ -> 0.5f }

    fun shaped(camera: Pose, k: Intrinsics, surfaces: List<Surface>, measured: ((Float, Float) -> Float)?, hands: List<HandCut>, dt: Float): Mesh {
        relief.update(camera, k, surfaces, measured, hands, dt)
        val w = relief.cols + 1
        return fill(k) { c, r -> relief.inv[(r - 2).coerceIn(0, relief.rows) * w + (c - 2).coerceIn(0, relief.cols)] }
    }

    private inline fun fill(k: Intrinsics, inv: (Int, Int) -> Float): Mesh {
        var i = 0
        for (r in vs.indices) for (c in us.indices) {
            data[i++] = (us[c] * k.width - k.cx) / k.fx
            data[i++] = -(vs[r] * k.height - k.cy) / k.fy
            data[i++] = inv(c, r)
        }
        mesh.update(data, null)
        return mesh
    }
}

/** Рисует силуэты кистей в маленькую картинку. */
class HandMask {
    private val program = Program("маска", Shaders.MASK_VS, Shaders.MASK_FS)
    private val target = Target(320, 240, internal = GL_RG8, format = GL_RG)
    private val mesh = Mesh(FloatArray(0), intArrayOf(2, 2, 2, 2), null)
    val texture get() = target.texture
    private var empty = false

    fun draw(hands: Array<HandCut?>, k: Intrinsics) {
        if (hands.all { it == null }) {
            if (empty) return
            target.bind()
            glClearColor(0f, 0f, 0f, 0f)
            glClear(GL_COLOR_BUFFER_BIT)
            empty = true
            return
        }
        empty = false
        target.bind()
        glDisable(GL_DEPTH_TEST)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT)
        glEnable(GL_BLEND)
        glBlendEquation(GL_MAX)
        program.use().set("uScale", 1f / k.width, 1f / k.height)
        for ((i, h) in hands.withIndex()) {
            if (h == null) continue
            program.set("uWhich", if (i == 0) 1f else 0f, if (i == 0) 0f else 1f)
            mesh.update(capsules(h), null)
            mesh.draw()
        }
        glBlendEquation(GL_FUNC_ADD)
        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
    }

    private fun capsules(h: HandCut): FloatArray {
        val s = h.size
        val out = ArrayList<Float>(BONES.size * 48)
        fun cap(ax: Float, ay: Float, bx: Float, by: Float, ra: Float, rb: Float) {
            val dx = bx - ax
            val dy = by - ay
            val l = hypot(dx, dy).coerceAtLeast(0.01f)
            val m = maxOf(ra, rb) * 1.15f
            val ux = dx / l * m
            val uy = dy / l * m
            val x = floatArrayOf(ax - ux - uy, ax - ux + uy, bx + ux - uy, bx + ux + uy)
            val y = floatArrayOf(ay - uy + ux, ay - uy - ux, by + uy + ux, by + uy - ux)
            for (i in intArrayOf(0, 1, 2, 2, 1, 3)) {
                out += x[i]; out += y[i]; out += ax; out += ay; out += bx; out += by; out += ra; out += rb
            }
        }
        for (b in BONES) cap(h.px[b[0] * 2], h.px[b[0] * 2 + 1], h.px[b[1] * 2], h.px[b[1] * 2 + 1], b[2] * 0.01f * s, b[3] * 0.01f * s)
        // Запястье и начало рукава: без них рука поверх окна кажется отрезанной.
        val wx = h.px[0]
        val wy = h.px[1]
        val dx = (wx - h.px[Joint.MIDDLE_MCP * 2]) / s
        val dy = (wy - h.px[Joint.MIDDLE_MCP * 2 + 1]) / s
        cap(wx, wy, wx + dx * s * 1.1f, wy + dy * s * 1.1f, s * 0.33f, s * 0.36f)
        return out.toFloatArray()
    }

    private companion object {
        /** Начало, конец и радиусы в сотых долях длины ладони. */
        val BONES = arrayOf(
            intArrayOf(0, 1, 30, 24), intArrayOf(1, 2, 22, 17), intArrayOf(2, 3, 17, 14), intArrayOf(3, 4, 14, 11),
            intArrayOf(5, 6, 15, 13), intArrayOf(6, 7, 13, 12), intArrayOf(7, 8, 12, 10),
            intArrayOf(9, 10, 15, 13), intArrayOf(10, 11, 13, 12), intArrayOf(11, 12, 12, 10),
            intArrayOf(13, 14, 14, 13), intArrayOf(14, 15, 13, 11), intArrayOf(15, 16, 11, 10),
            intArrayOf(17, 18, 14, 12), intArrayOf(18, 19, 12, 10), intArrayOf(19, 20, 10, 9),
            intArrayOf(0, 5, 30, 18), intArrayOf(0, 9, 30, 18), intArrayOf(0, 13, 30, 18), intArrayOf(0, 17, 30, 17),
            intArrayOf(5, 9, 17, 17), intArrayOf(9, 13, 17, 17), intArrayOf(13, 17, 17, 16), intArrayOf(2, 5, 18, 17),
        )
    }
}
