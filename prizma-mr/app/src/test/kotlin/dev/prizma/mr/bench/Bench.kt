package dev.prizma.mr.bench

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import dev.prizma.core.HandObservation
import dev.prizma.core.Joint
import dev.prizma.core.Panel
import dev.prizma.core.Side
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame
import dev.prizma.core.distance
import dev.prizma.mr.MrActivity
import dev.prizma.mr.R
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.track.CameraFrame
import dev.prizma.mr.track.HandResult
import dev.prizma.mr.track.HandSource
import dev.prizma.mr.ui.Desk
import dev.prizma.mr.ui.FrameSource
import dev.prizma.mr.ui.PanelScreen
import org.lwjgl.opengles.GLES20
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/** Окно с кнопками, нарисованное прямо в память. */
class BenchScreen(context: Context, private val panel: Panel, dpi: Int, content: (Context) -> View) : PanelScreen {
    private val root: FrameLayout
    private val dialog: Dialog
    private val bitmap = Bitmap.createBitmap(panel.pxW, panel.pxH, Bitmap.Config.ARGB_8888)
    private var downAt = 0L
    private var hovering = false

    init {
        val c = Configuration(context.resources.configuration).apply {
            densityDpi = dpi
            screenWidthDp = panel.pxW * 160 / dpi
            screenHeightDp = panel.pxH * 160 / dpi
            smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            fontScale = 1f
        }
        val themed = android.view.ContextThemeWrapper(context, R.style.App_Window).apply { applyOverrideConfiguration(c) }
        root = FrameLayout(themed).apply { addView(content(themed), FrameLayout.LayoutParams(-1, -1)) }
        dialog = Dialog(context, R.style.App_Window)
        dialog.setContentView(root)
        dialog.window!!.setLayout(panel.pxW, panel.pxH)
        dialog.show()
        layout()
    }

    private fun layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(panel.pxW, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(panel.pxH, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, panel.pxW, panel.pxH)
    }

    override fun scroll(x: Float, y: Float, dx: Float, dy: Float) { val e = dev.prizma.mr.ui.wheel(x, y, dx, dy); root.dispatchGenericMotionEvent(e); e.recycle() }

    /** Насколько прокручен самый длинный список окна. */
    fun scrolled(): Int {
        fun walk(v: View): Int = maxOf(v.scrollY, if (v is android.view.ViewGroup) (0 until v.childCount).maxOfOrNull { walk(v.getChildAt(it)) } ?: 0 else 0)
        return walk(root)
    }

    /** Середина кнопки с такой надписью в точках окна. */
    fun find(text: String): Pair<Float, Float>? {
        layout()
        fun walk(v: View): View? {
            if (v.visibility != View.VISIBLE) return null
            if (v is android.widget.TextView && v.text.toString() == text) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        val v = walk(root) ?: return null
        val r = android.graphics.Rect(0, 0, v.width, v.height)
        root.offsetDescendantRectToMyCoords(v, r)
        return r.exactCenterX() to r.exactCenterY()
    }

    fun texts(): List<String> { val out = ArrayList<String>(); fun walk(v: View) { if (v is android.widget.TextView) out += v.text.toString(); if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }; layout(); walk(root); return out }

    /** Надписи и кнопки, которые не поместились. Внутри прокрутки это нормально. */
    fun clipped(): List<String> {
        layout()
        val out = ArrayList<String>()
        fun walk(v: View, scrolled: Boolean) {
            if (v.visibility != View.VISIBLE) return
            val inside = scrolled || v is android.widget.ScrollView || v is android.widget.HorizontalScrollView || v.javaClass.name.contains("Scroll")
            if (v is android.widget.TextView && v.text.isNotEmpty()) {
                val need = (v.layout?.height ?: 0) + v.paddingTop + v.paddingBottom
                if (v.height + 1 < need) out += "сжато: ${v.text}"
                if (v.layout != null && (0 until v.lineCount).any { v.layout.getEllipsisCount(it) > 0 }) out += "обрезано: ${v.text}"
                if (!inside) {
                    val r = android.graphics.Rect(0, 0, v.width, v.height)
                    root.offsetDescendantRectToMyCoords(v, r)
                    if (r.left < 0 || r.top < 0 || r.right > panel.pxW || r.bottom > panel.pxH) out += "за краем: ${v.text}"
                }
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), inside)
        }
        walk(root, false)
        return out
    }

    fun picture(): Bitmap {
        layout()
        bitmap.eraseColor(0xFF000000.toInt())
        root.draw(Canvas(bitmap))
        return bitmap
    }

