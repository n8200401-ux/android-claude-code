package dev.prizma.mr

import android.content.Context
import android.content.SharedPreferences
import dev.prizma.core.Viewer
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Настройки. Читаются из любого потока, меняются сразу. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("prizma", Context.MODE_PRIVATE)

    private inner class F(private val key: String, private val def: Float) : ReadWriteProperty<Any?, Float> {
        @Volatile private var v = sp.getFloat(key, def)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) { v = value; sp.edit().putFloat(key, value).apply(); revision++ }
    }

    private inner class B(private val key: String, private val def: Boolean) : ReadWriteProperty<Any?, Boolean> {
        @Volatile private var v = sp.getBoolean(key, def)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { v = value; sp.edit().putBoolean(key, value).apply(); revision++ }
    }

    private inner class S(private val key: String, private val def: String) : ReadWriteProperty<Any?, String> {
        @Volatile private var v = sp.getString(key, def) ?: def
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { v = value; sp.edit().putString(key, value).apply(); revision++ }
    }

    private inner class I(private val key: String, private val def: Int) : ReadWriteProperty<Any?, Int> {
        @Volatile private var v = sp.getInt(key, def)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { v = value; sp.edit().putInt(key, value).apply(); revision++ }
    }

    /** Растёт при любой правке: рендер по нему пересчитывает линзы. */
    @Volatile var revision = 0; private set

    /** true: телефон в VR-коробке, картинка на два глаза. false: телефон в руке. */
    var stereo by B("stereo", false)
    var viewerId by S("viewer", "vrbox")

    /** Поправки к выбранным очкам: множители и миллиметры. */
    var lensGap by F("lensGap", 0f)
    var lensDist by F("lensDist", 0f)
    var warpAmount by F("warp", 1f)
    var vertical by F("vertical", 0f)

    /** Расстояние между зрачками, мм. */
    var ipd by F("ipd", 63f)

    /** Увеличение картинки камеры: 1 это натуральный размер. */
    var zoom by F("zoom", 1.2f)

    /** Доводка картинки по гироскопу между кадрами камеры. */
    var steady by B("steady", true)
    var hands by B("hands", true)
    var dwell by B("dwell", false)
    var pinchEase by F("pinchEase", 1f)
    var rayPitch by F("rayPitch", 0f)
    var quality by F("quality", 1f)
    var arcore by B("arcore", true)
    var sounds by B("sounds", true)
    var showFps by B("fps", false)
    var scene by S("scene", "room")

    /** Как показывать комнату: 0 как есть, дальше фильтры [dev.prizma.mr.gl.Look]. */
    var look by I("look", 0)
    var city by S("city", "")

    /** Книжная полка с местом, где остановились, и вид страницы. */
    var books by S("books", "[]")
    var bookSize by F("bookSize", 22f)
    var paper by I("paper", 0)

    /** Напоминать про отдых после двадцати минут в очках. */
    var breaks by B("breaks", true)

    /** Постройки из кубиков, по одной на строку. */
    var blocks by S("blocks", "")
    var blockSlot by I("blockSlot", 0)

    /** Убавлять чёткость, когда телефон не успевает. */
    var smooth by B("smooth", true)

    /** Сколько запусков подряд распознавание рук на видеокарте не дожило до первых кадров. */
    var gpuTries by I("gpuTries", 0)

    /** Сбои до этого времени человек уже видел. */
    var crashSeen by S("crashSeen", "0")

    /** Питомец: окрас, рост, сытость, радость, бодрость, когда виделись, имя. */
    var pet by S("pet", "")

    /** Начатый пазл и лучшее время: "деталей:секунд". */
    var puzzle by S("puzzle", "")
    var puzzleBest by S("puzzleBest", "")

    /** Сколько звёзд собрала машинка за заезд. */
    var carBest by I("carBest", 0)

    /** Горки: трасса, спокойная езда, сколько шаров лопнуло за поездку. */
    var coaster by I("coaster", 0)
    var coasterCalm by B("coasterCalm", true)
    var coasterBest by I("coasterBest", 0)

    /** Рекорд в игре «Вторжение». */
    var invasion by I("invasion", 0)
    var playerName by S("name", "")
    /** На каком языке говорят в микрофон. */
    var speech by S("speech", "ru-RU")
    var tutorialDone by B("tutorial", false)

    var browserHome by S("home", "https://duckduckgo.com")
    /** Примерка мебели: расстановка относительно человека. */
    var fitting by S("fitting", "")
    /** Возвращать окна прошлого раза, и сами эти окна. */
    var keepWindows by B("keepWindows", true)
    var windows by S("windows", "")
    /** Меню: открытая вкладка и последние запуски. */
    var menuTab by I("menuTab", 0)
    var recent by S("recent", "Браузер|Шахматы|Питомец|Портал|Кино и фото")
    var bookmarks by S("bookmarks", "")
    var notes by S("notes", "[]")
    var textScale by I("textScale", 100)

    var boardSize by F("board", 0.42f)
    var botLevel by I("bot", 1)
    var savedGame by S("savedGame", "")
    var bestBalloons by I("bestBalloons", 0)

    val viewer: Viewer
        get() {
            val v = Viewer.byId(viewerId)
            return v.copy(
                lensGapMm = v.lensGapMm + lensGap,
                screenToLensMm = (v.screenToLensMm + lensDist).coerceAtLeast(25f),
                k1 = v.k1 * warpAmount,
                k2 = v.k2 * warpAmount,
            )
        }
}
