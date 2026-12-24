package dev.prizma.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GovernorTest {
    private val g = Governor()

    /** Телефон, у которого кадр стоит [base] мс и ещё [pixels] мс на полную чёткость. */
    private fun run(seconds: Int, base: Float, pixels: Float, hot: Boolean = false): Int {
        var changes = 0
        repeat(seconds * 10) { if (g.step(minOf(60f, 1000 / (base + pixels * g.scale * g.scale)), 60f, hot, 0.1f)) changes++ }
        return changes
    }

    @Test
    fun `быстрый телефон рисует в полную силу`() { assertEquals(0, run(600, 4f, 8f)); assertEquals(1f, g.scale) }

    @Test
    fun `медленная видеокарта теряет чёткость, но не дёргается`() {
        run(60, 4f, 26f)
        assertTrue(g.scale < 0.9f && 1000 / (4 + 26 * g.scale * g.scale) > 47, "${g.scale}")
        // И не прыгает туда-сюда: за десять минут от силы несколько попыток вернуть чёткость.
        assertTrue(run(600, 4f, 26f) <= 4)
    }

    @Test
    fun `если виновата не чёткость, она возвращается`() { run(20, 34f, 1f); assertEquals(1f, g.scale) }

    @Test
    fun `горячий телефон рисует проще, остывший возвращает всё`() {
        run(1, 4f, 8f, hot = true); assertEquals(Governor.HOT, g.scale)
        run(120, 4f, 8f); assertEquals(1f, g.scale)
    }
}
