package dev.prizma.mr.ui

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.prizma.core.Viewer
import dev.prizma.mr.BuildConfig
import dev.prizma.mr.R
import kotlin.math.roundToInt

/** Настройки. Всё меняется сразу, поэтому линзы можно подогнать, не снимая очков. */
class SettingsWindow(desk: Desk, private var tab: Int = 0) : AppWindow(desk, "Настройки", 1280, 900, 1.0f) {
    private lateinit var body: FrameLayout
    private var licenses = false

    override fun build(ui: Ui): View = with(ui) {
        body = FrameLayout(context).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
        val r = page(row(chips(listOf("Очки", "Картинка", "Управление", "Прочее"), tab) { tab = it; fill() }), body)
        fill()
        r
    }

    private fun mm(v: Float) = "${if (v > 0) "+" else ""}${String.format(java.util.Locale.ROOT, "%.1f", v).replace('.', ',')} мм"
    private fun pct(v: Float) = "${(v * 100).roundToInt()} %"

    private fun fill(): Unit = with(ui) {
        val list: List<View> = when (tab) {
            0 -> listOf(
                text("Выбери коробку, потом подгони ползунками: прямые линии должны стать прямыми, а картинки глаз слиться в одну.", 14, Skin.MUTED),
                *Viewer.PRESETS.chunked(4).map { r ->
                    val at = r.indexOfFirst { it.id == prefs.viewerId }
                    chips(r.map { it.title }, at) { i -> prefs.viewerId = r[i].id; prefs.lensGap = 0f; prefs.lensDist = 0f; prefs.warpAmount = 1f; body.post(::fill) }
                }.toTypedArray(),
                slider("Между зрачками", 54f, 74f, prefs.ipd, { "${it.roundToInt()} мм" }) { prefs.ipd = it },
                slider("Между линзами", -8f, 8f, prefs.lensGap, ::mm) { prefs.lensGap = it },
                slider("От экрана до линз", -10f, 15f, prefs.lensDist, ::mm) { prefs.lensDist = it },
                slider("Сила искажения", 0f, 2f, prefs.warpAmount, ::pct) { prefs.warpAmount = it },
                slider("Выше или ниже", -12f, 12f, prefs.vertical, ::mm) { prefs.vertical = it },
            )
            1 -> listOf(
                slider("Увеличение камеры в очках", 0.8f, 1.8f, prefs.zoom, ::pct) { prefs.zoom = it },
                text("100 % это настоящий размер, но у камеры обзор уже, чем у глаз. Чем больше число, тем меньше тёмные края.", 14, Skin.MUTED),
                slider("Чёткость", 0.5f, 1.4f, prefs.quality, ::pct, done = { prefs.quality = it }) {},
                toggle("Беречь плавность", "Если телефон не успевает или греется, чёткость ненадолго убавится сама", prefs.smooth) { prefs.smooth = it },
                toggle("Доводка по гироскопу", "Картинка успевает за головой между кадрами камеры", prefs.steady) { prefs.steady = it },
                toggle("Слежение за комнатой ARCore", "Можно ходить и ставить вещи на стол. Сработает после перезапуска", prefs.arcore) { prefs.arcore = it },
                toggle("Показывать частоту кадров", "", prefs.showFps) { prefs.showFps = it },
            )
            2 -> listOf(
                toggle("Распознавать руки", "Луч и щипок. Без них телефон меньше греется", prefs.hands) { prefs.hands = it; desk.activity.useHands(it) },
                slider("Лёгкость щипка", 0.7f, 1.5f, prefs.pinchEase, ::pct) { prefs.pinchEase = it },
                slider("Наклон луча", -20f, 20f, prefs.rayPitch, { "${it.roundToInt()}°" }) { prefs.rayPitch = it },
                toggle("Нажатие взглядом", "Задержи взгляд на кнопке на секунду. Работает, когда рук не видно", prefs.dwell) { prefs.dwell = it },
                text("Громкость вверх: нажать туда, куда смотришь. Громкость вниз: меню, держать: вернуть окна. Подходят и кнопки пульта по Bluetooth.", 14, Skin.MUTED),
            )
            else -> listOf(
                toggle("Звуки", "Нажатия, фигуры, мячи", prefs.sounds) { prefs.sounds = it },
                toggle("Помнить окна", "При следующем запуске они встанут на свои места", prefs.keepWindows) { prefs.keepWindows = it },
                toggle("Напоминать об отдыхе", "После 20 минут в очках", prefs.breaks) { prefs.breaks = it },
                row(words("Имя за шахматной доской", "Его увидит соперник").weight(), Field(this, this@SettingsWindow, "Гость", prefs.playerName, 20) { prefs.playerName = it.trim(); stage.toast("Записал", 1.2f) }.apply { changed = { prefs.playerName = it.trim() }; layoutParams = LinearLayout.LayoutParams(dp(240), dp(50)) }),
                slider("Текст на сайтах", 70f, 200f, prefs.textScale.toFloat(), { "${it.roundToInt()} %" }, done = { prefs.textScale = it.roundToInt(); stage.toast("Применится к новым окнам", 1.6f) }) {},
                text("Призма MR ${BuildConfig.VERSION_NAME}\nСлежение: ${stage.tracker?.name ?: "нет"}\n${stage.hands?.status ?: "Руки выключены"}, ${stage.hands?.costMs?.roundToInt() ?: 0} мс на кадр", 14, Skin.MUTED),
                row(button("Проверка телефона", R.drawable.ic_phone) { desk.open(CheckWindow(desk)) }, button(if (licenses) "Скрыть лицензии" else "Лицензии") { licenses = !licenses; body.post(::fill) }),
                text(if (licenses) context.assets.open("licenses.txt").bufferedReader().use { it.readText() } else "", 12, Skin.MUTED),
            )
        }
        body.removeAllViews()
        body.addView(scroll(col(*list.toTypedArray(), gap = 12)))
    }
}
