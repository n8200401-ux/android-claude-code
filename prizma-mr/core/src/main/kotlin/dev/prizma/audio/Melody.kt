package dev.prizma.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** Нота мелодии. Время в секундах, [midi]: 60 это «до» первой октавы. */
data class Note(val at: Float, val midi: Int, val length: Float)

/**
 * Мелодия, записанная буквами: «E5 E5:2 D#5:.5», число после двоеточия это доли, «-» пауза.
 * Все мелодии здесь народные или такие старые, что авторские права на них давно кончились.
 */
class Melody(val title: String, val bpm: Int, text: String) {
    val notes: List<Note>
    val seconds: Float

    init {
        val beat = 60f / bpm
        var at = 0f
        val out = ArrayList<Note>()
        for (w in text.split(' ', '\n').filter { it.isNotBlank() && it != "|" }) {
            val len = (w.substringAfter(':', "1").toFloatOrNull() ?: error("длина в «$w»")) * beat
            val n = w.substringBefore(':')
            if (n != "-") out += Note(at, midi(n), len)
            at += len
        }
        notes = out
        seconds = at
    }

    companion object {
        private val STEP = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)
        fun midi(n: String) = 12 * (n.last().digitToInt() + 1) + STEP.getValue(n[0]) + (if ('#' in n) 1 else if ('b' in n) -1 else 0)
        fun hz(midi: Int) = 440f * 2f.pow((midi - 69) / 12f)
        fun black(midi: Int) = midi % 12 in setOf(1, 3, 6, 8, 10)

        private const val JINGLE = "E4 E4 E4:2 | E4 E4 E4:2 | E4 G4 C4:1.5 D4:.5 | E4:4 | F4 F4 F4:1.5 F4:.5 | F4 E4 E4 E4:.5 E4:.5"
        private const val HOLY = "G4:1.5 A4:.5 G4 E4:3 G4:1.5 A4:.5 G4 E4:3"
        private const val JOY = "E4 E4 F4 G4 | G4 F4 E4 D4 | C4 C4 D4 E4"
        private const val STAR = "C4 C4 G4 G4 A4 A4 G4:2 F4 F4 E4 E4 D4 D4 C4:2"
        private const val ELISE = "E5:.5 D#5:.5 E5:.5 D#5:.5 E5:.5 B4:.5 D5:.5 C5:.5 A4 -:.5"

        val ELOCHKA = Melody(
            "В лесу родилась ёлочка", 132,
            "C4 | A4 A4 G4 A4 | F4 C4 C4 C4 | A4 A4 Bb4 G4 | C5:3 C4 | D4 D4 Bb4 Bb4 | A4 G4 F4 C4 | A4 A4 G4 A4 | F4:3 -",
        )
        val BELLS = Melody("Бубенцы", 176, "$JINGLE | E4 D4 D4 E4 | D4:2 G4:2 | $JINGLE | G4 G4 F4 D4 | C4:4 | -:2")
        val SILENT = Melody("Тихая ночь", 96, "$HOLY | D5:2 D5 B4:3 | C5:2 C5 G4:3 | A4:2 A4 C5:1.5 B4:.5 A4 | $HOLY | A4:2 A4 C5:1.5 B4:.5 A4 | $HOLY | D5:2 D5 F5:1.5 D5:.5 B4 | C5:3 E5:3 | C5 G4 E4 G4:1.5 F4:.5 D4 | C4:5 -:2")
        val ODE = Melody("Ода к радости", 120, "$JOY E4:1.5 D4:.5 D4:2 | $JOY D4:1.5 C4:.5 C4:2 | D4 D4 E4 C4 | D4 E4:.5 F4:.5 E4 C4 | D4 E4:.5 F4:.5 E4 D4 | C4 D4 G4:2 | $JOY D4:1.5 C4:.5 C4:2 | -:2")
        val TWINKLE = Melody("Звёздочка", 108, "$STAR | G4 G4 F4 F4 E4 E4 D4:2 G4 G4 F4 F4 E4 E4 D4:2 | $STAR | -:2")
        val ELISE_SONG = Melody("К Элизе", 76, "$ELISE C4:.5 E4:.5 A4:.5 B4 -:.5 E4:.5 G#4:.5 B4:.5 C5 -:.5 E4:.5 | $ELISE C4:.5 E4:.5 A4:.5 B4 -:.5 E4:.5 C5:.5 B4:.5 A4:2 | -:2")

