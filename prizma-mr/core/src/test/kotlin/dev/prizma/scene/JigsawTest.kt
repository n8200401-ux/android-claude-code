package dev.prizma.scene

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class JigsawTest {
    private fun area(p: List<Pair<Float, Float>>) = p.indices.sumOf { i -> val a = p[i]; val b = p[(i + 1) % p.size]; (a.first * b.second - b.first * a.second).toDouble() }.toFloat() / 2

    @Test fun `деталей столько, сколько просили, и они почти квадратные`() {
        for (a in listOf(0.5f, 0.75f, 1f, 1.33f, 1.78f, 2.3f)) for (n in Jigsaw.SIZES) {
            val j = Jigsaw.make(a, n, 1)
            assertTrue(j.bits.size in (n * 0.8f).toInt()..(n * 1.25f).toInt() + 1, "$a $n: ${j.cols}×${j.rows}")
            assertTrue(j.cellW / j.cellH in 0.7f..1.45f, "$a $n: клетка ${j.cellW}×${j.cellH}")
        }
    }

    @Test fun `детали покрывают картинку без щелей и нахлёста`() {
        for (seed in 1..20) {
            val j = Jigsaw.make(1.33f, 24, seed)
            assertEquals(j.w * j.h, j.bits.sumOf { area(it.outline).toDouble() }.toFloat(), 1e-4f)
            for (b in j.bits) assertTrue(area(b.outline) > 0, "обход против часовой стрелки")
            // Каждая точка картинки лежит ровно в одной детали.
            for (i in 0 until 40) for (k in 0 until 30) {
                val x = -j.w / 2 + (i + 0.503f) * j.w / 40; val y = -j.h / 2 + (k + 0.497f) * j.h / 30
                assertEquals(1, j.bits.count { Jigsaw.inside(it.outline, x - it.x, y - it.y) }, "точка $x $y")
            }
        }
    }

    @Test fun `сетка детали замкнута, и лицо закрыто целиком`() {
        for (n in intArrayOf(12, 80)) {
            val j = Jigsaw.make(1.5f, n, 5)
            for (b in j.bits) {
                val s = j.shape(b)
                var front = 0f
                for (t in s.indices.toList().chunked(3)) {
                    val p = t.map { i -> val o = (i.toInt() and 0xFFFF) * 6; Triple(s.vertices[o], s.vertices[o + 1], s.vertices[o + 2]) }
                    if (p.all { it.third > Jigsaw.THICK / 2 - 1e-5f }) front += ((p[1].first - p[0].first) * (p[2].second - p[0].second) - (p[1].second - p[0].second) * (p[2].first - p[0].first)) / 2
                }
                assertTrue(front > area(b.outline) * 0.85f, "деталь ${b.index}: лицо $front из ${area(b.outline)}")
            }
        }
    }

    @Test fun `разложенные детали лежат вне рамки и не закрывают друг друга`() {
        for (sides in listOf(true, false)) for (n in Jigsaw.SIZES) {
            val j = Jigsaw.make(1.33f, n, 3); j.scatter(sides)
            val at = j.chunks.map { c -> c.x + c.bits[0].x to c.y + c.bits[0].y }
            for ((x, y) in at) assertTrue(if (sides) abs(x) > j.w / 2 + j.cellW * 0.4f else abs(y) > j.h / 2 + j.cellH * 0.4f)
            for (a in at.indices) for (b in 0 until a) assertTrue(abs(at[a].first - at[b].first) > j.cellW * 0.95f || abs(at[a].second - at[b].second) > j.cellH * 0.95f, "$n: детали $a и $b")
            for ((c, p) in j.chunks.zip(at)) assertEquals(c, j.hit(p.first, p.second))
        }
    }

    @Test fun `соседи соединяются в воздухе, а кусок встаёт в рамку`() {
        val j = Jigsaw.make(1.33f, 12, 9); j.scatter(true)
        val a = j.chunk(j.bits[0]); val b = j.chunk(j.bits[1]); val far = j.chunk(j.bits[11])
        a.x = 0.5f; a.y = 0.4f
        far.x = 0.5f; far.y = 0.4f
        assertFalse(j.fits(far), "не соседи")
        b.x = 0.5f + j.snap * 0.8f; b.y = 0.4f - j.snap * 0.8f
        assertTrue(j.fits(b)); assertTrue(j.drop(b))
        assertEquals(j.bits.size - 1, j.chunks.size)
        assertTrue(j.chunk(j.bits[0]) === j.chunk(j.bits[1]))
        assertEquals(0.5f, b.x); assertEquals(0, j.placed)
        b.x = j.snap * 0.5f; b.y = -j.snap * 0.5f
        assertTrue(j.drop(b)); assertTrue(b.set); assertEquals(2, j.placed)
        assertEquals(0f, b.x)
        assertNull(j.hit(j.bits[0].x, j.bits[0].y).takeIf { it === b }, "вставшее на место больше не берётся")
    }

    @Test fun `пазл собирается целиком`() {
        val j = Jigsaw.make(0.7f, 48, 2); j.scatter(false)
        var guard = 0
        while (!j.done && guard++ < 100) { val c = j.chunks.first { !it.set }; j.lift(c); c.x = j.snap * 0.6f; c.y = -j.snap * 0.6f; assertTrue(j.drop(c)) }
        assertTrue(j.done); assertEquals(j.bits.size, j.placed)
    }

    @Test fun `начатый пазл продолжается с того же места`() {
        val j = Jigsaw.make(1.33f, 24, 77); j.scatter(true)
        val a = j.chunk(j.bits[3]); a.x = 0f; a.y = 0f; j.drop(a)
        val b = j.chunk(j.bits[10]); val c = j.chunk(j.bits[11]); b.x = 0.6f; b.y = 0.1f; c.x = 0.6f; c.y = 0.1f; j.drop(c)
        val (k, s) = Jigsaw.load(j.save(95))!!
        assertEquals(95, s); assertEquals(j.chunks.size, k.chunks.size); assertEquals(1, k.placed)
        assertEquals(2, k.chunk(k.bits[10]).bits.size)
        for (i in j.bits.indices) { assertEquals(j.chunk(j.bits[i]).x, k.chunk(k.bits[i]).x, 1e-4f); assertEquals(j.bits[i].outline, k.bits[i].outline) }
        for (bad in listOf("", "1 2", "1333 6 4 7 5", "1333 6 4 7 5;0 0 0 1 2", "1333 900 4 7 5;0 0 0 1", "a b c", j.save(1).dropLast(2)))
            assertNull(Jigsaw.load(bad), bad.take(30))
    }
}
