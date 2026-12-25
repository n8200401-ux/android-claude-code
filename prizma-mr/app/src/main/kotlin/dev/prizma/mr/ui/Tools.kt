package dev.prizma.mr.ui

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.mr.R
import dev.prizma.mr.scene.BallScene
import dev.prizma.mr.scene.BalloonScene
import dev.prizma.mr.scene.PlanetScene
import dev.prizma.mr.scene.RulerScene
import dev.prizma.mr.scene.Scene
import dev.prizma.mr.scene.SketchScene
import dev.prizma.scene.Balloons
import dev.prizma.scene.Ruler
import kotlin.math.roundToInt

/** Небольшой пульт рядом со сценой. Закрыли пульт, убралась и сцена. */
abstract class ToolWindow<T : Scene>(desk: Desk, title: String, pxW: Int, pxH: Int, width: Float, private val scene: Class<T>, private val make: () -> T) : AppWindow(desk, title, pxW, pxH, width, dist = 1.05f) {
    override fun open(context: android.content.Context) {
        // Сцена раньше окна: пульт, пока строится, уже может к ней обратиться.
        desk.startScene(scene, make)
        super.open(context)
        // Пульт ниже взгляда: место перед глазами нужно самой сцене.
        stage.ui {
            if (this !in desk.windows) return@ui
            val side = desk.side
            // Высокий узкий пульт встаёт сбоку во весь экран, ему подниматься некуда.
            val tall = side && panel.height > panel.width
            val up = above && !prefs.stereo && !tall
            // На экране телефона пульт обязан поместиться целиком вместе с полоской под ним.
            var d = maxOf(0.95f, panel.width * 0.55f / stage.viewX, if (prefs.stereo) 0f else (panel.height / 2 + 0.09f) / stage.viewY)
            // Стол занимает середину экрана: пульт сжимается в верхний угол.
            if (up && side) d *= 1.5f
            // В очках сцена на столе прямо перед глазами, а пульт висит слева.
            if (above && prefs.stereo) { panel.place(dev.prizma.core.Layout.inFront(stage.head, 33f, 1.15f, 0.10f, tilt = stage.tilt)); return@ui }
            val low = (stage.viewY * d - panel.height / 2 - if (up) (if (side) 0.12f else 0.03f) else 0.075f).coerceIn(if (prefs.stereo) 0.05f else 0f, if (up) 1f else if (tall) 0f else 0.40f) * if (up) -1 else 1
            // На экране телефона боком места снизу мало: пульт уходит влево, середина остаётся сцене.
            val aside = if (side) Math.toDegrees((kotlin.math.atan(stage.viewX) - kotlin.math.atan(panel.width * 0.52f / d)).toDouble()).toFloat() else 0f
            panel.place(dev.prizma.core.Layout.inFront(stage.head, aside, d, low, tilt = stage.tilt))
        }
    }

    /** Сцена стоит на столе: если держать телефон прямо, пульт встаёт над ней, а не поверх. */
    protected open val above get() = false

    internal fun act(block: (T) -> Unit) = desk.withScene(scene, block)
    override fun closed() { desk.stopScene(scene) }
}

