package dev.prizma.scene

import dev.prizma.core.Vec3
import dev.prizma.core.angleBetween
import dev.prizma.core.toRad
import kotlin.math.cos
import kotlin.math.sin

/**
 * Круговой снимок: куда ещё надо посмотреть. Человек стоит на месте и наводит середину взгляда на точки, а кадры камеры
 * тем временем складываются в картинку. Направления считаются от [yaw], взгляда в начале съёмки.
 */
class Sphere(val yaw: Float) {
    class Dot(val dir: Vec3) {
        /** Сколько секунд на неё уже спокойно смотрят. */
        var held = 0f
        var done = false
    }

    val dots: List<Dot> = buildList {
        fun ring(up: Float, n: Int, from: Float) { for (i in 0 until n) add(Dot(dir(up, from + 360f * i / n))) }
        ring(0f, 8, 0f); ring(46f, 6, 0f); ring(-46f, 6, 30f)
        add(Dot(Vec3(0f, 1f, 0f))); add(Dot(Vec3(0f, -1f, 0f)))
    }

    private fun dir(up: Float, right: Float): Vec3 {
        val a = right.toRad() + yaw; val e = up.toRad()
        return Vec3(sin(a) * cos(e), sin(e), -cos(a) * cos(e))
    }

    val left get() = dots.count { !it.done }
    val done get() = left == 0

    /** Кадр камеры смотрит вдоль [forward], голова поворачивается со скоростью [speed] рад/с. True, если точка готова. */
    fun look(forward: Vec3, speed: Float, dt: Float): Boolean {
        var hit = false
        for (d in dots) {
            if (d.done) continue
            // Прямо вверх и прямо под ноги смотреть неудобно, поэтому там хватает и примерного взгляда.
            val near = if (d.dir.y * d.dir.y > 0.9f) 0.42f else 0.17f
            if (angleBetween(forward, d.dir) < near && speed < CALM) { d.held += dt; if (d.held >= HOLD) { d.done = true; hit = true } }
            else d.held = (d.held - dt).coerceAtLeast(0f)
        }
        return hit
    }

    /** Ближайшая несделанная точка: к ней ведёт стрелка. */
    fun next(forward: Vec3) = dots.filter { !it.done }.minByOrNull { angleBetween(forward, it.dir) + if (it.dir.y * it.dir.y > 0.9f) 2f else 0f }

    companion object {
        const val HOLD = 0.35f
        /** Быстрее этого кадр смазан. */
        const val CALM = 0.55f

        /**
         * Вписывает в JPEG пометку «круговая панорама»: по ней её узнают Google Фото и другие просмотрщики.
         * Пометка идёт сразу за заголовком JFIF, как того ждут старые программы.
         */
        fun mark(jpeg: ByteArray, w: Int, h: Int): ByteArray {
            fun u(i: Int) = jpeg[i].toInt() and 0xFF
            require(jpeg.size > 4 && u(0) == 0xFF && u(1) == 0xD8) { "не JPEG" }
            val at = if (u(2) == 0xFF && u(3) == 0xE0) 4 + (u(4) shl 8 or u(5)) else 2
            val xml = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/" GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular" GPano:FullPanoWidthPixels="$w" GPano:FullPanoHeightPixels="$h" GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h" GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0"/></rdf:RDF></x:xmpmeta>"""
            val body = "http://ns.adobe.com/xap/1.0/".toByteArray() + 0 + xml.toByteArray()
            val n = body.size + 2
            return jpeg.copyOfRange(0, at) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (n shr 8).toByte(), n.toByte()) + body + jpeg.copyOfRange(at, jpeg.size)
        }
    }
}
