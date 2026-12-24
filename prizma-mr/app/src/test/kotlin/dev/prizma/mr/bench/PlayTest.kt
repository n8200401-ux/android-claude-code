package dev.prizma.mr.bench

import dev.prizma.chess.square
import dev.prizma.core.Side
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.mr.scene.ChessScene
import dev.prizma.mr.ui.BrowserWindow
import dev.prizma.mr.ui.ChessWindow
import dev.prizma.mr.ui.HomeWindow
import dev.prizma.mr.ui.KeyboardWindow
import dev.prizma.mr.ui.NoteWindow
import dev.prizma.mr.ui.SettingsWindow
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Приложением пользуются как человек: касаниями, щипком, взглядом и кнопкой. */
class TouchPlay : BenchCase() {
    private fun Bench.sq(s: String): Vec3 { val t = stage.scene(ChessScene::class.java)!!.table; return t.pose.transform(t.squareCenter(square(s))) }

    @Test
    fun `касанием открывается окно из меню`() {
        bench().run {
            cmd("clear;home")
            tap(window<HomeWindow>()!!, "Шахматы")
            assertNotNull(window<ChessWindow>())
            assertNull(window<HomeWindow>(), "меню закрылось само")
            tap(window<ChessWindow>()!!, "Вдвоём на одном телефоне")
            step(5)
            assertNotNull(stage.scene(ChessScene::class.java), "доска появилась")
            shot("play_chess_menu")
        }
    }

    @Test
    fun `ход делается двумя касаниями и перетаскиванием`() {
        bench().run {
            cmd("clear;chess"); look(30f); step(10)
            tap(sq("e2")); step(5); shot("play_selected")
            tap(sq("e4")); step(20)
            assertEquals(1, desk.chess!!.read { it.moves.size }, "ход e2e4 касаниями")
            drag(sq("e7"), sq("e5")); step(20)
            assertEquals(2, desk.chess!!.read { it.moves.size }, "ход e7e5 перетаскиванием")
            drag(sq("e4"), sq("e6")); step(20)
            assertEquals(2, desk.chess!!.read { it.moves.size }, "невозможный ход не принят")
        }
    }

    @Test
    fun `заметка пишется с экранной клавиатуры`() {
        bench().run {
            cmd("clear;note")
            val n = window<NoteWindow>()!!
            tap(n.panel.pose.pos)
            val k = assertNotNull(window<KeyboardWindow>(), "клавиатура открылась")
            shot("play_keyboard")
            look(18f)
            for (c in listOf("д", "о", "м")) tap(k, c)
            assertTrue(activity.prefs.notes.contains("дом", ignoreCase = true), "в заметке: ${activity.prefs.notes}")
            assertTrue(clipped().isEmpty(), clipped().joinToString("\n"))
        }
    }

    @Test
    fun `настройки меняются и окно закрывается крестиком`() {
        bench().run {
            cmd("clear;settings")
            val w = window<SettingsWindow>()!!
            tap(w, "Shinecon"); assertEquals("shinecon", activity.prefs.viewerId)
            val p = w.panel
            tap(p.pose.transform(Vec3(p.closeX, p.barY, 0f)))
            assertNull(window<SettingsWindow>(), "крестик закрыл окно")
        }
    }
}

class HandPlay : BenchCase() {
    private fun Bench.sq(s: String): Vec3 { val t = stage.scene(ChessScene::class.java)!!.table; return t.pose.transform(t.squareCenter(square(s))) }

    @Test
    fun `фигура берётся щипком и ставится рукой`() {
        bench(stereo = true).run {
            cmd("clear;chess"); look(32f); step(10)
            val h = FakeHand(Side.RIGHT, Vec3(0f, 0f, -0.45f), gap = 0.9f)
            hands.list += h
            val up = Vec3(0f, 0.05f, 0f)
            val from = sq("e2") + up
            val to = sq("e4") + up
            reach(h, from); step(8)
            h.gap = 0.1f; reach(h, from); step(8)
            shot("play_pinch")
            assertNotNull(stage.scene(ChessScene::class.java)!!.table.held, "фигура в руке")
            for (i in 1..20) { reach(h, from + (to - from) * (i / 20f) + Vec3(0f, 0.04f, 0f)); step() }
            reach(h, to); step(6)
            shot("play_carry")
            h.gap = 0.9f; reach(h, to); step(20)
            assertEquals("e2e4", desk.chess!!.read { g -> g.moves.joinToString { it.toString() } })
        }
    }

    @Test
    fun `взгляд и кнопка нажимают без рук`() {
        bench(stereo = true).run {
            cmd("clear;home")
            val at = button(window<HomeWindow>()!!, "Браузер")
            val d = (at - room.head.pos).normalized()
            look(-Math.toDegrees(kotlin.math.asin(d.y).toDouble()).toFloat(), Math.toDegrees(kotlin.math.atan2(d.x, -d.z).toDouble()).toFloat())
            step(4); shot("play_gaze")
            stage.button = true; step(4); stage.button = false; step(4)
            assertNotNull(window<BrowserWindow>(), "браузер открылся")
        }
    }

    @Test
    fun `окно переносится за полоску рукой`() {
        bench(stereo = true).run {
            cmd("clear;clock")
            val p = desk.windows.single().panel
            val was = p.pose.pos
            // Кулак поверх окна двигает его вместе с рукой.
            val h = FakeHand(Side.RIGHT, Vec3(0.03f, -0.06f, -0.45f), from = "fist")
            hands.list += h
            step(20)
            for (i in 1..20) { h.center = h.center + Vec3(0.005f, 0.002f, 0f); step() }
            step(20)
            shot("play_fist")
            assertTrue(distance(was, p.pose.pos) > 0.1f, "окно сдвинулось: $was -> ${p.pose.pos}")
        }
    }

    @Test
    fun `пауза, возврат и смена режима ничего не ломают`() {
        bench(stereo = true).run {
            cmd("clear;help", 3); whole(); shot("help_stereo")
            cmd("clear;planets;home", 5)
            desk.pause(); step(2); desk.resume(); step(2)
            activity.setStereo(false); step(3); activity.setStereo(true); step(3)
            cmd("scene space", 5); cmd("scene cinema", 10); cmd("scene room", 5)
            desk.recenter(); step(5)
            cmd("clear", 5)
            assertTrue(desk.windows.isEmpty() && stage.scenes.isEmpty())
        }
    }
}