/** Цветные кружки, по [line] в ряду. */
private fun Ui.swatches(colors: IntArray, first: Int, size: Int = 50, gap: Int = 10, line: Int = 99, pick: (Int) -> Unit): View {
    var at = first
    val all = col(gap = gap)
    fun paint() {
        all.removeAllViews()
        for (part in colors.indices.chunked(line)) all.addView(row(*part.map { i ->
            FrameLayout(context).apply {
                background = box(if (i == at) Skin.TEXT else 0, 99)
                addView(View(context).apply { background = box(colors[i], 99) }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
                layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
            }.tap { at = i; pick(i); all.post { paint() } }
        }.toTypedArray(), gap = gap))
    }
    paint()
    return all
}

class BallsWindow(desk: Desk) : ToolWindow<BallScene>(desk, "Мячи", 1000, 392, 0.62f, BallScene::class.java, { BallScene(desk.stage).also { it.add(1) } }) {
    override fun build(ui: Ui): View = with(ui) {
        page(
            row(text("Мячи", 20, bold = true), text("Схвати щипком и брось", 14, Skin.MUTED).weight(), gap = 14),
            row(
                button("Баскетбольный", primary = true) { act { it.add(1) } }, button("Теннисный") { act { it.add(0) } }, button("Прыгучий") { act { it.add(2) } }, gap = 10,
            ),
            row(button("Кольцо", R.drawable.ic_ball) { act { it.hoop(!it.withHoop) } }, space(), button("Собрать", R.drawable.ic_trash) { act { it.clear() } }), gap = 12,
        )
    }
}

class BalloonsWindow(desk: Desk) : ToolWindow<BalloonScene>(desk, "Лопни шарик", 900, 300, 0.56f, BalloonScene::class.java, { BalloonScene(desk.stage).also { it.start() } }) {
    private lateinit var score: TextView
    private lateinit var time: TextView
    private var got = 0
    private var left = 60f

    override fun build(ui: Ui): View = with(ui) {
        score = text("0", 44, Skin.AMBER, bold = true)
        time = text("1:00", 22, Skin.MUTED)
        loop()
        page(
            row(score, col(time, text("Рекорд ${prefs.bestBalloons}", 14, Skin.MUTED), gap = 4).weight(), button("Заново", R.drawable.ic_reload, primary = true) { act { it.start() } }, gap = 20),
            text("Протыкай пальцем, лучом или касанием. Золотые дороже, за серию очки множатся.", 14, Skin.MUTED), gap = 12,
        )
    }

    private fun loop() {
        act { got = it.score; left = if (it.running) it.left else 0f }
        score.text = "$got"
        time.text = if (left > 0) ClockWindow.span(left.roundToInt().toLong()) else "Время вышло"
        stage.main.postDelayed({ if (this in desk.windows) loop() }, 150)
    }

    init { check(Balloons.ROUND > 0) }
}

class SketchWindow(desk: Desk) : ToolWindow<SketchScene>(desk, "Рисование", 1060, 500, 0.64f, SketchScene::class.java, { SketchScene(desk.stage) }) {
    private val colors = intArrayOf(0xFFFFFFFF.toInt(), Skin.RED, Skin.AMBER, 0xFFFFE066.toInt(), Skin.GREEN, Skin.BLUE, Skin.VIOLET, 0xFFFF8AD8.toInt())
    private val at = 4
    private lateinit var count: TextView

    private fun number() = act { s -> val t = "${s.page} из ${s.pages}"; stage.ui { count.text = t } }
    override fun second() = number()
    override fun open(context: android.content.Context) { super.open(context); number() }

    override fun build(ui: Ui): View = with(ui) {
        val dots = swatches(colors, at) { act { s -> s.color = colors[it] } }
        count = text("1 из 1", 17, bold = true)
        page(
            dots,
            row(chips(listOf("Тонко", "Средне", "Толсто"), 1) { i -> act { it.radius = floatArrayOf(0.0025f, 0.005f, 0.012f)[i] } }, space(), button("", R.drawable.ic_undo) { act { it.undo() } }, button("", R.drawable.ic_trash) { act { it.clear() } }),
            row(round(R.drawable.ic_back, 46) { act { it.turn(-1) }; number() }, count, round(R.drawable.ic_forward, 46) { act { it.turn(1) }; number() }, button("Новый", R.drawable.ic_plus) { act { it.fresh() }; number() }, text("Сомкни пальцы и веди рукой. Рисунки остаются в альбоме.", 14, Skin.MUTED).weight(), gap = 10), gap = 12,
        )
    }

}

class RulerWindow(desk: Desk) : ToolWindow<RulerScene>(desk, "Рулетка", 900, 352, 0.52f, RulerScene::class.java, { RulerScene(desk.stage) }) {
    private lateinit var last: TextView
    private var list: List<Float> = emptyList()

    override fun build(ui: Ui): View = with(ui) {
        last = text("", 30, Skin.AMBER, bold = true, lines = 1)
        loop()
        page(
            last, text(if (stage.tracker?.sixDof == true) "Нажми на начало, потом на конец. Можно протянуть, не отпуская." else "Без ARCore размеры приблизительные: телефон не чувствует расстояний.", 14, Skin.MUTED, lines = 2),
            row(button("Убрать последний", R.drawable.ic_undo) { act { it.undo() } }, button("Стереть всё", R.drawable.ic_trash) { act { it.clear() } }), gap = 12,
        )
    }

    private fun loop() {
        act { list = it.lengths }
        last.text = if (list.isEmpty()) "0 см" else list.takeLast(3).joinToString("   ") { Ruler.format(it) } + if (list.size > 1) "   всего ${Ruler.format(list.sum())}" else ""
        stage.main.postDelayed({ if (this in desk.windows) loop() }, 150)
    }
}

class PlanetsWindow(desk: Desk) : ToolWindow<PlanetScene>(desk, "Планеты", 1000, 360, 0.6f, PlanetScene::class.java, { PlanetScene(desk.stage) }) {
    override fun build(ui: Ui): View = with(ui) {
        page(
            row(text("Нажми на планету, за Солнце модель переносят", 15, Skin.MUTED).weight()),
            row(text("Сутки за секунду", 15), chips(listOf("0", "1", "20", "200"), 2) { i -> act { it.daysPerSecond = floatArrayOf(0f, 1f, 20f, 200f)[i] } }, gap = 14),
            row(text("Размер", 15), chips(listOf("На стол", "Средний", "На всю комнату"), 1) { i -> act { it.size = floatArrayOf(0.34f, 0.62f, 2.2f)[i] } }, gap = 14), gap = 12,
        )
    }
}

class PortalWindow(desk: Desk, private val place: java.io.File? = null) : ToolWindow<dev.prizma.mr.scene.PortalScene>(desk, "Портал", 1000, 300, 0.58f, dev.prizma.mr.scene.PortalScene::class.java, { dev.prizma.mr.scene.PortalScene(desk.stage) }) {
    override fun build(ui: Ui): View = with(ui) {
        val worlds = dev.prizma.mr.scene.PortalScene.World.entries
        // За дверью может быть и место с кругового снимка.
        val mine = place ?: dev.prizma.mr.scene.SphereScene.all(stage).firstOrNull()
        if (place != null) act { it.photo(place) }
        page(
            row(chips(worlds.map { if (it.ordinal == 1 && mine != null) "Планета" else it.title } + if (mine != null) listOf("Моё место") else emptyList(), if (place != null) worlds.size else 0) { i -> act { if (i < worlds.size) it.go(worlds[i]) else it.photo(mine!!) } }),
            row(button("Пройти сквозь дверь", R.drawable.ic_portal, primary = true) { act { it.pass() } }, text(if (stage.tracker?.sixDof == true) "Или войди ногами" else "", 14, Skin.MUTED).weight(), gap = 16), gap = 14,
        )
    }
}

/** Дождь, море, костёр: чтобы уснуть, сосредоточиться или заглушить соседей. */
class NatureWindow(desk: Desk) : AppWindow(desk, "Звуки природы", 1200, 980, 0.8f) {
    private lateinit var left: TextView
    private lateinit var list: LinearLayout

    override fun build(ui: Ui): View = with(ui) {
        val a = stage.ambience
        left = text("", 14, Skin.MUTED)
        list = col(gap = 10)
        fun fill() {
            list.removeAllViews()
            for (r in dev.prizma.audio.Ambient.Kind.entries.chunked(2)) list.addView(row(*r.map { k -> slider(k.title, 0f, 1f, a.level(k), { if (it < 0.02f) "выкл" else "${(it * 100).roundToInt()} %" }) { v -> a.set(k, if (v < 0.02f) 0f else v) }.weight() }.toTypedArray(), gap = 12))
        }
        fill()
        page(
            list,
            row(text("Таймер", 15), chips(listOf("Не надо", "15 мин", "30 мин", "Час"), if (until == 0L) 0 else -1) { i -> until = if (i == 0) 0 else android.os.SystemClock.elapsedRealtime() + longArrayOf(0, 15, 30, 60)[i] * 60_000 }, left.weight(), button("Тишина", R.drawable.ic_trash) { a.stop(); until = 0; fill() }, gap = 12), gap = 14,
        )
    }

    override fun second() { left.text = if (until == 0L) "" else ClockWindow.span(((until - android.os.SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)) }

    companion object {
        private var until = 0L
        fun check(desk: Desk) { if (until != 0L && android.os.SystemClock.elapsedRealtime() > until) { until = 0; desk.stage.ambience.stop() } }
    }
}

class FishWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.FishScene>(desk, "Аквариум", 900, 270, 0.5f, dev.prizma.mr.scene.FishScene::class.java, { dev.prizma.mr.scene.FishScene(desk.stage) }) {
    override fun build(ui: Ui): View = with(ui) {
        page(
            text("Щипни или коснись, и туда упадёт корм. На спокойный палец рыбы приплывают посмотреть.", 14, Skin.MUTED, lines = 2),
            row(button("Покормить", R.drawable.ic_fish, primary = true) { act { it.feed() } }, chips(listOf("Под водой", "В воздухе"), 0) { i -> act { it.water = i == 0 } }, gap = 14), gap = 12,
        )
    }
}

class HockeyWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.HockeyScene>(desk, "Аэрохоккей", 1060, 380, 0.58f, dev.prizma.mr.scene.HockeyScene::class.java, { dev.prizma.mr.scene.HockeyScene(desk.stage) }) {
    override val above get() = true

    override fun build(ui: Ui): View = with(ui) {
        val modes = if (prefs.stereo) listOf("Легко", "Средне", "Сильно") else listOf("Легко", "Средне", "Сильно", "Вдвоём")
        page(
            row(chips(modes, 1) { i -> act { it.duo = i == 3; if (i < 3) it.level = i; it.game.restart() } }),
            row(chips(listOf("Мини", "На стол", "Большой"), 1) { i -> act { it.size = floatArrayOf(0.55f, 0.9f, 1.7f)[i] } }, space(), button("Заново", R.drawable.ic_reload) { act { it.game.restart() } }, gap = 12),
            text(if (prefs.stereo) "Веди рукой над столом: бита идёт за ней." else "Веди биту пальцем. Вдвоём: каждый со своей стороны стола.", 14, Skin.MUTED), gap = 12,
        )
    }
}

class RhythmWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.RhythmScene>(desk, "Ритм", 1060, 400, 0.58f, dev.prizma.mr.scene.RhythmScene::class.java, { dev.prizma.mr.scene.RhythmScene(desk.stage) }) {
    private var song = 0
    private var level = 1
    private lateinit var body: FrameLayout
    private var playing = false

    override fun build(ui: Ui): View = with(ui) {
        body = FrameLayout(context)
        fill()
        loop()
        body
    }

    private fun fill(): Unit = with(ui) {
        body.removeAllViews()
        val songs = dev.prizma.audio.Song.ALL
        body.addView(
            if (playing) page(row(text(songs[song].title, 20, bold = true).weight(), button("Закончить", R.drawable.ic_close) { act { it.halt() } }))
            else page(
                row(chips(songs.map { "${it.title}, ${it.bpm}" }, song) { song = it }),
                row(chips(listOf("Спокойно", "Бодро", "Быстро"), level) { level = it }, space(), button("Играть", R.drawable.ic_play, primary = true) { act { it.start(dev.prizma.audio.Song.ALL[song], level) } }, gap = 12),
                text(if (prefs.stereo) "Отбивай кубики ладонями. Без рук: смотри на кубик, когда он долетит." else "Нажимай на кубики, когда они долетают до кругов.", 14, Skin.MUTED), gap = 12,
            ),
        )
    }

    private fun loop() {
        act { val p = it.state == dev.prizma.mr.scene.RhythmScene.State.PLAY; if (p != playing) { playing = p; stage.ui { if (this in desk.windows) { fill(); place() } } } }
        stage.main.postDelayed({ if (this in desk.windows) loop() }, 200)
    }

    /** Во время песни пульт опускается, чтобы не заслонять кубики. */
    private fun place() {
        val h = stage.head
        if (playing) panel.targetPose = dev.prizma.core.Layout.inFront(h, if (prefs.stereo) 0f else -30f, 1.1f, 0.62f, tilt = stage.tilt) else panel.targetPose = dev.prizma.core.Layout.inFront(h, 0f, 1.05f, minOf(0.36f, stage.viewY * 1.05f - panel.height / 2), tilt = stage.tilt)
    }

    override fun onPause() { act { it.hold(true) } }
    override fun onResume() { act { it.hold(false) } }
}

class InvasionWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.InvasionScene>(desk, "Вторжение", 1000, 340, 0.56f, dev.prizma.mr.scene.InvasionScene::class.java, { dev.prizma.mr.scene.InvasionScene(desk.stage) }) {
    private lateinit var body: FrameLayout
    private var playing = false
    private var best = prefs.invasion

    override fun build(ui: Ui): View = with(ui) {
        body = FrameLayout(context)
        fill()
        loop()
        body
    }

    private fun fill(): Unit = with(ui) {
        body.removeAllViews()
        body.addView(
            if (playing) page(row(text("Идёт бой", 20, bold = true).weight(), button("Сдаться", R.drawable.ic_flag) { act { it.halt() } }))
            else page(
                row(button("В бой", R.drawable.ic_target, primary = true) { act { it.start() } }, text(if (best > 0) "Рекорд $best" else "Дроны лезут из стен", 18, Skin.AMBER, bold = true).weight(), gap = 18),
                text(if (prefs.stereo) "Смотри на дрона или наведи руку: огонь откроется сам. Красные шары сбивай или уклоняйся." else "Наведи перекрестие на дрона, и огонь откроется сам. Или стреляй касанием. Красные шары сбивай.", 14, Skin.MUTED, lines = 3), gap = 14,
            ),
        )
    }

    private fun loop() {
        act { val p = it.playing; val b = it.record; if (p != playing || b != best) { playing = p; best = b; stage.ui { if (this in desk.windows) { fill(); place() } } } }
        stage.main.postDelayed({ if (this in desk.windows) loop() }, 200)
    }

    private fun place() {
        val h = stage.head
        panel.targetPose = if (playing) dev.prizma.core.Layout.inFront(h, if (prefs.stereo) 0f else -30f, 1.1f, 0.72f, tilt = stage.tilt) else dev.prizma.core.Layout.inFront(h, 0f, 1.05f, minOf(0.36f, stage.viewY * 1.05f - panel.height / 2), tilt = stage.tilt)
    }

    override fun onPause() { act { it.hold(true) } }
    override fun onResume() { act { it.hold(false) } }
}

class BreathWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.BreathScene>(desk, "Дыхание", 1080, 330, 0.56f, dev.prizma.mr.scene.BreathScene::class.java, { dev.prizma.mr.scene.BreathScene(desk.stage) }) {
    override fun build(ui: Ui): View = with(ui) {
        val all = dev.prizma.scene.Breath.entries
        page(
            row(chips(all.map { it.title }, 0) { i -> act { it.mode = all[i] } }),
            row(chips(listOf("1 мин", "3 мин", "5 мин", "Долго"), 1) { i -> act { it.minutes = intArrayOf(1, 3, 5, 0)[i] } }, text("Дыши вместе с цветком", 14, Skin.MUTED).weight(), gap = 16), gap = 14,
        )
    }
}

class BlocksWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.BlocksScene>(desk, "Кубики", if (narrow) 640 else 1240, if (narrow) 1040 else 560, if (narrow) 0.40f else 0.66f, dev.prizma.mr.scene.BlocksScene::class.java, { dev.prizma.mr.scene.BlocksScene(desk.stage) }) {
    private var example = 0
    override val above get() = true

    override fun build(ui: Ui): View = with(ui) {
        val sizes = dev.prizma.mr.scene.BlocksScene.Size.entries
        val names = dev.prizma.scene.Blocks.SAMPLES
        val colors = IntArray(dev.prizma.scene.Blocks.COLORS.size - 1) { dev.prizma.scene.Blocks.COLORS[it + 1] or (255 shl 24) }
        val palette = swatches(colors, 2, 40, if (narrow) 4 else 8, if (narrow) 6 else 99) { i -> act { it.color = i + 1 } }
        val tools = chips(if (narrow) listOf("+", "−", "Цвет") else listOf("Ставить", "Убирать", "Красить"), 0) { i -> act { it.tool = dev.prizma.scene.Blocks.Tool.entries[i] } }
        val where = chips(sizes.map { it.title }, 0) { i -> act { it.size = sizes[i] } }
        val shelf = chips(List(dev.prizma.mr.scene.BlocksScene.SLOTS) { "${it + 1}" }, prefs.blockSlot.coerceIn(0, 3)) { i -> act { it.open(i) } }
        val undo = button("", R.drawable.ic_undo) { act { it.undo() } }
        val boom = button("Взорвать", color = Skin.RED) { act { it.boom() } }
        val sample = button("Пример") { val n = names[example++ % names.size]; act { it.sample(n) } }
        val hint = text("Не отпуская, веди: получится ряд. Постройки сохраняются на полке.", 14, Skin.MUTED)
        if (narrow) page(palette, row(tools, space(), undo), where, shelf, row(sample, boom, gap = 8), hint, gap = 14)
        else page(palette, row(tools, space(), undo), row(where, space(), sample, boom), row(text("Полка", 15, Skin.MUTED), shelf, hint.weight(), gap = 12), gap = 12)
    }
}

class HolidayWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.HolidayScene>(desk, "Праздник", if (narrow) 800 else 1240, if (narrow) 960 else 640, if (narrow) 0.46f else 0.66f, dev.prizma.mr.scene.HolidayScene::class.java, { dev.prizma.mr.scene.HolidayScene(desk.stage) }) {
    override val above get() = true

    override fun build(ui: Ui): View = with(ui) {
        val songs = listOf<dev.prizma.audio.Melody?>(null) + dev.prizma.audio.Melody.HOLIDAY
        val where = chips(listOf("На полу", "На столе"), 0) { i -> act { it.big = i == 0 } }
        val dress = chips(dev.prizma.mr.scene.HolidayScene.Dress.entries.map { it.title }, 0) { i -> act { it.dress = dev.prizma.mr.scene.HolidayScene.Dress.entries[i] } }
        val lights = chips(listOf("Волна", "Бег", "Вспышки", "Свет"), 0) { i -> act { it.blink = i } }
        val snow = chips(listOf("Без снега", "Снежок", "Метель"), 1) { i -> act { it.snow = i } }
        val music = chips(listOf("Тихо", "Ёлочка", "Бубенцы", "Ночь"), 0) { i -> act { it.music(songs[i]) } }
        val salute = button("Салют", R.drawable.ic_spark, primary = true) { act { it.salute() } }
        val midnight = button("Полночь", R.drawable.ic_clock) { act { it.strikeMidnight() } }
        val hint = text("Открывай подарки. Нажми в пустоту: взлетит ракета.", 14, Skin.MUTED)
        if (narrow) page(row(salute, midnight, gap = 8), where, dress, lights, snow, music, hint, gap = 13)
        else page(row(where, space(), salute, midnight), row(dress, space(), snow), row(lights), row(music), hint, gap = 12)
    }
}

class PianoWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.PianoScene>(desk, "Пианино", if (narrow) 800 else 1240, if (narrow) 1060 else 700, if (narrow) 0.46f else 0.66f, dev.prizma.mr.scene.PianoScene::class.java, { dev.prizma.mr.scene.PianoScene(desk.stage) }) {
    override val above get() = true

    override fun build(ui: Ui): View = with(ui) {
        val modes = dev.prizma.mr.scene.PianoScene.Mode.entries
        val songs = dev.prizma.audio.Melody.ALL
        val short = listOf("Звёздочка", "Ёлочка", "К радости", "Бубенцы", "Тихая ночь", "К Элизе")
        val all = col(gap = 12)
        var song = 0
        var mode = 0
        // Выбрал мелодию в свободной игре: значит, хочет её разучить.
        fun fill() {
            all.removeAllViews()
            all.addView(chips(modes.map { it.title }, mode) { i -> mode = i; act { it.set(modes[i], songs[song]) } })
            for (part in songs.indices.chunked(if (narrow) 2 else 3)) all.addView(chips(part.map { short[it] }, if (mode > 0 && song in part) part.indexOf(song) else -1) { i -> song = part[i]; if (mode == 0) mode = 1; act { it.set(modes[mode], songs[song]) }; all.post { fill() } })
        }
        fill()
        val timbres = dev.prizma.audio.Timbre.entries
        val sound = chips(timbres.map { it.title }, 0) { i -> act { it.timbre(timbres[i]) } }
        val hint = text("Пальцем по столу, щипком или касанием. В учёбе нота ждёт тебя.", 14, Skin.MUTED)
        page(all, sound, chips(listOf("До ре ми", "Без подписей"), 0) { i -> act { it.names = i == 0 } }, hint, gap = 12)
    }
}

class CarWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.CarScene>(desk, "Машинка", if (narrow) 700 else 1240, if (narrow) 800 else 420, if (narrow) 0.36f else 0.66f, dev.prizma.mr.scene.CarScene::class.java, { dev.prizma.mr.scene.CarScene(desk.stage) }) {
    override val above get() = true

    override fun build(ui: Ui): View = with(ui) {
        val colors = dev.prizma.mr.scene.CarScene.COLORS
        val go = button("Заезд на время", R.drawable.ic_flag, primary = true) { act { it.go() } }
        val free = button("Кататься") { act { it.stopRace() } }
        val where = chips(listOf("На столе", "На полу"), 0) { i -> act { it.big = i == 1 } }
        val paint = swatches(colors, 0, if (narrow) 36 else 40, if (narrow) 6 else 8) { i -> act { it.color = colors[i] } }
        val hint = text("Покажи, куда ехать: пальцем, щипком или взглядом. Слушается и джойстика.", 14, Skin.MUTED)
        if (narrow) page(row(go, free, gap = 8), where, paint, hint, gap = 16)
        else page(row(go, free, space(), where), row(paint, space(), text("Рекорд: ${prefs.carBest}", 16, Skin.MUTED)), hint, gap = 14)
    }
}

class PetWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.PetScene>(desk, "Питомец", if (narrow) 800 else 1240, if (narrow) 1000 else 610, if (narrow) 0.46f else 0.70f, dev.prizma.mr.scene.PetScene::class.java, { dev.prizma.mr.scene.PetScene(desk.stage) }) {
    override val above get() = true
    private lateinit var bars: List<Pair<View, View>>
    private lateinit var mood: android.widget.TextView

    override fun build(ui: Ui): View = with(ui) {
        val saved = prefs.pet.split('|')
        val coats = dev.prizma.scene.Coat.entries
        val made = listOf(Skin.AMBER, Skin.RED, Skin.BLUE).map { c ->
            val fill = View(context).apply { background = box(c, 6); pivotX = 0f }
            val back = android.widget.FrameLayout(context).apply { background = box(Skin.CARD, 6); clipToOutline = true; addView(fill, android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH)) }
            fill to back
        }
        bars = made.map { (f, b) -> f to b }
        val meters = row(*listOf("Сытость", "Радость", "Бодрость").mapIndexed { i, s -> col(text(s, 13, Skin.MUTED), made[i].second.apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, dp(10)) }, gap = 6).weight() }.toTypedArray(), gap = 14)
        val feed = button("Покормить", primary = true) { act { it.feed() } }
        val toss = button("Мячик", R.drawable.ic_ball) { act { it.toss() } }
        val call = button("Ко мне") { act { it.call() } }
        val sleep = button("Спать") { act { it.sleep() } }
        val coat = chips(coats.map { it.title }.let { if (narrow) it.take(3) else it }, coats.indexOfFirst { it.name == saved[0] }.let { if (saved.size < 7) 0 else it }) { i -> act { it.dress(coats[i]) } }
        val more = if (narrow) chips(coats.drop(3).map { it.title }, coats.indexOfFirst { it.name == saved[0] } - 3) { i -> act { it.dress(coats[i + 3]) } } else null
        val age = chips(listOf("Кот", "Котёнок"), if (saved.getOrNull(1) == "1") 1 else 0) { i -> act { it.kitten = i == 1 } }
        val named = Field(this, this@PetWindow, "Имя", saved.getOrNull(6).orEmpty(), 14) { }.apply { changed = { n -> act { it.name = n.trim() }; mood.text = called(n.trim()) }; layoutParams = LinearLayout.LayoutParams(dp(190), dp(48)) }
        mood = text(called(saved.getOrNull(6).orEmpty()), 20, bold = true, lines = 1)
        val hint = text("Погладь рукой или лучом. Посвети на пол, и кот погонится за точкой.", 14, Skin.MUTED)
        if (narrow) page(row(mood.weight(), named, gap = 8), meters, row(feed, toss, gap = 8), row(call, sleep, gap = 8), coat, more!!, age, hint, gap = 13)
        else page(row(mood.weight(), named, age), meters, row(feed, toss, call, sleep), coat, hint, gap = 14)
    }

    private fun called(n: String) = n.ifEmpty { "Твой кот" }

    override fun second() = act { s ->
        val v = floatArrayOf(s.cat.food, s.cat.joy, s.cat.energy)
        stage.ui { for (i in 0..2) bars[i].first.scaleX = v[i].coerceIn(0.03f, 1f) }
    }
}

class FittingWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.FittingScene>(desk, "Примерка", if (narrow) 800 else 1240, if (narrow) 1090 else 850, if (narrow) 0.46f else 0.72f, dev.prizma.mr.scene.FittingScene::class.java, { dev.prizma.mr.scene.FittingScene(desk.stage) }) {
    override val above get() = true
    private lateinit var head: android.widget.TextView
    private lateinit var note: android.widget.TextView
    private lateinit var values: List<android.widget.TextView>
    private var seen = -1

    override fun build(ui: Ui): View = with(ui) {
        val pieces = dev.prizma.scene.Piece.entries
        head = text("", 19, bold = true, lines = 1)
        note = text("", 14, Skin.MUTED, lines = 1)
        values = List(3) { text("", 15, bold = true, lines = 1).apply { gravity = android.view.Gravity.CENTER } }
        fun size(name: String, i: Int) = row(
            round(R.drawable.ic_minus, if (narrow) 36 else 44) { step(i, -5) }, col(text(name, 12, Skin.MUTED).apply { gravity = android.view.Gravity.CENTER }, values[i], gap = 0).weight(), round(R.drawable.ic_plus, if (narrow) 36 else 44) { step(i, 5) }, gap = if (narrow) 1 else 6,
        ).weight()
        val shop = pieces.chunked(if (narrow) 3 else 5).map { l ->
            row(*(l.map { p -> text(p.title, if (narrow) 14 else 15, lines = 1).apply { gravity = android.view.Gravity.CENTER; minHeight = dp(if (narrow) 40 else 46); background = states(Skin.CARD, Skin.CARD_HOT, 14); pad(4, 6) }.tap { act { it.add(p) } }.weight() } + List((if (narrow) 3 else 5) - l.size) { space() }).toTypedArray(), gap = 7)
        }
        val paint = swatches(IntArray(dev.prizma.scene.Furniture.COLORS.size) { dev.prizma.scene.Furniture.COLORS[it] or (255 shl 24) }, -1, if (narrow) 38 else 42, if (narrow) 6 else 8, 8) { k -> act { s -> s.change { _, i -> i.color = dev.prizma.scene.Furniture.COLORS[k]; i.version++ } } }
        val turn = row(button("", R.drawable.ic_undo) { act { s -> s.change { f, i -> f.turn(i, Math.toRadians(15.0).toFloat()) } } }, button("90°") { act { s -> s.change { f, i -> f.turn(i, Math.toRadians(90.0).toFloat()) } } }, gap = 8)
        val drop = button("Убрать", color = Skin.RED) { act { s -> s.change { f, i -> f.remove(i) } } }
        val clear = button("", R.drawable.ic_trash) { act { it.clear() } }
        val marks = chips(listOf("Размеры", "Чисто"), 0) { k -> act { it.sizes = k == 0 } }
        val sizes = row(size(if (narrow) "Шир" else "Ширина", 0), size(if (narrow) "Выс" else "Высота", 1), size(if (narrow) "Глуб" else "Глубина", 2), gap = if (narrow) 6 else 16)
        if (narrow) page(row(head), *shop.toTypedArray(), sizes, paint, row(turn, space(), drop, clear, gap = 8), note, gap = 9)
        else page(row(head, space(), marks), *shop.toTypedArray(), sizes, row(paint, space(), turn, gap = 10), row(note.weight(), drop, clear, gap = 10), gap = 12)
    }

