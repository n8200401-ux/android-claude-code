package dev.prizma.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/** Когда и куда прилетит кубик. [hand]: 0 левая, 1 правая. [lane] 0..3 слева направо, [row] 0 низ, 1 верх. */
data class Beat(val time: Float, val hand: Int, val lane: Int, val row: Int)

/** Песня, сочинённая по зерну: ноты для игры и сама музыка. Одно зерно всегда даёт одну и ту же песню. */
class Song(val title: String, private val seed: Int, val bpm: Int, private val bars: Int = 32) {
    private val beat = 60f / bpm
    val seconds = beat * 4 * bars + 2.5f

    /** [level]: 0 спокойно, 1 бодро, 2 быстро. Первые два такта пустые: человек успевает поднять руки. */
    fun map(level: Int): List<Beat> {
        val r = Random(seed * 31 + level)
        val out = ArrayList<Beat>()
        var hand = 1
        var lastLane = -1
        val chance = arrayOf(floatArrayOf(0.95f, 0f, 0.55f, 0f), floatArrayOf(1f, 0.18f, 0.9f, 0.12f), floatArrayOf(1f, 0.55f, 1f, 0.45f))[level]
        for (bar in 2 until bars) for (s in 0 until 8) {
            // Каждый восьмой такт короткая передышка.
            if (bar % 8 == 7 && s >= 4) continue
            val strong = if (s % 4 == 0) 0 else if (s % 2 == 0) 2 else 1 + (s / 2 % 2) * 2
            if (r.nextFloat() > chance[strong]) continue
            hand = 1 - hand
            var lane = if (hand == 0) r.nextInt(2) else 2 + r.nextInt(2)
            // Изредка руки перекрещиваются.
            if (level > 0 && r.nextFloat() < 0.12f) lane = 3 - lane
            if (lane == lastLane) lane = lane xor 1
            lastLane = lane
            out += Beat((bar * 4 + s * 0.5f) * beat, hand, lane, if (r.nextFloat() < 0.35f) 1 else 0)
        }
        return out
    }

    fun render(rate: Int): ShortArray {
        val n = (seconds * rate).toInt()
        val mix = FloatArray(n)
        val r = Random(seed)
        val chords = PROGRESSIONS[seed % PROGRESSIONS.size]
        val root = 45 + seed % 5

        fun shot(sec: Float, f: (Float) -> Float): FloatArray { val m = (sec * rate).toInt(); return FloatArray(m) { f(it.toFloat() / rate) * minOf(1f, (m - it) / 200f) } }
        fun add(s: FloatArray, at: Float, g: Float) { val o = (at * rate).toInt(); for (i in s.indices) { val j = o + i; if (j >= n) break; mix[j] += s[i] * g } }
        val kick = shot(0.32f) { t -> sin(TAU * (46f * t + 95f * (1 - exp(-t * 28)) / 28)) * exp(-t * 9) }
        val clap = shot(0.2f) { t -> (r.nextFloat() * 2 - 1) * (exp(-t * 26) + 0.5f * exp(-((t - 0.012f) * 260).pow(2))) * 0.6f }
        var hp = 0f
        val hat = shot(0.06f) { t -> val x = r.nextFloat() * 2 - 1; val y = x - hp; hp = x; y * exp(-t * 75) * 0.5f }

        fun hz(note: Int) = 440f * 2f.pow((note - 69) / 12f)
        val bass = HashMap<Int, FloatArray>()
        val pluck = HashMap<Int, FloatArray>()
        val pads = HashMap<Int, FloatArray>()
        fun bassOf(note: Int) = bass.getOrPut(note) { val f = hz(note); shot(beat * 0.48f) { t -> var s = 0f; for (h in 1..6) s += sin(TAU * f * h * t) / h * exp(-t * (2f + h * 2.4f)); s * 0.8f } }
        fun pluckOf(note: Int) = pluck.getOrPut(note) { val f = hz(note); shot(0.5f) { t -> (sin(TAU * f * t) + 0.35f * sin(TAU * f * 2 * t) * exp(-t * 8) + 0.18f * sin(TAU * f * 3 * t) * exp(-t * 14)) * exp(-t * 7.5f) * minOf(1f, t * 400) } }
        fun padOf(note: Int) = pads.getOrPut(note) { val f = hz(note); shot(beat * 4.2f) { t -> val e = minOf(1f, t * 3) * minOf(1f, (beat * 4.2f - t) * 4); var s = 0f; for (h in 1..4) s += (sin(TAU * f * h * 1.003f * t) + sin(TAU * f * h * 0.997f * t)) / (h * h); s * e * 0.5f } }

        val arp = IntArray(8) { r.nextInt(5) }
        for (bar in 0 until bars) {
            val at = bar * 4 * beat
            val (step, minor) = chords[bar % 4]
            val c = root + step
            val tri = intArrayOf(0, if (minor) 3 else 4, 7, 12, if (minor) 15 else 16)
            // Вступление, середина с передышкой и полный состав.
            val part = bar / 4
            val drums = bar >= 2 && bar % 8 != 7
            val full = part % 4 != 0 || bar >= 16
            for (i in 0..2) add(padOf(c + 12 + tri[i]), at, 0.10f)
            for (q in 0 until 4) {
                if (drums || q == 0) add(kick, at + q * beat, 0.85f)
                if (drums && q % 2 == 1) add(clap, at + q * beat, 0.45f)
                if (drums) { add(hat, at + (q + 0.5f) * beat, 0.35f); if (full) { add(hat, at + (q + 0.25f) * beat, 0.14f); add(hat, at + (q + 0.75f) * beat, 0.18f) } }
            }
            for (e in 0 until 8) if (bar >= 1 && (e % 2 == 1 || e == 0)) add(bassOf(c - 12 + if (e == 7) 7 else 0), at + e * beat / 2, 0.42f)
            if (full || bar < 2) for (e in 0 until 8) {
                val note = pluckOf(c + 24 + tri[(arp[e] + if (bar % 4 == 3) e else 0) % 5])
                add(note, at + e * beat / 2, 0.20f)
                add(note, at + (e / 2f + 0.75f) * beat, 0.07f)
            }
        }
        add(kick, bars * 4 * beat, 0.9f)
        for (i in 0..4) add(pluckOf(root + 24 + intArrayOf(0, 7, 12, 15, 19)[i]), bars * 4 * beat, 0.16f)
        return ShortArray(n) { (tanh(mix[it] * 0.9f) * 30000).toInt().toShort() }
    }

