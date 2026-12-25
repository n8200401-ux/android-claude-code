package dev.prizma.mr.ui

import android.content.Context
import android.media.AudioManager
import dev.prizma.core.Layout
import dev.prizma.core.Pose
import dev.prizma.core.UiEvent
import dev.prizma.core.Workspace
import dev.prizma.mr.MrActivity
import dev.prizma.mr.Stage
import dev.prizma.mr.scene.Scene
import java.util.concurrent.CopyOnWriteArrayList

/** Рабочее место: какие окна открыты, где они висят и кому достаются нажатия. Главный поток. */
class Desk(val activity: MrActivity, val stage: Stage) {
    val windows = CopyOnWriteArrayList<AppWindow>()
    private var ids = 1

    /** Чем показывать содержимое окон. Проверки подставляют сюда своё. */
    var screens: (Context, dev.prizma.core.Panel, Int, (Context) -> android.view.View) -> PanelScreen = ::PanelSurface
    fun nextId() = ids++
    val keyboard = KeyboardHost(this)
    val voice by lazy { dev.prizma.mr.Voice(activity) }

    // Партия живёт дольше окна с табло: его можно закрыть и открыть снова.
    val lobby by lazy { dev.prizma.mr.scene.ChessLobby(stage) }
    var chess: dev.prizma.mr.scene.ChessSession? = null
    var together = false

    /** Телефон держат в руке боком: места по высоте мало, зато много по бокам. */
    val side get() = !stage.prefs.stereo && stage.viewX > stage.viewY

    /** Компьютер, пока с ним есть связь. */
    var pc: PcLink? = null
    var home: AppWindow? = null; private set
    private var ready = false
    private val waiting = ArrayList<() -> Unit>()

    /** Голова найдена, окна можно вешать. */
    fun started() {
        ready = true
        waiting.forEach { it() }
        waiting.clear()
        if (windows.isEmpty() && !restore()) toggleHome()
    }

    /** Очки, телефон боком или прямо: места окон у каждого способа свои. */
    private val way get() = if (stage.prefs.stereo) "g" else if (side) "s" else "p"

    /** Запоминает открытые окна и где они висят. */
    fun remember() {
        if (!ready) return
        val list = if (stage.prefs.keepWindows) windows.filter { it.docked == null }.mapNotNull { w -> w.memo?.let { Workspace.Spot(it.first, it.second, w.panel.targetPose, w.panel.targetWidth) } } else emptyList()
        stage.prefs.windows = if (list.isEmpty()) "" else way + "\n" + Workspace.save(stage.head, list, last = !stage.prefs.stereo)
    }

    /** Возвращает окна прошлого раза. False, если возвращать нечего. */
    fun restore(): Boolean {
        val text = stage.prefs.windows
        if (!stage.prefs.keepWindows || text.isEmpty()) return false
        val same = text.substringBefore('\n') == way
        val back = ArrayList<() -> Unit>()
        for (s in Workspace.load(stage.head, text.substringAfter('\n', ""))) {
            val w = when (s.kind) {
                "web" -> BrowserWindow(this, s.arg)
                "clock" -> ClockWindow(this)
                "note" -> NoteWindow(this, s.arg.toIntOrNull() ?: 0)
                "gallery" -> GalleryWindow(this)
                "book" -> ReaderWindow(this, s.arg)
                else -> null
            } ?: continue
            open(w)
            back += { w.panel.place(s.pose, s.width) }
        }
        // Новое окно раздвигает соседей, поэтому на свои места они встают, когда открыты уже все.
        if (same) back.forEach { it() }
        if (back.isNotEmpty() && !stage.prefs.stereo) stage.toast("Окна вернулись на свои места", 2.4f)
        return back.isNotEmpty()
    }

    fun whenReady(block: () -> Unit) { if (ready) block() else waiting += block }

    fun <T : AppWindow> open(w: T, pose: Pose? = null, dock: AppWindow.Dock? = null): T {
        w.open(activity)
        w.docked = dock
        when {
            dock != null -> { w.panel.movable = false; w.panel.resizable = false; w.panel.place(dock.offset(dock.to.panel, w.panel)) }
            pose != null -> w.panel.place(pose)
            else -> {
                val others = windows.filter { it.docked == null }.map { it.panel }
                val d = fit(w, w.dist)
                w.panel.place(if (stage.prefs.stereo) Layout.place(stage.head, others, w.panel.width, d, stage.tilt) else Layout.makeRoom(stage.head, others, w.panel.width, d, tilt = stage.tilt))
            }
        }
        windows += w
        return w
    }

    /** Расстояние, с которого окно видно целиком. Узкий экран телефона в руке отодвигает его дальше. */
    fun fit(w: AppWindow, dist: Float): Float {
        val p = w.panel
        return maxOf(dist, p.width * 0.52f / stage.viewX, (p.height / 2 + 0.07f + LOWER) / stage.viewY).coerceAtMost(3.4f)
    }

