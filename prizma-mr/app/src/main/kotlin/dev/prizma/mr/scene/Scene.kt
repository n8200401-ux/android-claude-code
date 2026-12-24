package dev.prizma.mr.scene

import dev.prizma.core.Hand
import dev.prizma.core.Pose
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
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

    /** Два пальца это два игрока, а не масштаб окна. */
    open val twoTouches get() = false

    /** Сцене нужно знать, где север. */
    open val wantsNorth get() = false

    /** Человек внутри нарисованного мира: комнаты вокруг не видно. */
    open val away get() = false

    /** Человек нажал «вернуть всё ко мне». */
    open fun recenter(head: Pose) {}
}
