package dev.prizma.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ComposerTest {
    @Test
    fun `ноты идут по порядку и руки успевают`() {
        for (s in Song.ALL) for (level in 0..2) {
            val m = s.map(level)
            assertTrue(m.size > 30 * (level + 1), "${s.title} $level: ${m.size} нот")
            for ((a, b) in m.zipWithNext()) { assertTrue(b.time - a.time > 0.19f); assertTrue(a.hand != b.hand); assertTrue(a.lane != b.lane) }
            assertTrue(m.last().time < s.seconds - 1)
            assertEquals(m, s.map(level))
        }
        assertTrue(Song.ALL[0].map(2).size > Song.ALL[0].map(0).size * 1.5)
    }

    @Test
    fun `музыка звучит и не перегружена`() {
        for (s in Song.ALL) {
            val t = System.nanoTime()
            val p = s.render(22050)
            println("${s.title}: ${s.seconds} с, громкость ${Ambient.loudness(p)}, пик ${Ambient.peak(p)}, расчёт ${(System.nanoTime() - t) / 1_000_000} мс")
            assertTrue(Ambient.loudness(p) in 0.08f..0.35f)
            // Доля отсчётов у потолка: хрип слышен, когда их много.
            assertTrue(p.count { kotlin.math.abs(it.toInt()) > 29000 } < p.size / 50)
        }
    }

    @Test
    fun `счёт растёт от точности и серии`() {
        val g = RhythmGame(Song.ALL[0], 1)
        val n = g.notes
        assertEquals(100, g.hit(n[0], n[0].beat.time))
        assertEquals(40, g.hit(n[1], n[1].beat.time + 0.2f))
        assertEquals(0, g.hit(n[1], n[1].beat.time))
        for (i in 2..10) g.hit(n[i], n[i].beat.time)
        assertEquals(11, g.combo)
        assertEquals(200, g.hit(n[11], n[11].beat.time))
        assertEquals(1, g.pass(n[12].beat.time + 0.23f))
        assertEquals(0, g.combo)
        assertEquals(12, g.best)
    }
}
