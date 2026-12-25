package dev.prizma.core

/**
 * Следит, успевает ли телефон разбирать служебные сообщения камеры. Они копятся в общей очереди приложения, и если её
 * переполнить, система теряет заодно и чужие сообщения: экран замирает навсегда. Поэтому при отставании камера
 * переходит на кадры по одному, а позже пробует вернуться к обычному потоку.
 *
 * Время в наносекундах. Часы снимка и сообщения могут отличаться на постоянную величину, это учтено.
 */
class Pace(private val limit: Long = 500_000_000L, private val rest: Long = 10_000_000_000L) {
    /** Кадры по одному: следующий заказывают, когда готов прошлый. */
    var slow = false; private set

    private var done = NONE
    private var usual = Long.MAX_VALUE
    private var since = 0L
    private var wait = rest

    /** Пришла картинка, снятая в [taken]. True, если пора перейти на кадры по одному. */
    fun frame(taken: Long, now: Long): Boolean {
        if (slow || done == NONE) return false
        val lag = taken - done
        if (lag < usual) usual = lag
        if (lag - usual <= limit) return false
        slow = true
        since = now
        return true
    }

    /** Разобрано сообщение о кадре, снятом в [taken]. True, если можно вернуться к обычному потоку. */
    fun done(taken: Long, now: Long): Boolean {
        if (done == NONE || taken > done) done = taken
        if (!slow || now - since < wait) return false
        slow = false
        // Каждая новая попытка реже прошлой: слабый телефон не должен дёргаться туда-сюда.
        wait = minOf(wait * 3, rest * 60)
        return true
    }

    private companion object { const val NONE = Long.MIN_VALUE }
}
