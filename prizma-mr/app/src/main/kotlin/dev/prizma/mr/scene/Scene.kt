package dev.prizma.mr.scene

import dev.prizma.core.Hand
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.scene.ChessTable
import dev.prizma.scene.ScenePointer

/** Всё, что сцене нужно знать о текущем кадре. */
class Tick(
    val head: Pose,
    val pointers: List<ScenePointer>,
    val hands: List<Hand>,
    val surfaces: List<Surface>,
    val dt: Float,
    val timeNs: Long,
    /** Номера указателей, которые уже заняты другой сценой. */
    val taken: MutableSet<Int>,
    /** Куда упёрлись лучи: сцена кладёт сюда точку, рендер ставит в неё курсор. */
    val aims: MutableMap<Int, Vec3>,
) {
    fun free() = pointers.filter { it.id !in taken }
}

/** Живая вещь в комнате. Все методы вызываются в потоке рендера. */
abstract class Scene(protected val stage: Stage) {
    open fun update(t: Tick) {}
    open fun draw(p: Painter, eye: Eye) {}
    open fun stop() {}

    /** Во сколько раз темнее становится комната, пока сцена открыта. */
    open val dim get() = 1f

    /** Рисует то, что дальше всех предметов: небо, другой мир. [room] показывает комнату. */
    open fun backdrop(p: Painter, eye: Eye, room: () -> Unit) {}

    /** Середина главной вещи. Если она встала за кадром, стрелка подскажет, куда смотреть. */
    open val focus: Vec3? get() = null
    val guide = dev.prizma.core.Guide()

    /** Два пальца это два игрока, а не масштаб окна. */
    open val twoTouches get() = false

    /** Сценой правят джойстиком пульта. */
    open val wantsStick get() = false

    /** Сцене нужно знать, где север. */
    open val wantsNorth get() = false

    /** Человек внутри нарисованного мира: комнаты вокруг не видно. */
    open val away get() = false

    /** Телефон держат боком, и слева во весь экран стоит высокий пульт: сцене остаётся правая часть, туда и поворот. */
    protected val sideways get() = !stage.prefs.stereo && stage.viewX > stage.viewY
    protected fun beside(head: Pose) = if (!sideways) head else Pose(Quat.axisAngle(Vec3.UP, -kotlin.math.atan(0.34f * stage.viewX)) * head.rot, head.pos)

    /** Место на столе для вещи шириной [size]. На экране она стоит к человеку ровно, даже если сдвинута вбок. */
    protected fun onTable(head: Pose, size: Float): Pose {
        val p = ChessTable.place(beside(head), 1, stage.tracker?.surfaces.orEmpty(), size)
        val f = Vec3(head.forward.x, 0f, head.forward.z)
        return if (sideways && f.length > 0.2f) Pose(Quat.facing(-f), p.pos) else p
    }

    /** Человек нажал «вернуть всё ко мне». */
    open fun recenter(head: Pose) {}
}
