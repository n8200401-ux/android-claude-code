package dev.prizma.scene

import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlocksTest {
    private val m = Blocks.N / 2
    private fun ray(from: Vec3, to: Vec3) = Ray(from, (to - from).normalized())

    @Test
    fun `луч попадает в пол, в бок и мимо`() {
        val b = Blocks()
        val top = assertNotNull(b.cast(ray(Vec3(0.5f, 10f, 0.5f), Vec3(0.5f, 0f, 0.5f))))
        assertEquals(Cell(m, -1, m), top.cell); assertEquals(Cell(m, 0, m), top.next)
        b[Cell(m, 0, m)] = 3
        val side = assertNotNull(b.cast(ray(Vec3(0.5f, 0.5f, 40f), Vec3(0.5f, 0.5f, 0f))))
        assertEquals(Cell(m, 0, m), side.cell); assertEquals(Cell(0, 0, 1), side.side); assertEquals(39f, side.distance, 0.01f)
        assertNull(b.cast(ray(Vec3(0f, 5f, 40f), Vec3(0f, 30f, 0f))))
        assertNull(b.cast(Ray(Vec3(0f, -3f, 0f), Vec3(0f, -1f, 0f))))
    }

    @Test
    fun `луч сходится с честным перебором`() {
        val r = kotlin.random.Random(5)
        val b = Blocks()
        repeat(900) { b[Cell(r.nextInt(Blocks.N), r.nextInt(8), r.nextInt(Blocks.N))] = 1 + r.nextInt(11) }
        repeat(400) {
            val ray = ray(Vec3(r.nextFloat() * 60 - 30, 9 + r.nextFloat() * 20, r.nextFloat() * 60 - 30), Vec3(r.nextFloat() * 20 - 10, r.nextFloat() * 6, r.nextFloat() * 20 - 10))
            var t = 0f
            var slow: Cell? = null
            while (t < 90f) { val p = ray.at(t); val c = Cell(kotlin.math.floor(p.x + m).toInt(), kotlin.math.floor(p.y).toInt(), kotlin.math.floor(p.z + m).toInt()); if (b[c] != 0 || c.y == -1 && c.x in 0 until Blocks.N && c.z in 0 until Blocks.N) { slow = c; break }; t += 0.002f }
            val fast = b.cast(ray)
            // Перебор может перескочить самый уголок, тогда расстояния всё равно почти равны.
            if (fast?.cell != slow) assertTrue(fast != null && abs(fast.distance - t) < 0.6f || slow == null, "$slow против ${fast?.cell}")
        }
    }

    @Test
    fun `кисть ведёт ряд в одной плоскости и отменяется целиком`() {
        val b = Blocks()
        val h = Blocks.Hand(b)
        fun down(x: Float) = ray(Vec3(x, 20f, 6f), Vec3(x, 0f, 0.5f))
        assertEquals(1, h.step(down(-5.5f), true, Blocks.Tool.PUT, 4))
        // Держат на месте: кубик не растёт навстречу.
        repeat(5) { assertEquals(0, h.step(down(-5.5f), true, Blocks.Tool.PUT, 4)) }
        h.step(down(4.5f), true, Blocks.Tool.PUT, 4)
        h.step(down(4.5f), false, Blocks.Tool.PUT, 4)
        assertEquals(11, b.count)
        b.all { c, v -> assertEquals(0, c.y); assertEquals(4, v) }
        h.step(down(0.5f), true, Blocks.Tool.PUT, 2); h.step(down(0.5f), false, Blocks.Tool.PUT, 2)
        assertEquals(1, (0 until Blocks.N).sumOf { x -> (0 until Blocks.N).count { z -> b[Cell(x, 1, z)] == 2 } }, "второе нажатие ставит сверху")
        repeat(6) { h.step(down(0.5f), true, Blocks.Tool.CUT, 0) }; h.step(down(0.5f), false, Blocks.Tool.CUT, 0)
        assertEquals(11, b.count)
        b.undo(); assertEquals(12, b.count); b.undo(); assertEquals(11, b.count); b.undo(); assertEquals(0, b.count)
        assertTrue(!b.undo())
    }

    @Test
    fun `сохраняется и терпит мусор`() {
        for (n in Blocks.SAMPLES) {
            val a = Blocks.sample(n)
            assertTrue(a.count in 100..4000, "$n: ${a.count}")
            val b = Blocks().apply { load(a.save()) }
            assertEquals(a.count, b.count); a.all { c, v -> assertEquals(v, b[c]) }
            assertTrue(a.save().length < 3000, "$n занимает ${a.save().length}")
        }
        Blocks().apply { load("1:мусор"); assertEquals(0, count); load(""); assertEquals(0, count) }
    }

    @Test
    fun `сетка замкнута, нормали наружу, скрытых сторон нет`() {
        val b = Blocks()
        b[Cell(m, 0, m)] = 1
        assertEquals(6 * 6 * 10, b.mesh().size)
        b[Cell(m + 1, 0, m)] = 1
        assertEquals(10 * 6 * 10, b.mesh().size)
        val v = b.mesh()
        for (t in 0 until v.size / 30) {
            fun p(k: Int) = Vec3(v[t * 30 + k * 10], v[t * 30 + k * 10 + 1], v[t * 30 + k * 10 + 2])
            val n = Vec3(v[t * 30 + 3], v[t * 30 + 4], v[t * 30 + 5])
            assertTrue((((p(1) - p(0)) cross (p(2) - p(0))) dot n) > 0.9f, "треугольник $t вывернут")
        }
    }
}
