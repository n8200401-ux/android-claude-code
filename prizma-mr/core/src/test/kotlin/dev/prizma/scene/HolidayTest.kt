package dev.prizma.scene

import dev.prizma.audio.Melody
import dev.prizma.audio.Timbre
import dev.prizma.audio.Voices
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HolidayTest {
    @Test fun `отсчёт до Нового года`() {
        assertEquals("До Нового года 7 дней 1:24:56", NewYear.text(LocalDateTime.of(2026, 12, 24, 22, 35, 4)))
        assertEquals("До Нового года 1 день 0:00:00", NewYear.text(LocalDateTime.of(2026, 12, 31, 0, 0)))
        assertEquals("До Нового года 0:00:01", NewYear.text(LocalDateTime.of(2026, 12, 31, 23, 59, 59)))
        assertEquals("С Новым 2027 годом!", NewYear.text(LocalDateTime.of(2027, 1, 1, 0, 0)))
        assertTrue(NewYear.text(LocalDateTime.of(2027, 1, 2, 0, 0)).startsWith("До Нового года 364 дня"))
        assertEquals("дней", NewYear.plural(11, "день", "дня", "дней"))
        assertEquals("день", NewYear.plural(21, "день", "дня", "дней"))
    }

    @Test fun `ёлка целая и луч в неё попадает`() {
        val t = FirTree()
        assertEquals(0, t.green.size % 30)
        assertTrue(t.green.size / 30 < 40000, "треугольников ${t.green.size / 30}")
        assertTrue(t.green.all { it.isFinite() })
        for (l in t.lamps) assertTrue(l.y in 0.05f..0.97f)
        assertNotNull(t.cast(Ray(Vec3(0f, 0.5f, 3f), Vec3(0f, 0f, -1f)))?.also { assertTrue(it in 2.5f..3f, "$it") })
        assertNull(t.cast(Ray(Vec3(0f, 0.9f, 3f), Vec3(0.3f, 0f, -1f).normalized())))
        assertNull(t.cast(Ray(Vec3(0f, 0.5f, 3f), Vec3(0f, 0f, 1f))))
    }

    @Test fun `салют раскрывается там, куда послали, и гаснет`() {
        val s = Sparks()
        val to = Vec3(0f, 2f, -3f)
        for (k in 0 until Sparks.KINDS) {
            s.launch(Vec3(0f, 0f, -3f), to, kind = k)
            var burst: Vec3? = null
            repeat(80) { s.step(1 / 60f).firstOrNull()?.let { p -> burst = p } }
            assertTrue((burst!! - to).length < 0.15f, "вид $k раскрылся в $burst")
            assertTrue(s.sparks.size > 50)
            repeat(300) { s.step(1 / 60f) }
            assertEquals(0, s.sparks.size)
        }
        repeat(40) { s.burst(to, 1, 0, 1f) }
        assertTrue(s.sparks.size <= 2600)
    }

    @Test fun `мелодии сходятся по тактам и помещаются на две октавы`() {
        for (m in Melody.ALL) {
            assertTrue(m.notes.all { it.midi in 60..84 }, m.title)
            assertTrue(m.notes.zipWithNext().all { (a, b) -> b.at >= a.at + a.length - 1e-3f }, m.title)
        }
        // Затакт и восемь тактов по четыре доли.
        assertEquals(33f - 1f + 0f, Melody.ELOCHKA.seconds * 132 / 60, 1.01f)
        assertEquals(69, Melody.midi("A4")); assertEquals(61, Melody.midi("C#4")); assertEquals(70, Melody.midi("Bb4"))
        assertEquals(440f, Melody.hz(69), 0.01f)
    }

    @Test fun `инструмент звучит на нужной высоте и замолкает`() {
        val rate = 44100
        for (t in Timbre.entries) {
            val v = Voices(rate)
            v.strike(69, 1f, t)
            val b = ShortArray(rate / 2); v.fill(b)
            assertTrue(b.maxOf { abs(it.toInt()) } in 4000..32000, "${t.title}: громкость ${b.maxOf { abs(it.toInt()) }}")
            // Сила частоты 440 против соседних нот.
            fun power(f: Float): Double { var x = 0.0; var y = 0.0; for (i in b.indices) { val a = 2 * Math.PI * f * i / rate; x += b[i] * Math.cos(a); y += b[i] * Math.sin(a) }; return x * x + y * y }
            assertTrue(power(440f) > 20 * power(466.16f) && power(440f) > 20 * power(415.3f), t.title)
            v.damp(69)
            repeat(3) { v.fill(b) }
            assertTrue(v.silent, t.title); assertEquals(0, b.last().toInt())
        }
        val v = Voices(rate)
        repeat(60) { v.strike(60 + it % 25) }
        assertTrue(v.active <= 20)
        val b = ShortArray(1024); repeat(20) { v.fill(b) }
        assertTrue(b.all { abs(it.toInt()) <= 32000 })
    }
}
