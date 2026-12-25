package dev.prizma.mr.scene

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import dev.prizma.core.EyeFov
import dev.prizma.core.Layout
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.Jigsaw
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.random.Random

/** Пазл висит в воздухе. Деталь берут щипком, пальцем или взглядом с кнопкой и ведут на место. */
class PuzzleScene(stage: Stage) : Scene(stage) {
    /** Готовые картинки рисуются прямо в телефоне. */
    enum class Picture(val title: String) { SEA("Закат"), ALIEN("Планета"), NORTH("Сияние"), REEF("Риф") }

    private class Hold(val chunk: Jigsaw.Chunk, var dx: Float, var dy: Float, val since: Float) { var free = false }
    private class Scrap(var at: Vec3, var speed: Vec3, val axis: Vec3, val spin: Float, val color: Int)

    private val file = File(stage.activity.filesDir, "puzzle.jpg")
    var game: Jigsaw? = null; private set
    var count = 24; private set
    /** Бледный образец в рамке. */
    @Volatile var sample = true
    var time = 0f; private set
    private var texture = 0
    private var meshes: List<Mesh>? = null
    private var pose = Pose.IDENTITY
    /** Как далеко детали разлетелись из целой картинки: от 0 до 1. */
    private var spread = 1f
    private var won = 0f
    private var clock = 0f
    private val holds = HashMap<Int, Hold>()
    private val press = HashMap<Int, Boolean>()
    private val scraps = ArrayList<Scrap>()
    private var closed = false
    private var saved = 0f
    /** Сколько раз просили новую картинку: прошлый пазл, если он ещё читается с диска, уже не нужен. */
    @Volatile private var asked = 0

    /** Телефон держат прямо: детали лежат сверху и снизу. */
    private val tall get() = !stage.prefs.stereo && stage.viewY > stage.viewX

    init {
        val old = stage.prefs.puzzle
        if (old.isEmpty() || !file.exists()) draw(Picture.SEA) else Thread {
            val b = try { BitmapFactory.decodeFile(file.path) } catch (_: OutOfMemoryError) { null }
            val j = Jigsaw.load(old)
            stage.gl { if (!closed && asked == 0) { if (b == null || j == null) draw(Picture.SEA) else begin(b, j.first, j.second.toFloat()) } }
        }.start()
    }

    /** Новый пазл из готовой картинки. */
    fun draw(p: Picture) {
        asked++
        // Взгляд чуть выше моря, а под водой чуть вниз, на кораллы.
        val eye = Eye(0, Pose(Quat.axisAngle(Vec3.RIGHT, if (p == Picture.REEF) -0.12f else 0.08f), Vec3.ZERO), EyeFov(-0.8f, 0.8f, -0.6f, 0.6f), 960)
        stage.picture(1280, 960, eye, { it.world(p.ordinal, Vec3(0f, 1.6f, 0f), Quat.IDENTITY) }) { b -> fresh(b) }
    }

    /** Новый пазл из снимка комнаты, без окон и без самого пазла. */
    fun room() { asked++; stage.shot = { b -> fresh(b) } }

    /** Новый пазл из любой картинки. Зовут из любого потока. */
    fun fresh(b: Bitmap) {
        asked++
        val a = b.width.toFloat() / b.height
        // Слишком вытянутая картинка обрезается по краям.
        val c = when { a > MAX -> (b.height * MAX).toInt().let { Bitmap.createBitmap(b, (b.width - it) / 2, 0, it, b.height) }
            a < 1 / MAX -> (b.width * MAX).toInt().let { Bitmap.createBitmap(b, 0, (b.height - it) / 2, b.width, it) }
            else -> b }
        io.execute {
            try { val t = File(file.path + ".new"); t.outputStream().use { c.compress(Bitmap.CompressFormat.JPEG, 92, it) }; t.renameTo(file) } catch (e: java.io.IOException) { Log.w("Prizma", "пазл", e) }
        }
        stage.gl { if (!closed) { val j = Jigsaw.make(c.width.toFloat() / c.height, count, Random.nextInt(1, 1_000_000)); j.scatter(!tall); begin(c, j, -1f) } }
    }

    /** Та же картинка, но деталей [n]. */
    fun restart(n: Int = count) {
        count = n
        val g = game ?: return
        val j = Jigsaw.make(g.aspect, n, Random.nextInt(1, 1_000_000)); j.scatter(!tall)
        deal(j); time = 0f; spread = 0f; save()
    }

    /** [seconds] меньше нуля: пазл новый, картинка сначала показывается целиком. */
    private fun begin(b: Bitmap, j: Jigsaw, seconds: Float) {
        Gl.deleteTexture(texture)
        texture = Gl.bitmapTexture(b)
        if (seconds >= 0) count = Jigsaw.SIZES.minByOrNull { abs(it - j.bits.size) }!!
        deal(j)
        time = maxOf(0f, seconds); spread = if (seconds < 0) 0f else 1f
        if (seconds < 0) save()
    }

