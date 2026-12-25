package dev.prizma.mr.ui

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.core.Layout
import dev.prizma.core.Pose
import dev.prizma.mr.R
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs

class Item(val uri: Uri, val name: String, val video: Boolean, val w: Int, val h: Int, val ms: Long)

/** Как разложены кадры внутри видео или фото. */
enum class Format(val title: String) {
    FLAT("Обычное"), SBS("3D рядом"), OU("3D друг над другом"), FULL360("360°"), OU360("360° 3D"), SBS180("180° 3D");

    val sky get() = ordinal >= FULL360.ordinal

    /** Половина картинки для глаза: левая и верхняя принадлежат левому. */
    fun view(eye: Int): FloatArray = when (this) {
        FLAT, FULL360 -> Painter.FULL
        SBS, SBS180 -> floatArrayOf(eye * 0.5f, 0f, 0.5f, 1f)
        OU, OU360 -> floatArrayOf(0f, eye * 0.5f, 1f, 0.5f)
    }

    val span get() = if (this == SBS180) PI.toFloat() else 2 * PI.toFloat()

    companion object {
        /** Угадывает по имени файла и пропорциям, человек может поправить. */
        fun guess(i: Item): Format {
            val n = i.name.lowercase()
            val a = i.w.toFloat() / i.h.coerceAtLeast(1)
            return when {
                "180" in n && ("sbs" in n || "3d" in n || "lr" in n || a > 1.8f) -> SBS180
                "360" in n && (a < 1.2f || "_tb" in n || "ou" in n) -> OU360
                "360" in n || (abs(a - 2f) < 0.01f && i.w >= 3000) -> FULL360
                "sbs" in n || a > 3.2f -> SBS
                "_ou" in n || "_tb" in n || "tab" in n -> OU
                else -> FLAT
            }
        }
    }
}

/** Видео и фотографии с телефона. */
class GalleryWindow(desk: Desk) : AppWindow(desk, "Кино и фото", 1400, 900, 1.15f) {
    override val memo get() = "gallery" to ""
    private var items: List<Item> = emptyList()
    private var videos = true
    private lateinit var body: FrameLayout
    private val pool = Executors.newFixedThreadPool(2)
    private val thumbs = LruCache<Uri, Bitmap>(60)

    override fun build(ui: Ui): View = with(ui) {
        body = FrameLayout(context).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
        val r = page(row(title("Кино и фото"), space(), chips(listOf("Видео", "Фото"), 0) { videos = it == 0; load() }), body)
        load()
        r
    }