    override val source = object : FrameSource {
        private var tex = 0
        private var at = -1L
        override fun latch(p: Painter): Int {
            if (tex == 0) tex = Gl.texture(panel.pxW, panel.pxH, mips = true)
            val now = SystemClock.uptimeMillis()
            if (at < 0 || now - at > 80) {
                at = now
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                BenchGL.image(picture(), false, false)
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            }
            return tex
        }

        override fun release() = Gl.deleteTexture(tex)
    }

    private fun send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val touch = action <= MotionEvent.ACTION_CANCEL
        val e = MotionEvent.obtain(if (downAt == 0L) now else downAt, now, action, x, y, 0)
        e.source = if (touch) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_MOUSE
        if (touch) root.dispatchTouchEvent(e) else root.dispatchGenericMotionEvent(e)
        e.recycle()
    }

    override fun down(x: Float, y: Float) { downAt = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x, y) }
    override fun move(x: Float, y: Float) { if (downAt != 0L) send(MotionEvent.ACTION_MOVE, x, y) }
    override fun up(x: Float, y: Float) { if (downAt != 0L) { send(MotionEvent.ACTION_UP, x, y); downAt = 0 } }
    override fun cancel() { if (downAt != 0L) { send(MotionEvent.ACTION_CANCEL, 0f, 0f); downAt = 0 } }
    override fun hover(x: Float, y: Float) { send(if (hovering) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_HOVER_ENTER, x, y); hovering = true }
    override fun hoverExit() { if (hovering) { hovering = false; send(MotionEvent.ACTION_HOVER_EXIT, -1f, -1f) } }
    override fun close() = dialog.dismiss()
}

/** Кисть в заданном месте, как её увидела бы камера. */
class FakeHand(val side: Side, var center: Vec3, var gap: Float? = null, var from: String = "vid838", var palmToFace: Boolean = false)

class FakeHands(private val room: RoomTracker) : HandSource {
    val list = ArrayList<FakeHand>()
    private var frame: CameraFrame? = null
    override val idle = true
    override val failed = false
    override val status = "Стенд"
    override val costMs = 1f
    override fun submit(image: YuvFrame, frame: CameraFrame) { this.frame = frame }
    override fun poll() = frame?.let { f -> frame = null; HandResult(list.map { observe(it) }, f) }
    override fun close() {}

    fun observe(h: FakeHand): HandObservation {
        val m = samples.getValue(h.from).copyOf()
        val flip = (h.from != "woman") && h.side == Side.LEFT
        if (flip) for (i in 0 until Joint.COUNT) m[i * 3] = -m[i * 3]
        // На снимках ладонь повёрнута к камере, а человек в очках видит тыльную сторону.
        if (!h.palmToFace) for (i in 0 until Joint.COUNT) { m[i * 3] = -m[i * 3]; m[i * 3 + 2] = -m[i * 3 + 2] }
        fun at(i: Int) = Vec3(m[i * 3], m[i * 3 + 1], m[i * 3 + 2])
        h.gap?.let { g ->
            val p = at(Joint.INDEX_TIP) + (at(Joint.THUMB_TIP) - at(Joint.INDEX_TIP)).normalized() * (g * distance(at(Joint.WRIST), at(Joint.MIDDLE_MCP)))
            m[Joint.THUMB_TIP * 3] = p.x; m[Joint.THUMB_TIP * 3 + 1] = p.y; m[Joint.THUMB_TIP * 3 + 2] = p.z
        }
        val px = FloatArray(Joint.COUNT * 2)
        for (i in 0 until Joint.COUNT) {
            val c = Vec3(m[i * 3] + h.center.x, -m[i * 3 + 1] + h.center.y, -m[i * 3 + 2] + h.center.z)
            px[i * 2] = room.k.projectU(c); px[i * 2 + 1] = room.k.projectV(c)
        }
        return HandObservation(h.side, 0.95f, px, m)
    }

    private val samples = FakeHands::class.java.getResource("/hands.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { l -> val f = l.split(';'); f[0] to f[6].split(' ').map(String::toFloat).toFloatArray() }
}

/** Приложение целиком на столе у разработчика: настоящий рендер, настоящие окна, ненастоящая комната. */
class Bench(val w: Int = 1280, val h: Int = 640, stereo: Boolean = false, private val rotation: Int = 1, prefs: (dev.prizma.mr.Prefs) -> Unit = {}) {
    private val control = Robolectric.buildActivity(MrActivity::class.java, Intent().putExtra(MrActivity.STEREO, stereo))
    val activity: MrActivity
    val stage: Stage
    val desk: Desk
    val room: RoomTracker
    val hands: FakeHands

