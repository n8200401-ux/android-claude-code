package dev.prizma.mr.ui

import android.content.Context
import android.view.View
import dev.prizma.core.Panel
import dev.prizma.core.Pose
import dev.prizma.core.Vec3
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter

/** Окно приложения: описание и содержимое. Живёт в главном потоке, рендер видит только [panel] и [source]. */
abstract class AppWindow(
    val desk: Desk,
    val title: String,
    pxW: Int,
    pxH: Int,
    /** Ширина в метрах. */
    width: Float,
    private val dpi: Int = 320,
    val dist: Float = 1.3f,
) {
    val panel = Panel(desk.nextId(), Pose.IDENTITY, width, pxW, pxH)
    var surface: PanelScreen? = null; private set
    val stage get() = desk.stage
    val prefs get() = desk.stage.prefs
    lateinit var ui: Ui; private set

    /** Какую картинку рисует рендер. У видео это сам фильм, а не экран с кнопками. */
    open val source: FrameSource? get() = surface?.source

    /** Окно держится у края другого окна, как клавиатура под браузером. */
    @Volatile var docked: Dock? = null

    /** Угол скругления, в долях ширины. */
    open val radius get() = 0.022f

    class Dock(val to: AppWindow, val offset: (Panel, Panel) -> Pose)

    protected abstract fun build(ui: Ui): View

    open fun open(context: Context) {
        surface = desk.screens(context, panel, dpi) { c -> ui = Ui(c, this); build(ui) }
    }

    open fun closed() {}

    /** Нажали на окно без кнопок: на сам фильм. */
    open fun tapped() {}
    open fun onPause() {}
    open fun onResume() {}

    /** Раз в секунду, пока окно открыто. */
    open fun second() {}

    /** Что запомнить, чтобы открыть это окно в следующий раз: вид и подробность. null: окно не возвращается. */
    open val memo: Pair<String, String>? get() = null

    fun close() = desk.close(this)

    fun close(block: () -> Unit) { close(); block() }

    /** Часть картинки для глаза: у объёмного видео своя половина на каждый глаз. */
    open fun view(eye: Eye): FloatArray = Painter.FULL

    companion object {
        fun below(gap: Float, tilt: Float = 0.35f): (Panel, Panel) -> Pose = { p, me ->
            val rot = p.pose.rot * dev.prizma.core.Quat.axisAngle(Vec3.RIGHT, -tilt)
            val bottom = p.pose.transform(Vec3(0f, -p.height / 2 - gap, 0.05f))
            Pose(rot, bottom + rot.rotate(Vec3(0f, -me.height / 2, 0f)))
        }

        fun right(gap: Float, turn: Float = 0.35f): (Panel, Panel) -> Pose = { p, me ->
            val rot = p.pose.rot * dev.prizma.core.Quat.axisAngle(Vec3.UP, -turn)
            val side = p.pose.transform(Vec3(p.width / 2 + gap, 0f, 0f))
            Pose(rot, side + rot.rotate(Vec3(me.width / 2, 0f, 0f)))
        }
    }
}