    private fun allowed(): Boolean {
        val c = desk.activity
        fun has(p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> true
            Build.VERSION.SDK_INT >= 33 -> has(if (videos) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES)
            else -> has(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun message(s: String, action: View? = null) = with(ui) {
        body.removeAllViews()
        body.addView(col(text(s, 17, Skin.MUTED).apply { gravity = Gravity.CENTER }, gap = 18) { gravity = Gravity.CENTER; if (action != null) addView(action, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP)) }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    fun load() {
        if (!allowed()) {
            message("Нужен доступ к видео и фото.\nЗапрос появится на экране телефона: сними очки, чтобы ответить.", ui.button("Разрешить", primary = true) { desk.activity.askMedia { load() } })
            return
        }
        val v = videos
        pool.execute { val list = query(v); stage.ui { if (surface != null && v == videos) show(list) } }
    }

    private fun query(video: Boolean): List<Item> {
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cols = mutableListOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
        if (video) cols += MediaStore.Video.VideoColumns.DURATION
        val out = ArrayList<Item>()
        try {
            desk.activity.contentResolver.query(base, cols.toTypedArray(), null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < 600) out += Item(ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "", video, c.getInt(2), c.getInt(3), if (video) c.getLong(4) else 0)
            }
        } catch (e: Exception) {
            Log.w("Prizma", "галерея", e)
        }
        return out
    }

    private fun show(list: List<Item>) {
        items = list
        if (list.isEmpty()) { message(if (videos) "На телефоне пока нет видео" else "На телефоне пока нет фотографий"); return }
        val grid = GridView(ui.context).apply {
            numColumns = 4
            verticalSpacing = ui.dp(12)
            horizontalSpacing = ui.dp(12)
            selector = android.graphics.drawable.ColorDrawable(0)
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = Cells()
        }
        body.removeAllViews()
        body.addView(grid)
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View = with(ui) {
            val it = items[i]
            val v = old as? LinearLayout ?: col(
                ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; layoutParams = LinearLayout.LayoutParams(Ui.MATCH, dp(96)) },
                text("", 13, lines = 1), gap = 6,
            ) { background = states(Skin.CARD, Skin.CARD_HOT, 14); pad(6, 6) }
            val pic = v.getChildAt(0) as ImageView
            (v.getChildAt(1) as TextView).text = if (it.video) "${ClockWindow.span(it.ms / 1000)}  ${it.name}" else it.name
            v.tap { play(it) }
            pic.tag = it.uri
            val ready = thumbs.get(it.uri)
            pic.setImageBitmap(ready)
            if (ready == null) pool.execute {
                if (pic.tag != it.uri) return@execute
                val b = thumb(it) ?: return@execute
                thumbs.put(it.uri, b)
                pic.post { if (pic.tag == it.uri) pic.setImageBitmap(b) }
            }
            v
        }
    }

    @Suppress("DEPRECATION")
    private fun thumb(i: Item): Bitmap? = try {
        val r = desk.activity.contentResolver
        if (Build.VERSION.SDK_INT >= 29) r.loadThumbnail(i.uri, Size(320, 200), null)
        else if (i.video) MediaStore.Video.Thumbnails.getThumbnail(r, ContentUris.parseId(i.uri), MediaStore.Video.Thumbnails.MINI_KIND, null)
        else MediaStore.Images.Thumbnails.getThumbnail(r, ContentUris.parseId(i.uri), MediaStore.Images.Thumbnails.MINI_KIND, null)
    } catch (_: Exception) {
        null
    }

    private fun play(i: Item) {
        val pose = panel.targetPose
        close()
        Player(desk, i).open(pose)
    }

    override fun closed() { pool.shutdownNow() }
}

/** Проигрыватель: сам фильм (экран в комнате или панорама вокруг) и пульт под ним. */
class Player(private val desk: Desk, private val item: Item) {
    private val stage = desk.stage
    private val w: Int
    private val h: Int
    private val source: SurfaceSource
    private var media: MediaPlayer? = null
    var format = Format.guess(item); private set
    private var screen: Screen? = null
    private var remote: Remote? = null
    private var closed = false
    private var prepared = false
    private var swapping = false

    init {
        // Файлы без размеров в каталоге встречаются. Тогда подойдёт обычный Full HD.
        val sw = if (item.w > 0) item.w else 1920
        val sh = if (item.h > 0) item.h else 1080
        val k = minOf(1f, 4096f / maxOf(sw, sh))
        w = (sw * k).toInt().coerceAtLeast(16)
        h = (sh * k).toInt().coerceAtLeast(16)
        source = SurfaceSource(w, h)
    }

    fun open(pose: Pose) {
        remote = Remote()
        show(pose)
        if (item.video) startVideo() else Thread(::drawPhoto).start()
    }

    private fun startVideo() {
        val m = MediaPlayer()
        media = m
        try {
            m.setDataSource(desk.activity, item.uri)
            m.setSurface(source.surface)
            m.setScreenOnWhilePlaying(false)
            m.isLooping = false
            m.setOnPreparedListener { prepared = true; it.start() }
            m.setOnErrorListener { _, a, b -> Log.w("Prizma", "видео $a $b"); stage.toast("Телефон не может открыть это видео"); prepared = false; true }
            m.prepareAsync()
        } catch (e: Exception) {
            Log.w("Prizma", "видео", e)
            stage.toast("Не получилось открыть видео")
        }
    }

    private fun drawPhoto() {
        try {
            val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(desk.activity.contentResolver, item.uri)) { d, _, _ -> d.setTargetSize(w, h); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
            val c = source.surface.lockCanvas(Rect(0, 0, w, h))
            c.drawBitmap(b, null, Rect(0, 0, w, h), null)
            source.surface.unlockCanvasAndPost(c)
        } catch (e: Exception) {
            Log.w("Prizma", "фото", e)
            stage.toast("Не получилось открыть фото")
        }
    }

    private fun show(pose: Pose?) {
        val r = remote!!
        swapping = true
        screen?.let { old -> r.docked = null; desk.close(old) }
        screen = null
        swapping = false
        if (format.sky) {
            stage.panorama = Stage.Panorama(source, format::view, format.span, -stage.yawOf(stage.head))
            if (r !in desk.windows) desk.open(r, Layout.inFront(stage.head, 0f, 1.0f, 0.38f, tilt = stage.tilt)) else r.panel.place(Layout.inFront(stage.head, 0f, 1.0f, 0.38f, tilt = stage.tilt))
            r.panel.movable = true
        } else {
            stage.panorama = null
            val cinema = desk.stage.prefs.scene != "room"
            val s = Screen(if (cinema) 2.2f else 1.4f)
            screen = s
            desk.open(s, if (pose != null && !cinema) pose else Layout.inFront(stage.head, 0f, if (cinema) 2.4f else 1.5f, 0f, tilt = stage.tilt))
            val dock = AppWindow.Dock(s, AppWindow.below(0.10f, 0.35f))
            if (r !in desk.windows) desk.open(r, dock = dock) else { r.docked = dock; r.panel.movable = false }
        }
    }

    private fun closeAll() {
        if (closed || swapping) return
        closed = true
        try { media?.release() } catch (_: Exception) {}
        media = null
        screen?.let(desk::close)
        remote?.let(desk::close)
        stage.gl { if (stage.panorama?.source === source) stage.panorama = null; source.release() }
    }

    private val playing get() = try { prepared && media?.isPlaying == true } catch (_: IllegalStateException) { false }
    fun toggle() { val m = media ?: return; if (!prepared) return; if (playing) m.pause() else m.start(); remote?.refresh() }

    private inner class Screen(width: Float) : AppWindow(desk, item.name, if (format == Format.SBS && w.toFloat() / h > 2.6f) w / 2 else w, if (format == Format.OU && w.toFloat() / h < 1.2f) h / 2 else h, width) {
        override val source get() = this@Player.source
        override val radius get() = 0.008f
        override fun build(ui: Ui) = View(ui.context)
        override fun open(context: android.content.Context) { panel.minWidth = 0.5f; panel.maxWidth = 6f }
        override fun view(eye: Eye) = format.view(eye.index)
        override fun tapped() = toggle()
        override fun closed() = closeAll()
        override fun onPause() { if (playing) media?.pause() }
    }

    private inner class Remote : AppWindow(desk, "Пульт", 1240, 330, 0.86f) {
        private lateinit var play: ImageView
        private lateinit var time: TextView
        private lateinit var seek: Ui.Slider

        override fun build(ui: Ui): View = with(ui) {
            play = icon(R.drawable.ic_pause, 28, Skin.INK)
            time = text("0:00", 15, Skin.MUTED)
            seek = Ui.Slider(context, 0f, 1f, 0f, dp(1).toFloat()) { v, end -> if (end && prepared) media?.let { it.seekTo((v * it.duration).toLong(), MediaPlayer.SEEK_CLOSEST) } }
            fun jump(s: Int) { val m = media ?: return; if (prepared) m.seekTo((m.currentPosition + s * 1000).toLong().coerceIn(0, m.duration.toLong()), MediaPlayer.SEEK_CLOSEST) }
            val start = FrameLayout(context).apply { background = states(Skin.AMBER, Skin.AMBER_HOT, 99); addView(play, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)) }.tap(::toggle)
            val top = if (item.video) row(start, button("−10 с") { jump(-10) }, button("+10 с") { jump(10) }, seek.apply { layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f) }, time, gap = 12) else row(text(item.name, 16, lines = 1).weight(), gap = 12)
            top.addView(round(R.drawable.ic_close) { closeAll() })
            page(top, hscroll(chips(Format.entries.map { it.title }, format.ordinal) { if (Format.entries[it] != format) { format = Format.entries[it]; val keep = screen?.panel?.targetPose; post { show(keep) } } }), gap = 12)
        }

        private fun View.post(b: () -> Unit) = stage.ui(b)
        private fun post(b: () -> Unit) = stage.ui(b)

        fun refresh() {
            if (surface == null || !item.video) return
            play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            val m = media ?: return
            if (!prepared || m.duration <= 0) return
            time.text = "${ClockWindow.span(m.currentPosition / 1000L)} / ${ClockWindow.span(m.duration / 1000L)}"
            seek.set(m.currentPosition.toFloat() / m.duration)
        }

        override fun second() = refresh()
        override fun closed() = closeAll()
        override fun onPause() { if (playing) media?.pause() }
    }
}