    private fun step(axis: Int, by: Int) = act { s -> s.change { f, i -> f.resize(i, if (axis == 0) by else 0, if (axis == 1) by else 0, if (axis == 2) by else 0) }; show(s) }
    override fun second() = act { show(it) }

    private fun show(s: dev.prizma.mr.scene.FittingScene) {
        val i = s.fit.chosen
        val v = i?.let { listOf(it.w, it.h, it.d) }?.map { "${(it * 100).toInt() + if (it * 100 % 1 > 0.5f) 1 else 0}" }
        val name = i?.piece?.title ?: "Выбери вещь"
        val say = when { i == null -> "Нажми на вещь: она встанет перед тобой в настоящий размер."
            s.fit.clashes(i) -> "Не помещается: стоит в другой вещи."
            i.piece == dev.prizma.scene.Piece.TV -> "Диагональ ${i.inches} дюймов. Веди по стене."
            else -> "Веди по полу. Второй палец или рука поворачивает." }
        val red = i != null && s.fit.clashes(i)
        stage.ui { head.text = name; note.text = say; note.setTextColor(if (red) Skin.RED else Skin.MUTED); for (k in 0..2) values[k].text = v?.get(k) ?: "–" }
    }
}

class PuzzleWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.PuzzleScene>(desk, "Пазл", if (narrow) 720 else 1240, if (narrow) 900 else 410, if (narrow) 0.44f else 0.66f, dev.prizma.mr.scene.PuzzleScene::class.java, { dev.prizma.mr.scene.PuzzleScene(desk.stage) }) {
    private lateinit var note: TextView
    private lateinit var sizes: android.widget.FrameLayout
    private var shown = -1
    private var warned = 0L

