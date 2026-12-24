package dev.prizma.mr.bench

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Side
import dev.prizma.core.Vec3
import dev.prizma.core.toRad
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.test.assertTrue

/** Общая часть проверок на стенде. Ошибка OpenGL или исключение в кадре роняют проверку. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [BenchGL.S20::class, BenchGL.S30::class, BenchGL.SUtils::class], qualifiers = "w900dp-h430dp-land-xhdpi")
abstract class BenchCase {
    private var bench: Bench? = null

    fun bench(stereo: Boolean = false, w: Int = 1280, h: Int = 640, rotation: Int = 1, prefs: (dev.prizma.mr.Prefs) -> Unit = {}) = Bench(w, h, stereo, rotation, prefs).also { bench = it }

    // Голова немного опущена, чтобы стол был виден целиком.
    fun Bench.look(down: Float = 0f, yaw: Float = 0f) = apply {
        room.head = Pose(Quat.axisAngle(Vec3.UP, (-yaw).toRad()) * Quat.axisAngle(Vec3.RIGHT, (-down).toRad()), room.head.pos); step(2)
    }

    fun Bench.whole() = assertTrue(clipped().isEmpty(), clipped().joinToString("\n"))

    @Before fun log() = ShadowLog.clear()

    @After
    fun clean() {
        bench?.close()
        val bad = ShadowLog.getLogs().filter { it.tag == "Prizma" && it.type >= android.util.Log.ERROR }
        for (l in bad.take(5)) { println("${l.msg} ${l.throwable ?: ""}"); l.throwable?.printStackTrace(System.out) }
        assertTrue(bad.isEmpty(), "в журнале ошибки: ${bad.size}")
    }
}

/** Каждый экран рисуется по-настоящему и сохраняется картинкой. */
class WindowShots : BenchCase() {
    @Test fun home() { bench().run { cmd("clear;home"); shot("home"); whole() } }
    @Test fun portrait() { bench(w = 640, h = 1280, rotation = 0).run { cmd("clear;home"); shot("portrait") } }
    @Test fun windows() { bench().run { val bad = ArrayList<String>(); for (c in listOf("help", "settings 0", "settings 1", "settings 2", "clock", "note", "chesswin", "browser", "gallery")) { cmd("clear;$c"); shot("win_" + c.replace(' ', '_')); bad += clipped() }; assertTrue(bad.isEmpty(), bad.joinToString("\n")) } }
}

class SceneShots : BenchCase() {
    @Test fun tools() { bench().run { for (c in listOf("balls", "sketch", "ruler", "planets")) { cmd("clear;$c", 40); shot("tool_$c"); whole() } } }
    @Test fun balloons() { bench().run { cmd("clear;balloons", 200); shot("tool_balloons") } }
    @Test fun chess() { bench().run { cmd("clear;chess e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6 d7c6", 40); look(30f); step(20); shot("chess") } }
}

/** Лупа, субтитры и небо. */
class SightShots : BenchCase() {
    @Test fun loupe() { bench().run { cmd("clear;loupe 4", 20); shot("loupe"); whole(); cmd("loupemode 1", 5); shot("loupe_sharp"); cmd("loupemode 3", 5); shot("loupe_yellow") } }
    @Test fun looks() { bench().run { cmd("clear", 5); for (i in 1..4) { cmd("look $i", 5); shot("look_$i") } } }
    @Test fun captions() { bench().run { cmd("clear;captions привет, как дела|сегодня вечером идём смотреть на звёзды|возьми тёплую куртку", 20); shot("captions"); whole() } }
    @Test fun sky() { bench().run { room.head = Pose(Quat.axisAngle(Vec3.RIGHT, 0.45f), room.head.pos); cmd("clear;sky", 60); shot("sky"); whole(); look(0f); step(10); shot("sky_panel"); look(-50f, 60f); shot("sky_up"); cmd("scene space;clear;sky", 20); shot("sky_space") } }
    @Test fun typing() { bench().run { cmd("clear;browser ya.ru", 20); tap(window<dev.prizma.mr.ui.BrowserWindow>()!!, "ya.ru"); step(20); shot("typing"); whole() } }
}

class StereoShots : BenchCase() {
    @Test fun home() { bench(stereo = true).run { cmd("clear;home"); hands.list += FakeHand(Side.RIGHT, Vec3(0.1f, -0.1f, -0.45f)); step(20); shot("home_stereo") } }
    @Test fun chess() { bench(stereo = true).run { cmd("clear;chess e2e4 e7e5 g1f3 b8c6", 40); look(30f); hands.list += FakeHand(Side.RIGHT, Vec3(0.06f, -0.08f, -0.4f)); step(20); shot("chess_stereo") } }
}
