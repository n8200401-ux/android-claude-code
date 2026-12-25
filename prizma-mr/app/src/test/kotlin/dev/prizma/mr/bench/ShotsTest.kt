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
    @Test fun puzzle() {
        fun Bench.wait() { repeat(30) { Thread.sleep(15); step(5) } }
        bench().run { for (i in 0..3) { cmd("clear;puzzle ${intArrayOf(12, 24, 48, 80)[i]},$i", 10); wait(); shot("puzzle_side_$i") } }
        bench(w = 720, h = 1440, rotation = 0).run { cmd("clear;puzzle 24,3", 10); wait(); shot("puzzle_tall"); whole() }
        bench(stereo = true).run { cmd("clear;puzzle 24,1", 10); wait(); shot("puzzle_glasses") }
    }
    @Test fun sphere() {
        // На полке лежит один снимок: небо и земля.
        fun Bench.shelf() {
            val f = java.io.File(activity.filesDir, "spheres").apply { mkdirs() }
            val b = android.graphics.Bitmap.createBitmap(800, 400, android.graphics.Bitmap.Config.ARGB_8888)
            for (y in 0 until 400) for (x in 0 until 800) b.setPixel(x, y, if (y < 200) 0xFF000000.toInt() or (x / 4 shl 16) or 0x90FF else 0xFF408030.toInt() + (x / 40 % 2) * 0x202020)
            java.io.File(f, "1000.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        }
        fun Bench.go(n: String) {
            shelf(); cmd("clear;sphere", 10); repeat(10) { Thread.sleep(20); step(2) }; shot("sphere_idle_$n"); whole()
            stage.gl { stage.scene(dev.prizma.mr.scene.SphereScene::class.java)!!.open(java.io.File(activity.filesDir, "spheres/1000.jpg")) }
            repeat(20) { Thread.sleep(20); step(2) }; shot("sphere_look_$n"); whole()
            cmd("clear;sphere 1", 60); shot("sphere_shoot_$n"); whole()
        }
        bench().run { go("side") }
        bench(w = 720, h = 1440, rotation = 0).run { go("tall") }
        bench(stereo = true).run { go("glasses") }
    }
    @Test fun coaster() {
        fun Bench.load() { val s = stage.scene(dev.prizma.mr.scene.CoasterScene::class.java)!!; repeat(400) { if (!s.ready) { Thread.sleep(20); step(1) } }; check(s.ready) }
        bench().run { look(down = 28f); cmd("clear;coaster 0", 3); load(); step(200); shot("coaster_table"); whole() }
        bench(w = 720, h = 1440, rotation = 0).run { look(down = 30f); cmd("clear;coaster 1", 3); load(); step(200); shot("coaster_tall"); whole() }
        for (k in 0..2) bench(stereo = k == 1).run {
            cmd("clear;coaster ${k}${if (k == 2) "" else "real"}", 3); load(); desk.withScene(dev.prizma.mr.scene.CoasterScene::class.java) { it.sit() }
            step(65); shot("coaster_grow$k"); step(130); shot("coaster_up$k"); whole()
            val r = stage.scene(dev.prizma.mr.scene.CoasterScene::class.java)!!.ride!!
            // Поездка промотана без рисования, кадр только в нужных местах.
            for ((i, m) in listOf(128f, 172f, 200f, 300f, 420f).withIndex()) { while (r.going && r.s < m) r.step(1 / 60f); step(2); shot("coaster_ride$k$i") }
        }
    }
    @Test fun scan() {
        fun Bench.go(n: String) {
            val m = dev.prizma.scan.Codes.draw("https://example.com/menu/restaurant?table=12&lang=ru"); val c = 7
            for (y in 0 until 480) for (x in 0 until 640) { val u = (x - 220) / c; val v = (y - 130) / c; room.blank.y[y * 640 + x] = (if (x >= 220 && y >= 130 && u < m.size && v < m.size && m[v][u]) 30 else 200).toByte() }
            cmd("clear;scan", 10); repeat(40) { Thread.sleep(20); step(3) }; shot("scan_$n"); whole()
        }
        bench(w = 720, h = 1440, rotation = 0).run { go("tall") }
        bench(stereo = true).run { go("glasses") }
    }
    @Test fun typing() { bench().run { cmd("clear;browser ya.ru", 20); tap(window<dev.prizma.mr.ui.BrowserWindow>()!!, "ya.ru"); step(20); shot("typing"); whole() } }
}

/** Дверь в другие миры. */
class PortalShots : BenchCase() {
    @Test fun outside() { bench().run { for (i in 0..3) { cmd("clear;portal $i", 25); shot("portal_$i") }; whole() } }
    @Test fun inside() { bench().run { for (i in 0..3) { cmd("clear;portal $i;wait 500;pass", 100); shot("world_$i"); assertTrue(stage.scene(dev.prizma.mr.scene.PortalScene::class.java)!!.inside) } } }
    @Test fun fish() { bench().run { cmd("clear;fish", 60); shot("fish"); whole(); cmd("feed", 90); shot("fish_feed") } }
    @Test fun nature() { bench().run { cmd("clear;nature", 5); shot("nature"); whole() } }
}

/** Игры под музыку и на столе. */
class GameShots : BenchCase() {
    @Test fun hockey() { bench().run { look(30f); cmd("clear;hockey", 40); shot("hockey"); whole() } }
    @Test fun rhythm() { bench().run { cmd("clear;rhythm", 5); shot("rhythm_menu"); whole(); cmd("clear;rhythm 1", 20); val s = stage.scene(dev.prizma.mr.scene.RhythmScene::class.java)!!; for (i in 0..60) { if (s.state == dev.prizma.mr.scene.RhythmScene.State.PLAY) break; Thread.sleep(50); step(1) }; step(330); shot("rhythm"); step(30); val g = s.game!!; val n = g.notes.filter { it.state == 0 }.minBy { it.beat.time }; println("дальше ${n.beat}"); assertTrue(g.missed > 0) } }
}

class InvasionShots : BenchCase() {
    @Test fun fight() {
        bench().run {
            cmd("clear;invasion"); shot("invasion_menu"); whole()
            cmd("clear;invasion 1", 200); shot("invasion_hole"); step(90); shot("invasion_fight")
            val s = stage.scene(dev.prizma.mr.scene.InvasionScene::class.java)!!
            for (i in 0 until 900) { s.game!!.drones.firstOrNull()?.let { d -> val (x, y) = onScreen(d.pos); if (x in 0f..w.toFloat() && y in 0f..h.toFloat()) stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(0, x, y))) }; step(1); if (s.game!!.kills >= 2) break }
            shot("invasion_boom"); stage.setTouches(emptyList())
            assertTrue(s.game!!.kills >= 2, "сбито ${s.game!!.kills}")
        }
    }
    @Test fun glasses() { bench(stereo = true).run { cmd("clear;invasion 1", 330); shot("invasion_stereo") } }
}