    override fun build(ui: Ui): View = with(ui) {
        val all = dev.prizma.mr.scene.PuzzleScene.Picture.entries.map { p -> button(p.title) { fresh { it.draw(p) } } }
        val room = button("Моя комната", R.drawable.ic_eye, primary = true) { fresh { it.room(); stage.ui { stage.toast("Снято") } } }
        val photo = button("Фото", R.drawable.ic_image) { fresh { stage.ui { pick() } } }
        val sample = chips(listOf("Образец", "Без него"), 0) { i -> act { it.sample = i == 0 } }
        note = text("", 15, Skin.MUTED, lines = 1)
        sizes = FrameLayout(context)
        if (narrow) page(room, row(photo, all[0], gap = 8), row(all[1], all[2], all[3], gap = 8), sizes, sample, note, gap = 13)
        else page(row(room, photo, space(), sizes, gap = 8), row(*all.toTypedArray(), space(), sample, gap = 8), note, gap = 14)
    }

    /** Начатый пазл не пропадает от случайного нажатия. */
    private fun fresh(block: (dev.prizma.mr.scene.PuzzleScene) -> Unit) = act { s ->
        val g = s.game
        val now = System.nanoTime()
        if (g != null && !g.done && g.bits.size - g.chunks.count { !it.set } >= 4 && now - warned > 4_000_000_000L) { warned = now; shown = -1; stage.ui { stage.toast("Этот пазл уже начат. Нажми ещё раз, чтобы начать новый") } }
        else { warned = 0; block(s) }
        show(s)
    }

