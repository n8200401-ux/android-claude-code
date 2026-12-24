package dev.prizma.mr.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.prizma.core.Layout
import dev.prizma.mr.R
import dev.prizma.mr.gl.Look
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Target
import dev.prizma.mr.scene.StarScene
import dev.prizma.sky.City
import kotlin.math.roundToInt

/** Увеличенная картинка с камеры: этикетки, вывески, шов, плата. Замирает по кнопке, чтобы спокойно прочитать. */
class LoupeWindow(desk: Desk) : AppWindow(desk, "Лупа", 1120, 700, 0.8f, dist = 1.05f) {
    @Volatile var zoom = 3f
    @Volatile var mode = 0
    @Volatile var gain = 1f
    @Volatile var frozen = false
    @Volatile var torch = false

    private val lens = object : FrameSource {
        private var target: Target? = null
        private var ready = false
        override fun latch(p: Painter): Int {
            val t = target ?: Target(panel.pxW, panel.pxH, mips = true).also { target = it }
            val camera = stage.tracker?.textureId ?: 0
            if (camera != 0 && (!frozen || !ready)) { p.loupe(t, camera, zoom, mode, gain); ready = true }
            return if (ready) t.texture else 0
        }
        override fun release() { target?.delete(); target = null }
    }
    override val source: FrameSource get() = lens

    // Картинку рисует рендер, поэтому экрана с кнопками у окна нет: он в пульте под ним.
    override fun build(ui: Ui) = View(ui.context)
    override fun open(context: android.content.Context) {}
    override fun tapped() { frozen = !frozen; tools?.refresh() }

    private var tools: LoupeTools? = null
    fun attach() { tools = desk.open(LoupeTools(desk, this), dock = Dock(this, below(0.10f, 0.35f))) }
    override fun closed() { torch = false; stage.gl { lens.release() } }

    companion object {
        fun show(desk: Desk) {
            desk.find<LoupeWindow>()?.let { desk.bring(it); return }
            val w = LoupeWindow(desk)
            val stage = desk.stage
            val wide = !stage.prefs.stereo && stage.viewX > stage.viewY
            // Лупа и пульт стоят друг под другом: вместе они должны помещаться на экран.
            val tall = w.panel.height + 0.42f
            val d = maxOf(w.dist, tall * (if (wide) 0.56f else 0.5f) / stage.viewY, w.panel.width * 0.53f / stage.viewX)
            desk.open(w, Layout.inFront(stage.head, 0f, d, if (stage.prefs.stereo) 0f else -(tall - w.panel.height) / 2, tilt = stage.tilt))
            w.attach()
        }
    }
}

class LoupeTools(desk: Desk, private val loupe: LoupeWindow) : AppWindow(desk, "Лупа: пульт", 1240, 470, 0.78f) {
    private var stop: TextView? = null
    override fun build(ui: Ui): View = with(ui) {
        val freeze = button("Замри", R.drawable.ic_freeze, primary = true) { loupe.frozen = !loupe.frozen; refresh() }
        stop = freeze.getChildAt(1) as TextView
        page(
            slider("Увеличение", 1f, 12f, loupe.zoom, { "×${String.format(java.util.Locale.ROOT, "%.1f", it).replace('.', ',')}" }) { loupe.zoom = it },
            row(chips(listOf("Цвет", "Чётко", "Белым", "Жёлтым"), loupe.mode) { loupe.mode = it }, space(), freeze, toggleButton("Фонарик") { loupe.torch = it }, gap = 10),
            row(text("Комната", 15, Skin.MUTED), chips(Look.NAMES, prefs.look) { prefs.look = it }, gap = 12), gap = 12,
        )
    }

    private fun Ui.toggleButton(label: String, block: (Boolean) -> Unit): View {
        var on = false
        lateinit var b: LinearLayout
        b = button(label) { on = !on; block(on); b.background = if (on) states(Skin.AMBER, Skin.AMBER_HOT, 16) else states(Skin.CARD, Skin.CARD_HOT, 16); (b.getChildAt(0) as TextView).setTextColor(if (on) Skin.INK else Skin.TEXT) }
        return b
    }

    fun refresh() { stop?.text = if (loupe.frozen) "Дальше" else "Замри" }
}

/** Речь вокруг превращается в крупный текст: для тех, кто плохо слышит, и для записи разговора. */
class CaptionsWindow(desk: Desk) : AppWindow(desk, "Субтитры", 1240, 640, 0.95f) {
    private val said = StringBuilder()
    private var now = ""
    private lateinit var body: TextView
    private lateinit var scroll: ScrollView
    private lateinit var start: LinearLayout
    private lateinit var hold: LinearLayout
    private var size = 26

