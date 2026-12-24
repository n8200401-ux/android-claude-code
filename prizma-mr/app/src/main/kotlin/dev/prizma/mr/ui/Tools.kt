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
            val d = maxOf(0.95f, panel.width * 0.55f / stage.viewX)
            val low = (stage.viewY * d - panel.height / 2 - 0.075f).coerceIn(0.05f, 0.40f)
            // На экране телефона боком места снизу мало: пульт уходит влево, середина остаётся сцене.
            val aside = if (!prefs.stereo && stage.viewX > stage.viewY) Math.toDegrees((kotlin.math.atan(stage.viewX) - kotlin.math.atan(panel.width * 0.52f / d)).toDouble()).toFloat() else 0f
            panel.place(dev.prizma.core.Layout.inFront(stage.head, aside, d, low))
        }
    }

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
