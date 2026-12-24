package dev.prizma.weather

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeatherTest {
    private val start = Instant.parse("2026-12-24T09:00:00Z")
    private fun hour(i: Int, t: Float = 0f, sky: Sky = Sky.CLOUDY, rain: Float = 0f, wind: Float = 1f) = Hour(start.plusSeconds(i * 3600L), t, wind, 80f, sky, 0.5f, false, rain, 1)

    @Test
    fun `коды погоды понимаются`() {
        assertEquals(Sky.CLEAR to 0f, Sky.of("clearsky_night"))
        assertEquals(Sky.PARTLY to 0f, Sky.of("partlycloudy_day"))
        assertEquals(Sky.RAIN to 0.3f, Sky.of("lightrainshowers_day"))
        assertEquals(Sky.SNOW to 1f, Sky.of("heavysnow"))
        assertEquals(Sky.SLEET, Sky.of("sleetshowers_polartwilight").first)
        assertEquals(Sky.THUNDER, Sky.of("lightsnowandthunder").first)
        assertEquals(Sky.FOG, Sky.of("fog").first)
    }

    @Test
    fun `ветер делает холоднее`() {
        // Таблица Министерства окружающей среды Канады: −10 и 20 км/ч ощущаются как −18.
        assertTrue(abs(Forecast.feels(-10f, 20 / 3.6f) + 18f) < 0.6f)
        assertEquals(20f, Forecast.feels(20f, 9f))
        assertEquals(-5f, Forecast.feels(-5f, 0.5f))
    }

    @Test
    fun `часы и дни считаются по местному времени`() {
        val f = Forecast((0 until 60).map { hour(it, t = it % 24 - 12f) }, ZoneId.of("Asia/Vladivostok"))
        val n = f.next(start.plusSeconds(600), 5, 3)
        assertEquals(listOf(1, 4, 7, 10, 13), n.map { ((it.time.epochSecond - start.epochSecond) / 3600).toInt() })
        // Во Владивостоке уже 19 часов, поэтому на сегодня осталось пять часов.
        assertEquals(24, f.days(start).first().date.dayOfMonth)
        assertEquals(-12 to -8, f.days(start).first().let { it.min to it.max })
        assertTrue(f.days(start).size >= 3)
        assertEquals(0L, f.now(start.plusSeconds(1200))!!.time.epochSecond - start.epochSecond)
    }

    @Test
    fun `подсказка говорит о главном`() {
        val z = ZoneId.of("Europe/Moscow")
        assertEquals("Дождь около 15:00. Возьми зонт.", Forecast((0..20).map { if (it == 3) hour(it, 8f, Sky.RAIN, 1f) else hour(it, 8f) }, z).advice(start))
        assertTrue("Закутайся" in Forecast((0..20).map { hour(it, -20f, wind = 4f) }, z).advice(start))
        assertEquals("Ближайшие 12 часов без осадков.", Forecast((0..20).map { hour(it, 12f) }, z).advice(start))
        assertEquals("−5°", Forecast.signed(-5))
    }
}
