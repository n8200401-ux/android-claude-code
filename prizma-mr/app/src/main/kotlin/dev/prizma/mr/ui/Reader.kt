package dev.prizma.mr.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.book.Book
import dev.prizma.book.Chapter
import dev.prizma.mr.Prefs
import dev.prizma.mr.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** Книга на полке и место, где остановились. */
class Shelved(val uri: String, val title: String, val author: String, var chapter: Int, var offset: Int, var done: Float)

private object Shelf {
    fun load(p: Prefs): List<Shelved> = try {
        val a = JSONArray(p.books)
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Shelved(it.getString("u"), it.getString("t"), it.getString("a"), it.getInt("c"), it.getInt("o"), it.getDouble("d").toFloat()) } }
    } catch (_: JSONException) { emptyList() }

    fun save(p: Prefs, l: List<Shelved>) { p.books = JSONArray(l.take(20).map { JSONObject().put("u", it.uri).put("t", it.title).put("a", it.author).put("c", it.chapter).put("o", it.offset).put("d", it.done.toDouble()) }).toString() }
}

/** Глава, разложенная по страницам. */
class PageView(c: Context, private val turn: (Int) -> Unit) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG)
    private var layout: StaticLayout? = null
    private var starts = intArrayOf(0)
    private var chapter: Chapter? = null
    /** Текст главы: абзацы через перевод строки. */
    var text: CharSequence = ""; private set
    var page = 0; private set
    val pages get() = starts.size
    var size = 22f
        set(v) { val o = offset; field = v; build(); seek(o) }
    var ink = 0
        set(v) { field = v; invalidate() }
    private var waiting: Int? = null

    /** Знак главы, с которого начинается страница. */
    val offset: Int get() = waiting ?: layout?.getLineStart(starts[page]) ?: 0
    val end: Int get() = layout?.let { if (page + 1 < starts.size) it.getLineStart(starts[page + 1]) else text.length } ?: 0

    fun show(c: Chapter, at: Int) {
        chapter = c
        val b = SpannableStringBuilder()
        for (p in c.paragraphs) {
            val s = b.length
            b.append(p.text).append('\n')
            if (p.head) { b.setSpan(StyleSpan(Typeface.BOLD), s, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); b.setSpan(RelativeSizeSpan(1.25f), s, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            else b.setSpan(LeadingMarginSpan.Standard((22 * d).toInt(), 0), s, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text = b
        build()
        seek(at)
    }

    fun seek(o: Int) {
        val l = layout
        if (l == null) { waiting = o; return }
        waiting = null
        val line = l.getLineForOffset(o.coerceIn(0, text.length))
        page = starts.indexOfLast { it <= line }.coerceAtLeast(0)
        invalidate()
    }

    fun go(p: Int) { page = p.coerceIn(0, pages - 1); invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { val o = offset; build(); seek(o) }

    private fun build() {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        if (w <= 0 || h <= 0 || text.isEmpty()) return
        paint.textSize = size * d
        paint.typeface = Typeface.create("serif", Typeface.NORMAL)
        val l = StaticLayout.Builder.obtain(text, 0, text.length, paint, w).setLineSpacing(0f, 1.25f).setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL).build()
        val s = ArrayList<Int>()
        s += 0
        for (i in 0 until l.lineCount) if (l.getLineBottom(i) - l.getLineTop(s.last()) > h && i > s.last()) s += i
        // Пустая последняя строка от завершающего перевода не стоит отдельной страницы.
        if (s.size > 1 && text.subSequence(l.getLineStart(s.last()), text.length).isBlank()) s.removeAt(s.size - 1)
        starts = s.toIntArray()
        page = page.coerceIn(0, pages - 1)
        layout = l
    }

    override fun onDraw(g: Canvas) {
        val l = layout ?: return
        val from = l.getLineTop(starts[page])
        val to = l.getLineBottom((if (page + 1 < starts.size) starts[page + 1] else l.lineCount) - 1)
        paint.color = ink
        g.translate(paddingLeft.toFloat(), paddingTop.toFloat() - from)
        g.clipRect(-paddingLeft, from, width, to)
        l.draw(g)
    }

    private var downX = 0f

    /** Слева назад, всё остальное вперёд. Можно и смахнуть. */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = e.x
            MotionEvent.ACTION_UP -> { val dx = e.x - downX; turn(if (dx > width * 0.08f) -1 else if (dx < -width * 0.08f) 1 else if (e.x < width * 0.33f) -1 else 1) }
        }
        return true
    }
}

/** Читалка: txt, fb2 и epub на большой странице перед глазами. Умеет читать вслух. */
class ReaderWindow(desk: Desk, private val first: String = "") : AppWindow(desk, "Книга", 1100, 1300, 0.72f, dist = 1.05f) {
    private lateinit var root: FrameLayout
    private var pageView: PageView? = null
    private var info: TextView? = null
    private var talkIcon: LinearLayout? = null
    private var book: Book? = null
    private var now: Shelved? = null
    private var chapter = 0
    private var speech: TextToSpeech? = null
    private var talking = false
    /** Докуда дочитано вслух: фраза, разорванная страницей, не читается дважды. */
    private var spoken = 0

    override fun build(ui: Ui): View {
        root = FrameLayout(ui.context)
        shelf()
        if (first.isNotEmpty()) open(Uri.parse(first))
        return root
    }

    override val memo get() = "book" to if (book != null) now?.uri.orEmpty() else ""

    private fun put(v: View) { root.removeAllViews(); root.addView(v, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH)) }

    private fun shelf(): Unit = with(ui) {
        hush()
        book = null; pageView = null
        val list = Shelf.load(prefs)
        val rows = list.map { b ->
            row(col(text(b.title, 19, bold = true, lines = 2), text(b.author.ifEmpty { "Автор не указан" }, 14, Skin.MUTED, lines = 1), gap = 4).weight(), text("${(b.done * 100).roundToInt()} %", 16, Skin.AMBER, bold = true), gap = 14) { background = states(Skin.CARD, Skin.CARD_HOT, 18); pad(18, 16) }.tap { open(Uri.parse(b.uri)) }
        }
        put(page(
            title("Книги"),
            if (list.isEmpty()) col(text("Открой книгу из памяти телефона: txt, fb2 или epub. Она останется на полке вместе с местом, где ты остановился.", 17, Skin.MUTED)).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
            else scroll(col(*rows.toTypedArray(), gap = 10)).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) },
            button("Открыть файл", R.drawable.ic_plus, primary = true) {
                if (prefs.stereo) stage.toast("Сними очки и выбери файл на экране", 3f)
                desk.activity.pickFile { u -> if (u != null && this@ReaderWindow in desk.windows) open(u) }
            },
        ))
    }

    private fun say(s: String, back: Boolean): Unit = with(ui) {
        put(page(col(text(s, 18, Skin.MUTED).apply { gravity = Gravity.CENTER }, gap = 18) { gravity = Gravity.CENTER; if (back) addView(button("На полку", R.drawable.ic_back) { shelf() }, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP)) }.apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, Ui.MATCH) }))
    }

    fun open(u: Uri) {
        say("Открываю…", false)
        val cr = desk.activity.contentResolver
        Thread({
            val r = try {
                var name = u.lastPathSegment ?: "книга"
                if (u.scheme == "content") cr.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) ?: name }
                val data = cr.openInputStream(u)!!.use { s ->
                    val o = java.io.ByteArrayOutputStream()
                    val b = ByteArray(65536)
                    while (true) { val n = s.read(b); if (n < 0) break; o.write(b, 0, n); require(o.size() < Book.MAX) { "книга слишком большая" } }
                    o.toByteArray()
                }
                Result.success(Book.read(name, data))
            } catch (e: Exception) { Log.w("Prizma", "книга", e); Result.failure(e) } catch (e: OutOfMemoryError) { Result.failure(e) }
            stage.ui {
                if (this !in desk.windows) return@ui
                r.onSuccess { show(it, u.toString()) }.onFailure { say(if (it is java.io.FileNotFoundException || it is SecurityException) "Файл не найден. Его перенесли или удалили?" else "Не получилось открыть: ${it.message ?: "незнакомый формат"}", true) }
            }
        }, "book").start()
    }

    /** [key]: по нему запоминается место в книге. */
    fun show(b: Book, key: String): Unit = with(ui) {
        book = b
        val list = Shelf.load(prefs)
        val s = list.firstOrNull { it.uri == key } ?: Shelved(key, b.title, b.author, 0, 0, 0f)
        now = s
        Shelf.save(prefs, listOf(s) + list.filter { it.uri != key })
        chapter = s.chapter.coerceIn(b.chapters.indices)
        val paper = PAPER[prefs.paper.coerceIn(PAPER.indices)]
        val v = PageView(context, ::turn).apply { size = prefs.bookSize; setPadding(dp(34), dp(26), dp(34), dp(8)); layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
        pageView = v
        val i = text("", 13, Skin.MUTED, lines = 1).apply { gravity = Gravity.CENTER }
        info = i
        talkIcon = row { gravity = Gravity.CENTER }
        fun size(d: Float) { v.size = (v.size + d).coerceIn(14f, 44f); prefs.bookSize = v.size; keep() }
        val bar = row(
            round(R.drawable.ic_back) { shelf() }, button("А−") { size(-2f) }, button("А+") { size(2f) },
            round(R.drawable.ic_eye) { prefs.paper = (prefs.paper + 1) % PAPER.size; paint(v) }, space(), talkIcon!!, gap = 10,
        ) { pad(18, 12); setBackgroundColor(Skin.INK) }
        val r = col(v, i.apply { pad(0, 8) }, bar, gap = 0) { setBackgroundColor(paper.first) }
        put(r)
        paint(v)
        v.show(b.chapters[chapter], s.offset)
        talkButton()
        v.post { keep() }
    }

    private fun paint(v: PageView) { val p = PAPER[prefs.paper.coerceIn(PAPER.indices)]; v.ink = p.second; (v.parent as? View)?.setBackgroundColor(p.first); v.setBackgroundColor(p.first); info?.setTextColor((p.second and 0xFFFFFF) or 0x99000000.toInt()) }

    private fun talkButton() = with(ui) { talkIcon?.let { it.removeAllViews(); it.addView(button(if (talking) "Стоп" else "Вслух", if (talking) R.drawable.ic_pause else R.drawable.ic_volume_up, primary = talking) { if (talking) hush() else talk() }) } }

    private fun turn(d: Int) { val was = talking; if (was) speech?.stop(); flip(d); spoken = pageView?.offset ?: 0; if (was) read() }

    private fun flip(d: Int): Boolean {
        val b = book ?: return false
        val v = pageView ?: return false
        when {
            v.page + d in 0 until v.pages -> v.go(v.page + d)
            chapter + d in b.chapters.indices -> { chapter += d; spoken = 0; v.show(b.chapters[chapter], if (d > 0) 0 else Int.MAX_VALUE) }
            else -> { stage.toast(if (d > 0) "Конец книги" else "Начало книги", 1.4f); return false }
        }
        keep()
        return true
    }

    /** Запоминает место и обновляет строку внизу. */
    private fun keep() {
        val b = book ?: return
        val v = pageView ?: return
        val s = now ?: return
        s.chapter = chapter; s.offset = v.offset
        s.done = if (chapter == b.chapters.size - 1 && v.page == v.pages - 1) 1f else b.progress(chapter, v.offset).coerceIn(0f, 1f)
        val c = b.chapters[chapter]
        info?.text = "${c.title.take(44)}   •   ${v.page + 1} из ${v.pages}   •   ${(s.done * 100).roundToInt()} %"
        Shelf.save(prefs, listOf(s) + Shelf.load(prefs).filter { it.uri != s.uri })
    }

    private fun talk() {
        talking = true
        talkButton()
        spoken = pageView?.offset ?: 0
        if (speech != null) { read(); return }
        speech = TextToSpeech(desk.activity) { ok ->
            stage.ui {
                val t = speech ?: return@ui
                if (ok != TextToSpeech.SUCCESS) { hush(); speech = null; stage.toast("В телефоне нет голоса.\nПоставь «Синтезатор речи Google»", 3f); return@ui }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { stage.ui { if (talking && id == "$said") { if (flip(1)) read() else hush() } } }
                    @Deprecated("старый вызов")
                    override fun onError(id: String?) { stage.ui { hush() } }
                })
                read()
            }
        }
    }

    private var said = 0

    private fun read() {
        val v = pageView ?: return
        val t = speech ?: return
        val s = v.text.toString()
        val from = maxOf(spoken, v.offset).coerceAtMost(s.length)
        val to = sentence(s, v.end)
        spoken = to
        t.language = if (s.take(2000).count { it in 'а'..'я' } > 20) Locale("ru") else Locale.ENGLISH
        said++
        // Пустая фраза всё равно зовёт onDone, и страница перевернётся.
        t.speak(s.substring(from, maxOf(from, to)).ifBlank { " " }.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "$said")
    }

    private fun hush() { if (!talking) return; talking = false; speech?.stop(); talkButton() }

    override fun onPause() { hush() }
    override fun closed() { talking = false; speech?.shutdown(); speech = null }

    companion object {
        val PAPER = listOf(0xFF14182A.toInt() to 0xFFE4E0D6.toInt(), 0xFFF1E4C8.toInt() to 0xFF3A2D1C.toInt(), 0xFFF7F7F5.toInt() to 0xFF1B1B1F.toInt())

        /** Конец фразы, начатой до [at]. */
        fun sentence(s: String, at: Int): Int {
            if (at >= s.length || at <= 0 || s[at - 1] == '\n') return at.coerceIn(0, s.length)
            for (i in at until minOf(s.length, at + 500)) if (s[i] == '\n' || s[i] in ".!?…" && (i + 1 >= s.length || s[i + 1].isWhitespace())) return i + 1
            return at
        }
    }
}
