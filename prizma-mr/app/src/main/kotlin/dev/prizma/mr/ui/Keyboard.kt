package dev.prizma.mr.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.mr.R

/** Куда печатает клавиатура. */
interface TextTarget {
    fun insert(s: String)
    fun backspace()
    fun enter()
    fun left() {}
    fun right() {}
}

/** Поле ввода внутри окна. Открывает нашу клавиатуру, потому что системная появилась бы вне очков. */
@SuppressLint("ViewConstructor")
class Field(private val ui: Ui, private val owner: AppWindow, hint: String, value: String, private val limit: Int = 200, private val done: (String) -> Unit) : TextView(ui.context), TextTarget {
    private var caret = value.length
    var value = value
        set(v) { field = v; caret = caret.coerceAtMost(v.length); text = v; invalidate() }
    private var editing = false
    private var blink = true
    var changed: (String) -> Unit = {}

    init {
        text = value
        setHint(hint)
        setHintTextColor(Skin.MUTED)
        setTextColor(Skin.TEXT)
        textSize = 17f
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        minHeight = ui.dp(50)
        setPadding(ui.dp(18), 0, ui.dp(18), 0)
        background = ui.states(Skin.CARD, Skin.CARD_HOT, 16)
        isClickable = true
        isSoundEffectsEnabled = false
        setOnClickListener { edit() }
    }

    fun edit() { editing = true; caret = value.length; blink = true; background = ui.box(Skin.CARD_HOT, 16, Skin.AMBER); owner.desk.keyboard.show(this, owner); tick() }

    fun stopped() { if (editing) { editing = false; background = ui.states(Skin.CARD, Skin.CARD_HOT, 16); invalidate() } }

    private fun tick() { if (editing) { blink = !blink; invalidate(); postDelayed(::tick, 480) } }

    override fun insert(s: String) {
        if (value.length + s.length > limit) return
        val at = caret
        value = value.substring(0, at) + s + value.substring(at)
        caret = at + s.length
        blink = true
        changed(value)
    }

    override fun backspace() {
        if (caret == 0) return
        val at = caret
        caret = at - 1
        value = value.removeRange(at - 1, at)
        changed(value)
    }

    override fun enter() { owner.desk.keyboard.hide(); done(value) }
    override fun left() { caret = (caret - 1).coerceAtLeast(0); blink = true; invalidate() }
    override fun right() { caret = (caret + 1).coerceAtMost(value.length); blink = true; invalidate() }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (!editing || !blink) return
        val l = layout
        val x = totalPaddingLeft - scrollX + (if (l != null && value.isNotEmpty()) l.getPrimaryHorizontal(caret.coerceAtMost(value.length)) else 0f)
        val p = android.graphics.Paint().apply { color = Skin.AMBER; strokeWidth = ui.dp(2).toFloat() }
        c.drawLine(x + scrollX, height * 0.24f, x + scrollX, height * 0.76f, p)
    }
}

/** Одна клавиатура на всех. Висит под тем окном, куда печатают. */
class KeyboardHost(private val desk: Desk) {
    private var window: KeyboardWindow? = null
    private var target: TextTarget? = null
    private var owner: AppWindow? = null
    val visible get() = window != null

    fun show(t: TextTarget, near: AppWindow) {
        if (target !== t) (target as? Field)?.stopped()
        target = t
        if (window != null && owner === near) return
        window?.let(desk::close)
        owner = near
        target = t
        if (desk.stage.prefs.stereo || near.docked != null) {
            window = desk.open(KeyboardWindow(desk) { target }, dock = AppWindow.Dock(near, AppWindow.below(0.09f, 0.5f)))
        } else {
            val was = near.panel.targetPose
            restore = { near.panel.targetPose = was }
            val k = desk.open(KeyboardWindow(desk) { target }, near.panel.pose)
            window = k
            desk.typing(near, k)
        }
    }

    /** Вернуть окно туда, где оно висело до набора текста. */
    private var restore: (() -> Unit)? = null

    fun hide() {
        (target as? Field)?.stopped()
        target = null
        owner = null
        val w = window ?: return
        window = null
        desk.voice.stop()
        restore?.invoke()
        restore = null
        desk.close(w)
    }

    fun gone(w: AppWindow) {
        if (w === window || w === owner) restore = null
        if (w === window) { window = null; owner = null; (target as? Field)?.stopped(); target = null } else if (w === owner) hide()
    }

    /** Клавиатура компьютера. Возвращает false, если печатать некуда. */
    fun remote(name: String, value: String): Boolean {
        val t = target ?: return false
        if (name == "text") t.insert(value) else when (value) { "Backspace" -> t.backspace(); "Enter" -> t.enter(); "ArrowLeft" -> t.left(); "ArrowRight" -> t.right() }
        return true
    }

