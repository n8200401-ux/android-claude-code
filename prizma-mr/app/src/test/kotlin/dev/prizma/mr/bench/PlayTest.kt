package dev.prizma.mr.bench

import dev.prizma.chess.square
import dev.prizma.core.Pose
import dev.prizma.core.Quat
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
import kotlin.test.assertFalse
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
            tap(tile("Шахматы"))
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

/** То, что раньше проверялось только глазами: бросок в кольцо, рисунок, рулетка, бот, превращение пешки, сеть. */
class ToolPlay : BenchCase() {
    @Test fun ballThrow() {
        bench().run {
            cmd("clear;balls", 60)
            val s = stage.scene(dev.prizma.mr.scene.BallScene::class.java)!!
            val b = s.world.balls.first()
            s.hoop(true); step(2)
            // Схватить и махнуть пальцем вверх и вперёд.
            step(60)
            look(35f)
            for (k in 0 until 200) if (distance(b.pos, room.head.pos) > 2.2f || b.vel.length > 0.3f) step(1) else break
            shot("balls_rest")
            val from = b.pos
            look(Math.toDegrees(kotlin.math.asin(((room.head.pos.y - from.y) / distance(from, room.head.pos)).toDouble())).toFloat())
            val (x, y) = onScreen(from)
            assertTrue(x in 0f..w.toFloat() && y in 0f..h.toFloat(), "мяч виден на экране: $x $y, лежит в $from")
            stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(0, x, y))); step(6)
            assertTrue(b.heldBy >= 0, "мяч схвачен")
            for (k in 1..8) { stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(0, x, y - k * 28f))); step(1) }
            stage.setTouches(emptyList()); step(1)
            assertTrue(b.heldBy < 0 && b.vel.length > 1f, "мяч полетел: ${b.vel}")
            step(20); shot("balls_throw")
        }
    }

    @Test fun drawing() {
        bench().run {
            cmd("clear;sketch", 30); shot("sketch_empty")
            val s = stage.scene(dev.prizma.mr.scene.SketchScene::class.java)!!
            fun stroke(y: Float) { for (k in 0..20) { stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(0, w * (0.62f + k * 0.015f), h * (y + 0.1f * kotlin.math.sin(k * 0.6f))))); step(1) }; stage.setTouches(emptyList()); step(2) }
            stroke(0.3f); stroke(0.5f)
            shot("sketch_two")
            assertEquals(2, s.sketch.strokes.size)
            s.undo(); step(2)
            assertEquals(1, s.sketch.strokes.size)

            // Альбом: рисунок остаётся, даже если уйти на чистый лист или закрыть рисование.
            stroke(0.4f); step(110)
            val win = window<dev.prizma.mr.ui.SketchWindow>()!!
            assertEquals("1 из 1", s.let { "${it.page} из ${it.pages}" })
            tap(win, "Новый"); step(4)
            assertEquals(0, s.sketch.strokes.size); assertEquals(2, s.page); assertEquals(2, s.pages)
            stroke(0.35f)
            stage.gl { s.turn(-1) }; step(6)
            assertEquals(2, s.sketch.strokes.size); assertEquals(1, s.page); assertEquals(2, s.pages)
            step(60); shot("sketch_album")
            cmd("clear;sketch", 30)
            val again = stage.scene(dev.prizma.mr.scene.SketchScene::class.java)!!
            assertTrue(again !== s)
            assertEquals(2, again.pages); assertEquals(2, again.page); assertEquals(1, again.sketch.strokes.size)
            assertTrue("2 из 2" in (window<dev.prizma.mr.ui.SketchWindow>()!!.surface as BenchScreen).texts())
            shot("sketch_again")
            // Стёртый лист из альбома пропадает.
            stage.gl { again.clear(); again.turn(-1) }; step(4)
            assertEquals(1, again.pages); assertEquals(2, again.sketch.strokes.size)
        }
    }

    @Test fun puzzle() {
        bench().run {
            cmd("clear;puzzle 12", 30)
            val cls = dev.prizma.mr.scene.PuzzleScene::class.java
            fun scene() = stage.scene(cls)!!
            fun ready() { repeat(40) { Thread.sleep(15); step(5) }; assertNotNull(scene().game) }
            ready(); shot("puzzle_start")
            val g = scene().game!!
            assertEquals(12, g.bits.size); assertEquals(0, g.placed)
            // Деталь несут пальцем на место.
            val b = g.bits[4]
            drag(scene().spot(b), scene().home(b) + Vec3(0.01f, -0.008f, 0f)); step(4)
            assertEquals(1, g.placed)
            // Две соседние соединяются в стороне от рамки.
            val c = g.bits[0]; val d = g.bits[1]
            val at = scene().spot(d) + (scene().home(c) - scene().home(d))
            drag(scene().spot(c), at); step(4)
            assertEquals(2, g.chunk(c).bits.size); assertEquals(1, g.placed)
            shot("puzzle_joined")

            // Закрыли и открыли: всё на месте.
            cmd("clear;puzzle", 30); ready()
            val again = scene().game!!
            assertTrue(again !== g); assertEquals(1, again.placed); assertEquals(2, again.chunk(again.bits[0]).bits.size)
            shot("puzzle_again")
            for (x in again.bits) if (!again.chunk(x).set) { drag(scene().spot(x), scene().home(x)); step(3) }
            assertTrue(again.done); step(20); shot("puzzle_won")
            step(160); shot("puzzle_whole")
            assertTrue(stage.prefs.puzzleBest.startsWith("12:"))

            // Снимок комнаты: на картинке комната, а пазла и окон нет.
            tap(window<dev.prizma.mr.ui.PuzzleWindow>()!!, "Моя комната"); ready()
            assertTrue(scene().game !== again)
            shot("puzzle_room")
        }
    }

    /** Круговой снимок сверяется с нарисованной комнатой: каждая точка должна лежать на своём месте. */
    @Test fun sphere() {
        bench().run {
            room.measured = false
            cmd("clear;sphere 1", 6)
            val s = stage.scene(dev.prizma.mr.scene.SphereScene::class.java)!!
            val plan = dev.prizma.scene.Sphere(0f)
            shot("sphere_start")
            var from = Vec3.FORWARD
            for ((n, d) in plan.dots.sortedBy { -kotlin.math.round(it.dir.y * 10) * 100 + kotlin.math.atan2(it.dir.x, -it.dir.z) }.withIndex()) {
                val up = if (kotlin.math.abs(d.dir.y) > 0.99f) Vec3(d.dir.x + 0.3f, d.dir.y, d.dir.z - 0.2f).normalized() else d.dir
                // Голова поворачивается плавно и замирает на точке.
                for (i in 1..14) { room.head = Pose(Quat.facing(-dev.prizma.core.lerp(from, up, i / 14f).normalized()), room.head.pos); step() }
                from = up
                step(30)
                if (n == 9) shot("sphere_half")
                if (s.state != dev.prizma.mr.scene.SphereScene.State.SHOOT) break
            }
            assertTrue(s.state != dev.prizma.mr.scene.SphereScene.State.SHOOT, "осталось точек ${s.left}")
            repeat(200) { if (s.state != dev.prizma.mr.scene.SphereScene.State.LOOK) { Thread.sleep(20); step() } }
            assertEquals(dev.prizma.mr.scene.SphereScene.State.LOOK, s.state)
            val b = android.graphics.BitmapFactory.decodeFile(s.file!!.path)
            java.io.File(System.getProperty("shots") ?: "build/shots", "sphere_map.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            assertEquals(3200, b.width)
            var bad = 0; var all = 0
            for (x in 50 until 3200 step 100) for (y in 50 until 1600 step 50) {
                val lon = (x / 3200f - 0.5f) * 6.2831853f; val lat = (0.5f - y / 1600f) * 3.1415927f
                val dir = Vec3(kotlin.math.sin(lon) * kotlin.math.cos(lat), kotlin.math.sin(lat), -kotlin.math.cos(lon) * kotlin.math.cos(lat))
                val want = room.color(dev.prizma.core.Ray(room.head.pos, dir)); val c = b.getPixel(x, y)
                val off = kotlin.math.abs(android.graphics.Color.red(c) / 255f - want.x) + kotlin.math.abs(android.graphics.Color.green(c) / 255f - want.y) + kotlin.math.abs(android.graphics.Color.blue(c) / 255f - want.z)
                all++; if (off > 0.35f) bad++
            }
            println("не совпало $bad из $all")
            assertTrue(bad < all * 0.04f, "не совпало $bad из $all")
            look(0f, 40f); step(130); shot("sphere_inside")
            // Дверь открывается на полке: в комнате висит кусочек того же места.
            tap(window<dev.prizma.mr.ui.SphereWindow>()!!, "Дверь сюда"); step(5); look(0f, 40f); repeat(40) { Thread.sleep(15); step(4) }; look(0f, 75f)
            assertNotNull(stage.scene(dev.prizma.mr.scene.PortalScene::class.java)); shot("sphere_door")
        }
    }

    /** Горки: сесть, поймать шар взглядом и пальцем, доехать, прокатиться ещё, выйти к столу. */
    @Test fun coaster() {
        bench().run {
            // Нажали раньше, чем горки достроились.
            cmd("clear;coaster 0sit", 1); val early = stage.scene(dev.prizma.mr.scene.CoasterScene::class.java)!!
            repeat(400) { if (!early.ready) { Thread.sleep(20); step(1) } }; step(3); assertTrue(early.aboard)
            cmd("clear;coaster 0", 5)
            val s = stage.scene(dev.prizma.mr.scene.CoasterScene::class.java)!!
            repeat(400) { if (!s.ready) { Thread.sleep(20); step(1) } }
            val w = window<dev.prizma.mr.ui.CoasterWindow>()!!; val r = s.ride!!
            look(down = 25f)
            step(120); assertTrue(r.going && r.s > 0f, "поезд ездит по столу сам"); assertTrue(!s.away)
            tap(w, "Сесть в вагон"); step(20); assertTrue(s.aboard); step(200)
            assertTrue(s.away && r.going, "поехали"); shot("coaster_down")
            fun to(b: dev.prizma.scene.Ride.Balloon) { while (r.s < b.s - 14f) r.step(1 / 60f); step(1) }
            fun place(b: dev.prizma.scene.Ride.Balloon) = s.place(b.at)
            // Повернуть голову к шару.
            val a = r.balloons[2]; to(a)
            val home = room.head
            repeat(30) { if (!a.popped) { val d = place(a) - room.head.pos; room.head = dev.prizma.core.Pose(dev.prizma.core.Quat.facing(-d), room.head.pos); step(1) } }
            assertTrue(a.popped, "шар лопнул от взгляда"); assertEquals(1, r.score)
            room.head = home; step(1)
            val b = r.balloons.drop(3).first { q -> to(q); val (x, y) = onScreen(place(q)); x in 500f..1150f && y in 60f..560f && !q.popped }
            val (x, y) = onScreen(place(b)); touch(x, y); assertTrue(b.popped, "шар лопнул от пальца")
            while (r.s < r.track.length - 8f) r.step(1 / 60f); step(200)
            assertTrue(!r.going && s.away); assertTrue(stage.prefs.coasterBest >= 2)
            shot("coaster_end")
            tap(w, "Ещё круг"); step(80); assertTrue(r.going && r.score == 0)
            tap(w, "Выйти"); step(120); assertTrue(!s.away && !s.aboard)
            assertEquals(emptyList(), clipped())
        }
    }

    /** Код перед камерой: появляется рамка и кнопка, само ничего не открывается. */
    @Test fun scanner() {
        bench().run {
            fun card(text: String) { val m = dev.prizma.scan.Codes.draw(text); val c = 6; for (y in 0 until 480) for (x in 0 until 640) { val u = (x - 200) / c; val v = (y - 150) / c; room.blank.y[y * 640 + x] = (if (x >= 200 && y >= 150 && u < m.size && v < m.size && m[v][u]) 30 else 200).toByte() } }
            fun wait(ok: () -> Boolean) { repeat(100) { if (!ok()) { Thread.sleep(20); step(3) } }; assertTrue(ok()) }
            cmd("clear;scan", 20); shot("scan_empty")
            val w = window<dev.prizma.mr.ui.ScanWindow>()!!
            fun says(s: String) = (w.surface as BenchScreen).texts().any { s in it }
            card("https://ru.wikipedia.org/wiki/QR"); wait { says("ru.wikipedia.org") }
            step(6); shot("scan_link"); assertEquals(emptyList(), clipped())
            assertNull(window<BrowserWindow>(), "само не открылось")
            card("WIFI:T:WPA;S:Дом;P:secret12;;"); wait { says("secret12") }
            card("купить хлеб"); wait { says("купить хлеб") }
            tap(w, "В заметки"); step(3); assertTrue("купить хлеб" in stage.prefs.notes)

            // Хозяин шахмат показывает код, гость его видит.
            card(dev.prizma.scan.Codes.chess("ABCD2345")); wait { says("Играть") }
            tap(w, "Играть"); step(10)
            assertNotNull(window<ChessWindow>()); assertNotNull(desk.chess); assertEquals("ABCD2345", desk.chess!!.code)
            cmd("clear;host", 5); cmd("chesswin", 20); shot("scan_host")
            assertEquals(emptyList(), clipped())
        }
    }

    /** Взглядом: нажал коротко, взял деталь, посмотрел на место, нажал ещё раз. */
    @Test fun puzzleByGaze() {
        bench(stereo = true).run {
            cmd("clear;puzzle 12", 10); repeat(30) { Thread.sleep(15); step(5) }
            val s = stage.scene(dev.prizma.mr.scene.PuzzleScene::class.java)!!
            val g = s.game!!
            fun click(at: Vec3) { room.head = Pose(Quat.facing(room.head.pos - at), room.head.pos); step(8); stage.button = true; step(4); stage.button = false; step(4) }
            for ((n, b) in g.bits.withIndex()) {
                click(s.spot(b)); click(s.home(b))
                assertEquals(n + 1, g.placed, "деталь $n")
            }
            assertTrue(g.done); step(200); shot("puzzle_gaze")
        }
    }

    @Test fun workspace() {
        bench().run {
            cmd("clear;browser https://ya.ru;clock", 40)
            fun places() = desk.windows.associate { it.title to desk.stage.head.let { h -> dev.prizma.core.Layout.level(h).inverse().transform(it.panel.targetPose.pos) } }
            val clock = window<dev.prizma.mr.ui.ClockWindow>()!!
            clock.panel.place(clock.panel.targetPose, 0.8f)
            val was = places()
            stage.ui { desk.pause(); desk.closeAll() }; step(5)
            assertTrue(desk.windows.isEmpty())
            look(0f, 120f); step(5)
            var ok = false
            stage.ui { ok = desk.restore() }; step(30)
            assertTrue(ok)
            assertEquals(was.keys, places().keys)
            assertEquals(0.8f, window<dev.prizma.mr.ui.ClockWindow>()!!.panel.width, 0.01f)
            shot("workspace_back")
            val now = places()
            // Между собой окна стоят так же, как стояли.
            assertEquals(dev.prizma.core.distance(was["Браузер"]!!, was["Часы"]!!), dev.prizma.core.distance(now["Браузер"]!!, now["Часы"]!!), 0.02f)
            assertTrue(now.values.all { it.z < 0 }, "окна впереди: $now")

            // Всё убрали: в следующий раз пусто. Выключили память: тоже.
            stage.ui { desk.clear(); desk.pause(); ok = desk.restore() }; step(3)
            assertFalse(ok)
            cmd("clock", 10)
            stage.ui { stage.prefs.keepWindows = false; desk.pause(); desk.closeAll(); ok = desk.restore() }; step(3)
            assertFalse(ok)
        }
    }

    @Test fun ruler() {
        bench().run {
            look(30f)
            cmd("clear;ruler", 5)
            val s = stage.scene(dev.prizma.mr.scene.RulerScene::class.java)!!
            // Две точки на столе в 50 см друг от друга.
            val t = room.surfaces.filter { it.normal.y > 0.9f }.maxBy { it.pose.pos.y }.pose.pos
            val a = t + Vec3(0.10f, 0f, 0.05f)
            val b = t + Vec3(0.40f, 0f, -0.35f)
            tap(a); tap(b); step(3)
            shot("ruler_50")
            val l = s.lengths.first()
            assertTrue(kotlin.math.abs(l - 0.5f) < 0.02f, "50 см, а рулетка показала $l")
        }
    }

    @Test fun bot() {
        bench().run {
            look(30f)
            cmd("clear;bot 0", 10)
            desk.chess!!.play(dev.prizma.chess.Move.parse("e2e4")!!)
            for (k in 0 until 200) { if (desk.chess!!.read { it.moves.size } >= 2) break; Thread.sleep(20); step(1) }
            assertEquals(2, desk.chess!!.read { it.moves.size }, "телефон ответил")
        }
    }

    @Test fun promotion() {
        bench().run {
            look(30f)
            cmd("clear;chess a2a4 b7b5 a4b5 a7a6 b5a6 c8b7 a6b7 h7h6", 20)
            val t = stage.scene(ChessScene::class.java)!!.table
            fun sq(n: String) = t.pose.transform(t.squareCenter(square(n)))
            tap(sq("b7")); step(5); tap(sq("a8")); step(10)
            assertNotNull(t.promotion, "предложен выбор фигуры")
            shot("promotion")
            // Вторая фигура в списке, а не ферзь по умолчанию.
            tap(t.pose.transform(t.promotionSpot(1))); step(10)
            assertNull(t.promotion)
            assertEquals("b7a8" + "qrbn"[1], desk.chess!!.read { it.moves.last().toString() })
        }
    }

    @Test fun friend() {
        bench().run {
            look(30f)
            cmd("clear;host", 5)
            val host = desk.chess!!
            val guest = dev.prizma.net.ChessPeer(dev.prizma.net.LanGuest("127.0.0.1", desk.lobby.port), false, "Второй", true)
            fun wait(what: String, ok: () -> Boolean) { for (k in 0 until 300) { if (ok()) return; Thread.sleep(15); guest.tick(dev.prizma.net.Presence(Pose(Quat.facing(Vec3(0f, 0.2f, -1f)), Vec3(0f, 0.9f, -1.2f)), listOf(Vec3(0.2f, 0.2f, -0.6f)))); step(1) }; error("не дождался: $what") }
            wait("соперник найден") { host.peer!!.peerOnline && guest.peerOnline }
            assertEquals("Второй", host.peer!!.peerName)
            host.play(dev.prizma.chess.Move.parse("e2e4")!!)
            wait("ход дошёл") { guest.read { it.moves.size } == 1 }
            guest.play(dev.prizma.chess.Move.parse("e7e5")!!)
            wait("ответ дошёл") { host.read { it.moves.size } == 2 }
            step(40)
            shot("friend")
            guest.close()
        }
    }

    /** Книгу листают касаниями, место запоминается, шрифт меняется без потери места. */
    @Test fun reading() {
        bench().run {
            cmd("clear;reader 200", 20)
            val w = window<dev.prizma.mr.ui.ReaderWindow>()!!
            shot("reader"); whole()
            fun line() = (w.surface as BenchScreen).texts().first { "из" in it && "%" in it }
            fun page() = line().substringAfter("•").trim().substringBefore(" ").toInt()
            assertEquals(1, page())
            fun hit(x: Float) { tap(w.panel.pose.transform(Vec3((x - 0.5f) * w.panel.width, 0.1f, 0f))); step(4) }
            hit(0.8f); hit(0.8f); assertEquals(3, page(), "две страницы вперёд")
            hit(0.1f); assertEquals(2, page(), "страница назад")
            for (k in 0 until 60) { if ("Глава 2" in line()) break; hit(0.8f) }
            assertTrue("Глава 2" in line(), "дошли до второй главы: ${line()}")
            hit(0.1f); assertTrue("Глава 1" in line() && line().substringAfter("•").trim().split(" ").let { it[0] == it[2] }, "назад на последнюю страницу первой: ${line()}")
            val before = line().substringAfterLast("•")
            tap(w, "А+"); tap(w, "А+"); step(4)
            println("$before -> ${line()}")
            shot("reader_big")
            val at = line()
            w.close(); step(3)
            cmd("reader 200", 20)
            assertEquals(at, (window<dev.prizma.mr.ui.ReaderWindow>()!!.surface as BenchScreen).texts().first { "из" in it && "%" in it }, "место запомнилось")
        }
    }

    /** Компьютер подключается по-настоящему, через защищённое соединение: печатает, открывает книгу, показывает экран. */
    @Test fun computer() {
        bench().run {
            cmd("clear;pc", 6)
            val link = desk.pc!!
            link.address = { "192.168.1.5" }; desk.second(); step(4); shot("pc_guide"); whole()
            fun live(what: String, ok: () -> Boolean) { val t = System.nanoTime(); while (!ok()) { assertTrue(System.nanoTime() - t < 10e9, "не дождались: $what"); step(1); Thread.sleep(10) } }
            val pc = PcClient(link.server.securePort, link.server.code)
            live("связь") { link.online == 1 }
            step(3); shot("pc_online"); whole()
            pc.send("text рано"); step(4)
            cmd("note", 6)
            val note = desk.windows.last { it is NoteWindow }
            tap(note.panel.pose.pos); step(4)
            assertTrue(desk.keyboard.visible, "клавиатура открылась")
            pc.send("text Привет!"); pc.send("key Backspace")
            live("текст") { (note.surface as BenchScreen).texts().any { it.startsWith("Привет") && "!" !in it } }
            shot("pc_typed")
            assertTrue("200" in pc.file("Сказка.txt", ("Жил-был кот. ".repeat(300)).toByteArray()))
            live("книга") { window<dev.prizma.mr.ui.ReaderWindow>()?.let { w -> (w.surface as BenchScreen).texts().any { "%" in it } } == true }
            shot("pc_book")
            cmd("clear", 3); live("окно закрыто, связь жива") { desk.pc === link }
            val film = PcClient(link.server.securePort, link.server.code, "video")
            film.send("size 1920x1080 h264")
            live("монитор") { desk.windows.any { it.title == "Экран компьютера" } }
            step(5); shot("pc_monitor")
            assertTrue(seen(desk.windows.first { it.title == "Экран компьютера" }))
            film.close()
            live("показ окончен") { desk.windows.none { it.title == "Экран компьютера" } && desk.windows.any { it.title == "Компьютер" } }
            pc.close(); live("отключился") { link.online == 0 }
            desk.windows.first { it.title == "Компьютер" }.close(); live("дверь закрыта") { desk.pc == null }
        }
    }

    /** Строят пальцем: ряд, второй этаж, отмена. Постройка переживает закрытие. */
    @Test fun building() {
        bench().run {
            look(32f)
            cmd("clear;blocks 0", 20); whole()
            fun scene() = stage.scene(dev.prizma.mr.scene.BlocksScene::class.java)!!
            val s = scene()
            fun top(x: Float, y: Float, z: Float) = onScreen(s.world(Vec3(x, y, z)))
            fun drag(a: Pair<Float, Float>, b: Pair<Float, Float>) { for (k in 0..6) { stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(1, a.first + (b.first - a.first) * k / 6, a.second + (b.second - a.second) * k / 6))); step(1) }; stage.setTouches(emptyList()); step(2) }
            drag(top(-4.5f, 0f, 0.5f), top(5.5f, 0f, 0.5f))
            shot("blocks_first"); assertTrue(s.blocks.count in 9..13, "ряд: ${s.blocks.count}")
            val row = s.blocks.count
            val (x, y) = top(0.5f, 1f, 0.5f)
            touch(x, y); step(3)
            assertEquals(row + 1, s.blocks.count); assertEquals(3, s.blocks[dev.prizma.scene.Cell(12, 1, 12)])
            shot("blocks_row")
            tap(window<dev.prizma.mr.ui.BlocksWindow>()!!, "−"); touch(x, y); step(3)
            assertEquals(row, s.blocks.count)
            window<dev.prizma.mr.ui.BlocksWindow>()!!.close(); step(3)
            cmd("blocks", 20); assertEquals(row, scene().blocks.count, "постройка сохранилась")
            tap(window<dev.prizma.mr.ui.BlocksWindow>()!!, "Пример"); step(3); shot("blocks_house")
            tap(window<dev.prizma.mr.ui.BlocksWindow>()!!, "Взорвать"); step(12); shot("blocks_boom")
            assertEquals(0, scene().blocks.count)
        }
        bench().run { look(24f); cmd("clear;blocks 1,Замок", 20); shot("blocks_castle"); cmd("clear;blocks 1,Кот", 20); shot("blocks_cat") }
        bench(stereo = true).run { cmd("clear;blocks 2,Домик", 20); shot("blocks_life"); look(20f); cmd("clear;blocks 0,Ракета", 20); shot("blocks_rocket") }
        bench(w = 720, h = 1440, rotation = 0).run { look(10f); cmd("clear;blocks 0,Ёлка", 20); shot("p_blocks"); whole(); cmd("clear;home", 20); shot("p_home"); whole() }
        bench().run { for (t in HomeWindow.TABS.indices) { stage.prefs.menuTab = t; cmd("clear;home", 20); shot("home_tab$t"); whole() } }
    }

    /** Ёлка, подарок, ракета в пустоту и полночь по заказу. */
    @Test fun holiday() {
        bench().run {
            look(-4f); cmd("clear;holiday", 20); whole(); shot("holiday_floor")
            val s = stage.scene(dev.prizma.mr.scene.HolidayScene::class.java)!!
            tap(s.gift(1)); step(40); assertEquals(1, s.opened, "подарок открылся"); shot("holiday_gift")
            tap(Vec3(1.2f, 1.9f, -3f)); assertTrue(s.flying > 0, "ракета взлетела"); step(62); assertTrue(s.flying > 40, "искр ${s.flying}"); shot("holiday_rocket")
            val w = window<dev.prizma.mr.ui.HolidayWindow>()!!
            tap(w, "Полночь"); step(60 * 5); shot("holiday_count"); step(60 * 8); shot("holiday_midnight"); step(25); shot("holiday_more")
            tap(w, "Лёд"); tap(w, "Метель"); step(60); shot("holiday_ice")
            // Меню видно и нажимается поверх ёлки.
            cmd("home", 15); shot("holiday_menu"); tap(tile("Мячи")); step(12)
            assertTrue(desk.windows.any { it.title == "Мячи" }, "меню поверх ёлки: ${desk.windows.map { it.title }}")
        }
        bench(stereo = true).run { cmd("clear;holiday", 60); shot("holiday_stereo"); look(24f); cmd("clear;holiday 0,2,1", 60); shot("holiday_table") }
        bench(w = 720, h = 1440, rotation = 0).run { cmd("clear;holiday", 40); shot("p_holiday"); whole() }
    }

    /** Учат «Звёздочку» касаниями: неверная клавиша, потом вся мелодия до оценки. */
    @Test fun piano() {
        bench().run {
            look(30f); cmd("clear;piano", 20); whole()
            val s = stage.scene(dev.prizma.mr.scene.PianoScene::class.java)!!
            fun key(m: Int) { val (x, y) = onScreen(s.spot(m)); touch(x, y); step(2) }
            key(61); shot("piano_free")
            tap(window<dev.prizma.mr.ui.PianoWindow>()!!, "Звёздочка"); step(150)
            val l = s.lesson!!
            assertEquals(60, l.wanted?.midi); key(64); assertEquals(1, l.mistakes); shot("piano_wrong")
            var guard = 0
            while (l.hits < 8 && guard++ < 300) { val w = l.wanted; if (w != null && l.waiting) key(w.midi) else step(3) }
            shot("piano_learn"); assertEquals(8, l.hits, "первые ноты касанием")
            while (!l.done) { l.step(0.05f); l.wanted?.let { l.press(it.midi) } }
            assertEquals(1, l.mistakes); assertEquals(l.song.notes.size, l.hits)
            step(30); shot("piano_done")
            tap(window<dev.prizma.mr.ui.PianoWindow>()!!, "Слушать"); step(240); shot("piano_listen")
        }
        bench(stereo = true).run { look(26f); cmd("clear;piano 1,1", 200); shot("piano_stereo") }
        bench(w = 720, h = 1440, rotation = 0).run { look(16f); cmd("clear;piano 1,3", 200); shot("p_piano"); whole() }
    }

    /** Машинка едет к пальцу, слушается джойстика и собирает звёзды в заезде. */
    @Test fun car() {
        bench().run {
            look(30f); cmd("clear;car", 20); whole(); shot("car_start")
            val s = stage.scene(dev.prizma.mr.scene.CarScene::class.java)!!
            fun hold(x: Float, z: Float, n: Int) { val (a, b) = onScreen(s.world(Vec3(x, 0f, z))); stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(3, a, b))); step(n) }
            hold(3f, 2f, 150); val at = s.car
            assertTrue(kotlin.math.hypot(at.x - 3f, at.z - 2f) < 1f, "приехала в ${at.x} ${at.z}")
            stage.setTouches(emptyList()); step(20)
            tap(window<dev.prizma.mr.ui.CarWindow>()!!, "Заезд на время"); assertTrue(s.race.racing)
            var n = 0
            while (s.race.score < 2 && n++ < 60) { val q = s.race.stars.first { !it.turbo }; hold(q.x, q.z, 15); if (n == 4) shot("car_race") }
            stage.setTouches(emptyList()); assertTrue(s.race.score >= 2, "звёзды собираются"); shot("car_star")
            // Звёзды каждый раз в новых местах: от бортика ехать некуда, поэтому сначала на середину.
            hold(0f, 0f, 120); stage.setTouches(emptyList()); step(30); val from = s.car
            stage.tilt(0.4f, 1f); step(40); shot("car_stick"); stage.tilt(0f, 0f)
            assertTrue((s.car - from).length > 0.8f, "джойстик ведёт: из $from в ${s.car}")
        }
        bench(stereo = true).run {
            look(26f); cmd("clear;car", 60); shot("car_stereo"); look(16f); cmd("clear;car 1", 60); shot("car_floor")
            // Без машинки джойстик листает окно, на которое смотрят.
            look(0f); cmd("clear;settings", 30); val w = desk.windows.first(); stage.tilt(0f, -1f); step(30); stage.tilt(0f, 0f)
            assertTrue((w.surface as BenchScreen).scrolled() > 50, "список прокрутился: ${(w.surface as BenchScreen).scrolled()}")
        }
        bench(w = 720, h = 1440, rotation = 0).run { look(18f); cmd("clear;car", 30); shot("p_car"); whole() }
    }

    /** «Всё ли работает»: список живой, отчёт собирается, сбой запоминается и забывается. */
    @Test fun check() {
        bench().run {
            cmd("clear;check", 30); whole(); shot("check")
            val w = window<dev.prizma.mr.ui.CheckWindow>()!!
            val s = w.summary(); assertTrue("Камера" in s && "Нагрев" in s, s)
            val r = dev.prizma.mr.Health.report(desk.activity, s); assertTrue("Android" in r && "Камера" in r, r)
            assertNull(dev.prizma.mr.Health.lastCrash(desk.activity))
            java.io.File(desk.activity.filesDir, "crash.txt").writeText("сбой 7")
            assertTrue("сбой 7" in dev.prizma.mr.Health.report(desk.activity, ""))
            dev.prizma.mr.Health.forget(desk.activity); assertNull(dev.prizma.mr.Health.lastCrash(desk.activity))
        }
        bench(w = 720, h = 1440, rotation = 0).run { cmd("clear;check", 30); whole(); shot("p_check") }
        bench(stereo = true).run { cmd("clear;settings 1", 30); whole(); shot("set_picture"); cmd("clear;settings 3", 30); whole(); shot("set_other") }
    }

    /** Вещь за кадром: у края стрелки. Посмотрел на неё, и стрелок больше нет. */
    @Test fun guide() {
        val car = dev.prizma.mr.scene.CarScene::class.java
        bench().run {
            look(0f); cmd("clear;car", 60); shot("guide_side")
            assertEquals(dev.prizma.core.Guide.Way.DOWN, stage.scene(car)!!.guide.way)
            look(32f); step(40); assertNull(stage.scene(car)!!.guide.way); look(0f); step(60); assertNull(stage.scene(car)!!.guide.way); shot("guide_off")
        }
        bench(stereo = true).run {
            look(0f); cmd("clear;car", 60); shot("guide_stereo_down")
            assertNotNull(stage.scene(car)!!.guide.way)
            // Дверь открыли сбоку от себя и отвернулись, не посмотрев.
            cmd("clear;portal", 3); look(0f, 150f); step(60); shot("guide_stereo_turn")
            assertNotNull(stage.scene(dev.prizma.mr.scene.PortalScene::class.java)!!.guide.way)
        }
        bench(w = 720, h = 1440, rotation = 0).run { look(-25f); cmd("clear;car", 60); shot("p_guide") }
    }

    /** Мебель в настоящий размер: добавить, вести по полу, повернуть, упереть в стену, не влезть. */
    @Test fun fitting() {
        val cls = dev.prizma.mr.scene.FittingScene::class.java
        bench().run {
            look(16f); cmd("clear;fit", 70); shot("fit_start"); whole()
            val s = stage.scene(cls)!!; val f = s.fit; val w = window<dev.prizma.mr.ui.FittingWindow>()!!
            val sofa = f.items.single(); val was = sofa.pos
            val (a, b) = onScreen(sofa.pos + Vec3.UP * 0.35f + sofa.front * (sofa.d / 2)); val (c, d) = onScreen(sofa.pos + Vec3.UP * 0.35f + sofa.front * (sofa.d / 2 + 0.4f) + Vec3(0.3f, 0f, 0f))
            for (i in 0..20) { stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(3, a + (c - a) * i / 20, b + (d - b) * i / 20))); step(1) }
            shot("fit_drag"); stage.setTouches(emptyList()); step(3)
            assertTrue((sofa.pos - was).length > 0.25f, "диван поехал: $was ${sofa.pos}")
            tap(w, "Шкаф"); step(20); assertEquals(2, f.items.size); assertTrue(!f.clashes(f.chosen!!), "встал рядом"); shot("fit_two")
            f.slide(f.chosen!!, sofa.pos); step(70); shot("fit_clash"); assertTrue(f.clashes(sofa))
            tap(w, "Убрать"); step(5); assertEquals(1, f.items.size)
            w.close(); step(5); cmd("fit", 20); assertEquals(1, stage.scene(cls)!!.fit.items.size, "расстановка сохранилась")
        }
        for ((k, set) in listOf("bed,plant", "wardrobe,dresser", "shelf,armchair,lamp", "table,chair,rug", "fridge,box", "tv").withIndex()) bench().run { look(16f); cmd("clear;fit $set", 70); shot("fit_set$k") }
        bench(stereo = true).run { look(18f); cmd("clear;fit sofa,lamp", 60); shot("fit_stereo") }
        bench(w = 720, h = 1440, rotation = 0).run { look(16f); cmd("clear;fit sofa", 70); shot("p_fit"); whole() }
    }

    private fun Bench.watch(above: Float = 0f, side: Float = 0f) {
        val c = stage.scene(dev.prizma.mr.scene.PetScene::class.java)!!.cat
        val d = c.pos + Vec3.UP * 0.12f - room.head.pos
        look(Math.toDegrees(kotlin.math.atan2(-d.y, kotlin.math.hypot(d.x, d.z)).toDouble()).toFloat() + above, Math.toDegrees(kotlin.math.atan2(d.x, -d.z).toDouble()).toFloat() + side); step(1)
    }

    /** Кот: лазер на полу, ласка, миска, мячик, окрасы. */
    @Test fun pet() {
        val cls = dev.prizma.mr.scene.PetScene::class.java
        bench().run {
            look(20f); cmd("clear;pet", 30); whole(); watch(); shot("pet_start")
            val s = stage.scene(cls)!!; val c = s.cat
            fun hold(at: Vec3, n: Int) { val (a, b) = onScreen(at); stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(3, a, b))); step(n) }
            hold(s.outer(c.body.pos), 90); assertEquals(dev.prizma.scene.Cat.Act.PET, c.act, "гладят"); shot("pet_purr")
            stage.setTouches(emptyList()); step(10)
            val spot = c.pos + Vec3(0.3f, 0f, 0.1f); hold(spot, 40); shot("pet_laser"); hold(spot, 80)
            assertTrue(kotlin.math.hypot(c.pos.x - spot.x, c.pos.z - spot.z) < 0.35f, "поймал точку: ${c.pos} и $spot"); shot("pet_pounce")
            stage.setTouches(emptyList()); step(5)
            val w = window<dev.prizma.mr.ui.PetWindow>()!!
            c.food = 0.4f; tap(w, "Покормить"); step(170); watch(); shot("pet_eat"); assertTrue(c.bowl == null || dev.prizma.core.distance(c.head.pos, c.bowl!!) < 0.16f, "мордочка в миске: ${dev.prizma.core.distance(c.head.pos, c.bowl!!)}"); assertTrue(c.food > 0.42f, "ест: ${c.food} ${c.act}")
            c.food = 1f; step(120); look(20f); step(2); tap(w, "Мячик"); step(130); watch(); shot("pet_ball"); assertEquals(dev.prizma.scene.Cat.Act.FETCH, c.act)
            var n = 0; while (!c.carrying && n++ < 40) step(10); assertTrue(c.carrying, "взял мячик"); step(12); watch(); shot("pet_carry")
            n = 0; while (c.carrying && n++ < 80) step(10); step(30); watch(); shot("pet_gave"); assertTrue(!c.carrying, "принёс")
            s.sleep(); step(180); watch(); shot("pet_sleep"); assertEquals(dev.prizma.scene.Cat.Act.SLEEP, c.act)
        }
        bench().run {
            look(20f)
            for (k in 1..5) { cmd("clear;pet $k", 20); step(40); watch(side = -4f); shot("pet_coat$k") }
            val c = stage.scene(cls)!!.cat; c.food = 0.1f
            val seen = HashSet<dev.prizma.scene.Cat.Act>()
            repeat(700) { step(3); if (seen.add(c.act)) { step(12); watch(); shot("pet_life_${c.act.name.lowercase()}") } }
        }
        bench(stereo = true).run { look(26f); cmd("clear;pet", 60); shot("pet_stereo") }
        bench(w = 720, h = 1440, rotation = 0).run { look(20f); cmd("clear;pet", 60); shot("p_pet"); whole() }
    }

    @Test fun breathing() { bench().run { cmd("clear;breath", 30); shot("breath_in"); whole(); step(220); shot("breath_full") } }

    @Test fun portraitTools() {
        bench(w = 640, h = 1280, rotation = 0).run {
            val bad = ArrayList<String>()
            for (c in listOf("balls", "sketch", "ruler", "planets", "portal 0", "fish", "nature", "hockey", "rhythm", "invasion", "breath", "reader 100", "weather", "captions", "loupe 3", "sky", "chesswin")) {
                cmd("clear;$c", 25); shot("p_" + c.substringBefore(' '))
                bad += clipped()
                for (win in desk.windows) {
                    val e = room.head.inverse().transform(win.panel.pose.pos)
                    if (kotlin.math.abs(e.x / -e.z) > stage.viewX || kotlin.math.abs(e.y / -e.z) > stage.viewY) bad += "${win.title}: середина окна за краем экрана"
                }
            }
            assertTrue(bad.isEmpty(), bad.joinToString("\n"))
        }
    }
}

