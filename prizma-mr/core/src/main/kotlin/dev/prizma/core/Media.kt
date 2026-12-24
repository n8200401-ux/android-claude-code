package dev.prizma.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Кадр камеры в формате YUV 4:2:0, скопированный из буферов Android. */
class YuvFrame(val width: Int, val height: Int) {
    val y = ByteArray(width * height)
    val u = ByteArray((width + 1) / 2 * ((height + 1) / 2))
    val v = ByteArray(u.size)

    /** Перевод в ARGB целыми числами, BT.601. */
    fun toArgb(out: IntArray) {
        val cw = (width + 1) / 2
        var o = 0
        for (r in 0 until height) {
            val c = (r shr 1) * cw
            for (x in 0 until width) {
                val yy = ((y[r * width + x].toInt() and 255) - 16) * 298
                val uu = (u[c + (x shr 1)].toInt() and 255) - 128
                val vv = (v[c + (x shr 1)].toInt() and 255) - 128
                val red = (yy + 409 * vv + 128) shr 8
                val green = (yy - 100 * uu - 208 * vv + 128) shr 8
                val blue = (yy + 516 * uu + 128) shr 8
                out[o++] = -0x1000000 or (clamp(red) shl 16) or (clamp(green) shl 8) or clamp(blue)
            }
        }
    }

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v
}

/** Звуки считаются на лету: в приложении нет ни одного звукового файла. */
object Synth {
    const val RATE = 44100

    /** Деревянная фигура ставится на доску. */
    fun knock(heavy: Boolean = false) = render(0.16f) { t, r ->
        val f = if (heavy) 420f else 620f
        (sin(TAU * f * t) * exp(-t * 55) + 0.5f * sin(TAU * f * 2.71f * t) * exp(-t * 90) + 0.4f * r * exp(-t * 320)) * 0.55f
    }

    fun pop() = render(0.12f) { t, r -> sin(TAU * (900f - 3800f * t) * t) * exp(-t * 38) * 0.5f + r * exp(-t * 170) * 0.4f }
    fun tick() = render(0.03f) { t, _ -> sin(TAU * 1900f * t) * exp(-t * 190) * 0.28f }
    fun bounce() = render(0.13f) { t, r -> sin(TAU * (190f - 500f * t) * t) * exp(-t * 32) * 0.8f + r * exp(-t * 240) * 0.2f }
    fun chime() = render(0.7f) { t, _ ->
        var s = 0f
        for ((i, f) in floatArrayOf(659f, 880f, 1318f).withIndex()) {
            val q = t - i * 0.07f
            if (q > 0) s += sin(TAU * f * q) * exp(-q * 7) * 0.26f
        }
        s
    }
    fun alert() = render(0.35f) { t, _ -> (sin(TAU * 440f * t) + 0.5f * sin(TAU * 554f * t)) * exp(-t * 9) * 0.4f }

    fun zap() = render(0.14f) { t, r -> (sin(TAU * (1500f - 4600f * t) * t) + 0.35f * sin(TAU * (3000f - 9000f * t) * t)) * exp(-t * 26) * 0.35f + r * exp(-t * 300) * 0.15f }

    /** Взрыв: гул и шипение, которое глохнет. */
    fun boom(): ShortArray { var low = 0f; return render(0.5f) { t, r -> low += (r - low) * (0.03f + 0.35f * exp(-t * 14)); low * exp(-t * 7) * 1.5f + sin(TAU * (70f - 50f * t) * t) * exp(-t * 9) * 0.55f } }

    /** «Мяу»: голос скользит вверх и вниз, а рот открывается и закрывается (форманты). */
    fun meow(): ShortArray {
        var phase = 0f
        return render(0.62f) { t, r ->
            val k = t / 0.62f
            val f0 = if (k < 0.3f) 480f + 260f * sin(k / 0.3f * TAU / 4) else 740f - 330f * (k - 0.3f) / 0.7f
            phase += f0 / RATE
            val open = sin((k * 1.15f).coerceAtMost(1f) * TAU / 2)
            val f1 = 480f + 620f * open; val f2 = 2300f - 900f * k
            var s = 0f
            for (n in 1..14) {
                val f = f0 * n
                val a = exp(-((f - f1) / 330f) * ((f - f1) / 330f)) + 0.55f * exp(-((f - f2) / 420f) * ((f - f2) / 420f)) + 0.10f / n
                s += a * sin(TAU * phase * n)
            }
            val env = minOf(1f, t * 14) * minOf(1f, (0.62f - t) * 7)
            (s * 0.34f + r * 0.012f) * env
        }
    }

    /** Мурлыканье: 26 толчков в секунду, на вдохе чуть выше, чем на выдохе. */
    fun purr(): ShortArray {
        var low = 0f; var lower = 0f; var phase = 0f
        return render(1.2f) { t, r ->
            val breath = if (t < 0.55f) 1.12f else 0.94f
            phase += 26f * breath / RATE
            val p = phase % 1f
            low += (r - low) * 0.045f; lower += (low - lower) * 0.09f
            val beat = exp(-p * 7f)
            val env = minOf(1f, t * 9) * minOf(1f, (1.2f - t) * 9)
            (lower * 5.2f * beat + sin(TAU * 78f * breath * t) * beat * 0.16f) * env * (if (t in 0.5f..0.6f) 0.45f else 1f)
        }
    }

    private const val TAU = 2 * PI.toFloat()

    private fun render(seconds: Float, f: (Float, Float) -> Float): ShortArray {
        val r = Random(1)
        val n = (seconds * RATE).toInt()
        return ShortArray(n) {
            val fade = minOf(1f, (n - it) / 200f)
            (f(it.toFloat() / RATE, r.nextFloat() * 2 - 1) * fade * 32767).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
}

/** Нажатие задержкой взгляда: для коробок без кнопки, когда руки заняты или их не видно. */
class Dwell(private val holdNs: Long = 1_100_000_000L) {
    private var dir: Vec3? = null
    private var since = 0L
    private var fired = false

    /** Доля ожидания 0..1 для кольца вокруг курсора. */
    var progress = 0f; private set

    fun step(ray: Ray, onTarget: Boolean, timeNs: Long): Boolean {
        val d = dir
        if (!onTarget || d == null || angleBetween(d, ray.dir) > 1.8f.toRad()) {
            dir = ray.dir
            since = timeNs
            fired = false
            progress = 0f
            return false
        }
        val t = timeNs - since
        // Первая треть секунды не показывается, иначе кольцо мигало бы на каждом движении.
        progress = if (fired) 0f else ((t - LEAD) / (holdNs - LEAD).toFloat()).coerceIn(0f, 1f)
        if (fired) return t < holdNs + 120_000_000L
        if (t >= holdNs) { fired = true; return true }
        return false
    }

    private companion object { const val LEAD = 300_000_000L }
}