    /** Настоящая клавиатура по Bluetooth печатает туда же. */
    fun hardware(e: android.view.KeyEvent): Boolean {
        val t = target ?: return false
        if (e.action != android.view.KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            android.view.KeyEvent.KEYCODE_DEL -> t.backspace()
            android.view.KeyEvent.KEYCODE_ENTER -> t.enter()
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> t.left()
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> t.right()
            else -> { val c = e.unicodeChar; if (c == 0) return false; t.insert(String(Character.toChars(c))) }
        }
        return true
    }
}

class KeyboardWindow(desk: Desk, private val target: () -> TextTarget?) : AppWindow(desk, "Клавиатура", 1500, 560, 0.86f, dpi = 280) {
    private enum class Page { RU, EN, NUM }
    private var page = last
    private var shift = false
    private lateinit var rows: LinearLayout

    override fun build(ui: Ui): View {
        rows = ui.page(gap = 8) { pad(ui, 12, 12) }
        fill()
        return rows
    }

    private fun View.pad(ui: Ui, h: Int, v: Int) = setPadding(ui.dp(h), ui.dp(v), ui.dp(h), ui.dp(v))

    private fun fill() {
        rows.removeAllViews()
        val set = when (page) {
            Page.RU -> listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё")
            Page.EN -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            Page.NUM -> listOf("1234567890", "@#₽%&*()-+", "\"':;!?/_=~")
        }
        for ((i, r) in set.withIndex()) {
            val line = strip()
            if (i == 1 && page != Page.NUM) line.addView(gap(0.35f))
            if (i == 2) { if (page == Page.NUM) line.addView(gap(0.4f)) else line.addView(key("", R.drawable.ic_shift, 1.4f, shift) { shift = !shift; fill() }) }
            for (ch in r) {
                val s = if (shift) ch.uppercase() else ch.toString()
                line.addView(key(s) { target()?.insert(s); if (shift) { shift = false; rows.post { fill() } } })
            }
            if (i == 1 && page != Page.NUM) line.addView(gap(0.35f))
            if (i == 2) line.addView(key("", R.drawable.ic_backspace, 1.4f, repeat = true) { target()?.backspace() })
            rows.addView(line)
        }
        val b = strip()
        b.addView(key(if (page == Page.NUM) "АБВ" else "123", w = 1.5f) { page = if (page == Page.NUM) last else Page.NUM; fill() })
        b.addView(key(if (last == Page.RU) "EN" else "РУ", w = 1.2f) { last = if (last == Page.RU) Page.EN else Page.RU; page = last; fill() })
        mic = key("", R.drawable.ic_mic, 1.1f, active = desk.voice.active) { speak() }
        b.addView(mic)
        b.addView(key(",") { target()?.insert(",") })
        b.addView(key("пробел", w = 4.2f) { target()?.insert(" ") })
        b.addView(key(".") { target()?.insert(".") })
        b.addView(key("", R.drawable.ic_back, repeat = true) { target()?.left() })
        b.addView(key("", R.drawable.ic_forward, repeat = true) { target()?.right() })
        b.addView(key("", R.drawable.ic_enter, 1.7f, active = true) { target()?.enter() })
        b.addView(key("", R.drawable.ic_close, 1.1f) { desk.keyboard.hide() })
        rows.addView(b)
    }

    private var mic: View? = null

    /** Сказать вместо того, чтобы печатать: в очках это втрое быстрее. */
    private fun speak() {
        if (desk.voice.active) { desk.voice.stop(); fill(); return }
        desk.voice.listen(once = true, partial = { stage.toast(it, 1.5f) }, state = { if (surface != null) fill() }) { target()?.insert(it) }
    }

    private fun strip() = ui.row(gap = 7) { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
    private fun gap(w: Float) = View(ui.context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, w) }

    @SuppressLint("ClickableViewAccessibility")
    private fun key(s: String, icon: Int = 0, w: Float = 1f, active: Boolean = false, repeat: Boolean = false, block: () -> Unit): View {
        val v = android.widget.FrameLayout(ui.context)
        v.background = if (active) ui.states(Skin.AMBER, Skin.AMBER_HOT, 12) else ui.states(Skin.CARD, Skin.CARD_HOT, 12)
        val lp = android.widget.FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER)
        if (icon != 0) v.addView(ui.icon(icon, 24, if (active) Skin.INK else Skin.TEXT), android.widget.FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER))
        else v.addView(ui.text(s, if (s.length > 2) 16 else 22, lines = 1), lp)
        v.layoutParams = LinearLayout.LayoutParams(0, Ui.MATCH, w)
        v.isClickable = true
        if (!repeat) with(ui) { v.tap(block) } else {
            // Удержание стирает и двигает курсор без отпускания.
            val h = Handler(Looper.getMainLooper())
            val loop = object : Runnable { override fun run() { block(); h.postDelayed(this, 70) } }
            v.setOnTouchListener { x, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { x.isPressed = true; block(); h.postDelayed(loop, 420) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { x.isPressed = false; h.removeCallbacks(loop) }
                }
                true
            }
        }
        return v
    }

    private companion object { var last = Page.RU }
}