/** Каждая плитка меню что-то открывает, а закрытие ничего не оставляет за собой. */
class MenuPlay : BenchCase() {
    private val names = HomeWindow.APPS.values.flatten().map { it.name }

    private fun all(stereo: Boolean) = bench(stereo = stereo).run {
        for (n in names) {
            cmd("clear;home")
            val at = tile(n)
            // В очках без рук: посмотреть на плитку и нажать кнопку громкости.
            if (stereo) { room.head = Pose(Quat.facing(room.head.pos - at), room.head.pos); step(6); stage.button = true; step(4); stage.button = false; step(3); look(0f) } else tap(at)
            step(12)
            assertNull(window<HomeWindow>(), "$n: меню осталось")
            assertTrue(desk.windows.isNotEmpty(), "$n: ничего не открылось")
            val bad = clipped()
            assertTrue(bad.isEmpty(), "$n: $bad")
            for (w in desk.windows.toList()) w.close()
            step(4)
            assertTrue(desk.windows.isEmpty() && stage.scenes.size == 0, "$n: после закрытия остались окна ${desk.windows.map { it.title }} и сцен ${stage.scenes.size}")
        }
    }

    /** Телефон держат с наклоном: окно должно вставать туда, куда он смотрит, и возвращаться туда же. */
    @Test fun tilted() {
        bench().run {
            for (deg in listOf(28f, -20f)) {
                look(deg); step(3)
                for (c in listOf("home", "balls", "weather", "chesswin")) {
                    cmd("clear;$c", 25)
                    shot("tilt_${c}_${deg.toInt()}")
                    val out = desk.windows.filter { !seen(it) }.map { it.title }
                    assertTrue(out.isEmpty(), "$c при наклоне $deg: за краем экрана $out")
                    look(deg - 45f, 70f); step(3); cmd("recenter", 25)
                    assertTrue(desk.windows.all { seen(it) }, "$c: «Ко мне» не вернуло окно")
                    look(deg); step(3)
                }
            }
        }
    }

