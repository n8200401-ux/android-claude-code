package dev.prizma.scene

import dev.prizma.audio.Melody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PianoTest {
    @Test fun `под каждой клавишей она сама`() {
        for (m in Piano.LOW..Piano.HIGH) assertEquals(m, Piano.at(Piano.x(m), if (Melody.black(m)) 0.7f else 0.15f))
        assertEquals(15, Piano.WHITE.size); assertEquals(10, Piano.BLACK.size)
        assertEquals(60, Piano.at(1f - 0.05f, 0.2f)); assertEquals(61, Piano.at(1f - 0.05f, 0.8f))
        assertNull(Piano.at(-0.1f, 0.5f)); assertNull(Piano.at(15f, 0.5f)); assertNull(Piano.at(3f, 1.1f))
        assertEquals("соль♯", Piano.name(68))
    }

    @Test fun `урок ждёт нужную ноту и считает ошибки`() {
        val l = Lesson(Melody.TWINKLE, listen = false)
        repeat(300) { l.step(1 / 60f) }
        assertTrue(l.waiting); assertEquals(0f, l.time, 1e-3f)
        assertEquals(-1, l.press(62)); assertEquals(1, l.press(60)); assertEquals(0, l.press(60), "следующая ещё не подъехала")
        var guard = 0
        while (!l.done && guard++ < 20000) { l.step(1 / 60f); l.wanted?.let { if (l.waiting) l.press(it.midi) } }
        assertTrue(l.done); assertEquals(Melody.TWINKLE.notes.size, l.hits); assertEquals(1, l.mistakes)
        assertTrue(l.verdict.startsWith("Отлично"))
    }

    @Test fun `слушать урок играет сам и в своё время`() {
        for (m in Melody.ALL) {
            val l = Lesson(m, listen = true)
            var n = 0; var guard = 0
            while (!l.done && guard++ < 20000) n += l.step(1 / 60f).size
            assertEquals(m.notes.size, n, m.title)
            assertEquals(m.seconds, l.time, 0.05f)
            assertEquals(0, l.press(60))
        }
    }
}
