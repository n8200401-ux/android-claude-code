package dev.prizma.scene

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos

/** Дыхание по счёту: вдох, пауза, выдох, пауза. Длины в секундах. */
enum class Breath(val title: String, private val inhale: Float, private val hold: Float, private val exhale: Float, private val rest: Float) {
    CALM("Спокойное 5–5", 5f, 0f, 5f, 0f), SQUARE("Квадрат 4–4–4–4", 4f, 4f, 4f, 4f), SLEEP("Для сна 4–7–8", 4f, 7f, 8f, 0f);

    /** [open] 0 выдохнул, 1 вдохнул. [left] сколько секунд осталось делать [what]. */
    class Moment(val what: String, val open: Float, val left: Int, val step: Int)

    val cycle get() = inhale + hold + exhale + rest

    fun at(time: Float): Moment {
        var t = time % cycle
        fun soft(k: Float) = (1 - cos(k * PI.toFloat())) / 2
        if (t < inhale) return Moment("Вдох", soft(t / inhale), ceil(inhale - t).toInt(), 0)
        t -= inhale
        if (t < hold) return Moment("Задержи", 1f, ceil(hold - t).toInt(), 1)
        t -= hold
        if (t < exhale) return Moment("Выдох", 1 - soft(t / exhale), ceil(exhale - t).toInt(), 2)
        t -= exhale
        return Moment("Пауза", 0f, ceil(rest - t).toInt(), 3)
    }
}
