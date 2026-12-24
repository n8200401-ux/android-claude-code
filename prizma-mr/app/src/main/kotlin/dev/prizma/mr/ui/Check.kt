package dev.prizma.mr.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.mr.Health
import dev.prizma.mr.R
import kotlin.math.roundToInt

/** «Всё ли работает»: камера, слежение, руки, плавность и нагрев прямо сейчас, с советом, что поправить. */
class CheckWindow(desk: Desk) : AppWindow(desk, "Проверка телефона", 1180, 1000, 0.92f) {
    /** Состояние: 2 хорошо, 1 терпимо, 0 плохо. */
    private class Item(val title: String, val probe: () -> Triple<Int, String, String>)
    private class Line(val item: Item, val mark: View, val value: TextView, val hint: TextView)

    private var lines = emptyList<Line>()
    private val sensors get() = desk.activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val items = listOf(
        Item("Камера") {
            val n = stage.cameraFps.roundToInt()
            Triple(if (n >= 23) 2 else if (n >= 12) 1 else 0, "$n кадров в секунду", if (n >= 23) "" else if (n >= 1) "Мало света или телефон не успевает. Включи лампу, закрой лишние окна" else "Камера не отвечает. Закрой другие приложения с камерой")
        },
        Item("Слежение") {
            val t = stage.tracker
            if (t?.sixDof == true) Triple(if (t.hint == null) 2 else 1, if (t.surfaces.isEmpty()) "Чувствует шаги, ищет стол и пол" else "Чувствует шаги, поверхностей: ${t.surfaces.size}", t.hint.orEmpty())
            else Triple(1, "Только повороты головы", "Поставь «Сервисы Google Play для AR», если телефон их поддерживает")
        },
        Item("Гироскоп") {
            if (sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) Triple(2, "Есть", "") else Triple(0, "Нет", "Без него окна будут плыть и дёргаться")
        },
        Item("Руки") {
            val e = stage.hands; val ms = e?.costMs?.roundToInt() ?: 0
            when {
                !prefs.hands -> Triple(1, "Выключены в настройках", "")
                e == null || e.failed -> Triple(0, "Не запустились", "Управляй взглядом и кнопкой громкости")
                else -> Triple(if (ms <= 60) 2 else 1, "${if (stage.handCount == 0) "Подними руку перед камерой" else if (stage.handCount == 1) "Вижу руку" else "Вижу обе руки"}, $ms мс", if (ms <= 60) "" else "Телефон считает руки медленно, луч будет чуть отставать")
            }
        },
        Item("Плавность") {
            val n = stage.fps.roundToInt(); val s = stage.governor.scale
            Triple(if (n >= 50) 2 else if (n >= 28) 1 else 0, "$n кадров в секунду" + if (s < 0.99f) ", чёткость ${(s * 100).roundToInt()} %" else "", if (n >= 50) "" else "Закрой лишние окна или убавь «Чёткость» в настройках")
        },
        Item("Нагрев") {
            when (val h = Health.heat(desk.activity)) {
                -1 -> Triple(2, "Телефон не сообщает", "")
                0, 1 -> Triple(2, if (h == 0) "Прохладный" else "Тёплый", "")
                2 -> Triple(1, "Горячий", "Сними чехол, убавь яркость")
                else -> Triple(0, "Очень горячий", "Сделай перерыв: телефону пора остыть")
            }
        },
        Item("Экран") {
            val mm = stage.screenMm
            Triple(if (mm in 105f..165f) 2 else 1, "${mm.roundToInt()} мм в ширину, ${stage.refresh.roundToInt()} Гц", if (mm < 105f) "Маловат для коробки: по краям будет темно" else if (mm > 165f) "Великоват: может не влезть в коробку" else "")
        },
    )

    override fun build(ui: Ui): View = with(ui) {
        lines = items.map { Line(it, View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)) }, text("", 16), text("", 13, Skin.MUTED).apply { visibility = View.GONE }) }
        val rows = lines.map { l -> row(l.mark, text(l.item.title, 16, Skin.MUTED).apply { layoutParams = LinearLayout.LayoutParams(dp(120), Ui.WRAP) }, col(l.value, l.hint, gap = 2).weight(), gap = 14) }
        val r = page(
            title("Проверка телефона"),
            scroll(col(*rows.toTypedArray(), gap = 13)).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) },
            row(text("Что-то не так? Отправь отчёт тому, кто может помочь.", 14, Skin.MUTED).weight(), button("Отправить отчёт", R.drawable.ic_export, primary = true) { send() }),
        )
        refresh()
        r
    }

    private fun refresh() = with(ui) {
        for (l in lines) {
            val (state, value, hint) = l.item.probe()
            l.mark.background = box(when (state) { 2 -> Skin.GREEN; 1 -> Skin.AMBER; else -> Skin.RED }, 9)
            if (l.value.text.toString() != value) l.value.text = value
            if (l.hint.text.toString() != hint) { l.hint.text = hint; l.hint.visibility = if (hint.isEmpty()) View.GONE else View.VISIBLE }
        }
    }

    override fun second() = refresh()

    /** Тот же список, что на экране, но текстом. */
    fun summary() = items.joinToString("\n") { i -> i.probe().let { (s, v, _) -> "${"✗~✓"[s]} ${i.title}: $v" } }

    private fun send() {
        val now = "Коробка: ${prefs.viewerId}, ${if (prefs.stereo) "в очках" else "без очков"}\n" + summary()
        val a = desk.activity
        if (prefs.stereo) stage.toast("Достань телефон: отчёт откроется на экране", 3f)
        Thread { val t = Health.report(a, now); stage.ui { try { Health.share(a, t) } catch (_: android.content.ActivityNotFoundException) { stage.toast("Некуда отправить") } } }.start()
    }
}