    companion object {
        private const val TAU = 2 * PI.toFloat()
        private val PROGRESSIONS = listOf(
            listOf(0 to true, -4 to false, 3 to false, -2 to false),
            listOf(0 to true, -2 to false, -4 to false, -5 to false),
            listOf(0 to true, 5 to true, -4 to false, -2 to false),
        )
        val ALL = listOf(Song("Неон", 3, 118), Song("Полёт", 7, 128), Song("Гроза", 14, 140))
    }
}

/** Счёт и попадания. Время считается по музыке. */
class RhythmGame(song: Song, level: Int) {
    class Note(val beat: Beat) { var state = 0; var doneAt = 0f }
    val notes = song.map(level).map(::Note)
    var score = 0; private set
    var combo = 0; private set
    var best = 0; private set
    var hits = 0; private set
    var missed = 0; private set

    /** Кубики, которые сейчас видно: от [ahead] секунд впереди до только что пролетевших. */
    fun visible(t: Float, ahead: Float) = notes.filter { it.beat.time - t < ahead && (it.state == 0 || t - it.doneAt < 0.4f) }

    /** Можно ли ударить сейчас. */
    fun ripe(n: Note, t: Float, window: Float = WINDOW) = n.state == 0 && kotlin.math.abs(n.beat.time - t) < window

    fun hit(n: Note, t: Float): Int {
        if (n.state != 0) return 0
        n.state = 1; n.doneAt = t
        hits++; combo++; best = maxOf(best, combo)
        val off = kotlin.math.abs(n.beat.time - t)
        val points = (if (off < 0.07f) 100 else if (off < 0.14f) 70 else 40) * (1 + (combo / 10).coerceAtMost(4))
        score += points
        return points
    }

    /** Отмечает пролетевшие мимо. Возвращает, сколько их стало. */
    fun pass(t: Float): Int {
        var c = 0
        for (n in notes) { if (n.beat.time > t) break; if (n.state == 0 && t - n.beat.time > WINDOW) { n.state = 2; n.doneAt = t; missed++; combo = 0; c++ } }
        return c
    }

    val grade get(): String { val k = if (notes.isEmpty()) 0f else hits.toFloat() / notes.size; return when { k > 0.97f -> "Безупречно"; k > 0.85f -> "Отлично"; k > 0.65f -> "Хорошо"; k > 0.4f -> "Неплохо"; else -> "Попробуй ещё" } }

    companion object { const val WINDOW = 0.22f }
}
