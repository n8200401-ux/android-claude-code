package dev.prizma.mr

import android.util.Log
import dev.prizma.chess.Move
import dev.prizma.mr.scene.BallScene
import dev.prizma.mr.scene.ChessScene
import dev.prizma.mr.scene.ChessSession
import dev.prizma.mr.ui.*

/** Команды для проверок на эмуляторе: adb shell am start ... --es do "home;wait 500;chess". */
object Debug {
    fun run(desk: Desk, script: String) {
        val stage = desk.stage
        var at = 0L
        for (c in script.split(';').map { it.trim() }) {
            if (c.startsWith("wait ")) { at += c.substring(5).toLong(); continue }
            stage.main.postDelayed({ try { one(desk, stage, c) } catch (e: Exception) { Log.e("Prizma", "команда $c", e) } }, at)
        }
    }

    private fun one(desk: Desk, stage: Stage, c: String) {
        val a = c.substringAfter(' ', "")
        when (c.substringBefore(' ')) {
            "clear" -> desk.clear()
            "home" -> if (desk.home == null) desk.toggleHome()
            "browser" -> desk.open(BrowserWindow(desk, a))
            "gallery" -> desk.single { GalleryWindow(desk) }
            "settings" -> desk.open(SettingsWindow(desk, a.toIntOrNull() ?: 0))
            "clock" -> desk.single { ClockWindow(desk) }
            "note" -> desk.open(NoteWindow(desk))
            "help" -> desk.open(HelpWindow(desk))
            "balls" -> desk.open(BallsWindow(desk))
            "hoop" -> desk.withScene(BallScene::class.java) { it.hoop(true) }
            "balloons" -> desk.open(BalloonsWindow(desk))
            "sketch" -> desk.open(SketchWindow(desk))
            "ruler" -> desk.open(RulerWindow(desk))
            "planets" -> desk.open(PlanetsWindow(desk))
            "loupe" -> { LoupeWindow.show(desk); a.toFloatOrNull()?.let { desk.find<LoupeWindow>()?.zoom = it } }
            "loupemode" -> desk.find<LoupeWindow>()?.mode = a.toInt()
            "look" -> stage.prefs.look = a.toInt()
            "captions" -> desk.single { CaptionsWindow(desk) }.let { w -> a.split('|').filter { it.isNotEmpty() }.forEach(w::add) }
            "portal" -> { desk.open(PortalWindow(desk)); a.toIntOrNull()?.let { i -> desk.withScene(dev.prizma.mr.scene.PortalScene::class.java) { it.go(dev.prizma.mr.scene.PortalScene.World.entries[i]) } } }
            "pass" -> desk.withScene(dev.prizma.mr.scene.PortalScene::class.java) { it.pass() }
            "fish" -> desk.open(FishWindow(desk))
            "feed" -> desk.withScene(dev.prizma.mr.scene.FishScene::class.java) { it.feed() }
            "hockey" -> desk.open(HockeyWindow(desk))
            "rhythm" -> { desk.open(RhythmWindow(desk)); a.toIntOrNull()?.let { l -> desk.withScene(dev.prizma.mr.scene.RhythmScene::class.java) { it.start(dev.prizma.audio.Song.ALL[0], l) } } }
            "weather" -> { desk.open(WeatherWindow(desk)); a.split(' ').takeIf { it.size > 1 }?.let { (k, m) -> desk.withScene(dev.prizma.mr.scene.WeatherScene::class.java) { it.set(dev.prizma.weather.Sky.entries[k.toInt()], 0.8f, false); it.mode = m.toInt() } } }
            "invasion" -> { desk.open(InvasionWindow(desk)); if (a == "1") desk.withScene(dev.prizma.mr.scene.InvasionScene::class.java) { it.start() } }
            "pc" -> desk.computer()
            "blocks" -> desk.open(BlocksWindow(desk)).also { w -> a.takeIf { it.isNotEmpty() }?.split(",")?.let { q -> w.act { s -> s.size = dev.prizma.mr.scene.BlocksScene.Size.entries[q[0].toInt()]; q.getOrNull(1)?.let(s::sample) } } }
            "holiday" -> desk.open(HolidayWindow(desk)).also { w -> a.takeIf { it.isNotEmpty() }?.split(",")?.let { q -> w.act { s -> s.big = q[0] == "1"; s.dress = dev.prizma.mr.scene.HolidayScene.Dress.entries[q[1].toInt()]; s.snow = q[2].toInt() } } }
            "piano" -> desk.open(PianoWindow(desk)).also { w -> a.takeIf { it.isNotEmpty() }?.split(",")?.let { q -> w.act { s -> s.set(dev.prizma.mr.scene.PianoScene.Mode.entries[q[0].toInt()], dev.prizma.audio.Melody.ALL[q[1].toInt()]) } } }
            "car" -> desk.open(CarWindow(desk)).also { w -> w.act { s -> s.big = a == "1" } }
            "check" -> desk.open(CheckWindow(desk))
            "crash" -> stage.main.post { throw IllegalStateException("проверка сбоя") }
            "fit" -> desk.open(FittingWindow(desk)).also { w -> if (a.isNotEmpty()) w.act { s -> s.clear(); for (n in a.split(",")) s.add(dev.prizma.scene.Piece.entries.first { it.name.equals(n, true) }) } }
            "pet" -> desk.open(PetWindow(desk)).also { w -> w.act { s -> a.toIntOrNull()?.let { s.dress(dev.prizma.scene.Coat.entries[it % 5]); s.kitten = it >= 5 } } }
            "puzzle" -> desk.open(PuzzleWindow(desk)).also { w -> a.takeIf { it.isNotEmpty() }?.split(",")?.let { q -> w.act { s -> s.restart(q[0].toInt()); s.draw(dev.prizma.mr.scene.PuzzleScene.Picture.entries[q.getOrNull(1)?.toInt() ?: 0]) } } }
            "sphere" -> desk.open(SphereWindow(desk)).also { w -> if (a == "1") w.act { it.start() } }
            "scan" -> desk.open(ScanWindow(desk))
            "coaster" -> { a.take(1).toIntOrNull()?.let { stage.prefs.coaster = it }; stage.prefs.coasterCalm = "real" !in a; desk.open(CoasterWindow(desk)); if ("sit" in a) desk.withScene(dev.prizma.mr.scene.CoasterScene::class.java) { it.sit() } }
            "breath" -> desk.open(BreathWindow(desk))
            "reader" -> desk.open(ReaderWindow(desk)).let { w -> if (a.isNotEmpty()) w.show(dev.prizma.book.Book.read("Проба.txt", (0 until a.toInt()).joinToString("\n") { if (it % 40 == 0) "Глава ${it / 40 + 1}" else "Это абзац номер $it. " + "Утро было ясным, и лес просыпался медленно, словно не хотел отпускать ночь. ".repeat(it % 4 + 1) }.toByteArray()), "проба") }
            "nature" -> desk.single { NatureWindow(desk) }
            "sky" -> desk.open(SkyWindow(desk))
            "chesswin" -> desk.open(ChessWindow(desk))
            "chess" -> {
                val s = ChessSession(stage, ChessSession.Mode.SAME, 1)
                for (m in a.split(' ')) Move.parse(m)?.let(s::play)
                desk.chess = s
                stage.gl { stage.scenes += ChessScene(stage, s) }
            }
            "bot" -> { val s = ChessSession(stage, ChessSession.Mode.BOT, 1, a.toIntOrNull() ?: 0); desk.chess = s; stage.gl { stage.scenes += ChessScene(stage, s) } }
            "host" -> { val s = desk.lobby.host(true); desk.chess = s; Log.i("Prizma", "КОД ${s.code}"); stage.gl { stage.scenes += ChessScene(stage, s) } }
            "move" -> Move.parse(a)?.let { desk.chess?.play(it) }
            "scene" -> stage.prefs.scene = a
            "stereo" -> desk.activity.setStereo(a == "1")
            "quality" -> stage.prefs.quality = a.toFloat()
            "hands" -> stage.prefs.hands = a == "1"
            "tutorial" -> stage.prefs.tutorialDone = true
            "photo" -> desk.activity.photo()
            "recenter" -> desk.recenter()
            "toast" -> stage.toast(a)
            "key" -> desk.keyboard.hardware(android.view.KeyEvent(0, a.toInt()))
            "fps" -> Log.i("Prizma", "FPS ${stage.fps} ${stage.tracker?.name} ${stage.hands?.status} ${stage.hands?.costMs}")
            else -> Log.w("Prizma", "нет команды $c")
        }
    }
}
