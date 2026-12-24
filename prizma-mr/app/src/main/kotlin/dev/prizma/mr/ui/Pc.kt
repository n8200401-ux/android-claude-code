package dev.prizma.mr.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.core.Layout
import dev.prizma.mr.Film
import dev.prizma.mr.R
import dev.prizma.pc.Identity
import dev.prizma.pc.PcListener
import dev.prizma.pc.PcServer
import java.io.File

/**
 * Связь с компьютером: его экран висит в комнате, его клавиатура печатает в окна, файлы и ссылки сразу открываются.
 * На компьютере нужен только браузер. Живёт дольше своих окон, пока компьютер на связи.
 */
class PcLink(private val desk: Desk) : PcListener {
    private val stage = desk.stage
    private val inbox = File(desk.activity.filesDir, "pc")
    val server = PcServer(desk.activity.assets.open("pc.html").use { it.readBytes() }, Identity.context(File(desk.activity.filesDir, "pc.p12")), inbox, this)
    @Volatile var online = 0; private set
    internal var address: () -> String? = PcServer::address
    private var guide: Guide? = null
    private var monitor: Monitor? = null
    @Volatile private var picture: Picture? = null
    private var quietHint = 0L
    @Suppress("DEPRECATION")
    private val wifi = (desk.activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
        ?.createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "prizma:pc")?.apply { setReferenceCounted(false) }

    init {
        // Книги остаются на полке, а большие видео и фото не копятся.
        val old = System.currentTimeMillis() - 3 * 86_400_000L
        inbox.listFiles()?.forEach { if (it.lastModified() < old && !isBook(it.name)) it.delete() }
    }

    /** Поверхность и декодер одного показа. */
    private class Picture(val w: Int, val h: Int, val source: SurfaceSource, val film: Film)

    fun show() {
        monitor?.let { desk.bring(it); return }
        val g = guide
        if (g != null) desk.bring(g) else guide = desk.open(Guide())
    }

    fun close() {
        try { wifi?.release() } catch (_: RuntimeException) {}
        server.close()
        drop()
        if (desk.pc === this) desk.pc = null
        monitor?.let { monitor = null; desk.close(it) }
        guide?.let { guide = null; desk.close(it) }
    }

    // ---------- Рабочие потоки ----------

    override fun online(count: Int) {
        val came = count > online
        online = count
        stage.ui { guide?.fill(); if (came) stage.toast("Компьютер на связи", 1.6f) else if (count == 0 && guide == null && monitor == null) close() }
    }

    override fun command(name: String, value: String) {
        when (name) {
            "size" -> size(value)
            "text", "key" -> stage.ui {
                val now = android.os.SystemClock.elapsedRealtime()
                if (!desk.keyboard.remote(name, value) && now - quietHint > 4000) { quietHint = now; stage.toast("Сначала нажми здесь на поле, куда печатать", 2f) }
            }
            "url" -> stage.ui { desk.open(BrowserWindow(desk, value.take(2000))) }
            "code" -> stage.ui { guide?.fill() }
        }
    }

    private fun size(v: String) {
        val (box, mode) = (v.split(' ') + "").let { it[0] to it[1] }
        val w = box.substringBefore('x').toIntOrNull() ?: return
        val h = box.substringAfter('x').toIntOrNull() ?: return
        if (w !in 16..4096 || h !in 16..4096) return
        drop()
        val s = SurfaceSource(w, h)
        val p = Picture(w, h, s, Film(s.surface, w, h, mode))
        picture = p
        stage.ui { if (picture === p) hang(p) }
        try { wifi?.acquire() } catch (e: RuntimeException) { Log.w("Prizma", "wifi", e) }
    }

    override fun frame(kind: Int, data: ByteArray) {
        val p = picture ?: return
        try { p.film.push(kind, data) } catch (e: Exception) { Log.w("Prizma", "кадр с компьютера", e); drop(); server.ask("soft") }
    }

    override fun stopped() {
        drop()
        try { wifi?.release() } catch (_: RuntimeException) {}
        stage.ui { monitor?.let { m -> if (picture == null) { monitor = null; val at = m.panel.targetPose; desk.close(m); if (desk.pc === this && guide == null) guide = desk.open(Guide(), at) } } }
    }

    private fun drop() {
        val p = picture ?: return
        picture = null
        p.film.close()
        stage.gl { p.source.release() }
    }

    override fun file(name: String, file: File) {
        val uri = Uri.fromFile(file)
        val type = name.substringAfterLast('.').lowercase()
        val item = when {
            isBook(name) -> null
            type in VIDEO -> video(uri, name, file)
            type in PHOTO -> photo(uri, name, file)
            else -> { stage.toast("Файл «$name» получен, но открыть его нечем", 3f); file.delete(); return }
        }
        stage.ui {
            if (item == null) desk.open(ReaderWindow(desk)).open(uri)
            else Player(desk, item).open(Layout.inFront(stage.head, 0f, 1.5f, 0f, tilt = stage.tilt))
        }
    }