    /** Лёжа: смотришь в потолок, жмёшь «Ко мне», и окна там. Сел: возвращаются на уровень глаз. */
    @Test fun lying() {
        bench(stereo = true).run {
            cmd("clear;clock", 20)
            val w = desk.windows.first()
            fun rise() = Math.toDegrees(kotlin.math.asin(((w.panel.pose.pos - room.head.pos).normalized().y).toDouble()))
            assertTrue(kotlin.math.abs(rise()) < 6, "сидя окно на уровне глаз: ${rise()}")
            look(-62f); step(3); cmd("recenter", 25); shot("lying")
            assertTrue(kotlin.math.abs(rise() - 62) < 6, "лёжа окно на потолке: ${rise()}")
            look(-10f); step(3); cmd("recenter", 25)
            assertTrue(kotlin.math.abs(rise()) < 6, "сел, и окно вернулось: ${rise()}")
        }
    }

    @Test fun phone() = all(false)
    @Test fun glasses() = all(true)
}

/** В новые игры играют пальцем и рукой по-настоящему: судит сама игра. */
class GamePlay : BenchCase() {
    @Test fun rhythmByTouch() {
        bench().run {
            cmd("clear;rhythm 1", 20)
            val s = stage.scene(dev.prizma.mr.scene.RhythmScene::class.java)!!
            for (i in 0..60) { if (s.state == dev.prizma.mr.scene.RhythmScene.State.PLAY) break; Thread.sleep(50); step(1) }
            val g = s.game!!
            while (s.now < 8f) {
                val n = g.notes.firstOrNull { g.ripe(it, s.now, 0.05f) }
                if (n != null) tap(s.at(n, s.now)) else step(1)
            }
            println("попаданий ${g.hits} мимо ${g.missed} очков ${g.score}")
            assertTrue(g.hits >= 8 && g.missed <= g.hits / 3, "попаданий ${g.hits}, мимо ${g.missed}")
        }
    }

