package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FittingTest {
    /** Стена в трёх метрах впереди, нормалью к человеку, и стена в двух метрах справа. */
    private fun wall(n: Vec3, at: Vec3): Surface {
        val x = Vec3.UP cross n
        return Surface(Pose(Quat.fromBasis(x, n, x cross n), at), floatArrayOf(-2f, -2f, 2f, -2f, 2f, 2f, -2f, 2f))
    }
    private val front = wall(Vec3(0f, 0f, 1f), Vec3(0f, 0f, -3f))
    private val right = wall(Vec3(-1f, 0f, 0f), Vec3(2f, 0f, -1f))
    private val fit = Fitting().apply { floor = -1.4f; walls = listOf(front, right) }

    @Test
    fun `стены в проверке стоят правильно`() {
        assertEquals(1f, front.normal.z, 0.001f); assertEquals(-1f, right.normal.x, 0.001f)
        assertNotNull(front.hit(Ray(Vec3.ZERO, Vec3(0f, 0f, -1f))))
    }

    @Test
    fun `диван прилипает спинкой к стене и не лезет сквозь неё`() {
        val s = fit.add(Piece.SOFA, Vec3(0f, 0f, -1.5f), 0.2f)
        fit.slide(s, Vec3(0f, 0f, -2.45f))
        assertEquals(0f, s.yaw, 0.001f, "встал ровно"); assertEquals(-3f + s.d / 2, s.pos.z, 0.01f)
        fit.slide(s, Vec3(0.3f, 0f, -3.3f)); assertTrue(s.corners().all { it.z > -3.001f }, "${s.corners()}")
        fit.slide(s, Vec3(1.6f, 0f, -2.52f)); assertTrue(s.corners().all { it.x < 2.001f && it.z > -3.001f }, "в углу: ${s.corners()}")
        fit.slide(s, Vec3(0f, 0f, -1f)); assertEquals(-1f, s.pos.z, 0.001f)
    }

    @Test
    fun `видно, что вещи не помещаются`() {
        val a = fit.add(Piece.TABLE, Vec3(0f, 0f, -1.2f), 0f); val b = fit.add(Piece.WARDROBE, Vec3(0f, 0f, -1.2f), 0f)
        assertFalse(fit.clash(a, b), "новая вещь встаёт рядом")
        fit.slide(b, a.pos + Vec3(0.3f, 0f, 0f)); assertTrue(fit.clashes(a) && fit.clashes(b))
        val rug = fit.add(Piece.RUG, a.pos, 0f); assertFalse(fit.clashes(rug)); assertFalse(fit.clash(a, rug))
        val tv = fit.add(Piece.TV, Vec3(0f, 0f, -2f), 0f); assertFalse(fit.clash(tv, fit.add(Piece.DRESSER, Vec3(0f, 0f, -2.7f), 0f)), "телевизор висит над комодом")
        b.yaw = PI.toFloat() / 4; fit.slide(b, a.pos + Vec3(1.25f, 0f, 0.95f)); assertFalse(fit.clash(a, b), "углом рядом")
    }

    @Test
    fun `зазоры до стен`() {
        val s = fit.add(Piece.FRIDGE, Vec3(0.5f, 0f, -1.5f), 0f)
        val g = fit.gaps(s); assertEquals(2, g.size)
        assertEquals(2f - 0.5f - 0.3f, g.minOf { it.length }.let { a -> g.map { it.length }.first { l -> abs(l - 1.2f) < 0.01f || l == a } }, 0.02f)
        assertTrue(g.any { abs(it.length - (1.5f - 0.325f)) < 0.01f }, g.joinToString { "${it.length}" })
    }

    @Test
    fun `телевизор висит на стене и считает дюймы`() {
        val t = fit.add(Piece.TV, Vec3(0f, 0f, -2f), 0f)
        assertEquals(-3f + t.d / 2, t.pos.z, 0.02f); assertEquals(55, t.inches, "123 на 70 см")
        fit.resize(t, dw = 20); assertTrue(t.inches in 63..66, "${t.inches}"); assertEquals(16f / 9, t.w / t.h, 0.05f)
        fit.hang(t, Vec3(2f, 0f, -1f), right); assertEquals(-PI.toFloat() / 2, t.yaw, 0.001f); assertTrue(t.pos.x < 2f)
        repeat(40) { fit.resize(t, dw = 10) }; assertEquals(2.4f, t.w, 0.001f)
    }

    @Test
    fun `луч попадает в вещь, расстановка сохраняется`() {
        val s = fit.add(Piece.WARDROBE, Vec3(0f, 0f, -2f), 0f)
        assertEquals(2f - 0.3f, s.cast(Ray(Vec3.ZERO, Vec3(0f, 0f, -1f)))!!, 0.01f); assertNull(s.cast(Ray(Vec3.ZERO, Vec3(0f, 0f, 1f))))
        fit.resize(s, dw = 15, dh = -20, dd = 5); fit.add(Piece.PLANT, Vec3(1f, 0f, -1f), 0.5f)
        val text = fit.save(Vec3(0.3f, 0f, 0.2f), 0.4f)
        val other = Fitting().apply { floor = -1.2f; load(text, Vec3(0.3f, 0f, 0.2f), 0.4f) }
        assertEquals(2, other.items.size)
        for ((a, b) in fit.items zip other.items) { assertEquals(a.w, b.w, 0.001f); assertEquals(a.h, b.h, 0.001f); assertEquals(a.pos.x, b.pos.x, 0.02f); assertEquals(a.pos.z, b.pos.z, 0.02f); assertEquals(a.yaw, b.yaw, 0.01f); assertEquals(-1.2f, b.pos.y, 0.001f) }
        assertTrue(Fitting().apply { load("мусор;SOFA,1;;", Vec3.ZERO, 0f) }.items.isEmpty())
    }

    @Test
    fun `сетки всех вещей в пределах размеров`() {
        for (p in Piece.entries) for ((w, h, d) in listOf(Triple(p.w, p.h, p.d), Triple(p.maxW, p.maxH, p.maxD), Triple(p.minW, p.minH, p.minD))) {
            val i = Item(p, w / 100f, h / 100f, d / 100f); val v = Furniture.mesh(i).vertices
            assertTrue(v.isNotEmpty() && v.all { it.isFinite() }, "$p $w $h $d")
            for (k in v.indices step 10) assertTrue(abs(v[k]) < i.w / 2 + 0.05f && v[k + 1] > -0.02f && v[k + 1] < i.h + 0.12f && abs(v[k + 2]) < i.d / 2 + 0.06f, "$p ${w}x${h}x$d: ${v[k]} ${v[k + 1]} ${v[k + 2]}")
        }
    }
}