    private fun deal(j: Jigsaw) {
        game = j; holds.clear(); scraps.clear(); won = if (j.done) 9f else 0f
        meshes?.forEach { it.delete() }; meshes = null
        place(stage.head)
        // Сетки считаются в стороне, чтобы картинка не дёрнулась.
        Thread { val s = j.bits.map { j.shape(it) }; stage.gl { if (!closed && game === j) meshes = s.map { it.upload() } } }.start()
    }

    private fun save() { val g = game ?: return; saved = clock; stage.prefs.puzzle = g.save(time.toInt()) }

    private fun place(head: Pose) {
        val g = game ?: return
        val hx = g.chunks.maxOf { c -> c.bits.maxOf { abs(it.x + c.x) } } + g.cellW * 0.75f
        val hy = g.chunks.maxOf { c -> c.bits.maxOf { abs(it.y + c.y) } } + g.cellH * 0.75f
        if (stage.prefs.stereo) { pose = Layout.inFront(head, 0f, 1.3f, -0.07f, tilt = stage.tilt); return }
        // На экране пазл помещается целиком, а снизу остаётся место пульту.
        val free = if (sideways) 0.63f else 1f
        val d = maxOf(0.8f, maxOf(hx, g.w * 0.6f) / (stage.viewX * free), maxOf(hy, g.h * 0.6f) / (stage.viewY * if (tall) 0.70f else 0.94f)).coerceAtMost(2.6f)
        // Рамка параллельна экрану и сдвинута туда, где её не закрывает пульт: вбок или вверх.
        val p = Layout.inFront(head, 0f, d, 0f, tilt = stage.tilt)
        pose = Pose(p.rot, p.transform(if (sideways) Vec3(0.34f * stage.viewX * d, 0f, 0f) else if (tall) Vec3(0f, 0.27f * stage.viewY * d, 0f) else Vec3.ZERO))
    }

    override fun recenter(head: Pose) = place(head)
    override val focus get() = pose.pos
    override val twoTouches get() = holds.isNotEmpty()