    @Test fun rhythmByHand() {
        bench(stereo = true).run {
            cmd("clear;rhythm 0", 20)
            val s = stage.scene(dev.prizma.mr.scene.RhythmScene::class.java)!!
            for (i in 0..60) { if (s.state == dev.prizma.mr.scene.RhythmScene.State.PLAY) break; Thread.sleep(50); step(1) }
            val g = s.game!!
            val hand = FakeHand(Side.RIGHT, Vec3(0.15f, -0.1f, -0.6f)).also { hands.list += it }
            while (s.now < 9f) {
                // Рука идёт к ближайшему кубику заранее, как у живого игрока.
                g.notes.firstOrNull { it.state == 0 && it.beat.time > s.now - 0.1f }?.let { n -> val c = s.at(n, n.beat.time); if (n.beat.time - s.now < 0.35f) hand.center = c - room.head.pos }
                step(1)
            }
            shot("rhythm_hand")
            assertTrue(g.hits >= 4, "попаданий ${g.hits}, мимо ${g.missed}")
        }
    }

    @Test fun hockeyByTouch() {
        bench().run {
            look(30f)
            cmd("clear;hockey", 20)
            val s = stage.scene(dev.prizma.mr.scene.HockeyScene::class.java)!!
            val g = s.game
            var most = 0f
            for (i in 0 until 240) {
                val p = g.puck
                val z = if (p.z > 0.02f) (if (g.mallets[0].z > p.z + 0.05f) p.z else p.z + 0.12f) else 0.33f
                val (x, y) = onScreen(s.spot(p.x, z))
                stage.setTouches(listOf(dev.prizma.mr.Stage.Touch(1, x, y))); step(1)
                most = maxOf(most, p.speed)
            }
            stage.setTouches(emptyList()); step(2)
            shot("hockey_play")
            assertTrue(most > 0.5f, "шайба почти не двигалась: $most")
        }
    }