    init {
        BenchGL.surface(w, h)
        room = RoomTracker({ rotation }) { SystemClock.elapsedRealtimeNanos() }
        hands = FakeHands(room)
        shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.CAMERA)
        control.create()
        activity = control.get()
        activity.prefs.tutorialDone = true
        activity.prefs.steady = false
        activity.prefs.smooth = false
        activity.prefs.arcore = false
        prefs(activity.prefs)
        stage = activity.stage
        desk = activity.desk
        desk.screens = ::BenchScreen
        stage.hands = hands
        control.start().resume()
        stage.imu = null
        stage.tracker = room
        stage.onSurfaceCreated(null, null)
        // Экран 5,8 дюйма.
        stage.setGeometry(w, h, rotation, w / 132f, w / 132f)
        step(2)
    }

    /** Обычные кадры рисуются грубо, чтобы проверки шли быстро; снимок делается в полном качестве. */
    fun step(frames: Int = 1) { if (activity.prefs.quality != 0.4f) activity.prefs.quality = 0.4f; repeat(frames) { frame() } }

    private fun frame() {
        room.hands = hands.list.map { hands.observe(it) to -it.center.z }
        stage.onDrawFrame(null)
        shadowOf(Looper.getMainLooper()).idle()
        ShadowSystemClock.advanceBy(Duration.ofMillis(16))
    }

    fun cmd(script: String, frames: Int = 6) {
        for (c in script.split(';')) { dev.prizma.mr.Debug.run(desk, c); shadowOf(Looper.getMainLooper()).idle(); step(2) }
        step(frames)
    }

    fun clipped() = desk.windows.flatMap { w -> (w.surface as? BenchScreen)?.clipped().orEmpty().map { "${w.title}: $it" } }

    inline fun <reified T : dev.prizma.mr.ui.AppWindow> window() = desk.windows.firstOrNull { it is T } as T?

    /** Точка комнаты, где нарисована кнопка. */
    fun button(w: dev.prizma.mr.ui.AppWindow, text: String): Vec3 {
        val (x, y) = (w.surface as BenchScreen).find(text) ?: error("в окне «${w.title}» нет «$text»")
        val p = w.panel
        return p.pose.transform(Vec3((x / p.pxW - 0.5f) * p.width, (0.5f - y / p.pxH) * p.height, 0f))
    }

    /** Точка экрана телефона, под которой видно это место комнаты. Без очков. */
    fun onScreen(at: Vec3): Pair<Float, Float> {
        val l = room.head.inverse().transform(at)
        return ((l.x / -l.z / stage.viewX + 1) / 2 * w) to ((1 - l.y / -l.z / stage.viewY) / 2 * h)
    }

    fun tap(at: Vec3) { val (x, y) = onScreen(at); touch(x, y) }
    fun tap(w: dev.prizma.mr.ui.AppWindow, text: String) = tap(button(w, text))

    fun drag(from: Vec3, to: Vec3, frames: Int = 20) {
        for (i in 0..frames) { val (x, y) = onScreen(from + (to - from) * (i / frames.toFloat())); stage.setTouches(listOf(Stage.Touch(0, x, y))); step() }
        stage.setTouches(emptyList()); step(3)
    }

    /** Ставит руку так, чтобы щипок пришёлся в точку комнаты. */
    fun reach(h: FakeHand, at: Vec3) {
        val cam = room.head
        val want = cam.inverse().transform(at)
        repeat(3) {
            val t = dev.prizma.core.HandTracker()
            t.update(listOf(hands.observe(h)), dev.prizma.core.Pose.IDENTITY, room.k, 1_000_000L)
            val got = if (h.side == Side.LEFT) t.left.pinchPoint else t.right.pinchPoint
            h.center = h.center + (want - got)
        }
    }

    fun touch(x: Float, y: Float) { stage.setTouches(listOf(Stage.Touch(0, x, y))); step(3); stage.setTouches(emptyList()); step(3) }

    /** Что сейчас на экране телефона. */
    fun screen(): Bitmap {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b)
        val c = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = b.getInt(((h - 1 - y) * w + x) * 4)
            c[y * w + x] = 0xFF000000.toInt() or (v and 255 shl 16) or (v and 0xFF00) or (v shr 16 and 255)
        }
        return Bitmap.createBitmap(c, w, h, Bitmap.Config.ARGB_8888)
    }

    fun shot(name: String) = run { activity.prefs.quality = 1f; frame(); screen() }.also { b ->
        val dir = File(System.getProperty("shots")!!).also { it.mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun close() { control.pause().stop().destroy(); shadowOf(Looper.getMainLooper()).idle() }
}
