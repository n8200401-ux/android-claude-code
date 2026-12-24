package dev.prizma.mr.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.app.Presentation
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import dev.prizma.core.Panel
import dev.prizma.mr.R
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Target
import java.util.concurrent.atomic.AtomicInteger

/** Картинка, которая меняется сама: окно, фильм, фотография. Читается потоком рендера. */
interface FrameSource {
    /** Забирает свежий кадр. Возвращает обычную текстуру или 0, если показывать пока нечего. */
    fun latch(p: Painter): Int
    fun release()
}

/** Кадры приходят через поверхность Android. Создаётся в главном потоке. */
class SurfaceSource(private val pxW: Int, private val pxH: Int) : FrameSource {
    val texture = SurfaceTexture(false).apply { setDefaultBufferSize(pxW, pxH) }
    val surface = Surface(texture)
    private val pending = AtomicInteger()
    private val matrix = FloatArray(16)
    private var external = 0
    private var target: Target? = null
    @Volatile private var closed = false

    /** Уже есть что показать. */
    @Volatile private var ready = false

    init {
        texture.setOnFrameAvailableListener { pending.incrementAndGet() }
    }

    override fun latch(p: Painter): Int {
        if (closed) return 0
        if (external == 0) {
            external = Gl.externalTexture()
            texture.attachToGLContext(external)
            target = Target(pxW, pxH, mips = true)
        }
        if (pending.getAndSet(0) > 0) {
            texture.updateTexImage()
            texture.getTransformMatrix(matrix)
            p.copyExternal(external, matrix, target!!)
            ready = true
        }
        return if (ready) target!!.texture else 0
    }

    override fun release() {
        closed = true
        target?.delete()
        target = null
        texture.setOnFrameAvailableListener(null)
        surface.release()
        texture.release()
        if (external != 0) Gl.deleteTexture(external)
    }
}

/** Содержимое окна: кнопки, которые можно нажимать, и их картинка. */
/** Событие колёсика мыши: его понимают и страницы браузера, и обычные списки. */
fun wheel(x: Float, y: Float, dx: Float, dy: Float): MotionEvent {
    val now = SystemClock.uptimeMillis()
    val p = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
    val c = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; setAxisValue(MotionEvent.AXIS_VSCROLL, dy); setAxisValue(MotionEvent.AXIS_HSCROLL, dx) }
    return MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
}

interface PanelScreen {
    val source: FrameSource
    fun down(x: Float, y: Float)
    fun move(x: Float, y: Float)
    fun up(x: Float, y: Float)
    fun cancel()
    fun hover(x: Float, y: Float)
    fun hoverExit()
    /** Прокрутка колёсиком: столько щелчков вбок и вверх. */
    fun scroll(x: Float, y: Float, dx: Float, dy: Float) {}

    /** Главный поток. Картинку после этого освобождает рендер. */
    fun close()
}

/** Настоящий экран Android, спрятанный в текстуру: внутри живут обычные кнопки и браузер. */
class PanelSurface(context: Context, private val panel: Panel, dpi: Int, content: (Context) -> View) : PanelScreen {
    override val source = SurfaceSource(panel.pxW, panel.pxH)
    private val display: VirtualDisplay
    private val window: Host
    private var downAt = 0L
    private var pressed = false

    private class Host(outer: Context, d: Display, private val content: (Context) -> View) : Presentation(outer, d, R.style.App_Window) {
        lateinit var root: View
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window!!.setFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            root = content(context)
            setContentView(root)
        }
    }

    init {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        display = dm.createVirtualDisplay(
            "prizma-${panel.id}", panel.pxW, panel.pxH, dpi, source.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
        )
        window = Host(context, display.display, content)
        window.setCancelable(false)
        window.show()
    }

    private fun send(action: Int, x: Float, y: Float, source: Int) {
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(if (downAt == 0L) now else downAt, now, action, x.coerceIn(0f, panel.pxW - 1f), y.coerceIn(0f, panel.pxH - 1f), 0)
        e.source = source
        val v = window.window?.decorView
        if (source == InputDevice.SOURCE_TOUCHSCREEN) v?.dispatchTouchEvent(e) else v?.dispatchGenericMotionEvent(e)
        e.recycle()
    }

    override fun down(x: Float, y: Float) { pressed = true; downAt = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x, y, InputDevice.SOURCE_TOUCHSCREEN) }
    override fun move(x: Float, y: Float) { if (pressed) send(MotionEvent.ACTION_MOVE, x, y, InputDevice.SOURCE_TOUCHSCREEN) }
    override fun up(x: Float, y: Float) { if (pressed) { send(MotionEvent.ACTION_UP, x, y, InputDevice.SOURCE_TOUCHSCREEN); pressed = false; downAt = 0 } }
    override fun cancel() { if (pressed) { send(MotionEvent.ACTION_CANCEL, 0f, 0f, InputDevice.SOURCE_TOUCHSCREEN); pressed = false; downAt = 0 } }

    private var hovering = false
    override fun hover(x: Float, y: Float) {
        if (pressed) return
        send(if (hovering) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_HOVER_ENTER, x, y, InputDevice.SOURCE_MOUSE)
        hovering = true
    }
    override fun hoverExit() { if (hovering) { hovering = false; send(MotionEvent.ACTION_HOVER_EXIT, -1f, -1f, InputDevice.SOURCE_MOUSE) } }

    override fun scroll(x: Float, y: Float, dx: Float, dy: Float) { val e = wheel(x, y, dx, dy); window.window?.decorView?.dispatchGenericMotionEvent(e); e.recycle() }

    override fun close() {
        try { window.dismiss() } catch (_: Exception) {}
        display.release()
    }
}