    @Test fun fishFood() {
        bench().run {
            cmd("clear;fish", 10)
            touch(700f, 200f)
            step(4)
            assertTrue(stage.scene(dev.prizma.mr.scene.FishScene::class.java)!!.shoal.crumbs.isNotEmpty())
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
            val at = tile("Браузер")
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

/** Плитка меню: открывает нужную вкладку, как это сделал бы человек, и говорит, куда нажать. */
internal fun Bench.tile(name: String): Vec3 {
    val w = window<HomeWindow>()!!
    val tab = HomeWindow.APPS.entries.first { e -> e.value.any { it.name == name } }.key
    if (stage.prefs.menuTab != HomeWindow.TABS.indexOf(tab)) {
        if (stage.prefs.stereo) { val was = room.head; val at = button(w, tab); room.head = Pose(Quat.facing(room.head.pos - at), room.head.pos); step(6); stage.button = true; step(4); stage.button = false; step(3); room.head = was }
        else tap(button(w, tab))
        step(5)
    }
    return button(w, name)
}

/** Окно целиком на экране. */
internal fun Bench.seen(w: dev.prizma.mr.ui.AppWindow): Boolean {
    val p = w.panel
    return listOf(-1, 1).all { x -> listOf(-1, 1).all { y -> val (u, v) = onScreen(p.pose.transform(Vec3(x * p.width / 2, y * p.height / 2, 0f))); u in -8f..this.w + 8f && v in -8f..h + 8f } }
}

/** Браузер на компьютере: настоящее защищённое соединение с телефоном. */
internal class PcClient(private val port: Int, private val code: String, kind: String = "") {
    private val s = tls()
    private fun tls(): java.net.Socket {
        val all = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
            override fun getAcceptedIssuers() = emptyArray<java.security.cert.X509Certificate>()
        }
        return javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(all), null) }.socketFactory.createSocket("127.0.0.1", port).apply { soTimeout = 5000 }
    }
    init { s.getOutputStream().run { write("GET /ws?code=$code&kind=$kind HTTP/1.1\r\nHost: x\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n".toByteArray()); flush() }; s.getInputStream().read() }
    fun send(t: String) { val d = t.toByteArray(); s.getOutputStream().run { write(byteArrayOf(0x81.toByte(), (0x80 or d.size).toByte(), 0, 0, 0, 0) + d); flush() } }
    fun file(name: String, d: ByteArray): String = tls().use { it.getOutputStream().run { write("POST /file?code=$code&name=${java.net.URLEncoder.encode(name, "UTF-8")} HTTP/1.1\r\nHost: x\r\nContent-Length: ${d.size}\r\n\r\n".toByteArray()); write(d); flush() }; val b = ByteArray(200); String(b, 0, it.getInputStream().read(b)) }
    fun close() = s.close()
}
