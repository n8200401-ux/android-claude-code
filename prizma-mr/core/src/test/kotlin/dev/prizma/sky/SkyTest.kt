package dev.prizma.sky

import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.angleBetween
import dev.prizma.core.toDeg
import dev.prizma.core.toRad
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkyTest {
    /** Эталон посчитан библиотекой PyEphem. */
    private val known = mapOf(
        1798135200000L to listOf(273.20 to -23.40, 104.23 to 26.02, 268.24 to -24.57, 224.95 to -13.63, 161.53 to 11.09, 149.34 to 13.43, 8.42 to 0.93),
        1750476600000L to listOf(90.03 to 23.44, 27.71 to 14.77, 113.98 to 23.43, 43.72 to 13.87, 154.54 to 11.79, 92.79 to 23.27, 2.27 to -1.40),
        1898596800000L to listOf(342.41 to -7.46, 308.70 to -15.02, 336.43 to -12.10, 296.82 to -17.11, 1.46 to -0.06, 235.39 to -18.49, 47.77 to 15.67),
    )

    @Test
    fun `планеты стоят там же, где у астрономов`() {
        for ((t, list) in known) for ((i, b) in Astro.Body.entries.withIndex()) {
            val off = angleBetween(Astro.place(b, t).dir, Place(list[i].first, list[i].second).dir).toDeg()
            assertTrue(off < 0.12f, "$b в $t мимо на $off°")
        }
    }

    @Test
    fun `Вега над Москвой на нужной высоте`() {
        val vega = Catalog.load().stars.first { it.name == "Вега" }
        for ((t, alt, az) in listOf(Triple(1798135200000L, 16.81f, 316.01f), Triple(1750476600000L, 36.32f, 287.6f), Triple(1898596800000L, 27.45f, 299.46f))) {
            val (a, z) = Astro.horizon(Astro.apply(Astro.toLocal(t, 55.75, 37.62), vega.at.dir))
            // Полградуса набегает от качания земной оси с 2000 года.
            assertTrue(abs(a - alt) < 0.5f && abs(z - az) < 0.5f, "$a $z вместо $alt $az")
        }
    }

    @Test
    fun `фаза Луны`() {
        assertEquals(0.992f, Astro.moonPhase(1798135200000L).first, 0.01f)
        assertEquals(0.244f, Astro.moonPhase(1750476600000L).first, 0.01f)
        assertEquals("полнолуние", Astro.moonName(1798135200000L))
        assertEquals("убывает", Astro.moonName(1750476600000L))
    }

    @Test
    fun `каталог загружен целиком`() {
        val c = Catalog.load()
        assertEquals(5044, c.stars.size)
        assertTrue(c.constellations.any { it.name == "Большая Медведица" })
        assertTrue(c.lines.all { it.size >= 2 })
        assertEquals("Сириус", c.stars.first().name)
    }

    @Test
    fun `север находится при любом наклоне камеры`() {
        for (turn in listOf(0f, 40f, 130f, -100f)) for (pitch in listOf(-60f, 0f, 35f)) for (yaw in listOf(0f, 90f, -170f)) {
            val compass = Quat.axisAngle(Vec3.UP, yaw.toRad()) * Quat.axisAngle(Vec3.RIGHT, pitch.toRad())
            val world = Quat.axisAngle(Vec3.UP, turn.toRad()) * compass
            val n = North()
            repeat(20) { n.add(compass, world, 0.1f) }
            assertEquals(turn, n.yaw.toDeg(), 0.1f)
        }
    }

    @Test
    fun `город по часовому поясу`() {
        assertEquals("Екатеринбург", City.guess("Asia/Yekaterinburg", 5.0).name)
        assertEquals("Самара", City.guess("Asia/Unknown", 3.4).name)
        assertEquals("юг", Astro.side(185f))
    }
}
