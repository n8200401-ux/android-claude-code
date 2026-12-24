package dev.prizma.scene

import dev.prizma.core.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CarTest {
    private val dt = 1 / 60f

    @Test fun `доезжает, куда показали, и останавливается`() {
        for ((tx, tz) in listOf(0f to -3f, 5f to 3f, -5f to 3f, -5f to -3f, 0f to 3.4f, 4f to 0.5f)) {
            val r = Race()
            repeat(60 * 6) { r.toward(tx, tz, dt) }
            assertTrue(hypot(r.x - tx, r.z - tz) < 0.9f, "цель $tx $tz, приехала ${r.x} ${r.z}")
            assertTrue(abs(r.speed) < 0.6f, "скорость ${r.speed}")
        }
    }

    @Test fun `за бортик не уезжает, что бы ни крутили`() {
        val rnd = kotlin.random.Random(5)
        val r = Race()
        var w = 0f; var g = 1f
        repeat(60 * 120) {
            if (it % 40 == 0) { w = rnd.nextFloat() * 2 - 1; g = rnd.nextFloat() * 2 - 0.6f }
            r.drive(w, g, dt)
            assertTrue(abs(r.x) <= Race.HALF_X && abs(r.z) <= Race.HALF_Z && r.y in -0.01f..3f && r.angle.isFinite(), "${r.x} ${r.y} ${r.z}")
        }
        assertTrue(r.score > 0)
    }

    @Test fun `руль вправо поворачивает вправо`() {
        val r = Race()
        repeat(20) { r.drive(0f, 1f, dt) }
        assertTrue(r.z < Race.HALF_Z * 0.6f - 0.3f, "вперёд это от человека")
        repeat(20) { r.drive(1f, 1f, dt) }
        assertTrue(r.angle > 0.3f && r.x > 0)
    }

    @Test fun `с трамплина прыгает и приземляется`() {
        val r = Race()
        val k = r.ramps[0]
        repeat(60 * 4) { r.toward(k.x, 3.2f, dt) }
        val all = ArrayList<Race.Event>()
        var top = 0f
        repeat(60 * 3) { all += r.toward(k.x, -3.3f, dt); top = maxOf(top, r.y) }
        assertTrue(Race.Event.JUMP in all && Race.Event.LAND in all, "$all")
        assertTrue(top > Race.RAMP_H * 1.05f, "высота $top")
        assertEquals(0f, r.y, 1e-3f)
    }

    @Test fun `заезд считает звёзды и кончается`() {
        val r = Race(3)
        r.start()
        var t = 0f; var last = emptyList<Race.Event>(); var conesHit = 0
        while (r.racing && t < 600) { val s = r.stars.first { !it.turbo }; last = r.toward(s.x, s.z, dt); conesHit += last.count { it == Race.Event.CONE }; t += dt }
        assertTrue(r.finished && Race.Event.FINISH in last)
        assertTrue(r.score in 10..200, "звёзд ${r.score} за $t с")
        r.start(); assertEquals(0, r.score); assertTrue(r.racing)
    }

    @Test fun `сетки машинки целые`() {
        for (m in listOf(CarShapes.body(0xFF0000), CarShapes.wheel(), CarShapes.cone(), CarShapes.ramp(), CarShapes.kerb())) {
            val n = m.vertices.size / 10
            assertTrue(m.indices.all { (it.toInt() and 0xFFFF) < n } && m.vertices.all { it.isFinite() })
            assertEquals(0, m.indices.size % 3)
        }
        val b = CarShapes.body(0xFF0000).vertices
        assertEquals(1f, b.indices.filter { it % 10 == 2 }.let { z -> z.maxOf { b[it] } - z.minOf { b[it] } }, 0.03f)
    }
}
