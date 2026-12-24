package dev.prizma.scene

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BreathTest {
    @Test
    fun `шар движется плавно, счёт идёт до единицы`() {
        for (b in Breath.entries) {
            var was = b.at(0f)
            var t = 0f
            while (t < b.cycle * 2) {
                t += 0.02f
                val m = b.at(t)
                assertTrue(abs(m.open - was.open) < 0.02f, "$b: скачок на $t")
                assertTrue(m.left in 1..8, "$b: осталось ${m.left} на $t")
                was = m
            }
        }
        assertEquals("Вдох", Breath.SLEEP.at(1f).what)
        assertEquals("Задержи", Breath.SLEEP.at(5f).what)
        assertEquals("Выдох", Breath.SLEEP.at(12f).what)
        assertEquals(19f, Breath.SLEEP.cycle)
    }
}