    private fun pick() = desk.activity.pickFile { u ->
        if (u != null) Thread {
            val b = try {
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(desk.activity.contentResolver, u)) { d, i, _ ->
                    val k = 1600f / maxOf(i.size.width, i.size.height)
                    if (k < 1) d.setTargetSize((i.size.width * k).toInt().coerceAtLeast(1), (i.size.height * k).toInt().coerceAtLeast(1))
                    d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (e: Exception) { android.util.Log.w("Prizma", "картинка для пазла", e); null }
            if (b == null) stage.ui { stage.toast("Это не картинка") } else act { it.fresh(b) }
        }.start()
    }

    override fun second() = act { show(it) }

    private fun show(s: dev.prizma.mr.scene.PuzzleScene) {
        val g = s.game ?: return
        val say = if (g.done) "Готово за ${dev.prizma.mr.scene.PuzzleScene.span(s.time.toInt())}" else "На месте ${g.placed} из ${g.bits.size}  •  ${dev.prizma.mr.scene.PuzzleScene.span(s.time.toInt())}"
        val n = s.count
        stage.ui {
            if (!::note.isInitialized) return@ui
            note.text = say
            if (shown == n) return@ui
            shown = n
            val all = dev.prizma.scene.Jigsaw.SIZES
            sizes.removeAllViews()
            sizes.addView(ui.chips(all.map { "$it" }, all.indexOf(n)) { i -> shown = -1; fresh { it.restart(all[i]) } })
        }
    }
}

class SphereWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.SphereScene>(desk, "Сфера", if (narrow) 720 else 1240, if (narrow) 760 else 470, if (narrow) 0.44f else 0.66f, dev.prizma.mr.scene.SphereScene::class.java, { dev.prizma.mr.scene.SphereScene(desk.stage) }) {
    private lateinit var root: FrameLayout
    private lateinit var note: TextView
    private var shown: Any? = null

