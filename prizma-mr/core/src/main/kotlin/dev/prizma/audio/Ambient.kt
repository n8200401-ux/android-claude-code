package dev.prizma.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Звуки природы, которые считаются на ходу и потому никогда не повторяются: ни файлов, ни интернета.
 * Каждый голос пишет стерео в общий буфер.
 */
class Ambient(private val rate: Int = 44100, seed: Int = 7) {
    enum class Kind(val title: String) { RAIN("Дождь"), SEA("Море"), FIRE("Костёр"), WIND("Ветер"), BIRDS("Птицы"), NIGHT("Сверчки"), DEEP("Под водой"), SPACE("Космос") }

    private val rnd = Random(seed)
    private val now = FloatArray(Kind.entries.size)

    /** Желаемая громкость каждого звука, 0..1. Меняется плавно, без щелчков. */
    val level = FloatArray(Kind.entries.size)
    val silent get() = now.all { it < 0.0005f } && level.all { it < 0.0005f }

    private fun noise() = rnd.nextFloat() * 2 - 1
    private var left = FloatArray(0)
    private var right = FloatArray(0)

    fun fill(out: ShortArray) {
        val n = out.size / 2
        if (left.size < n) { left = FloatArray(n); right = FloatArray(n) }
        left.fill(0f, 0, n); right.fill(0f, 0, n)
        for (k in Kind.entries) {
            val from = now[k.ordinal]
            val goal = level[k.ordinal]
            if (from < 0.0005f && goal < 0.0005f) { now[k.ordinal] = 0f; continue }
            val to = from + (goal - from) * (1 - exp(-n / (rate * 0.35f)))
            now[k.ordinal] = to
            voices[k.ordinal].run(n, from, to)
        }
        for (i in 0 until n) {
            // Мягкий ограничитель: много звуков сразу не хрипят.
            out[i * 2] = (tanh(left[i]) * 32000).toInt().toShort()
            out[i * 2 + 1] = (tanh(right[i]) * 32000).toInt().toShort()
        }
    }

    private abstract inner class Voice {
        abstract fun run(n: Int, g0: Float, g1: Float)
        protected fun put(i: Int, l: Float, r: Float) { left[i] += l; right[i] += r }
    }

    /** Полосовой фильтр с подвижной частотой. */
    private inner class Band(private val q: Float) {
        private var a = 0f
        private var b = 0f
        fun step(x: Float, hz: Float): Float {
            val f = 2 * sin(PI.toFloat() * (hz / rate).coerceAtMost(0.16f))
            b += f * a
            val h = x - b - q * a
            a += f * h
            return a
        }
    }

    private inner class Low(hz: Float) {
        private val k = 1 - exp(-2 * PI.toFloat() * hz / rate)
        private var y = 0f
        fun step(x: Float): Float { y += (x - y) * k; return y }
    }

    /** Медленно блуждающая величина 0..1. */
    private inner class Drift(private val seconds: Float) {
        private var from = 0.5f
        private var to = rnd.nextFloat()
        private var t = 0f
        fun step(samples: Int): Float {
            t += samples / (rate * seconds)
            if (t >= 1) { t = 0f; from = to; to = rnd.nextFloat() }
            return from + (to - from) * (0.5f - 0.5f * cos(t * PI.toFloat()))
        }
    }