    private fun video(u: Uri, name: String, f: File): Item {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val side = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            Item(u, name, true, if (side) h else w, if (side) w else h, 0)
        } catch (_: RuntimeException) { Item(u, name, true, 0, 0, 0) } finally { r.release() }
    }

    private fun photo(u: Uri, name: String, f: File): Item {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        val turn = try { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } catch (_: java.io.IOException) { 1 }
        val side = turn in 5..8
        return Item(u, name, false, if (side) o.outHeight else o.outWidth, if (side) o.outWidth else o.outHeight, 0)
    }

    // ---------- Окна ----------

    private fun hang(p: Picture) {
        val old = monitor
        // Те же размеры: монитор остаётся на месте, меняется только картинка в нём.
        if (old != null && old.panel.pxW == p.w && old.panel.pxH == p.h) return
        val at = (old ?: guide)?.panel?.targetPose
        val m = Monitor(p.w, p.h, old?.panel?.targetWidth ?: 1.5f)
        monitor = m
        old?.let(desk::close)
        guide?.let { guide = null; desk.close(it) }
        desk.open(m, at.takeIf { old != null } ?: Layout.inFront(stage.head, 0f, desk.fit(m, 1.35f), 0f, tilt = stage.tilt))
    }

    /** Экран компьютера. Размер меняется кулаками или уголком, как у любого окна. */
    private inner class Monitor(w: Int, h: Int, width: Float) : AppWindow(desk, "Экран компьютера", w, h, width) {
        override val source: FrameSource? get() = picture?.source
        override val radius get() = 0.008f
        override fun build(ui: Ui) = View(ui.context)
        override fun open(context: Context) { panel.minWidth = 0.5f; panel.maxWidth = 6f }
        override fun closed() { if (monitor === this) { monitor = null; server.ask("stop"); stage.toast("Показ остановлен", 1.4f) } }
    }

    private inner class Guide : AppWindow(desk, "Компьютер", 1240, 900, 0.86f) {
        private var body: LinearLayout? = null

        override fun build(ui: Ui): View = with(ui) {
            val b = col(gap = 16) { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
            body = b
            fill()
            page(title("Экран компьютера в очках"), b, row(button("Отключить", R.drawable.ic_close, color = Skin.RED) { this@PcLink.close() }, space(), text("На компьютер ничего ставить не нужно", 14, Skin.MUTED)))
        }

        private var last = ""
        fun fill(): Unit = with(ui) {
            val b = body ?: return
            val ip = address()
            val now = "$ip ${server.code} $online"
            if (now == last) return
            last = now
            b.removeAllViews()
            fun step(n: String, what: View) = row(text(n, 22, Skin.AMBER, bold = true).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(34), Ui.WRAP) }, what.weight(), gap = 12)
            fun add(v: View) = b.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { if (b.childCount > 0) topMargin = dp(14) })
            when {
                online == 0 && ip == null -> add(text("Телефон не в домашней сети. Подключи его к Wi-Fi или раздай с него интернет на компьютер.", 18, Skin.MUTED))
                online > 0 -> { add(text("Компьютер на связи", 26, Skin.GREEN, bold = true)); add(text("Нажми на нём «Показать экран» и выбери монитор. Там же можно печатать в очки, открыть ссылку или передать книгу, видео и фото.", 18, Skin.MUTED)) }
                else -> {
                    add(step("1", col(text("Открой на компьютере в браузере", 16, Skin.MUTED), text("$ip:${server.port}", 34, bold = true, lines = 1), gap = 4)))
                    add(step("2", text("Браузер предупредит о подключении. Это нормально: сертификат выдал сам телефон. Нажми «Дополнительные» и «Перейти на сайт».", 16, Skin.MUTED)))
                    add(step("3", row(text("Введи код", 16, Skin.MUTED), text(server.code.toList().joinToString(" "), 40, Skin.AMBER, bold = true), gap = 18)))
                    add(text("Телефон и компьютер должны быть в одной сети Wi-Fi.", 14, Skin.MUTED))
                }
            }
        }

        override fun second() = fill()

        override fun closed() {
            if (guide === this) guide = null
            // Закрыли окно, а компьютера нет: незачем держать дверь открытой.
            if (online == 0 && monitor == null && desk.pc === this@PcLink) stage.ui { if (desk.pc === this@PcLink && guide == null && monitor == null && online == 0) this@PcLink.close() }
        }
    }

    private companion object {
        fun isBook(n: String) = n.lowercase().let { it.endsWith(".txt") || it.endsWith(".fb2") || it.endsWith(".epub") || it.endsWith(".fb2.zip") }
        val VIDEO = setOf("mp4", "m4v", "mkv", "webm", "3gp", "mov", "ts")
        val PHOTO = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp")
    }
}