    fun close(w: AppWindow) {
        if (!windows.remove(w)) return
        for (child in windows.filter { it.docked?.to === w }) close(child)
        if (home === w) home = null
        keyboard.gone(w)
        val source = w.surface?.source
        w.closed()
        w.surface?.close()
        stage.forget(w, source)
    }

    fun closeAll() = windows.toList().forEach(::close)

    inline fun <reified T : AppWindow> find(): T? = windows.firstOrNull { it is T } as T?

    /** Одно окно каждого вида: уже открытое переносится к человеку. */
    inline fun <reified T : AppWindow> single(make: () -> T): T {
        find<T>()?.let { bring(it); return it }
        return open(make())
    }

    fun bring(w: AppWindow) {
        val others = windows.filter { it.docked == null && it !== w }.map { it.panel }
        val d = fit(w, w.dist)
        w.panel.place(if (stage.prefs.stereo) Layout.place(stage.head, others, w.panel.width, d, stage.tilt) else Layout.makeRoom(stage.head, others, w.panel.width, d, tilt = stage.tilt))
    }

    /** Телефон в руке: клавиатура занимает низ экрана, окно с текстом целиком видно над ней. */
    fun typing(w: AppWindow, keys: AppWindow) {
        val f = stage.head.forward
        val base = Pose(dev.prizma.core.Quat.facing(-f), stage.head.pos)
        val wide = stage.viewX > stage.viewY
        val k = keys.panel
        val d = k.width / (2 * stage.viewX * if (wide) 0.58f else 0.98f)
        val y = -stage.viewY * d * 0.97f + k.height / 2
        k.movable = false; k.resizable = false; k.closable = false
        fun put(p: dev.prizma.core.Panel, y: Float, d: Float) = p.place(Pose(base.rot, base.transform(dev.prizma.core.Vec3(0f, y, -d))))
        put(k, y, d)
        val floor = (y + k.height / 2) / d + 0.01f
        val room = stage.viewY - floor
        val p = w.panel
        val far = maxOf(p.height * 1.06f / room, p.width * 0.52f / stage.viewX)
        put(p, far * (stage.viewY + floor) / 2, far)
    }

    fun toggleHome() {
        val h = home
        if (h != null) { close(h); return }
        val w = HomeWindow(this)
        w.panel.top = true
        // Меню всегда встаёт прямо перед глазами, чуть ближе остальных окон.
        home = open(w, Layout.inFront(stage.head, 0f, fit(w, 1.05f), 0.03f, tilt = stage.tilt))
    }

    fun recenter() {
        stage.recenter()
        stage.toast("Всё перенесено к тебе", 1.6f)
    }

    fun handle(events: List<UiEvent>) {
        for (e in events) {
            val w = windows.firstOrNull { it.panel.id == e.panel } ?: continue
            val s = w.surface
            when (e) {
                is UiEvent.Hover -> s?.hover(e.x, e.y)
                is UiEvent.HoverExit -> s?.hoverExit()
                is UiEvent.Down -> { s?.hoverExit(); s?.down(e.x, e.y) }
                is UiEvent.Move -> s?.move(e.x, e.y)
                is UiEvent.Up -> if (s != null) s.up(e.x, e.y) else w.tapped()
                is UiEvent.Cancel -> s?.cancel()
                is UiEvent.Close -> close(w)
                is UiEvent.Grabbed, is UiEvent.Released -> {}
            }
        }
    }

    fun second() = windows.forEach { it.second() }
    fun pause() { remember(); windows.forEach { it.onPause() } }
    fun resume() = windows.forEach { it.onResume() }

    /** Поставить сцену, если её ещё нет. */
    fun <T : Scene> startScene(c: Class<T>, make: () -> T) = stage.gl { if (stage.scene(c) == null) stage.scenes += make() }

    fun <T : Scene> stopScene(c: Class<T>) = stage.gl { stage.scene(c)?.let { stage.scenes.remove(it); it.stop() } }

    /** Действие над сценой в потоке рендера. */
    fun <T : Scene> withScene(c: Class<T>, block: (T) -> Unit) = stage.gl { stage.scene(c)?.let(block) }

    fun computer() = try { (pc ?: PcLink(this).also { pc = it }).show() } catch (e: java.io.IOException) { android.util.Log.w("Prizma", "компьютер", e); stage.toast("Не получилось открыть связь с компьютером") }

    fun clear() {
        closeAll()
        chess = null
        lobby.close()
        stage.gl { stage.scenes.toList().forEach { it.stop() }; stage.scenes.clear() }
    }

    fun volume(up: Boolean) {
        val a = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        a.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        stage.toast("Громкость ${a.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)} %", 1.2f)
    }

    private companion object {
        /** Насколько окна висят ниже взгляда. */
        const val LOWER = 0.03f
    }
}
