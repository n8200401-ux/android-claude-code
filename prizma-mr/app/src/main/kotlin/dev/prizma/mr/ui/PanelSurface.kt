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

/** Источник картинки для окна. Создаётся в главном потоке, читается потоком рендера. */
class FrameSource(val pxW: Int, val pxH: Int) {
    val texture = SurfaceTexture(false).apply { setDefaultBufferSize(pxW, pxH) }
    val surface = Surface(texture)
    private val pending = AtomicInteger()
    private val matrix = FloatArray(16)
    private var external = 0
    private var target: Target? = null
    @Volatile private var closed = false

    /** Уже есть что показать. */
    @Volatile var ready = false; private set

    init {
        texture.setOnFrameAvailableListener { pending.incrementAndGet() }
    }

    /** Поток рендера: забирает свежую картинку. Возвращает обычную текстуру или 0. */
    fun latch(p: Painter): Int {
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

    /** Поток рендера. */
    fun release() {
        closed = true
        target?.delete()
        target = null
        texture.setOnFrameAvailableListener(null)
        surface.release()
        texture.release()
        if (external != 0) Gl.deleteTexture(external)
    }
}

/** Настоящий экран Android, спрятанный в текстуру: внутри живут обычные кнопки и браузер. */
class PanelSurface(context: Context, private val panel: Panel, dpi: Int, content: (Context) -> View) {
    val source = FrameSource(panel.pxW, panel.pxH)
    private val display: VirtualDisplay
    private val window: Host
    private var downAt = 0L
    var pressed = false; private set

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

    val root: View get() = window.root

    private fun send(action: Int, x: Float, y: Float, source: Int) {
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(if (downAt == 0L) now else downAt, now, action, x.coerceIn(0f, panel.pxW - 1f), y.coerceIn(0f, panel.pxH - 1f), 0)
        e.source = source
        val v = window.window?.decorView
        if (source == InputDevice.SOURCE_TOUCHSCREEN) v?.dispatchTouchEvent(e) else v?.dispatchGenericMotionEvent(e)
        e.recycle()
    }

    fun down(x: Float, y: Float) { pressed = true; downAt = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x, y, InputDevice.SOURCE_TOUCHSCREEN) }
    fun move(x: Float, y: Float) { if (pressed) send(MotionEvent.ACTION_MOVE, x, y, InputDevice.SOURCE_TOUCHSCREEN) }
    fun up(x: Float, y: Float) { if (pressed) { send(MotionEvent.ACTION_UP, x, y, InputDevice.SOURCE_TOUCHSCREEN); pressed = false; downAt = 0 } }
    fun cancel() { if (pressed) { send(MotionEvent.ACTION_CANCEL, 0f, 0f, InputDevice.SOURCE_TOUCHSCREEN); pressed = false; downAt = 0 } }

    private var hovering = false
    fun hover(x: Float, y: Float) {
        if (pressed) return
        send(if (hovering) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_HOVER_ENTER, x, y, InputDevice.SOURCE_MOUSE)
        hovering = true
    }
    fun hoverExit() { if (hovering) { hovering = false; send(MotionEvent.ACTION_HOVER_EXIT, -1f, -1f, InputDevice.SOURCE_MOUSE) } }

    /** Главный поток. Картинку после этого освобождает рендер. */
    fun close() {
        try { window.dismiss() } catch (_: Exception) {}
        display.release()
    }
}
