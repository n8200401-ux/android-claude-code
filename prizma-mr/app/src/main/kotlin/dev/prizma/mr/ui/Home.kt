package dev.prizma.mr.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.os.BatteryManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.mr.R
import dev.prizma.mr.Sounds
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun clockText(): String = SimpleDateFormat("HH:mm", Locale("ru")).format(Date())
fun dateText(): String = SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(Date())

fun battery(c: Context): Pair<Int, Boolean> {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to false
    val n = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    return n to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
}

/** Главное меню: отсюда запускается всё. */
class HomeWindow(desk: Desk, private val line: Int = if (desk.side) 10 else 7) : AppWindow(desk, "Меню", if (line > 7) 1920 else 1400, if (line > 7) 1130 else 1390, if (line > 7) 1.4f else 1.04f) {
    private lateinit var time: TextView
    private lateinit var info: TextView

    override fun build(ui: Ui): View = with(ui) {
        time = text(clockText(), 34, bold = true)
        info = text("", 14, Skin.MUTED)
        second()
        val d = desk
        fun go(block: () -> Unit): () -> Unit = { close(); block() }
        fun t(name: String, icon: Int, color: Int, make: () -> Unit) = tile(name, icon, color, go(make)).weight()
        // Каждый день, игры, чудеса, инструменты.
        val tiles = listOf(
            t("Браузер", R.drawable.ic_web, Skin.BLUE) { d.open(BrowserWindow(d, "")) },
            t("YouTube", R.drawable.ic_play, Skin.RED) { d.open(BrowserWindow(d, "https://m.youtube.com")) },
            t("Кино и фото", R.drawable.ic_film, Skin.VIOLET) { d.single { GalleryWindow(d) } },
            t("Компьютер", R.drawable.ic_monitor, Skin.GREEN) { d.computer() },
            t("Книги", R.drawable.ic_book, Skin.AMBER) { d.single { ReaderWindow(d) } },
            t("Погода", R.drawable.ic_rain, Skin.BLUE) { d.single { WeatherWindow(d) } },
            t("Часы", R.drawable.ic_clock, Skin.GREEN) { d.single { ClockWindow(d) } },
            t("Шахматы", R.drawable.ic_chess, Skin.AMBER) { d.single { ChessWindow(d) } },
            t("Вторжение", R.drawable.ic_target, Skin.GREEN) { d.single { InvasionWindow(d) } },
            t("Ритм", R.drawable.ic_drum, Skin.RED) { d.single { RhythmWindow(d) } },
            t("Хоккей", R.drawable.ic_hockey, Skin.BLUE) { d.single { HockeyWindow(d) } },
            t("Кубики", R.drawable.ic_blocks, Skin.VIOLET) { d.single { BlocksWindow(d) } },
            t("Машинка", R.drawable.ic_car, Skin.RED) { d.single { CarWindow(d) } },
            t("Пианино", R.drawable.ic_piano, Skin.AMBER) { d.single { PianoWindow(d) } },
            t("Праздник", R.drawable.ic_fir, Skin.GREEN) { d.single { HolidayWindow(d) } },
            t("Мячи", R.drawable.ic_ball, Skin.AMBER) { d.single { BallsWindow(d) } },
            t("Шарики", R.drawable.ic_balloon, Skin.RED) { d.single { BalloonsWindow(d) } },
            t("Портал", R.drawable.ic_portal, Skin.VIOLET) { d.single { PortalWindow(d) } },
            t("Аквариум", R.drawable.ic_fish, Skin.BLUE) { d.single { FishWindow(d) } },
            t("Звёзды", R.drawable.ic_sky, Skin.AMBER) { d.single { SkyWindow(d) } },
            t("Планеты", R.drawable.ic_planet, Skin.RED) { d.single { PlanetsWindow(d) } },
            t("Рисование", R.drawable.ic_brush, Skin.GREEN) { d.single { SketchWindow(d) } },
            t("Дыхание", R.drawable.ic_breath, Skin.BLUE) { d.single { BreathWindow(d) } },
            t("Звуки", R.drawable.ic_volume_up, Skin.VIOLET) { d.single { NatureWindow(d) } },
            t("Лупа", R.drawable.ic_zoom, Skin.BLUE) { LoupeWindow.show(d) },
            t("Субтитры", R.drawable.ic_captions, Skin.RED) { d.single { CaptionsWindow(d) } },
            t("Рулетка", R.drawable.ic_ruler, Skin.GREEN) { d.single { RulerWindow(d) } },
            t("Заметки", R.drawable.ic_keyboard, Skin.AMBER) { d.open(NoteWindow(d)) },
        )
        val grid = tiles.chunked(line).map { l -> row(*(l + List(line - l.size) { space() }).toTypedArray(), gap = 4) }
        val names = listOf("room" to "Комната", "dim" to "Полумрак", "cinema" to "Темнота", "space" to "Космос")
        page(
            row(col(time, info, gap = 4).weight(), round(R.drawable.ic_volume_down) { d.volume(false) }, round(R.drawable.ic_volume_up) { d.volume(true) }, round(R.drawable.ic_image) { close(); d.activity.photo() }, round(R.drawable.ic_gear) { close(); d.single { SettingsWindow(d) } }, round(R.drawable.ic_help) { close(); d.single { HelpWindow(d) } }, round(R.drawable.ic_close) { close() }, gap = 10),
            *grid.toTypedArray(),
            row(
                text("Вокруг", 15, Skin.MUTED), chips(names.map { it.second }, names.indexOfFirst { it.first == prefs.scene }.coerceAtLeast(0)) { prefs.scene = names[it].first },
                space(), button("Ко мне", R.drawable.ic_center) { close(); d.recenter() }, gap = 10,
            ),
            row(
                button(if (prefs.stereo) "Без очков" else "В очки", if (prefs.stereo) R.drawable.ic_phone else R.drawable.ic_headset) { close(); d.activity.setStereo(!prefs.stereo) },
                button("Убрать всё", R.drawable.ic_trash) { d.clear() },
                space(), button("Выйти", R.drawable.ic_exit, color = Skin.RED) { d.activity.finish() }, gap = 10,
            ),
            gap = 12,
        )
    }

