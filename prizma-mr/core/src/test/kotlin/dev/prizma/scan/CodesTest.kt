package dev.prizma.scan

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class CodesTest {
    /** Кадр камеры: код [cell] пикселей на клетку, повёрнут, в шуме и при слабом контрасте. */
    private fun shot(text: String, cell: Float, angle: Float, dark: Int = 60, light: Int = 170, noise: Int = 18, inverse: Boolean = false): ByteArray {
        val m = Codes.draw(text); val n = m.size; val r = Random(4)
        val out = ByteArray(640 * 480)
        for (y in 0 until 480) for (x in 0 until 640) {
            val dx = x - 330f; val dy = y - 250f
            val u = (dx * cos(angle) + dy * sin(angle)) / cell + n / 2f; val v = (-dx * sin(angle) + dy * cos(angle)) / cell + n / 2f
            val card = u > -4 && v > -4 && u < n + 4 && v < n + 4
            val black = u >= 0 && v >= 0 && u < n && v < n && m[v.toInt()][u.toInt()]
            val c = if (!card) 100 + (x + y) % 40 else if (black != inverse) dark else light
            out[y * 640 + x] = (c + r.nextInt(-noise, noise + 1)).coerceIn(0, 255).toByte()
        }
        return out
    }

    private fun read(y: ByteArray): Codes.Found? { val r = Codes.Reader(); for (i in 0 until 12) r.read(y, 640, 480)?.let { return it }; return null }

    @Test fun `QR читается под любым углом и в шуме`() {
        for (t in listOf("https://ru.wikipedia.org/wiki/QR", "Привет, мир!", Codes.chess("ABCD2345"))) for (a in listOf(0f, 0.4f, 1.57f, 2.6f, -1f)) for (cell in listOf(4f, 7f))
            assertEquals(t, read(shot(t, cell, a))?.text, "$t угол $a клетка $cell")
        assertEquals("белый", read(shot("белый", 6f, 0.2f, inverse = true))?.text)
        assertNull(read(ByteArray(640 * 480) { (it * 31 % 97).toByte() }))
    }

    @Test fun `углы кода находятся на своих местах`() {
        for (a in listOf(0f, 0.5f, 1.57f)) {
            val f = read(shot("место", 7f, a))!!
            assertEquals(4, f.corners.size)
            val n = Codes.draw("место").size
            val far = (n / 2f - 3.5f) * 7 * 1.4142f
            for ((x, y) in f.corners) assertEquals(far, kotlin.math.hypot(x - 330, y - 250), 10f)
        }
    }

    @Test fun `смысл написанного`() {
        fun m(s: String, p: Boolean = false) = Codes.meaning(s, p)
        assertEquals("ya.ru", (m("https://ya.ru/maps?x=1") as Codes.Meaning.Link).host)
        assertEquals("https://www.site.ru", (m("www.site.ru") as Codes.Meaning.Link).url)
        assertEquals("evil.com", (m("https://bank.ru@evil.com/a") as Codes.Meaning.Link).host)
        for (bad in listOf("intent://scan/#Intent;end", "javascript:alert(1)", "file:///sdcard/a", "market://details?id=x", "https://a b")) assertTrue(m(bad) is Codes.Meaning.Text, bad)
        val w = m("""WIFI:T:WPA;S:Дом\;ик;P:a\:b\\c;;""") as Codes.Meaning.Wifi
        assertEquals("Дом;ик", w.name); assertEquals("a:b\\c", w.password)
        assertEquals("", (m("WIFI:S:Гость;;") as Codes.Meaning.Wifi).password)
        assertEquals("ABCD2345", (m(Codes.chess("ABCD2345")) as Codes.Meaning.Chess).code)
        assertEquals("4600000000001", (m("4600000000001", true) as Codes.Meaning.Product).number)
        assertTrue(m("4600000000001") is Codes.Meaning.Text)
    }
}
