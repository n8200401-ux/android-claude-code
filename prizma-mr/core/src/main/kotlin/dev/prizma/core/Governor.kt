package dev.prizma.core

/**
 * Бережёт плавность: когда телефон не успевает, чёткость падает ступенями, а когда снова успевает, возвращается.
 * Дрожащая картинка в очках укачивает сильнее, чем чуть размытая.
 */
class Governor {
    /** Множитель чёткости, от [LOW] до 1. */
    var scale = 1f; private set
    private var slow = 0f
    private var good = 0f
    private var rest = 0f
    private var before = 0f
    private var from = 1f
    private var judge = 0f
    private var ceiling = 1f
    private var raised = false

    /** Раз в кадр. [fps] сглажена, [target] это сколько кадров хочется. Возвращает true, если чёткость изменилась. */
    fun step(fps: Float, target: Float, hot: Boolean, dt: Float): Boolean {
        val old = scale
        if (hot && scale > HOT) { scale = HOT; ceiling = HOT; judge = 0f }
        if (!hot && ceiling == HOT && judge == 0f) ceiling = 1f
        if (rest > 0f) rest -= dt
        if (judge > 0f) {
            judge -= dt
            // Чёткость убавили, а быстрее не стало: значит, тормозит не она. Вернуть и больше пока не трогать.
            if (judge <= 0f && fps < before * 1.06f && fps < target * ENOUGH) { scale = from; rest = 90f }
            slow = 0f; good = 0f
            return scale != old
        }
        slow = if (fps < target * ENOUGH) slow + dt else 0f
        good = if (fps > target * 0.95f) good + dt else 0f
        if (slow > 3f && rest <= 0f && scale > LOW) {
            before = fps; from = scale; judge = 4f; slow = 0f
            // Только что прибавили, и сразу стало медленно: выше этой ступени больше не лезть.
            if (raised) ceiling = scale * STEP
            raised = false
            scale = (scale * STEP).coerceAtLeast(LOW)
        } else if (good > 25f && scale < ceiling) {
            scale = (scale / STEP).coerceAtMost(ceiling); good = 0f; raised = true
        }
        return scale != old
    }

    companion object { const val LOW = 0.55f; const val HOT = 0.7f; private const val STEP = 0.84f; private const val ENOUGH = 0.8f }
}