    override fun second() {
        if (!::time.isInitialized) return
        time.text = clockText()
        val (b, plug) = battery(time.context)
        info.text = "${dateText()}  •  заряд $b %${if (plug) ", заряжается" else ""}"
    }
}

/** Часы, секундомер и таймер. Удобно повесить над плитой или рядом с фильмом. */
class ClockWindow(desk: Desk) : AppWindow(desk, "Часы", 900, 620, 0.6f) {
    private lateinit var big: TextView
    private lateinit var small: TextView
    private lateinit var body: LinearLayout
    private var tab = 0

    override fun build(ui: Ui): View = with(ui) {
        big = text("", 76, bold = true).apply { gravity = Gravity.CENTER; typeface = android.graphics.Typeface.create("sans-serif-light", 0) }
        small = text("", 18, Skin.MUTED).apply { gravity = Gravity.CENTER }
        body = row(gap = 10) { gravity = Gravity.CENTER }
        val r = page(row(chips(listOf("Часы", "Таймер", "Секундомер"), 0) { tab = it; fill() }), col(big, small, gap = 6).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }, body)
        fill()
        r
    }

    private fun fill(): Unit = with(ui) {
        body.removeAllViews()
        when (tab) {
            1 -> {
                for (m in listOf(1, 5, 10)) body.addView(button("+$m мин") { end = maxOf(end, SystemClock.elapsedRealtime()) + m * 60_000L; second() })
                body.addView(button("Сброс", color = Skin.RED) { end = 0; second() })
            }
            2 -> {
                body.addView(button(if (watch > 0) "Стоп" else "Старт", primary = true) { val now = SystemClock.elapsedRealtime(); if (watch > 0) { kept += now - watch; watch = 0 } else watch = now; fill() })
                body.addView(button("Сброс") { watch = 0; kept = 0; fill() })
            }
        }
        second()
    }

    override fun second() {
        if (!::big.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        when (tab) {
            0 -> { big.text = clockText(); small.text = dateText() }
            1 -> { val l = (end - now).coerceAtLeast(0); big.text = span((l + 500) / 1000); small.text = if (l > 0) "Сработает со звуком, даже если окно закрыть" else "Добавь время" }
            else -> { big.text = span((kept + if (watch > 0) now - watch else 0) / 1000); small.text = "" }
        }
    }

    companion object {
        private var end = 0L
        private var watch = 0L
        private var kept = 0L
        fun span(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

        /** Раз в секунду из приложения: таймер работает и без окна. */
        fun check(desk: Desk) {
            if (end == 0L || SystemClock.elapsedRealtime() < end) return
            end = 0
            repeat(3) { i -> desk.stage.main.postDelayed({ desk.stage.sounds.play(Sounds.Id.CHIME) }, i * 900L) }
            desk.stage.toast("Время вышло", 6f)
        }
    }
}

/** Листок на стену: список дел, рецепт, что угодно. Хранится между запусками, листков может быть много. */
class NoteWindow(desk: Desk, private var at: Int = -1) : AppWindow(desk, "Заметка", 720, 640, 0.46f) {
    private lateinit var body: TextView
    private lateinit var page: LinearLayout
    private lateinit var count: TextView
    private val all get() = Notes.of(prefs)

    override fun build(ui: Ui): View = with(ui) {
        if (at !in all.indices) { if (all.lastOrNull()?.isEmpty() != true) all += ""; at = all.size - 1 }
        body = text("", 21, DARK).apply { gravity = Gravity.TOP }
        count = text("", 15, DARK, bold = true)
        val target = object : TextTarget {
            override fun insert(s: String) { all[at] = all[at] + s; show(); Notes.save(prefs) }
            override fun backspace() { all[at] = all[at].dropLast(1); show(); Notes.save(prefs) }
            override fun enter() = insert("\n")
        }
        val edit = { desk.keyboard.show(target, this@NoteWindow) }
        fun small(i: Int, block: () -> Unit) = icon(i, 26, DARK).apply { setPadding(0, 0, 0, 0) }.let { v -> android.widget.FrameLayout(context).apply { background = states(0x18000000, 0x40000000, 99); addView(v, android.widget.FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)) }.tap(block) }
        page = col(
            scroll(body).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f); isFillViewport = true },
            row(
                small(R.drawable.ic_back) { turn(-1) }, count, small(R.drawable.ic_forward) { turn(1) }, space(),
                small(R.drawable.ic_trash) { all.removeAt(at); if (all.isEmpty()) all += ""; at = at.coerceAtMost(all.size - 1); Notes.save(prefs); show() },
                small(R.drawable.ic_plus) { desk.open(NoteWindow(desk)) }, gap = 12,
            ), gap = 8,
        ) { pad(24, 20) }
        page.tap(edit)
        body.tap(edit)
        show()
        page
    }

    private fun turn(d: Int) { at = (at + d + all.size) % all.size; show() }

    private fun show() {
        at = at.coerceIn(0, all.size - 1)
        page.setBackgroundColor(PAPER[at % PAPER.size])
        body.text = all[at].ifEmpty { "Нажми и напиши" }
        body.alpha = if (all[at].isEmpty()) 0.45f else 1f
        count.text = "${at + 1} из ${all.size}"
    }

    override fun closed() = Notes.save(prefs)

    private companion object {
        const val DARK = 0xFF2B2410.toInt()
        val PAPER = intArrayOf(0xFFFFE08A.toInt(), 0xFFB9F0D0.toInt(), 0xFFFFC7B8.toInt(), 0xFFC9D8FF.toInt())
    }
}