class WeatherShots : BenchCase() {
    /** Прогноз настоящий: ответ службы сохранён в файл. */
    @Test fun weather() {
        bench().run {
            val city = dev.prizma.mr.scene.StarScene.home(stage)
            val f = dev.prizma.mr.ui.WeatherSource.parse(javaClass.getResource("/met.json")!!.readText(), java.time.ZoneId.of("Europe/Moscow"))
            assertTrue(f.hours.size > 60 && f.days(f.hours[0].time).size >= 7)
            dev.prizma.mr.ui.WeatherSource.keep(city, f)
            look(12f)
            for ((i, k) in listOf("0 1", "1 1", "4 1", "6 1", "7 1", "3 1").withIndex()) { cmd("clear;weather $k", 50); shot("weather_$i") }
            whole()
            for (k in listOf(4, 6)) { cmd("clear;weather $k 2", 50); shot("weather_room_$k") }
        }
    }
}

class StereoShots : BenchCase() {
    @Test fun home() { bench(stereo = true).run { cmd("clear;home"); hands.list += FakeHand(Side.RIGHT, Vec3(0.1f, -0.1f, -0.45f)); step(20); shot("home_stereo") } }
    @Test fun chess() { bench(stereo = true).run { cmd("clear;chess e2e4 e7e5 g1f3 b8c6", 40); look(30f); hands.list += FakeHand(Side.RIGHT, Vec3(0.06f, -0.08f, -0.4f)); step(20); shot("chess_stereo") } }
}
