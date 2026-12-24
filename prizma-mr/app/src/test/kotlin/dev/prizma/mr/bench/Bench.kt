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
class FakeHand(val side: Side, var center: Vec3, var gap: Float? = null, var from: String = "vid838")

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

    fun step(frames: Int = 1) = repeat(frames) {
        room.hands = hands.list.map { hands.observe(it) to -it.center.z }
        stage.onDrawFrame(null)
        shadowOf(Looper.getMainLooper()).idle()
        ShadowSystemClock.advanceBy(Duration.ofMillis(16))
    }

    fun cmd(script: String, frames: Int = 6) {
        for (c in script.split(';')) { dev.prizma.mr.Debug.run(desk, c); shadowOf(Looper.getMainLooper()).idle(); step(2) }
        step(frames)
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

    fun shot(name: String) = screen().also { b ->
        val dir = File(System.getProperty("shots")!!).also { it.mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun close() { control.pause().stop().destroy(); shadowOf(Looper.getMainLooper()).idle() }
}