    /** Короткие события: капли, треск, чириканье. Раз начавшись, доигрывают через границу буфера. */
    private inner class Events(private val perSecond: Float, private val make: () -> Event) {
        private val live = ArrayList<Event>()
        fun run(n: Int, g0: Float, g1: Float) {
            var at = 0f
            while (true) {
                at += -kotlin.math.ln(1 - rnd.nextFloat().coerceAtMost(0.9999f)) * rate / perSecond
                if (at >= n) break
                if (live.size < 48) live += make().also { it.wait = at.toInt() }
            }
            val it = live.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val gl = sqrt(1 - e.pan)
                val gr = sqrt(e.pan)
                var i = e.wait
                e.wait = 0
                while (i < n && e.t < e.length) {
                    val s = e.sample(e.t / rate.toFloat()) * (g0 + (g1 - g0) * i / n)
                    left[i] += s * gl; right[i] += s * gr
                    e.t++; i++
                }
                if (e.t >= e.length) it.remove()
            }
        }
    }

    private inner class Event(seconds: Float, val pan: Float, val sample: (Float) -> Float) {
        val length = (seconds * rate).toInt()
        var t = 0
        var wait = 0
    }

    private fun pan() = 0.1f + 0.8f * rnd.nextFloat()

    private val voices: Array<Voice> = arrayOf(
        // Дождь: ровный шум и отдельные капли.
        object : Voice() {
            val l = Low(6500f); val r = Low(6500f); val dl = Low(700f); val dr = Low(700f)
            val drift = Drift(5f)
            val drops = Events(26f) {
                val f = 1400f + 2600f * rnd.nextFloat()
                val a = 0.03f + 0.10f * rnd.nextFloat().pow(3)
                Event(0.05f, pan()) { t -> a * sin(2 * PI.toFloat() * (f + 9000f * t) * t) * exp(-t * 110) }
            }
            override fun run(n: Int, g0: Float, g1: Float) {
                val d = 0.75f + 0.5f * drift.step(n)
                for (i in 0 until n) {
                    val g = (g0 + (g1 - g0) * i / n) * d
                    val a = l.step(noise()); val b = r.step(noise())
                    put(i, (a - dl.step(a) * 0.8f) * 0.20f * g, (b - dr.step(b) * 0.8f) * 0.20f * g)
                }
                drops.run(n, g0, g1)
            }
        },
        // Море: две волны с разным ходом, на гребне шипят, откатываясь глохнут.
        object : Voice() {
            val low = arrayOf(Low(260f), Low(260f)); val high = arrayOf(Low(3200f), Low(3200f)); var t = 0.0
            fun wave(p: Double): Float { val x = p - kotlin.math.floor(p); return (if (x < 0.35) (x / 0.35).pow(2.2) else (1 - (x - 0.35) / 0.65).pow(2.6)).toFloat() }
            override fun run(n: Int, g0: Float, g1: Float) {
                for (i in 0 until n) {
                    t += 1.0 / rate
                    val a = wave(t / 9.3); val b = wave(t / 12.7 + 0.4)
                    val g = g0 + (g1 - g0) * i / n
                    val x = noise(); val y = noise()
                    val lo = low[0].step(x) * 1.5f; val ro = low[1].step(y) * 1.5f
                    put(i, g * (lo * (0.35f + 0.8f * a + 0.3f * b) + high[0].step(x) * (0.30f * a + 0.12f * b)), g * (ro * (0.35f + 0.3f * a + 0.8f * b) + high[1].step(y) * (0.12f * a + 0.30f * b)))
                }
            }
        },
        // Костёр: гул пламени и треск.
        object : Voice() {
            val l = Low(170f); val r = Low(170f); val drift = Drift(0.6f)
            val crackle = Events(9f) {
                val f = 900f + 3800f * rnd.nextFloat()
                val a = 0.10f + 0.55f * rnd.nextFloat().pow(4)
                val k = 120f + 500f * rnd.nextFloat()
                Event(0.05f, pan()) { t -> a * (noise() * 0.6f + sin(2 * PI.toFloat() * f * t) * 0.5f) * exp(-t * k) }
            }
            override fun run(n: Int, g0: Float, g1: Float) {
                val d = 0.6f + 0.8f * drift.step(n)
                for (i in 0 until n) { val g = (g0 + (g1 - g0) * i / n) * d; put(i, l.step(noise()) * 1.5f * g, r.step(noise()) * 1.5f * g) }
                crackle.run(n, g0, g1)
            }
        },
        // Ветер: шум через медленно плавающий фильтр.
        object : Voice() {
            val a = Band(0.35f); val b = Band(0.35f); val c = Low(240f); val force = Drift(4f); val tone = Drift(7f); var last = 300f; var lf = 0.5f
            override fun run(n: Int, g0: Float, g1: Float) {
                val f1 = 180f + 520f * tone.step(n); val p1 = force.step(n)
                for (i in 0 until n) {
                    val k = i.toFloat() / n
                    val hz = last + (f1 - last) * k
                    val g = (g0 + (g1 - g0) * k) * (0.25f + (lf + (p1 - lf) * k).pow(1.6f)) * 0.42f
                    val body = c.step(noise()) * 0.7f
                    put(i, (a.step(noise(), hz) + body) * g, (b.step(noise(), hz * 1.13f) + body) * g)
                }
                last = f1; lf = p1
            }
        },
        // Птицы: короткие песенки из свистов.
        object : Voice() {
            val songs = Events(0.55f) {
                val base = 2300f + 2200f * rnd.nextFloat()
                val notes = 2 + rnd.nextInt(6)
                val step = 0.09f + 0.10f * rnd.nextFloat()
                val bend = FloatArray(notes) { (rnd.nextFloat() - 0.4f) * 1500f }
                val jump = FloatArray(notes) { 1f + (rnd.nextFloat() - 0.5f) * 0.35f }
                val a = 0.12f + 0.22f * rnd.nextFloat()
                val trill = 18f + 20f * rnd.nextFloat()
                Event(notes * step, pan()) { t ->
                    val k = (t / step).toInt().coerceAtMost(notes - 1)
                    val u = t / step - k
                    val env = sin(PI.toFloat() * (u / 0.82f).coerceAtMost(1f)).coerceAtLeast(0f)
                    val s = u * step
                    a * env * env * sin(2 * PI.toFloat() * (base * jump[k] * s + bend[k] * s * s * 2) + 0.7f * sin(2 * PI.toFloat() * trill * t))
                }
            }
            val air = Low(500f)
            override fun run(n: Int, g0: Float, g1: Float) {
                for (i in 0 until n) { val s = air.step(noise()) * 0.09f * (g0 + (g1 - g0) * i / n); put(i, s, s) }
                songs.run(n, g0, g1)
            }
        },
        // Сверчки: три певца со своим темпом.
        object : Voice() {
            var t = 0.0
            val f = doubleArrayOf(4150.0, 4480.0, 3890.0); val beat = doubleArrayOf(1.05, 1.35, 0.8); val p = floatArrayOf(0.2f, 0.8f, 0.55f); val air = Low(300f)
            override fun run(n: Int, g0: Float, g1: Float) {
                for (i in 0 until n) {
                    t += 1.0 / rate
                    var l = 0f; var r = 0f
                    for (k in 0..2) {
                        val x = t / beat[k] + k * 0.37
                        val u = (x - kotlin.math.floor(x)).toFloat()
                        if (u > 0.42f) continue
                        val pulse = sin(2 * PI * 32 * t).toFloat().coerceAtLeast(0f)
                        val s = (sin(2 * PI * f[k] * t).toFloat()) * pulse * pulse * sin(PI.toFloat() * u / 0.42f) * 0.18f
                        l += s * (1 - p[k]); r += s * p[k]
                    }
                    val a = air.step(noise()) * 0.10f
                    val g = g0 + (g1 - g0) * i / n
                    put(i, (l + a) * g, (r + a) * g)
                }
            }
        },
        // Под водой: глухой гул и пузырьки.
        object : Voice() {
            val l = Low(140f); val r = Low(140f); val l2 = Low(140f); val r2 = Low(140f); val drift = Drift(3f)
            val bubbles = Events(1.6f) {
                val f = 260f + 420f * rnd.nextFloat()
                val a = 0.05f + 0.10f * rnd.nextFloat()
                Event(0.16f, pan()) { t -> a * sin(2 * PI.toFloat() * (f + 1500f * t) * t) * exp(-t * 26) * (t * 160).coerceAtMost(1f) }
            }
            override fun run(n: Int, g0: Float, g1: Float) {
                val d = 1.6f + 1.4f * drift.step(n)
                for (i in 0 until n) { val g = (g0 + (g1 - g0) * i / n) * d; put(i, l2.step(l.step(noise())) * 1.8f * g, r2.step(r.step(noise())) * 1.8f * g) }
                bubbles.run(n, g0, g1)
            }
        },
        // Космос: тихий аккорд, который медленно дышит.
        object : Voice() {
            var t = 0.0
            val f = doubleArrayOf(55.0, 82.5, 110.0, 164.8, 220.0, 329.6)
            override fun run(n: Int, g0: Float, g1: Float) {
                for (i in 0 until n) {
                    t += 1.0 / rate
                    var l = 0.0; var r = 0.0
                    for ((k, hz) in f.withIndex()) {
                        val breathe = 0.5 + 0.5 * sin(2 * PI * t / (11.0 + k * 3.7) + k)
                        val a = breathe * 0.10 / (1 + k * 0.45)
                        l += sin(2 * PI * hz * 1.0015 * t) * a; r += sin(2 * PI * hz * 0.9985 * t + k) * a
                    }
                    val g = g0 + (g1 - g0) * i / n
                    put(i, l.toFloat() * g, r.toFloat() * g)
                }
            }
        },
    )

    init { check(voices.size == Kind.entries.size) }

    companion object {
        fun loudness(pcm: ShortArray): Float { var s = 0.0; for (v in pcm) s += (v / 32768.0).pow(2); return sqrt(s / pcm.size).toFloat() }
        fun peak(pcm: ShortArray) = pcm.maxOf { abs(it.toInt()) } / 32768f
    }
}
