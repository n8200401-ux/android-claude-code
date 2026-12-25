package dev.prizma.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaceTest {
    private val ms = 1_000_000L

    /** Камера 30 кадров в секунду, а сообщения разбираются со скоростью [speed] в секунду. Возвращает наибольшую очередь. */
    private fun run(p: Pace, seconds: Int, speed: Int, shift: Long = 0): Int {
        val queue = ArrayDeque<Long>()
        var worst = 0
        var budget = 0f
        for (t in 0L until seconds * 1000L) {
            val now = t * ms
            if (!p.slow && t % 33 == 0L) { queue += now; p.frame(now + shift, now) }
            // По одному: новый кадр заказывают, только когда разобран прошлый.
            if (p.slow && queue.isEmpty()) queue += now
            budget = minOf(1f, budget + speed / 1000f)
            if (budget >= 1f && queue.isNotEmpty()) { budget = 0f; p.done(queue.removeFirst(), now) }
            worst = maxOf(worst, queue.size)
        }
        return worst
    }

    @Test fun `быстрый телефон остаётся в обычном потоке`() {
        val p = Pace()
        assertTrue(run(p, 60, 200) <= 2)
        assertFalse(p.slow)
    }

    @Test fun `слабый телефон не копит очередь`() {
        val p = Pace()
        assertTrue(run(p, 120, 12) < 40)
    }

    @Test fun `разные часы снимка и сообщения не мешают`() {
        for (shift in listOf(-3_600_000 * ms, 3_600_000 * ms)) {
            val p = Pace()
            run(p, 30, 200, shift)
            assertFalse(p.slow)
            val weak = Pace()
            assertTrue(run(weak, 60, 12, shift) < 40)
        }
    }

    @Test fun `после заминки поток возвращается`() {
        val p = Pace()
        p.done(0, 0)
        assertFalse(p.frame(33 * ms, 33 * ms))
        assertTrue(p.frame(900 * ms, 900 * ms))
        assertTrue(p.slow)
        assertFalse(p.frame(990 * ms, 990 * ms))
        assertFalse(p.done(950 * ms, 5_000 * ms))
        assertTrue(p.done(11_000 * ms, 11_000 * ms))
        assertFalse(p.slow)
    }

    @Test fun `повторные попытки всё реже`() {
        val p = Pace()
        var now = 0L
        val waits = ArrayList<Long>()
        repeat(4) {
            p.done(now, now)
            p.frame(now + 33 * ms, now)
            now += 1000 * ms
            assertTrue(p.frame(now, now))
            val from = now
            while (!p.done(now, now)) now += 100 * ms
            waits += (now - from) / ms / 1000
        }
        assertEquals(listOf(10L, 30L, 90L, 270L), waits)
    }

    @Test fun `пока ни одного сообщения не было, ничего не решается`() {
        val p = Pace()
        assertFalse(p.frame(5_000 * ms, 5_000 * ms))
        assertFalse(p.slow)
    }
}
