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
        super.open(context)
        desk.startScene(scene, make)
        // Пульт ниже взгляда: место перед глазами нужно самой сцене.
        stage.ui {
            if (this !in desk.windows) return@ui
            // На экране телефона пульт обязан поместиться целиком вместе с полоской под ним.
            val d = maxOf(0.95f, panel.width * 0.55f / stage.viewX, if (prefs.stereo) 0f else (panel.height / 2 + 0.09f) / stage.viewY)
            val low = (stage.viewY * d - panel.height / 2 - 0.075f).coerceIn(if (prefs.stereo) 0.05f else 0f, 0.40f) * if (above && !prefs.stereo && stage.viewY > stage.viewX) -1 else 1
            // На экране телефона боком места снизу мало: пульт уходит влево, середина остаётся сцене.
            val aside = if (!prefs.stereo && stage.viewX > stage.viewY) Math.toDegrees((kotlin.math.atan(stage.viewX) - kotlin.math.atan(panel.width * 0.52f / d)).toDouble()).toFloat() else 0f
            panel.place(dev.prizma.core.Layout.inFront(stage.head, aside, d, low, tilt = stage.tilt))
        }
    }

    /** Сцена стоит на столе: если держать телефон прямо, пульт встаёт над ней, а не поверх. */
    protected open val above get() = false

    protected fun act(block: (T) -> Unit) = desk.withScene(scene, block)
    override fun closed() { desk.stopScene(scene) }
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

class SketchWindow(desk: Desk) : ToolWindow<SketchScene>(desk, "Рисование", 1060, 430, 0.64f, SketchScene::class.java, { SketchScene(desk.stage) }) {
    private val colors = intArrayOf(0xFFFFFFFF.toInt(), Skin.RED, Skin.AMBER, 0xFFFFE066.toInt(), Skin.GREEN, Skin.BLUE, Skin.VIOLET, 0xFFFF8AD8.toInt())
    private var at = 4

    override fun build(ui: Ui): View = with(ui) {
        val dots = row(gap = 10)
        fun paint() {
            dots.removeAllViews()
            for ((i, c) in colors.withIndex()) dots.addView(FrameLayout(context).apply {
                background = box(if (i == at) Skin.TEXT else 0, 99)
                addView(View(context).apply { background = box(c, 99) }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            }.tap { at = i; act { it.color = c }; post { paint() } }, LinearLayout.LayoutParams(dp(50), dp(50)))
        }
        paint()
        page(
            dots,
            row(chips(listOf("Тонко", "Средне", "Толсто"), 1) { i -> act { it.radius = floatArrayOf(0.0025f, 0.005f, 0.012f)[i] } }, space(), button("", R.drawable.ic_undo) { act { it.undo() } }, button("", R.drawable.ic_trash) { act { it.clear() } }),
            text("Сомкни пальцы и веди рукой. Без очков рисуй пальцем и ходи вокруг рисунка.", 14, Skin.MUTED), gap = 12,
        )
    }

    private fun post(b: () -> Unit) = stage.ui(b)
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

class PortalWindow(desk: Desk) : ToolWindow<dev.prizma.mr.scene.PortalScene>(desk, "Портал", 1000, 300, 0.58f, dev.prizma.mr.scene.PortalScene::class.java, { dev.prizma.mr.scene.PortalScene(desk.stage) }) {
    override fun build(ui: Ui): View = with(ui) {
        val worlds = dev.prizma.mr.scene.PortalScene.World.entries
        page(
            row(chips(worlds.map { it.title }, 0) { i -> act { it.world = worlds[i] } }),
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