    override fun build(ui: Ui): View = with(ui) {
        note = text("", 15, Skin.MUTED)
        root = FrameLayout(context)
        fill(dev.prizma.mr.scene.SphereScene.State.IDLE, null)
        act { s -> s.changed = { show(s) }; show(s) }
        page(root)
    }

    private fun fill(state: dev.prizma.mr.scene.SphereScene.State, open: java.io.File?) = with(ui) {
        val all = dev.prizma.mr.scene.SphereScene.all(stage)
        val key = listOf(state, open, all.size)
        if (key == shown) return@with
        shown = key
        (note.parent as? android.view.ViewGroup)?.removeView(note)
        root.removeAllViews()
        fun line(vararg v: View) = if (narrow) col(*v, gap = 9) else row(*v, gap = 10)
        val top = when (state) {
            dev.prizma.mr.scene.SphereScene.State.SHOOT -> line(button("Хватит, собрать", primary = true) { go { it.finish() } }, button("Отмена") { go { it.cancel() } })
            dev.prizma.mr.scene.SphereScene.State.LOOK -> line(button("Выйти", R.drawable.ic_exit, primary = true) { go { it.leave() } }, button("Дверь сюда", R.drawable.ic_portal) { open?.let { f -> close(); desk.single { PortalWindow(desk, f) } } }, button("Удалить", color = Skin.RED) { open?.delete(); go { it.leave() } })
            else -> line(button("Снять", R.drawable.ic_eye, primary = true) { go { it.start() } })
        }
        val shelf = row(gap = 12)
        if (state != dev.prizma.mr.scene.SphereScene.State.SHOOT) for (f in all.take(12)) {
            val pic = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = states(Skin.CARD, Skin.CARD_HOT, 14, if (f == open) Skin.AMBER else 0); clipToOutline = true }.size(if (narrow) 150 else 190, if (narrow) 75 else 95)
            shelf.addView(pic.tap { go { it.open(f) } })
            Thread {
                val b = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 })
                stage.ui { pic.setImageBitmap(b) }
            }.start()
        }
        root.addView(col(top, hscroll(shelf), note, gap = 14))
    }

    private fun go(block: (dev.prizma.mr.scene.SphereScene) -> Unit) = act { block(it); show(it) }
    override fun second() = act { show(it) }

    private fun show(s: dev.prizma.mr.scene.SphereScene) {
        val state = s.state; val open = s.file
        val say = when (state) {
            dev.prizma.mr.scene.SphereScene.State.SHOOT -> "Осталось точек: ${s.left} из ${s.total}. Стой на месте и наводи круг на точки, поворачивайся плавно."
            dev.prizma.mr.scene.SphereScene.State.WAIT -> "Собираю снимок…"
            dev.prizma.mr.scene.SphereScene.State.LOOK -> "Ты внутри снимка. Оглянись вокруг."
            else -> "Круговой снимок места: в очках можно вернуться сюда когда угодно."
        }
        stage.ui { if (::root.isInitialized) { fill(state, open); note.text = say } }
    }
}

class ScanWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.ScanScene>(desk, "Сканер", if (narrow) 720 else 1160, if (narrow) 700 else 430, if (narrow) 0.44f else 0.64f, dev.prizma.mr.scene.ScanScene::class.java, { dev.prizma.mr.scene.ScanScene(desk.stage) }) {
    private lateinit var root: FrameLayout

    override fun build(ui: Ui): View {
        root = FrameLayout(ui.context)
        fill(null)
        act { s -> s.changed = { val f = s.found; stage.ui { fill(f) } } }
        return ui.page(root)
    }

