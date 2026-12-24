package dev.prizma.scene

import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FishTest {
    private val c = Vec3(0f, 1.4f, -1f)
    private fun shoal() = Shoal(c).also { s -> for (k in Shoal.KINDS) s.add(k, if (k.shoal) 10 else 3) }
    private fun Shoal.run(seconds: Float, scare: List<Pair<Vec3, Float>> = emptyList()) { var t = 0f; while (t < seconds) { step(0.016f, t, scare, null); t += 0.016f } }

    @Test
    fun `рыбы не уплывают из комнаты и не останавливаются`() {
        val s = shoal()
        s.run(120f)
        for (f in s.fish) {
            val l = f.pos - c
            assertTrue(abs(l.x) < 2.3f && abs(l.y) < 1.2f && abs(l.z) < 2.3f, "${f.kind.name} уплыла на $l")
            assertTrue(f.vel.length > f.kind.speed * 0.5f, "${f.kind.name} стоит")
            assertTrue(abs(f.vel.y) < f.vel.length * 0.8f, "${f.kind.name} плывёт свечкой")
        }
    }

    @Test
    fun `стая держится вместе`() {
        val s = shoal()
        s.run(40f)
        val neon = s.fish.filter { it.kind.name == "Неон" }
        val near = neon.map { f -> neon.filter { it !== f }.minOf { distance(it.pos, f.pos) } }
        assertTrue(near.average() < 0.25, "соседи в ${near.average()} м")
        assertTrue(near.min() > 0.01f, "рыбы слиплись")
    }

    @Test
    fun `корм съедают`() {
        val s = shoal()
        s.run(3f)
        s.feed(c)
        s.run(12f)
        assertEquals(5, s.eaten)
    }

    @Test
    fun `от головы отплывают`() {
        val s = shoal()
        s.run(5f)
        s.run(15f, listOf(c to 0.45f))
        assertTrue(s.fish.count { distance(it.pos, c) < 0.25f } == 0)
    }
}
