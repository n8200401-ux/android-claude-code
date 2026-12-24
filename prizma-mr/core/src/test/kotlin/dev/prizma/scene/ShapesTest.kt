package dev.prizma.scene

import dev.prizma.core.Vec3
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShapesTest {
    private fun Shape.p(i: Int) = Vec3(vertices[i * 6], vertices[i * 6 + 1], vertices[i * 6 + 2])
    private fun Shape.n(i: Int) = Vec3(vertices[i * 6 + 3], vertices[i * 6 + 4], vertices[i * 6 + 5])
    private fun Shape.idx(k: Int) = indices[k].toInt() and 0xFFFF

    /** Объём со знаком: положительный, если треугольники смотрят наружу. */
    private fun volume(s: Shape): Float {
        var v = 0f
        for (t in s.indices.indices step 3) v += (s.p(s.idx(t)) dot (s.p(s.idx(t + 1)) cross s.p(s.idx(t + 2)))) / 6
        return v
    }

    private fun check(name: String, s: Shape) {
        assertTrue(s.vertices.all { it.isFinite() }, name)
        for (i in 0 until s.vertices.size / 6) assertEquals(1f, s.n(i).length, 1e-3f, name)
        var agree = 0
        for (t in s.indices.indices step 3) {
            val f = (s.p(s.idx(t + 1)) - s.p(s.idx(t))) cross (s.p(s.idx(t + 2)) - s.p(s.idx(t)))
            if ((f dot s.n(s.idx(t))) > 0) agree++
        }
        assertEquals(s.indices.size / 3, agree, "$name: нормали смотрят туда же, куда треугольники")
        assertTrue(volume(s) > 0, "$name вывернута наизнанку: ${volume(s)}")
    }

    @Test
    fun `фигуры целые, вывернутых граней нет, высота совпадает с расчётной`() {
        for (k in 1..6) {
            val s = ChessShapes.piece(k)
            check("фигура $k", s)
            val top = (0 until s.vertices.size / 6).maxOf { s.p(it).y }
            assertEquals(ChessTable.HEIGHT[k], top, 0.02f, "фигура $k")
            assertTrue((0 until s.vertices.size / 6).all { abs(s.p(it).x) < 0.42f && abs(s.p(it).z) < 0.42f && s.p(it).y >= -1e-4f })
            assertTrue(s.vertices.size / 6 in 200..6000, "фигура $k: ${s.vertices.size / 6}")
        }
    }

    @Test
    fun `простые тела правильны`() {
        check("шар", MeshBuilder().ball(Vec3.ZERO, 1f, 32, 20).build())
        assertEquals(4.19f, volume(MeshBuilder().ball(Vec3.ZERO, 1f, 48, 32).build()), 0.05f)
        check("коробка", MeshBuilder().box(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f)).build().also { assertEquals(24, it.vertices.size / 6); assertEquals(8f, volume(it), 1e-3f) })
        check("кольцо", MeshBuilder().torus(1f, 0.1f).build())
        check("дуга", MeshBuilder().arc(0.5f, 1f, 0f, 0.3f, 0f, 1f).build())
        check("подушка", MeshBuilder().pillow(listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f), 0.3f, { 1f }, 0.05f).build())
    }
}
