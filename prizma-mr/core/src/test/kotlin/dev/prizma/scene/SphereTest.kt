package dev.prizma.scene

import dev.prizma.core.Vec3
import dev.prizma.core.angleBetween
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class SphereTest {
    @Test fun `точки закрывают всю сферу даже узкой камерой`() {
        // Кадр 60 на 46 градусов: вписанный круг радиусом 23, а с углами около 36.
        val s = Sphere(0.4f)
        var worst = 0f
        for (i in 0 until 4000) {
            val y = 1 - 2 * (i + 0.5f) / 4000; val r = sqrt(1 - y * y); val a = i * 2.399963f
            worst = maxOf(worst, s.dots.minOf { angleBetween(it.dir, Vec3(cos(a) * r, y, sin(a) * r)) })
        }
        assertTrue(worst * 180 / PI < 34, "до ближайшей точки ${worst * 180 / PI}°")
        // Первая точка прямо перед человеком.
        assertTrue(acos(s.dots[0].dir dot Vec3(sin(0.4f), 0f, -cos(0.4f))) < 0.01f)
    }

    @Test fun `засчитывается только спокойный взгляд`() {
        val s = Sphere(0f); val d = s.dots[0]
        repeat(100) { assertFalse(s.look(d.dir, 1.5f, 0.016f)) }
        var n = 0
        while (!s.look(d.dir, 0.1f, 0.016f)) n++
        assertTrue(n in 15..30); assertEquals(s.dots.size - 1, s.left)
        for (x in s.dots.drop(1)) repeat(40) { s.look(x.dir, 0f, 0.016f) }
        assertTrue(s.done)
        assertEquals(null, s.next(Vec3.FORWARD))
    }

    @Test fun `пометка не портит JPEG`() {
        val out = ByteArrayOutputStream()
        val img = BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB).apply { for (x in 0 until 64) setRGB(x, 5, 0xFF8800) }
        ImageIO.write(img, "jpg", out)
        val src = out.toByteArray(); val b = Sphere.mark(src, 64, 32)
        val back = ImageIO.read(ByteArrayInputStream(b))
        assertEquals(64, back.width); assertEquals(32, back.height)
        assertTrue(String(b, Charsets.ISO_8859_1).contains("GPano:ProjectionType=\"equirectangular\""))
        // Длина блока сходится: за ним сразу идёт следующий.
        val i = String(b, Charsets.ISO_8859_1).indexOf("http://ns.adobe.com/xap/1.0/") - 4
        val n = ((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255)
        assertEquals(0xFF.toByte(), b[i + 2 + n])
        assertEquals(src.size + n + 2, b.size)
    }
}
