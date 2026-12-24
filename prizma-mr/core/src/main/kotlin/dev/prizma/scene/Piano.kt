package dev.prizma.scene

import dev.prizma.audio.Melody
import dev.prizma.audio.Note
import kotlin.math.floor

/** Клавиатура в две октавы от «до» до «до». Ширина белой клавиши равна 1, левый край в нуле. */
object Piano {
    const val LOW = 60
    const val HIGH = 84
    val WHITE = (LOW..HIGH).filter { !Melody.black(it) }
    val BLACK = (LOW..HIGH).filter { Melody.black(it) }
    val WIDTH = WHITE.size.toFloat()
    /** Чёрная клавиша короче: она начинается только с этой доли глубины. */
    const val BLACK_FROM = 0.40f
    const val BLACK_HALF = 0.30f
    private val NAMES = listOf("до", "до♯", "ре", "ре♯", "ми", "фа", "фа♯", "соль", "соль♯", "ля", "ля♯", "си")

    fun name(midi: Int) = NAMES[midi % 12]
    /** Середина клавиши. Чёрная стоит на границе двух белых. */
    fun x(midi: Int) = if (Melody.black(midi)) WHITE.indexOf(midi - 1) + 1f else WHITE.indexOf(midi) + 0.5f

    /** Клавиша под точкой: [x] в белых клавишах, [z] от 0 у переднего края до 1 у дальнего. */
    fun at(x: Float, z: Float): Int? {
        if (x < 0 || x >= WIDTH || z < 0 || z > 1) return null
        if (z > BLACK_FROM) BLACK.firstOrNull { kotlin.math.abs(x - x(it)) < BLACK_HALF }?.let { return it }
        return WHITE[floor(x).toInt()]
    }
}

/**
 * Разучивание мелодии: ноты едут к клавишам. В режиме учёбы время замирает на ноте и ждёт,
 * пока человек нажмёт нужную клавишу.
 */
class Lesson(val song: Melody, val listen: Boolean) {
    var time = -LEAD; private set
    private var next = 0
    var hits = 0; private set
    var mistakes = 0; private set
    var waiting = false; private set
    val done get() = next >= song.notes.size && time > song.seconds
    /** Нота, которую ждёт урок, если она уже подъехала. */
    val wanted: Note? get() = song.notes.getOrNull(next)?.takeIf { !listen && it.at - time < EARLY }
    val progress get() = next.toFloat() / song.notes.size

    /** Сыграна ли уже нота с номером [i]. */
    fun played(i: Int) = i < next

    /** Возвращает ноты, которые урок играет сам. */
    fun step(dt: Float): List<Note> {
        waiting = false
        var t = time + dt
        if (listen) {
            time = t
            val out = ArrayList<Note>()
            while (next < song.notes.size && song.notes[next].at <= t) out += song.notes[next++]
            return out
        }
        val n = song.notes.getOrNull(next)
        if (n != null && t > n.at) { t = maxOf(n.at, time); waiting = true }
        time = t
        return emptyList()
    }

    /** Человек нажал клавишу: 1 та самая, -1 не та, 0 сейчас ничего не ждут. */
    fun press(midi: Int): Int {
        val n = wanted ?: return 0
        if (n.midi != midi) { mistakes++; return -1 }
        next++; hits++
        return 1
    }

    val verdict get() = when { mistakes == 0 -> "Без единой ошибки!"; mistakes <= hits / 10 -> "Отлично! Ошибок: $mistakes"; mistakes <= hits / 3 -> "Хорошо! Ошибок: $mistakes"; else -> "Ошибок: $mistakes. Ещё разок?" }

    companion object {
        const val LEAD = 2f
        const val EARLY = 0.45f
    }
}
