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
fun dateText(short: Boolean = false): String = SimpleDateFormat(if (short) "EE, d MMMM" else "EEEE, d MMMM", Locale("ru")).format(Date())

fun battery(c: Context): Pair<Int, Boolean> {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to false
    val n = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    return n to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
}

/** Главное меню: отсюда запускается всё. Плитки разложены по вкладкам, чтобы были крупными и быстро находились. */
class HomeWindow(desk: Desk, private val wide: Boolean = desk.side) : AppWindow(desk, "Меню", if (wide) 1680 else 1320, if (wide) 1000 else 1240, if (wide) 1.4f else 1.04f) {
    internal class App(val name: String, val icon: Int, val color: Int, val open: (Desk) -> Unit)

    private lateinit var time: TextView
    private lateinit var info: TextView
    private lateinit var grid: LinearLayout

    private fun launch(a: App) {
        prefs.recent = (listOf(a.name) + prefs.recent.split('|').filter { it != a.name }).take(RECENT).joinToString("|")
        close(); a.open(desk)
    }

    override fun build(ui: Ui): View = with(ui) {
        time = text(clockText(), 34, bold = true)
        info = text("", 14, Skin.MUTED, lines = 1)
        second()
        val d = desk
        grid = col(gap = 10) { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, dp(268)) }
        val tab = prefs.menuTab.coerceIn(TABS.indices)
        show(tab)
        val last = prefs.recent.split('|').mapNotNull { n -> APPS.values.flatten().firstOrNull { it.name == n } }.take(RECENT)
        val tabs = chips(TABS, tab) { prefs.menuTab = it; show(it) }
        val recent = last.map { a ->
            if (wide) round(a.icon) { launch(a) }.apply { (getChildAt(0) as android.widget.ImageView).setColorFilter(a.color) }
            else button("", a.icon, color = a.color) { launch(a) }.weight()
        }.toTypedArray<View>()
        val names = listOf("room" to "Комната", "dim" to "Полумрак", "cinema" to "Темнота", "space" to "Космос")
        val around = chips(names.map { it.second }, names.indexOfFirst { it.first == prefs.scene }.coerceAtLeast(0)) { prefs.scene = names[it].first }
        val here = button("Ко мне", R.drawable.ic_center) { close(); d.recenter() }
        val glasses = button(if (prefs.stereo) "Без очков" else "В очки", if (prefs.stereo) R.drawable.ic_phone else R.drawable.ic_headset) { close(); d.activity.setStereo(!prefs.stereo) }
        val clean = button("Убрать всё", R.drawable.ic_trash) { d.clear() }
        val quit = button(if (wide) "" else "Выйти", R.drawable.ic_exit, color = Skin.RED) { d.activity.finish() }
        val top = row(col(time, info, gap = 4).weight(), *(if (wide) arrayOf<View>(glasses) else emptyArray()), round(R.drawable.ic_volume_down) { d.volume(false) }, round(R.drawable.ic_volume_up) { d.volume(true) }, round(R.drawable.ic_image) { close(); d.activity.photo() }, round(R.drawable.ic_gear) { close(); d.single { SettingsWindow(d) } }, round(R.drawable.ic_help) { close(); d.single { HelpWindow(d) } }, round(R.drawable.ic_close) { close() }, gap = 10)
        if (wide) page(top, row(tabs, space(), text("Недавнее", 14, Skin.MUTED), *recent, gap = 10), grid, row(around, space(), here, clean, quit, gap = 10), gap = 12)
        else page(top, tabs, grid, row(text("Недавнее", 15, Skin.MUTED), *recent, gap = 10), row(around, space(), here, gap = 10), row(glasses, clean, space(), quit, gap = 10), gap = 13)
    }

    private fun show(tab: Int) = with(ui) {
        grid.removeAllViews()
        for (l in APPS.getValue(TABS[tab]).chunked(LINE)) grid.addView(row(*(l.map { a -> tile(a.name, a.icon, a.color, big = true) { launch(a) }.weight() } + List(LINE - l.size) { space() }).toTypedArray(), gap = 6))
    }

    companion object {
        private const val LINE = 5
        private const val RECENT = 5
        val TABS = listOf("Главное", "Игры", "Чудеса", "Полезное")
        private fun a(name: String, icon: Int, color: Int, open: (Desk) -> Unit) = App(name, icon, color, open)

        internal val APPS = mapOf(
            "Главное" to listOf(
                a("Браузер", R.drawable.ic_web, Skin.BLUE) { d -> d.open(BrowserWindow(d, "")) },
                a("YouTube", R.drawable.ic_play, Skin.RED) { d -> d.open(BrowserWindow(d, "https://m.youtube.com")) },
                a("Кино и фото", R.drawable.ic_film, Skin.VIOLET) { d -> d.single { GalleryWindow(d) } },
                a("Компьютер", R.drawable.ic_monitor, Skin.GREEN) { d -> d.computer() },
                a("Книги", R.drawable.ic_book, Skin.AMBER) { d -> d.single { ReaderWindow(d) } },
                a("Звуки", R.drawable.ic_volume_up, Skin.VIOLET) { d -> d.single { NatureWindow(d) } },
                a("Дыхание", R.drawable.ic_breath, Skin.BLUE) { d -> d.single { BreathWindow(d) } },
            ),
            "Игры" to listOf(
                a("Шахматы", R.drawable.ic_chess, Skin.AMBER) { d -> d.single { ChessWindow(d) } },
                a("Вторжение", R.drawable.ic_target, Skin.GREEN) { d -> d.single { InvasionWindow(d) } },
                a("Питомец", R.drawable.ic_cat, Skin.AMBER) { d -> d.single { PetWindow(d) } },
                a("Машинка", R.drawable.ic_car, Skin.RED) { d -> d.single { CarWindow(d) } },
                a("Горки", R.drawable.ic_coaster, Skin.GREEN) { d -> d.single { CoasterWindow(d) } },
                a("Хоккей", R.drawable.ic_hockey, Skin.BLUE) { d -> d.single { HockeyWindow(d) } },
                a("Ритм", R.drawable.ic_drum, Skin.RED) { d -> d.single { RhythmWindow(d) } },
                a("Кубики", R.drawable.ic_blocks, Skin.VIOLET) { d -> d.single { BlocksWindow(d) } },
                a("Мячи", R.drawable.ic_ball, Skin.AMBER) { d -> d.single { BallsWindow(d) } },
                a("Шарики", R.drawable.ic_balloon, Skin.RED) { d -> d.single { BalloonsWindow(d) } },
            ),
            "Чудеса" to listOf(
                a("Портал", R.drawable.ic_portal, Skin.VIOLET) { d -> d.single { PortalWindow(d) } },
                a("Сфера", R.drawable.ic_sphere, Skin.GREEN) { d -> d.single { SphereWindow(d) } },
                a("Звёзды", R.drawable.ic_sky, Skin.AMBER) { d -> d.single { SkyWindow(d) } },
                a("Планеты", R.drawable.ic_planet, Skin.RED) { d -> d.single { PlanetsWindow(d) } },
                a("Аквариум", R.drawable.ic_fish, Skin.BLUE) { d -> d.single { FishWindow(d) } },
                a("Праздник", R.drawable.ic_fir, Skin.GREEN) { d -> d.single { HolidayWindow(d) } },
                a("Пианино", R.drawable.ic_piano, Skin.AMBER) { d -> d.single { PianoWindow(d) } },
                a("Пазл", R.drawable.ic_puzzle, Skin.BLUE) { d -> d.single { PuzzleWindow(d) } },
                a("Рисование", R.drawable.ic_brush, Skin.GREEN) { d -> d.single { SketchWindow(d) } },
            ),
            "Полезное" to listOf(
                a("Погода", R.drawable.ic_rain, Skin.BLUE) { d -> d.single { WeatherWindow(d) } },
                a("Часы", R.drawable.ic_clock, Skin.GREEN) { d -> d.single { ClockWindow(d) } },
                a("Заметки", R.drawable.ic_keyboard, Skin.AMBER) { d -> d.open(NoteWindow(d)) },
                a("Примерка", R.drawable.ic_sofa, Skin.VIOLET) { d -> d.single { FittingWindow(d) } },
                a("Лупа", R.drawable.ic_zoom, Skin.BLUE) { d -> LoupeWindow.show(d) },
                a("Субтитры", R.drawable.ic_captions, Skin.RED) { d -> d.single { CaptionsWindow(d) } },
                a("Сканер", R.drawable.ic_scan, Skin.AMBER) { d -> d.single { ScanWindow(d) } },
                a("Рулетка", R.drawable.ic_ruler, Skin.GREEN) { d -> d.single { RulerWindow(d) } },
                a("Проверка", R.drawable.ic_phone, Skin.VIOLET) { d -> d.open(CheckWindow(d)) },
            ),
        )
    }

    override fun second() {
        if (!::time.isInitialized) return
        time.text = clockText()
        val (b, plug) = battery(time.context)
        info.text = "${dateText(wide)}  •  ${if (plug) "зарядка" else "заряд"} $b %"
    }
}

/** Часы, секундомер и таймер. Удобно повесить над плитой или рядом с фильмом. */
class ClockWindow(desk: Desk) : AppWindow(desk, "Часы", 900, 620, 0.6f) {
    override val memo get() = "clock" to ""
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

    // Пустые заметки не хранятся, поэтому номер считается без них.
    override val memo get() = if (all.getOrNull(at).isNullOrBlank()) null else "note" to "${all.take(at).count { it.isNotBlank() }}"
    override fun closed() = Notes.save(prefs)

    companion object {
        /** Кладёт готовый текст новой заметкой. */
        fun add(p: dev.prizma.mr.Prefs, s: String) { Notes.of(p) += s; Notes.save(p) }

        private const val DARK = 0xFF2B2410.toInt()
        private val PAPER = intArrayOf(0xFFFFE08A.toInt(), 0xFFB9F0D0.toInt(), 0xFFFFC7B8.toInt(), 0xFFC9D8FF.toInt())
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
