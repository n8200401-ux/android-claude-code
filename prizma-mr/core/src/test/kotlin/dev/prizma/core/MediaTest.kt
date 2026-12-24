package dev.prizma.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaTest {
    @Test
    fun `цвета камеры переводятся верно`() {
        fun one(y: Int, u: Int, v: Int): Int {
            val f = YuvFrame(2, 2)
            f.y.fill(y.toByte()); f.u.fill(u.toByte()); f.v.fill(v.toByte())
            return IntArray(4).also(f::toArgb)[3]
        }
        assertEquals(0xFF000000.toInt(), one(16, 128, 128))
        assertEquals(0xFFFFFFFF.toInt(), one(235, 128, 128))
        val red = one(82, 90, 240)
        assertTrue((red shr 16 and 255) > 250 && (red shr 8 and 255) < 5 && (red and 255) < 5, Integer.toHexString(red))
    }

    @Test
    fun `звуки не хрипят и заканчиваются тишиной`() {
        for (s in listOf(Synth.knock(), Synth.knock(true), Synth.pop(), Synth.tick(), Synth.bounce(), Synth.chime(), Synth.alert())) {
            assertTrue(s.maxOf { abs(it.toInt()) } in 3000..32700)
            assertTrue(abs(s.last().toInt()) < 200)
            assertTrue(s.toList().zipWithNext().count { (a, b) -> a.toInt() == 32767 && b.toInt() == 32767 } < 3)
        }
    }

    @Test
    fun `задержка взгляда нажимает один раз`() {
        val d = Dwell()
        val r = Ray(Vec3.ZERO, Vec3.FORWARD)
        var presses = 0
        var was = false
        for (i in 0..300) {
            val p = d.step(r, true, i * 16_000_000L)
            if (p && !was) presses++
            was = p
        }
        assertEquals(1, presses)
        assertFalse(was)
        val moved = Ray(Vec3.ZERO, Quat.axisAngle(Vec3.UP, 0.1f).rotate(Vec3.FORWARD))
        assertFalse(d.step(moved, true, 5_000_000_000L))
        assertEquals(0f, d.progress)
        assertTrue((1..90).any { d.step(moved, true, 5_000_000_000L + it * 16_000_000L) })
        assertFalse(d.step(moved, false, 9_000_000_000L))
    }
}