private object Notes {
    private var list: ArrayList<String>? = null
    fun of(p: dev.prizma.mr.Prefs): ArrayList<String> = list ?: ArrayList<String>().also { out ->
        try { val a = org.json.JSONArray(p.notes); for (i in 0 until a.length()) out += a.getString(i) } catch (_: org.json.JSONException) {}
        list = out
    }
    fun save(p: dev.prizma.mr.Prefs) { p.notes = org.json.JSONArray(of(p).filter { it.isNotBlank() }).toString() }
}

/** Короткая памятка с рисунками жестов. */
class HelpWindow(desk: Desk) : AppWindow(desk, "Как управлять", 1280, if (desk.stage.prefs.stereo) 1140 else 940, 1.0f) {
    override fun build(ui: Ui): View = with(ui) {
        val rows = if (prefs.stereo) listOf(
            Triple(R.drawable.ic_hand, "Наведи и щипни", "Подними руку перед камерой. Из неё выйдет луч. Сомкни большой и указательный пальцы: это нажатие. Не разжимая, веди: прокрутка."),
            Triple(R.drawable.ic_center, "Окно берут кулаком", "Наведи луч на окно, сожми кулак и неси. К себе ближе, от себя дальше. Двумя кулаками меняется размер."),
            Triple(R.drawable.ic_home, "Меню", "Поверни ладонь к лицу и щипни на полсекунды. Или нажми «громкость вниз»."),
            Triple(R.drawable.ic_eye, "Без рук", "Смотри на кнопку и нажми «громкость вверх» или кнопку пульта. В настройках есть нажатие взглядом."),
            Triple(R.drawable.ic_reload, "Всё уехало", "Держи «громкость вниз» секунду: окна вернутся к тебе."),
        ) else listOf(
            Triple(R.drawable.ic_phone, "Телефон это окно в комнату", "Веди телефоном: окна и предметы стоят на своих местах."),
            Triple(R.drawable.ic_hand, "Касание", "Нажимай и листай пальцем прямо на экране. Окно двигают за полоску снизу."),
            Triple(R.drawable.ic_center, "Два пальца", "Положи на окно два пальца: можно двигать и менять размер."),
            Triple(R.drawable.ic_headset, "В очки", "Нажми «В очки» в меню и вставь телефон в коробку. Камера должна смотреть наружу."),
        )
        page(
            title("Как управлять"),
            col(*rows.map { (i, a, b) -> row(icon(i, 34, Skin.AMBER), words(a, b).weight(), gap = 18) { background = box(Skin.CARD, 18); pad(18, 12) } }.toTypedArray(), gap = 10).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) },
            row(space(), button("Понятно", primary = true) { prefs.tutorialDone = true; close(); if (desk.home == null) desk.toggleHome() }),
        )
    }
}
