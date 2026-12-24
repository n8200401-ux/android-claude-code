package dev.prizma.mr.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** Единый вид окон: чернильный фон, тёплый янтарный акцент, крупные цели, потому что в очках точности меньше. */
object Skin {
    const val INK = 0xFF12172A.toInt()
    const val CARD = 0xFF1E2540.toInt()
    const val CARD_HOT = 0xFF33406E.toInt()
    const val LINE = 0xFF2C3558.toInt()
    const val TEXT = 0xFFF4F1EA.toInt()
    const val MUTED = 0xFFA9B0CC.toInt()
    const val AMBER = 0xFFFFB454.toInt()
    const val AMBER_HOT = 0xFFFFCB87.toInt()
    const val GREEN = 0xFF52E0B8.toInt()
    const val RED = 0xFFFF6B6B.toInt()
    const val BLUE = 0xFF5C9DFF.toInt()
    const val VIOLET = 0xFFB08CFF.toInt()
}

class Ui(val context: Context, private val window: AppWindow? = null) {
    private val scale = context.resources.displayMetrics.density
    fun dp(v: Number) = (v.toFloat() * scale).roundToInt()

    fun box(color: Int, radius: Number, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1.5f), stroke)
    }

    fun states(normal: Int, hot: Int, radius: Number, stroke: Int = 0): Drawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), box(Skin.AMBER, radius))
        addState(intArrayOf(android.R.attr.state_hovered), box(hot, radius, Skin.AMBER))
        addState(intArrayOf(), box(normal, radius, stroke))
    }

    fun text(s: String, size: Number = 16, color: Int = Skin.TEXT, bold: Boolean = false, lines: Int = 0) = TextView(context).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(color)
        typeface = if (bold) BOLD else REGULAR
        includeFontPadding = false
        setLineSpacing(0f, 1.15f)
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    }

    fun icon(res: Int, size: Number = 24, color: Int = Skin.TEXT) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    fun row(vararg v: View, gap: Number = 10, block: LinearLayout.() -> Unit = {}) = line(LinearLayout.HORIZONTAL, v, dp(gap)).apply { gravity = Gravity.CENTER_VERTICAL; block() }
    fun col(vararg v: View, gap: Number = 10, block: LinearLayout.() -> Unit = {}) = line(LinearLayout.VERTICAL, v, dp(gap)).apply(block)

    private fun line(o: Int, v: Array<out View>, gap: Int) = LinearLayout(context).apply {
        orientation = o
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setSize(if (o == LinearLayout.HORIZONTAL) gap else 0, if (o == LinearLayout.VERTICAL) gap else 0); setColor(0) }
        for (x in v) addView(x, x.layoutParams ?: LinearLayout.LayoutParams(if (o == LinearLayout.VERTICAL) MATCH else WRAP, WRAP))
    }

    fun space() = View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    fun <T : View> T.weight(w: Float = 1f) = apply {
        val old = layoutParams
        layoutParams = LinearLayout.LayoutParams(0, old?.height ?: WRAP, w)
    }
    fun <T : View> T.size(w: Number, h: Number) = apply { layoutParams = LinearLayout.LayoutParams(if (w.toInt() < 0) w.toInt() else dp(w), if (h.toInt() < 0) h.toInt() else dp(h)) }
    fun <T : View> T.pad(h: Number, v: Number) = apply { setPadding(dp(h), dp(v), dp(h), dp(v)) }

    fun <T : View> T.tap(block: () -> Unit) = apply {
        isClickable = true
        isSoundEffectsEnabled = false
        setOnClickListener { block() }
    }

    fun button(label: String, icon: Int = 0, primary: Boolean = false, color: Int = Skin.TEXT, block: () -> Unit): LinearLayout {
        val c = if (primary) Skin.INK else color
        val parts = ArrayList<View>()
        if (icon != 0) parts += icon(icon, 22, c)
        if (label.isNotEmpty()) parts += text(label, 16, c, bold = true, lines = 1)
        return row(*parts.toTypedArray(), gap = 9) {
            gravity = Gravity.CENTER
            minimumHeight = dp(50)
            background = if (primary) states(Skin.AMBER, Skin.AMBER_HOT, 16) else states(Skin.CARD, Skin.CARD_HOT, 16)
            pad(if (label.isEmpty()) 13 else 18, 8)
        }.tap(block)
    }

    fun round(icon: Int, size: Number = 50, active: Boolean = false, block: () -> Unit) = FrameLayout(context).apply {
        background = if (active) states(Skin.AMBER, Skin.AMBER_HOT, 99) else states(Skin.CARD, Skin.CARD_HOT, 99)
        addView(icon(icon, 24, if (active) Skin.INK else Skin.TEXT), FrameLayout.LayoutParams(dp(size.toFloat() * 0.48f), dp(size.toFloat() * 0.48f), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }.tap(block)

    /** Плитка запуска: цветной значок и подпись. */
    fun tile(label: String, icon: Int, color: Int, big: Boolean = false, block: () -> Unit) = col(
        FrameLayout(context).apply {
            background = box((color and 0xFFFFFF) or 0x33000000, 18)
            (if (big) 38 else 30).let { n -> addView(icon(icon, n, color), FrameLayout.LayoutParams(dp(n), dp(n), Gravity.CENTER)) }
            layoutParams = LinearLayout.LayoutParams(dp(if (big) 76 else 60), dp(if (big) 76 else 60))
        },
        text(label, if (big) 16 else 14, Skin.TEXT, lines = 1).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(WRAP, WRAP) }, gap = 8,
    ) {
        gravity = Gravity.CENTER
        background = states(0, Skin.CARD, 20)
        pad(4, 10)
    }.tap(block)

    /** Ряд из нескольких вариантов, один выбран. */
    fun chips(options: List<String>, selected: Int, block: (Int) -> Unit): LinearLayout {
        val out = row(gap = 8)
        var now = selected
        fun fill() {
            out.removeAllViews()
            for ((i, o) in options.withIndex()) out.addView(text(o, 15, if (i == now) Skin.INK else Skin.TEXT, bold = i == now, lines = 1).apply {
                gravity = Gravity.CENTER
                minHeight = dp(46)
                background = if (i == now) states(Skin.AMBER, Skin.AMBER_HOT, 14) else states(Skin.CARD, Skin.CARD_HOT, 14)
                pad(14, 8)
                tap { now = i; block(i); post { fill() } }
            }, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        fill()
        return out
    }

    fun toggle(title: String, hint: String, value: Boolean, block: (Boolean) -> Unit): View {
        val sw = Switch(context).apply { on = value; layoutParams = LinearLayout.LayoutParams(dp(56), dp(32)) }
        return row(words(title, hint).weight(), sw, gap = 14) {
            background = states(Skin.CARD, Skin.CARD_HOT, 16)
            pad(18, 12)
        }.tap { sw.on = !sw.on; block(sw.on) }
    }

    fun words(title: String, hint: String) = col(text(title, 16, bold = true), gap = 4) { if (hint.isNotEmpty()) addView(text(hint, 13, Skin.MUTED)) }

    fun slider(title: String, min: Float, max: Float, value: Float, show: (Float) -> String, done: (Float) -> Unit = {}, block: (Float) -> Unit): View {
        val v = text(show(value), 15, Skin.AMBER, bold = true)
        val s = Slider(context, min, max, value, dp(1).toFloat()) { x, end -> v.text = show(x); block(x); if (end) done(x) }
        return col(row(text(title, 16, bold = true, lines = 1).weight(), v), s.apply { layoutParams = LinearLayout.LayoutParams(MATCH, dp(38)) }, gap = 2) {
            background = box(Skin.CARD, 16)
            pad(18, 12)
        }
    }

    fun scroll(content: View) = ScrollView(context).apply {
        isVerticalScrollBarEnabled = true
        isFillViewport = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
    }

    fun hscroll(content: View) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(content)
    }

    fun title(s: String) = text(s, 22, bold = true, lines = 1)

    fun page(vararg v: View, gap: Number = 14, block: LinearLayout.() -> Unit = {}) = col(*v, gap = gap) {
        setBackgroundColor(Skin.INK)
        pad(22, 20)
        layoutParams = ViewGroup.LayoutParams(MATCH, MATCH)
        block()
    }

    class Switch(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var on = false
            set(v) { field = v; animate().cancel(); invalidate() }

        override fun onDraw(g: Canvas) {
            val h = height.toFloat()
            p.color = if (on) Skin.AMBER else Skin.LINE
            g.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, p)
            p.color = if (on) Skin.INK else Skin.MUTED
            g.drawCircle(if (on) width - h / 2 else h / 2, h / 2, h * 0.36f, p)
        }
    }

    @SuppressLint("ViewConstructor")
    class Slider(c: Context, private val min: Float, private val max: Float, private var value: Float, private val px: Float, private val change: (Float, Boolean) -> Unit) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var dragging = false
        fun set(v: Float) { if (!dragging) { value = v.coerceIn(min, max); invalidate() } }

        override fun onDraw(g: Canvas) {
            val r = 11 * px
            val y = height / 2f
            val k = ((value - min) / (max - min)).coerceIn(0f, 1f)
            val x = r + (width - 2 * r) * k
            p.color = Skin.LINE
            g.drawRoundRect(0f, y - 4 * px, width.toFloat(), y + 4 * px, 4 * px, 4 * px, p)
            p.color = Skin.AMBER
            g.drawRoundRect(0f, y - 4 * px, x, y + 4 * px, 4 * px, 4 * px, p)
            p.color = if (dragging || isHovered) Color.WHITE else Skin.TEXT
            g.drawCircle(x, y, if (dragging) r * 1.15f else r, p)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val r = 11 * px
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    value = min + (max - min) * ((e.x - r) / (width - 2 * r)).coerceIn(0f, 1f)
                    change(value, false)
                }
                else -> { dragging = false; change(value, true) }
            }
            invalidate()
            return true
        }
    }

    companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val BOLD: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
}
