package dev.prizma.audio

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AmbientTest {
    private fun play(seconds: Int, set: (Ambient) -> Unit): ShortArray {
        val a = Ambient(); set(a)
        val out = ShortArray(44100 * 2 * seconds)
        val b = ShortArray(2048)
        for (at in 0 until out.size - b.size step b.size) { a.fill(b); b.copyInto(out, at) }
        return out
    }

    @Test
    fun `каждый звук слышен и не хрипит`() {
        val r = StringBuilder()
        for (k in Ambient.Kind.entries) {
            val p = play(16) { it.level[k.ordinal] = 1f }
            val loud = Ambient.loudness(p)
            r.append("$k громкость ${"%.3f".format(loud)} пик ${"%.2f".format(Ambient.peak(p))}\n")
        }
        println(r)
        for (l in r.lines().filter { it.isNotBlank() }) {
            val loud = l.substringAfter("громкость ").substringBefore(' ').replace(',', '.').toFloat()
            assertTrue(loud in 0.015f..0.2f, l)
        }
    }

    @Test
    fun `громкость меняется без щелчков`() {
        val a = Ambient()
        val b = ShortArray(1024)
        a.level[Ambient.Kind.SPACE.ordinal] = 1f
        var last = 0
        repeat(400) { i ->
            if (i == 200) a.level[Ambient.Kind.SPACE.ordinal] = 0f
            a.fill(b)
            for (j in b.indices step 2) { assertTrue(abs(b[j] - last) < 1600, "скачок ${b[j] - last} в буфере $i"); last = b[j].toInt() }
        }
        repeat(400) { a.fill(b) }
        assertTrue(a.silent)
        assertEquals(0, b.maxOf { abs(it.toInt()) })
    }
}