    private fun copy(s: String, say: String) {
        val c = desk.activity.getSystemService(android.content.ClipboardManager::class.java)
        c.setPrimaryClip(android.content.ClipData.newPlainText("Призма", s))
        stage.toast(say)
    }

    private fun fill(f: dev.prizma.scan.Codes.Found?) = with(ui) {
        root.removeAllViews()
        fun line(vararg v: View) = if (narrow) col(*v, gap = 9) else row(*v, gap = 10)
        val again = button("Ещё", R.drawable.ic_reload) { act { it.forget() } }
        fun show(kind: String, what: String, vararg b: View) = col(text(kind, 15, Skin.AMBER, bold = true), text(what, 20, bold = true, lines = 4), line(*b, again), gap = 13)
        val v = when (val m = f?.let { dev.prizma.scan.Codes.meaning(it.text, it.product) }) {
            null -> col(text("Наведи камеру на QR или штрихкод", 21, bold = true), text("Держи его в середине, в вытянутой руке или чуть ближе. Обведу рамкой и покажу, что внутри. Само ничего не откроется.", 15, Skin.MUTED), gap = 12)
            is dev.prizma.scan.Codes.Meaning.Link -> show("Ссылка на ${m.host}", m.url, button("Открыть", R.drawable.ic_web, primary = true) { desk.open(BrowserWindow(desk, m.url)) }, button("Скопировать") { copy(m.url, "Адрес скопирован") })
            is dev.prizma.scan.Codes.Meaning.Wifi -> show("Сеть Wi-Fi «${m.name}»", if (m.password.isEmpty()) "Без пароля" else "Пароль: ${m.password}", button("Настройки Wi-Fi", R.drawable.ic_wifi, primary = true) {
                if (m.password.isNotEmpty()) copy(m.password, "Пароль скопирован, вставь его в настройках")
                try { desk.activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } catch (_: android.content.ActivityNotFoundException) { stage.toast("Настройки Wi-Fi не открылись") }
            })
            is dev.prizma.scan.Codes.Meaning.Chess -> show("Шахматы", "Друг зовёт за доску", button("Играть", R.drawable.ic_chess, primary = true) { close(); desk.single { ChessWindow(desk) }.join(m.code) })
            is dev.prizma.scan.Codes.Meaning.Product -> show("Штрихкод товара", m.number, button("Найти в интернете", R.drawable.ic_web, primary = true) { desk.open(BrowserWindow(desk, "https://duckduckgo.com/?q=${m.number}")) }, button("Скопировать") { copy(m.number, "Скопировано") })
            is dev.prizma.scan.Codes.Meaning.Text -> show("Текст", m.text, button("В заметки", R.drawable.ic_keyboard, primary = true) { NoteWindow.add(prefs, m.text); stage.toast("Сохранено в заметки") }, button("Скопировать") { copy(m.text, "Скопировано") })
        }
        root.addView(v)
    }
}

/** QR на белой карточке. */
fun Ui.qr(text: String, size: Int): View {
    val m = dev.prizma.scan.Codes.draw(text)
    return object : View(context) {
        private val ink = android.graphics.Paint().apply { color = 0xFF10131F.toInt() }
        override fun onDraw(g: android.graphics.Canvas) {
            g.drawColor(-1)
            // Белое поле в четыре клетки нужно, чтобы код вообще нашёлся.
            val c = width / (m.size + 8f)
            for (y in m.indices) for (x in m.indices) if (m[y][x]) g.drawRect((x + 4) * c, (y + 4) * c, (x + 5) * c + 0.5f, (y + 5) * c + 0.5f, ink)
        }
    }.size(size, size)
}

class CoasterWindow(desk: Desk, private val narrow: Boolean = desk.side) : ToolWindow<dev.prizma.mr.scene.CoasterScene>(desk, "Горки", if (narrow) 700 else 1060, if (narrow) 720 else 440, if (narrow) 0.44f else 0.58f, dev.prizma.mr.scene.CoasterScene::class.java, { dev.prizma.mr.scene.CoasterScene(desk.stage) }) {
    private lateinit var root: FrameLayout
    private var shown: Any? = null
    override val above get() = true

    override fun build(ui: Ui): View {
        root = FrameLayout(ui.context)
        fill(false, false, "Сесть")
        act { s -> s.changed = { show(s) }; show(s) }
        return ui.page(root)
    }

    private fun show(s: dev.prizma.mr.scene.CoasterScene) {
        val on = s.aboard; val going = s.going
        val say = when {
            !on -> "Шары по пути лопаются от взгляда. Рекорд: ${prefs.coasterBest}"
            going -> "Закружилась голова? Закрой глаза или нажми «Выйти»."
            else -> "Приехали."
        }
        stage.ui { if (::root.isInitialized) fill(on, going, say) }
    }

    private fun fill(on: Boolean, going: Boolean, say: String) = with(ui) {
        val key = listOf(on, going, say)
        if (key == shown) return@with
        shown = key
        root.removeAllViews()
        fun line(vararg v: View) = if (narrow) col(*v, gap = 10) else row(*v, gap = 12)
        val kinds = dev.prizma.scene.Coaster.Kind.entries
        val pick = chips(kinds.map { it.title }, prefs.coaster) { i -> act { it.load(kinds[i]) } }
        val pace = chips(listOf("Спокойно", "Как в жизни"), if (prefs.coasterCalm) 0 else 1) { i -> act { it.calm = i == 0 } }
        val top = if (!on) line(button("Сесть в вагон", R.drawable.ic_coaster, primary = true) { act { it.sit() } }, pace)
        else if (going) line(button("Выйти", R.drawable.ic_exit, primary = true) { act { it.leave() } }, pace)
        else line(button("Ещё круг", R.drawable.ic_reload, primary = true) { act { it.sit() } }, button("Выйти", R.drawable.ic_exit) { act { it.leave() } }, pace)
        root.addView(col(top, pick, text(say, 15, Skin.MUTED, lines = if (narrow) 3 else 1), gap = 14))
    }
}