    override fun update(t: Tick) {
        clock += t.dt
        val g = game ?: return
        if (meshes != null && spread < 1f) spread = (spread + t.dt * if (spread == 0f) 0.02f else if (spread < 0.03f) 0.03f else 0.9f).coerceAtMost(1f)
        fall(t.dt)
        if (g.done) { won += t.dt; return }
        time += t.dt
        if (clock - saved > 20f) save()
        for (p in t.free()) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            val k = p.ray.dir.dot(pose.normal)
            val s = if (abs(k) > 1e-3f) (pose.pos - p.ray.origin).dot(pose.normal) / k else -1f
            val l = if (s in 0.05f..6f) pose.inverse().transform(p.ray.at(s)) else null
            val h = holds[p.id]
            if (h != null) {
                t.taken += p.id
                if (l != null) { h.chunk.x = l.x + h.dx; h.chunk.y = l.y + h.dy; g.keep(h.chunk); t.aims[p.id] = p.ray.at(s) }
                // Короткое нажатие взглядом берёт деталь, следующее ставит. Держать кнопку не нужно.
                if (!p.press && !h.free) { if (p.id == Stage.GAZE && clock - h.since < 0.45f) h.free = true else drop(g, p.id) }
                else if (h.free && p.press && !was) drop(g, p.id)
                continue
            }
            if (l == null || p.blocked || spread < 1f) continue
            val c = g.hit(l.x, l.y)?.takeIf { c -> holds.values.none { it.chunk === c } } ?: continue
            t.aims[p.id] = p.ray.at(s); t.taken += p.id
            if (p.press && !was) { g.lift(c); holds[p.id] = Hold(c, c.x - l.x, c.y - l.y, clock); stage.sounds.play(Sounds.Id.TAKE, 0.6f) }
        }
        val here = t.pointers.map { it.id }.toSet()
        press.keys.retainAll(here)
        for (id in holds.keys.filter { it !in here }) drop(g, id)
    }

    private fun drop(g: Jigsaw, id: Int) {
        val h = holds.remove(id) ?: return
        if (g.drop(h.chunk)) {
            // Кусок мог поглотить тот, что держит другая рука.
            holds.values.removeAll { it.chunk !in g.chunks }
            stage.sounds.play(if (h.chunk.set) Sounds.Id.KNOCK else Sounds.Id.TICK, 0.9f, if (h.chunk.set) 1.25f else 1f)
        }
        if (g.done) win(g)
        save()
    }

    private fun win(g: Jigsaw) {
        stage.sounds.play(Sounds.Id.CHIME)
        val best = stage.prefs.puzzleBest.split(' ').mapNotNull { l -> l.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap().toMutableMap()
        val s = time.toInt(); val old = best[count]
        if (old == null || s < old) { best[count] = s; stage.prefs.puzzleBest = best.entries.joinToString(" ") { "${it.key}:${it.value}" } }
        stage.toast(if (old != null && s < old) "Собрано за ${span(s)}. Это рекорд!" else "Собрано за ${span(s)}", 3.5f)
        repeat(90) {
            val x = (Random.nextFloat() - 0.5f) * g.w * 1.1f
            scraps += Scrap(pose.transform(Vec3(x, g.h * 0.55f, 0.05f)), pose.rot.rotate(Vec3(x * 0.7f + (Random.nextFloat() - 0.5f) * 0.5f, 0.5f + Random.nextFloat() * 0.9f, Random.nextFloat() * 0.35f)),
                Vec3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f).let { if (it.length < 0.05f) Vec3.UP else it.normalized() }, 4f + Random.nextFloat() * 9f, PAPER[Random.nextInt(PAPER.size)])
        }
    }

    private fun fall(dt: Float) {
        if (scraps.isEmpty()) return
        for (s in scraps) { s.speed = s.speed * (1 - dt * 1.6f).coerceAtLeast(0f) - Vec3.UP * (1.5f * dt); s.at += s.speed * dt }
        if (won > 5f) scraps.clear()
    }

    override fun draw(p: Painter, eye: Eye) {
        val g = game ?: return
        if (texture == 0) return
        val e = 0.018f
        fun bar(x: Float, y: Float, w: Float, h: Float) = p.lit(p.box, Pose(pose.rot, pose.transform(Vec3(x, y, -0.006f))).model(w, h, 0.022f), 0xFF8A5A34.toInt(), 0xFF5E3A20.toInt(), Style.WOOD)
        bar(0f, g.h / 2 + e / 2, g.w + 2 * e, e); bar(0f, -g.h / 2 - e / 2, g.w + 2 * e, e); bar(-g.w / 2 - e / 2, 0f, e, g.h); bar(g.w / 2 + e / 2, 0f, e, g.h)
        p.lit(p.box, Pose(pose.rot, pose.transform(Vec3(0f, 0f, -0.012f))).model(g.w, g.h, 0.006f), 0xFF20263F.toInt(), gloss = 0.05f)
        val m = meshes
        if (m == null || spread < 0.03f) { p.panel(at(0f, 0f, 0.002f), g.w, g.h, texture, 0.002f, 1f, Painter.FULL, 0f); return }
        p.blend(true)
        if (sample && !g.done) p.panel(at(0f, 0f, -0.008f), g.w, g.h, texture, 0.002f, 0.32f, Painter.FULL, 0f)
        for (h in holds.values) for (b in h.chunk.bits) p.shape(Painter.SOFT, at(h.chunk.x + b.x + 0.006f, h.chunk.y + b.y - 0.012f, 0.012f), g.cellW * 1.35f, g.cellH * 1.35f, 0x50000000, g.cellW * 0.3f)
        p.blend(false)
        val u = spread * spread * (3 - 2 * spread)
        for (c in g.chunks) {
            val held = holds.values.any { it.chunk === c }
            val z = if (c.set) 0f else if (held) 0.03f else 0.004f + c.level * 0.00006f.coerceAtMost(0.01f)
            val glow = if (held && g.fits(c)) 1f else 0f
            for (b in c.bits) p.picture(m[b.index], at(c.x * u + b.x, c.y * u + b.y, z), texture, b.x, b.y, g.w, g.h, Jigsaw.THICK * 0.25f, glow)
        }
        // Собранная картинка становится целой: швы тают.
        if (g.done) { p.blend(true); p.panel(at(0f, 0f, Jigsaw.THICK / 2 + 0.001f), g.w, g.h, texture, 0.002f, ((won - 1.2f) / 1.5f).coerceIn(0f, 1f), Painter.FULL, 0f); p.blend(false) }
        for (s in scraps) p.lit(p.box, Pose(Quat.axisAngle(s.axis, won * s.spin), s.at).model(0.016f, 0.010f, 0.001f), s.color, emit = 0.25f)
    }

    private fun at(x: Float, y: Float, z: Float) = Pose(pose.rot, pose.transform(Vec3(x, y, z)))

    override fun stop() {
        closed = true
        save()
        meshes?.forEach { it.delete() }
        Gl.deleteTexture(texture)
    }

    /** Место детали в комнате: для проверок. */
    internal fun spot(b: Jigsaw.Bit) = game!!.chunk(b).let { at(it.x + b.x, it.y + b.y, 0f).pos }
    internal fun home(b: Jigsaw.Bit) = at(b.x, b.y, 0f).pos

    companion object {
        private const val MAX = 2.2f
        private val PAPER = intArrayOf(0xFFFFB454.toInt(), 0xFF7C9CFF.toInt(), 0xFF56E0A8.toInt(), 0xFFFF6B6B.toInt(), 0xFFFFE066.toInt(), 0xFFB48CFF.toInt())
        private val io = Executors.newSingleThreadExecutor()
        fun span(s: Int) = "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60)
    }
}