    override fun build(ui: Ui): View = with(ui) {
        body = text("", size)
        scroll = scroll(body).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
        hold = row()
        val langs = listOf("ru-RU" to "Русский", "en-US" to "English")
        val r = page(
            scroll,
            row(
                hold, chips(langs.map { it.second }, langs.indexOfFirst { it.first == prefs.speech }.coerceAtLeast(0)) { prefs.speech = langs[it].first; if (desk.voice.active) listen() }, space(),
                button("А−") { size = (size - 4).coerceAtLeast(18); body.textSize = size.toFloat() }, button("А+") { size = (size + 4).coerceAtMost(50); body.textSize = size.toFloat() },
                button("", R.drawable.ic_trash) { said.clear(); now = ""; show() }, gap = 10,
            ), gap = 12,
        )
        control()
        show()
        r
    }

    private fun control(): Unit = with(ui) {
        hold.removeAllViews()
        start = button(if (desk.voice.active) "Стоп" else "Слушать", R.drawable.ic_mic, primary = true) { if (desk.voice.active) desk.voice.stop() else listen() }
        hold.addView(start)
    }

    private fun listen(): Unit = desk.voice.listen(once = false, partial = { now = it; show() }, state = { if (surface != null) control() }) { add(it) }

    fun add(s: String) {
        now = ""
        said.append(s.replaceFirstChar { it.uppercase() }).append(".\n")
        // Длинный разговор не должен съесть память.
        if (said.length > 6000) said.delete(0, said.length - 5000)
        show()
    }

    private fun show() {
        val t = said.toString() + now
        body.text = t.ifEmpty { "Нажми «Слушать», и речь рядом станет текстом." }
        body.setTextColor(if (t.isEmpty()) Skin.MUTED else Skin.TEXT)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    override fun closed() = desk.voice.stop()
}

/** Пульт карты неба. */
class SkyWindow(desk: Desk) : ToolWindow<StarScene>(desk, "Звёздное небо", 1120, 690, 0.66f, StarScene::class.java, { StarScene(desk.stage) }) {
    private lateinit var info: TextView
    private lateinit var north: TextView
    private var said = ""

    override fun build(ui: Ui): View = with(ui) {
        info = text("", 17, Skin.AMBER, bold = true, lines = 2).apply { minLines = 2; gravity = Gravity.CENTER_VERTICAL }
        north = text("", 13, Skin.MUTED, lines = 1)
        val names = listOf("Где я") + City.ALL.map { it.name }
        val at = if (prefs.city.startsWith("@")) 0 else names.indexOf(StarScene.home(stage).name)
        loop()
        page(
            info,
            hscroll(chips(names, at) { i -> if (i == 0) locate() else { prefs.city = names[i]; move() } }),
            row(slider("Время", -12f, 12f, 0f, { v -> if (kotlin.math.abs(v) < 0.1f) "сейчас" else "${if (v > 0) "+" else "−"}${String.format(java.util.Locale.ROOT, "%.1f", kotlin.math.abs(v)).replace('.', ',')} ч" }) { v -> act { it.hours = if (kotlin.math.abs(v) < 0.1f) 0f else v } }.weight(), slider("Довернуть", -180f, 180f, 0f, { "${it.roundToInt()}°" }) { v -> act { it.twist = -v } }.weight(), gap = 12),
            row(chips(listOf("Сквозь стены", "Комната"), 0) { i -> act { it.through = i == 0 } }, chips(listOf("Созвездия", "Только звёзды"), 0) { i -> act { it.lines = i == 0; it.names = i == 0 } }, gap = 14),
            north, gap = 11,
        )
    }

    private fun move() = act { it.city = StarScene.home(stage) }

    private fun locate() = desk.activity.locate { lat, lon -> prefs.city = String.format(java.util.Locale.ROOT, "@%.2f,%.2f", lat, lon); move(); stage.toast("Небо над этим местом", 1.6f) }

    private fun loop() {
        act { said = it.info }
        info.text = said
        north.text = if (stage.north.known) "Север найден по компасу. Если небо стоит криво, доверни его." else "Компас молчит: доверни небо, чтобы Луна совпала с настоящей."
        stage.main.postDelayed({ if (this in desk.windows) loop() }, 200)
    }
}
