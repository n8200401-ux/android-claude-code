package dev.prizma.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Что происходит за окном. */
enum class Sky(val title: String) { CLEAR("ясно"), PARTLY("облачно с прояснениями"), CLOUDY("пасмурно"), FOG("туман"), RAIN("дождь"), SLEET("дождь со снегом"), SNOW("снег"), THUNDER("гроза");

    val wet get() = this == RAIN || this == SLEET || this == THUNDER

    companion object {
        /** Коды погоды норвежской службы: «lightrainshowers_day», «heavysnowandthunder». Возвращает явление и силу 0..1. */
        fun of(code: String): Pair<Sky, Float> {
            val c = code.substringBefore('_')
            val force = if (c.startsWith("light")) 0.3f else if (c.startsWith("heavy")) 1f else 0.6f
            return when {
                "thunder" in c -> THUNDER to maxOf(0.6f, force)
                "sleet" in c -> SLEET to force
                "snow" in c -> SNOW to force
                "rain" in c -> RAIN to force
                c == "fog" -> FOG to 1f
                c == "clearsky" -> CLEAR to 0f
                c == "fair" || c == "partlycloudy" -> PARTLY to 0f
                else -> CLOUDY to 0f
            }
        }
    }
}

/** [rain] миллиметры за [span] часов вперёд. */
class Hour(val time: Instant, val temp: Float, val wind: Float, val humidity: Float, val sky: Sky, val force: Float, val night: Boolean, val rain: Float, val span: Int)
class Day(val date: LocalDate, val min: Int, val max: Int, val sky: Sky, val rain: Float)

class Forecast(val hours: List<Hour>, val zone: ZoneId) {
    fun now(at: Instant): Hour? = hours.lastOrNull { !it.time.isAfter(at) } ?: hours.firstOrNull()

    /** Следующие часы с шагом [step]. */
    fun next(at: Instant, count: Int, step: Int): List<Hour> {
        val out = ArrayList<Hour>()
        var want = at.plusSeconds(1800)
        for (h in hours) if (!h.time.isBefore(want)) { out += h; want = h.time.plusSeconds(step * 3600L - 60); if (out.size == count) break }
        return out
    }

    fun days(at: Instant): List<Day> {
        val today = at.atZone(zone).toLocalDate()
        return hours.groupBy { it.time.atZone(zone).toLocalDate() }.filter { !it.key.isBefore(today) }.toSortedMap().mapNotNull { (d, l) ->
            // Последний день прогноза бывает обрезан: по одной ночи судить нельзя.
            if (l.size < 3 && d != today) return@mapNotNull null
            val noon = l.minByOrNull { abs(it.time.atZone(zone).hour - 14) }!!
            val wet = l.filter { it.sky.wet || it.sky == Sky.SNOW }.sumOf { it.rain.toDouble() }.toFloat()
            val sky = if (noon.sky < Sky.RAIN && wet > 1.5f) l.filter { it.sky >= Sky.RAIN }.maxByOrNull { it.rain }?.sky ?: noon.sky else noon.sky
            Day(d, l.minOf { it.temp }.roundToInt(), l.maxOf { it.temp }.roundToInt(), sky, wet)
        }
    }

    /** Одна живая подсказка: что взять с собой. */
    fun advice(at: Instant): String {
        val soon = hours.filter { it.time.isAfter(at.minusSeconds(3600)) && it.time.isBefore(at.plusSeconds(12 * 3600)) }
        if (soon.isEmpty()) return ""
        val wet = soon.firstOrNull { it.sky >= Sky.RAIN && it.rain > 0.05f }
        val cold = soon.minOf { feels(it.temp, it.wind) }.roundToInt()
        val windy = soon.maxOf { it.wind }
        val when_ = wet?.let { val h = java.time.Duration.between(at, it.time).toMinutes(); if (h <= 30) "уже сейчас" else "около ${it.time.atZone(zone).hour}:00" }
        return when {
            wet != null && wet.sky == Sky.THUNDER -> "Гроза $when_. Лучше переждать дома."
            wet != null && wet.sky == Sky.SNOW -> "Снег $when_. Обувь потеплее."
            wet != null -> "${wet.sky.title.replaceFirstChar { it.uppercase() }} $when_. Возьми зонт."
            cold <= -15 -> "Ощущается как ${signed(cold)}. Закутайся."
            windy >= 11 -> "Ветер до ${windy.roundToInt()} м/с. Зонт не поможет."
            soon.maxOf { it.temp } >= 28 -> "Жарко, до ${signed(soon.maxOf { it.temp }.roundToInt())}. Возьми воду."
            else -> "Ближайшие 12 часов без осадков."
        }
    }

    companion object {
        fun signed(t: Int) = if (t > 0) "+$t°" else if (t < 0) "−${-t}°" else "0°"

        /** Как холодно на ветру. [wind] в м/с. */
        fun feels(t: Float, wind: Float): Float {
            val v = wind * 3.6f
            if (t > 10 || v < 4.8f) return t
            val k = v.pow(0.16f)
            return minOf(t, 13.12f + 0.6215f * t - 11.37f * k + 0.3965f * t * k)
        }
    }
}
