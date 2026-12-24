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

/** Каждый экран рисуется по-настоящему и сохраняется картинкой. Ошибка OpenGL или исключение в кадре роняют проверку. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [BenchGL.S20::class, BenchGL.S30::class, BenchGL.SUtils::class], qualifiers = "w900dp-h430dp-land-xhdpi")
class ShotsTest {
    private var bench: Bench? = null

    private fun bench(stereo: Boolean = false, w: Int = 1280, h: Int = 640, rotation: Int = 1, prefs: (dev.prizma.mr.Prefs) -> Unit = {}) = Bench(w, h, stereo, rotation, prefs).also { bench = it }

    @Before fun log() = ShadowLog.clear()

    @After
    fun clean() {
        bench?.close()
        val bad = ShadowLog.getLogs().filter { it.tag == "Prizma" && it.type >= android.util.Log.ERROR }
        for (l in bad.take(5)) { println("${l.msg} ${l.throwable ?: ""}"); l.throwable?.printStackTrace(System.out) }
        assertTrue(bad.isEmpty(), "в журнале ошибки: ${bad.size}")
    }

    // Голова немного опущена, чтобы стол был виден целиком.
    private fun Bench.lookDown(deg: Float = 22f, yaw: Float = 0f) = apply {
        room.head = Pose(Quat.axisAngle(Vec3.UP, (-yaw).toRad()) * Quat.axisAngle(Vec3.RIGHT, (-deg).toRad()), room.head.pos); step(2)
    }

    @Test fun home() { bench().run { cmd("clear;home"); shot("home") } }
    @Test fun homeStereo() { bench(stereo = true).run { cmd("clear;home"); hands.list += FakeHand(Side.RIGHT, Vec3(0.1f, -0.1f, -0.45f)); step(20); shot("home_stereo") } }
    @Test fun portrait() { bench(w = 640, h = 1280, rotation = 0).run { cmd("clear;home"); shot("portrait") } }
    @Test fun windows() { bench().run { for (c in listOf("help", "settings 0", "settings 1", "settings 2", "clock", "note", "chesswin", "browser", "gallery")) { cmd("clear;$c"); shot("win_" + c.replace(' ', '_')) } } }
    @Test fun tools() { bench().run { for (c in listOf("balls", "balloons", "sketch", "ruler", "planets")) { cmd("clear;$c", 60); shot("tool_$c") } } }
    @Test fun chess() { bench().run { cmd("clear;chess e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6 d7c6", 60); lookDown(30f); step(30); shot("chess") } }
    @Test fun chessStereo() { bench(stereo = true).run { cmd("clear;chess e2e4 e7e5 g1f3 b8c6", 60); lookDown(30f); hands.list += FakeHand(Side.RIGHT, Vec3(0.06f, -0.08f, -0.4f)); step(30); shot("chess_stereo") } }
}