        val HOLIDAY = listOf(ELOCHKA, BELLS, SILENT)
        val ALL = listOf(TWINKLE, ELOCHKA, ODE, BELLS, SILENT, ELISE_SONG)
    }
}

enum class Timbre(val title: String, internal val parts: FloatArray, internal val levels: FloatArray, internal val fade: FloatArray) {
    PIANO("Рояль", floatArrayOf(1f, 2.001f, 3.004f, 4.01f, 5.02f, 6.04f), floatArrayOf(0.55f, 0.28f, 0.14f, 0.09f, 0.05f, 0.03f), floatArrayOf(1.7f, 2.4f, 3.4f, 5f, 7f, 9f)),
    BOX("Шкатулка", floatArrayOf(1f, 3.01f, 6.2f, 9.4f), floatArrayOf(0.55f, 0.16f, 0.10f, 0.05f), floatArrayOf(2.4f, 5f, 9f, 16f)),
    MARIMBA("Маримба", floatArrayOf(1f, 3.99f, 9.2f), floatArrayOf(0.8f, 0.22f, 0.08f), floatArrayOf(6f, 16f, 40f)),
    ORGAN("Орган", floatArrayOf(0.5f, 1f, 2f, 3f, 4f), floatArrayOf(0.22f, 0.35f, 0.22f, 0.10f, 0.08f), floatArrayOf(0.9f, 0.9f, 0.9f, 0.9f, 0.9f)),
}

/**
 * Живой инструмент: много нот сразу и никаких записей. Каждый призвук это затухающий маятник,
 * поэтому нота стоит двух умножений на точку звука, а не синуса.
 */
class Voices(private val rate: Int, private val limit: Int = 20) {
    private class Voice(val midi: Int, val n: Int) {
        val a = FloatArray(n); val b = FloatArray(n); val y1 = FloatArray(n); val y2 = FloatArray(n)
        var age = 0
        /** Клавишу отпустили: громкость быстро уходит. */
        var cut = 0f
        var gain = 1f
        var left = 0
    }

    private val voices = ArrayList<Voice>()
    val active: Int get() = synchronized(voices) { voices.size }
    val silent get() = active == 0

    fun strike(midi: Int, volume: Float = 1f, timbre: Timbre = Timbre.PIANO) {
        val f = Melody.hz(midi)
        val n = timbre.parts.indices.count { f * timbre.parts[it] < rate * 0.45f }
        val v = Voice(midi, n)
        // Высокие ноты у настоящих струн глохнут быстрее.
        val quick = 0.6f + 0.4f * f / 440f
        var long = 0f
        for (i in 0 until n) {
            val w = 2 * PI.toFloat() * f * timbre.parts[i] / rate
            val d = timbre.fade[i] * quick
            val r = exp(-d / rate)
            v.a[i] = 2 * r * cos(w); v.b[i] = -r * r
            // Старт с нуля: y[-1] подобран так, чтобы дальше шёл синус нужной силы.
            v.y1[i] = 0f; v.y2[i] = -timbre.levels[i] * volume * sin(w) / (r * r)
            long = maxOf(long, ln(1000f) / d)
        }
        v.left = (long * rate).toInt()
        synchronized(voices) {
            for (o in voices) if (o.midi == midi && o.cut == 0f) o.cut = 1f / (0.03f * rate)
            voices += v
            while (voices.size > limit) voices.removeAt(0)
        }
    }

    /** Клавишу отпустили. */
    fun damp(midi: Int, seconds: Float = 0.18f) = synchronized(voices) { for (v in voices) if (v.midi == midi && v.cut == 0f) v.cut = 1f / (seconds * rate) }

    fun fill(out: ShortArray, size: Int = out.size) {
        val mix = FloatArray(size)
        synchronized(voices) {
            val it = voices.iterator()
            while (it.hasNext()) {
                val v = it.next()
                val attack = 0.002f * rate
                for (i in 0 until size) {
                    var s = 0f
                    for (p in 0 until v.n) { val y = v.a[p] * v.y1[p] + v.b[p] * v.y2[p]; v.y2[p] = v.y1[p]; v.y1[p] = y; s += y }
                    if (v.cut > 0f) v.gain = maxOf(0f, v.gain - v.cut)
                    mix[i] += s * v.gain * minOf(1f, (v.age + i) / attack)
                }
                v.age += size
                if (v.age > v.left || v.gain <= 0f) it.remove()
            }
        }
        for (i in 0 until size) out[i] = (tanh(mix[i] * 0.55f) * 32000).toInt().toShort()
    }
}
