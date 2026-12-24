package dev.prizma.mr.scene

import dev.prizma.audio.RhythmGame
import dev.prizma.audio.Song
import dev.prizma.core.Layout
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.angleBetween
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.Tune
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.ChessTable
import dev.prizma.scene.Hockey
import dev.prizma.scene.MeshBuilder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Кубики летят под музыку, их отбивают руками, касанием или взглядом. */
class RhythmScene(stage: Stage) : Scene(stage) {
    enum class State { IDLE, LOADING, PLAY, DONE }
    private class Shard(var pos: Vec3, var vel: Vec3, val color: Int, var left: Float)

    @Volatile var state = State.IDLE; private set
    @Volatile var game: RhythmGame? = null; private set
    @Volatile var song = Song.ALL[0]; private set
    private var tune: Tune? = null
    private var clock = 0f
    private var base = Pose.IDENTITY
    private val shards = ArrayList<Shard>()
    private var token = 0
    private var flash = 0f
    private var paused = false
    override val dim get() = if (state == State.PLAY) 0.30f else 0.7f

    val progress get() = (clock / song.seconds).coerceIn(0f, 1f)

    /** Музыка сочиняется прямо в телефоне, это занимает доли секунды. */
    fun start(s: Song, level: Int) {
        tune?.stop()
        song = s
        state = State.LOADING
        val my = ++token
        Thread {
            val pcm = s.render(RATE)
            stage.gl {
                if (my != token) return@gl
                game = RhythmGame(s, level)
                base = lane(stage.head)
                clock = -1.2f
                tune = Tune(pcm, RATE, if (stage.prefs.sounds) 0.9f else 0f)
                state = State.PLAY
            }
        }.start()
    }

    fun halt() { token++; tune?.stop(); tune = null; state = State.IDLE; game = null; shards.clear() }
    fun hold(on: Boolean) { paused = on; tune?.pause(on) }

    override fun recenter(head: Pose) { base = lane(head) }
    private fun lane(h: Pose) = Layout.level(h).let { Pose(it.rot * Quat.axisAngle(Vec3.RIGHT, stage.tilt), it.pos) }

    // Кубики проходят там, куда дотягивается рука, а на экране телефона там, где их видно.
    private fun x(lane: Int) = floatArrayOf(-0.42f, -0.15f, 0.15f, 0.42f)[lane] * minOf(1f, stage.viewX * NEAR / 0.52f)
    private fun y(row: Int): Float { val k = minOf(1f, stage.viewY * NEAR / 0.38f); return (if (row == 0) -0.26f else 0.02f) * k }
    /** Пролетевший кубик не влетает в лицо, а гаснет чуть ближе кругов. */
    internal fun at(n: RhythmGame.Note, t: Float) = base.transform(Vec3(x(n.beat.lane), y(n.beat.row), (-NEAR - (n.beat.time - t) * SPEED).coerceAtMost(-NEAR + 0.10f)))
    internal val now get() = clock

    override fun update(t: Tick) {
        for (s in shards) { s.pos += s.vel * t.dt; s.vel = s.vel * (1 - 1.5f * t.dt) - Vec3(0f, 2.2f * t.dt, 0f); s.left -= t.dt }
        shards.removeAll { it.left <= 0 }
        flash = (flash - t.dt * 4).coerceAtLeast(0f)
        val g = game ?: return
        if (state != State.PLAY || paused) return
        val was = clock
        clock += t.dt
        if (was < 0 && clock >= 0) tune?.start()
        // Картинка подстраивается под то, что звучит на самом деле.
        tune?.position?.takeIf { it > 0.3f }?.let { p -> clock += (p - clock).coerceIn(-0.3f, 0.3f) * 0.08f }
        val open = g.notes.filter { g.ripe(it, clock) }
        for (n in open) if (struck(n, t)) {
            val at = at(n, clock)
            g.hit(n, clock)
            flash = 1f
            stage.sounds.play(Sounds.Id.KNOCK, 0.7f, 1.1f + 0.05f * n.beat.lane)
            val c = COLORS[n.beat.hand]
            repeat(9) { shards += Shard(at, base.rotate(Vec3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.2f, -0.6f - Random.nextFloat())) * 2.2f, c, 0.7f) }
        }
        g.pass(clock)
        for (p in t.free()) if (!p.blocked) t.taken += p.id
        if (clock > song.seconds) { state = State.DONE; tune = null; stage.sounds.play(Sounds.Id.CHIME) }
    }

    private fun struck(n: RhythmGame.Note, t: Tick): Boolean {
        val c = at(n, clock)
        val plane = base.transform(Vec3(x(n.beat.lane), y(n.beat.row), -NEAR))
        val off = abs(n.beat.time - clock)
        for (h in t.hands) if (h.active && (distance(h.palm, plane) < 0.17f || distance(h.indexTip, plane) < 0.15f || distance(h.palm, c) < 0.17f)) return true
        for (p in t.pointers) {
            if (p.blocked) continue
            val k = (c - p.ray.origin) dot p.ray.dir
            val miss = distance(p.ray.at(k), c)
            when {
                p.id >= Stage.TOUCH -> if (p.press && miss < 0.17f) return true
                // Взглядом и лучом легче навести, поэтому попадание считается только точно в такт.
                p.id == Stage.GAZE -> if (off < 0.09f && angleBetween(p.ray.dir, c - p.ray.origin) < 0.13f) return true
                else -> if (off < 0.09f && miss < 0.11f) return true
            }
        }
        return false
    }

    override fun draw(p: Painter, eye: Eye) {
        if (state == State.IDLE || state == State.LOADING) return
        val g = game ?: return
        val beat = 60f / song.bpm
        val pulse = if (clock > 0 && state == State.PLAY) exp(-((clock / beat) % 1f) * 4f) else 0f
        // Столбы по бокам качаются в такт.
        for (i in 0 until 9) for (s in intArrayOf(-1, 1)) {
            val h = 0.25f + 0.55f * abs(sin(clock * 2.1f + i * 0.9f + s)) * (0.5f + 0.5f * pulse) + 0.35f * pulse * abs(cos(i * 1.7f))
            val at = base.transform(Vec3(s * (2.0f + 0.35f * i), -0.75f + h / 2, -2.4f - i * 0.85f))
            p.lit(p.box, Pose(base.rot, at).model(0.10f, h, 0.10f), if (s < 0) COLORS[0] else COLORS[1], emit = 0.55f + 0.4f * pulse)
        }
        for (n in g.visible(clock, AHEAD)) {
            val c = COLORS[n.beat.hand]
            if (n.state == 1) continue
            val far = (n.beat.time - clock) / AHEAD
            val spin = Quat.axisAngle(Vec3(0f, 0f, 1f), far * 2.5f * (if (n.beat.hand == 0) 1 else -1))
            val size = CUBE * minOf(1f, (1 - far) * 5f) * (1 - ((clock - n.beat.time) / 0.4f).coerceIn(0f, 1f))
            val pose = Pose(base.rot * spin, at(n, clock))
            p.lit(p.box, pose.model(size), if (n.state == 2) 0xFF596080.toInt() else c, emit = 0.35f, gloss = 0.8f)
            p.lit(p.box, Pose(pose.rot, pose.transform(Vec3(0f, 0f, size * 0.42f))).model(size * 0.5f, size * 0.5f, size * 0.25f), -1, emit = 0.8f)
        }
        for (s in shards) p.lit(p.box, Pose(Quat.axisAngle(Vec3(0.6f, 0.8f, 0f), s.left * 9), s.pos).model(0.028f * (s.left / 0.7f)), s.color, emit = 0.7f)
        p.blend(true)
        for (l in 0 until 4) p.beam(base.transform(Vec3(x(l), -0.42f, -NEAR)), base.transform(Vec3(x(l), -0.42f, -11f)), 0.012f, COLORS[l / 2], 0.35f + 0.4f * pulse)
        for (l in 0 until 4) for (r in 0..1) p.shape(Painter.CURSOR, Pose(base.rot, base.transform(Vec3(x(l), y(r), -NEAR))), 0.12f, 0.12f, COLORS[l / 2], 0f, 0.13f + 0.10f * pulse)
        val top = base.transform(Vec3(0f, 0.30f * minOf(1f, stage.viewY / 0.45f), -1.5f))
        if (state == State.PLAY) {
            val s = if (clock < 0) "Приготовься" else if (g.combo >= 5) "${g.score}   серия ${g.combo}" else "${g.score}"
            p.label(p.text(s, if (flash > 0.5f) Stage.AMBER else -1, 0, 60f), Pose(base.rot, top), 0.10f)
        } else p.label(p.text("${g.grade}\n${g.score} очков\nПопаданий ${g.hits} из ${g.notes.size}, лучшая серия ${g.best}", -1, 0xD0141A2E.toInt(), 50f), Pose(base.rot, base.transform(Vec3(0f, 0.06f, -1.5f))), 0.36f)
        p.blend(false)
    }

    override fun stop() = halt()

    private companion object {
        const val RATE = 32000
        const val NEAR = 0.66f
        const val SPEED = 4.2f
        const val AHEAD = 2.3f
        const val CUBE = 0.13f
        val COLORS = intArrayOf(0xFF4C9BFF.toInt(), 0xFFFF6A5C.toInt())
    }
}

/** Аэрохоккей на настоящем столе: против телефона или вдвоём за одним экраном. */
class HockeyScene(stage: Stage) : Scene(stage) {
    val game = Hockey()
    @Volatile var level = 1
    @Volatile var duo = false
    @Volatile var size = 0.9f
        set(v) { field = v; stage.gl { pose = put(stage.head) } }
    private var pose = Pose.IDENTITY
    private var goal = 0f
    private var trail = ArrayDeque<Vec3>()
    override val twoTouches get() = duo

    private val top = MeshBuilder().apply { slab(this, 0f, 0.0f, -0.02f) }.build().upload()
    private val under = MeshBuilder().apply { slab(this, 0.026f, -0.004f, -0.045f) }.build().upload()
    private val rim = MeshBuilder().apply { rim(this) }.build().upload()
    private val red = MeshBuilder().apply { marks(this) }.build().upload()
    private val blue = MeshBuilder().apply { creases(this) }.build().upload()
    private val disc = MeshBuilder().lathe(listOf(0f to 0f, 1f to 0f, 1f to 0.34f, 0.93f to 0.42f, 0.80f to 0.42f, 0.74f to 0.36f, 0f to 0.36f), 36).build().upload()
    private val mallet = MeshBuilder().lathe(listOf(0f to 0f, 1f to 0f, 1f to 0.30f, 0.90f to 0.42f, 0.55f to 0.40f, 0.36f to 0.52f, 0.34f to 0.95f, 0.42f to 1.12f, 0.36f to 1.30f, 0f to 1.36f), 36).build().upload()

    init { pose = put(stage.head) }

    private fun outline(extra: Float): List<Pair<Float, Float>> {
        val r = Hockey.CORNER
        val out = ArrayList<Pair<Float, Float>>()
        for ((k, c) in listOf(1 to 1, 1 to -1, -1 to -1, -1 to 1).withIndex()) for (i in 0..8) {
            val a = Math.PI / 2 * (k + i / 8.0)
            out += (c.first * (Hockey.W / 2 - r) + sin(a) * (r + extra)).toFloat() to (c.second * (Hockey.L / 2 - r) + cos(a) * (r + extra)).toFloat()
        }
        return out
    }

    private fun slab(b: MeshBuilder, extra: Float, y1: Float, y0: Float) {
        val o = outline(extra)
        for (i in o.indices) {
            val p = o[i]; val q = o[(i + 1) % o.size]
            b.tri(Vec3(0f, y1, 0f), Vec3(p.first, y1, p.second), Vec3(q.first, y1, q.second))
            b.quad(Vec3(p.first, y0, p.second), Vec3(q.first, y0, q.second), Vec3(q.first, y1, q.second), Vec3(p.first, y1, p.second))
        }
    }

    private fun rim(b: MeshBuilder) {
        val inner = outline(0f); val outer = outline(0.028f)
        val h = 0.026f
        fun wall(a: Pair<Float, Float>, c: Pair<Float, Float>, d: Pair<Float, Float>, e: Pair<Float, Float>) {
            fun v(p: Pair<Float, Float>, y: Float) = Vec3(p.first, y, p.second)
            b.quad(v(d, h), v(e, h), v(c, h), v(a, h))
            b.quad(v(c, -0.02f), v(a, -0.02f), v(a, h), v(c, h))
            b.quad(v(d, -0.045f), v(e, -0.045f), v(e, h), v(d, h))
        }
        for (i in inner.indices) {
            val a = inner[i]; val c = inner[(i + 1) % inner.size]; val d = outer[i]; val e = outer[(i + 1) % outer.size]
            // Короткие стороны разрезаны воротами.
            if (abs(a.second - c.second) < 1e-4f && abs(a.first - c.first) > 0.1f) {
                val g = Hockey.GOAL
                fun mid(p: Pair<Float, Float>, q: Pair<Float, Float>, x: Float) = x to p.second + (q.second - p.second) * ((x - p.first) / (q.first - p.first))
                val s = if (a.first < 0) -1f else 1f
                wall(a, mid(a, c, s * g), d, mid(d, e, s * g)); wall(mid(a, c, -s * g), c, mid(d, e, -s * g), e)
            } else wall(a, c, d, e)
        }
    }

    private fun flat(b: MeshBuilder, x0: Float, z0: Float, x1: Float, z1: Float) = b.quad(Vec3(x0, 0.0012f, z1), Vec3(x1, 0.0012f, z1), Vec3(x1, 0.0012f, z0), Vec3(x0, 0.0012f, z0))
    private fun ring(b: MeshBuilder, z: Float, r: Float, a0: Double, a1: Double) {
        val w = 0.0035f
        for (i in 0 until 40) {
            val a = a0 + (a1 - a0) * i / 40; val c = a0 + (a1 - a0) * (i + 1) / 40
            fun p(q: Double, k: Float) = Vec3((sin(q) * k).toFloat(), 0.0012f, z + (cos(q) * k).toFloat())
            b.quad(p(a, r + w), p(c, r + w), p(c, r - w), p(a, r - w))
        }
    }
    private fun marks(b: MeshBuilder) { flat(b, -Hockey.W / 2, -0.003f, Hockey.W / 2, 0.003f); ring(b, 0f, 0.085f, 0.0, 2 * Math.PI) }
    private fun creases(b: MeshBuilder) { for (s in intArrayOf(-1, 1)) { val z = s * Hockey.L / 2; ring(b, z, 0.14f, if (s > 0) Math.PI / 2 else -Math.PI / 2, if (s > 0) 1.5 * Math.PI else Math.PI / 2); flat(b, -Hockey.GOAL, z - 0.004f, Hockey.GOAL, z + 0.004f) } }

    private fun put(h: Pose): Pose {
        val p = ChessTable.place(h, 1, stage.tracker?.surfaces.orEmpty(), Hockey.L * size * 1.08f)
        return Pose(p.rot, p.pos + p.rotate(Vec3.UP) * (0.046f * size))
    }

    override val focus get() = pose.pos
    override fun recenter(head: Pose) { pose = put(head) }
    internal fun spot(x: Float, z: Float) = pose.transform(Vec3(x, 0f, z) * size)

    override fun update(t: Tick) {
        val inv = pose.inverse()
        val done = BooleanArray(2)
        for (p in t.free()) {
            if (p.blocked) continue
            var at: Vec3? = null
            p.tip?.let { tip -> val l = inv.transform(tip) * (1 / size); if (abs(l.x) < 0.36f && abs(l.z) < 0.56f && l.y in -0.08f..0.28f) at = l }
            if (at == null) {
                val o = inv.transform(p.ray.origin) * (1 / size)
                val d = inv.rotate(p.ray.dir)
                if (d.y < -0.02f) { val q = o + d * (-o.y / d.y); if (abs(q.x) < 0.45f && abs(q.z) < 0.65f) at = q }
            }
            val l = at ?: continue
            t.taken += p.id
            if (p.id <= Stage.GAZE) t.aims[p.id] = pose.transform(Vec3(l.x, 0f, l.z) * size)
            val who = if (duo && l.z < 0) 1 else 0
            if (done[who]) continue
            done[who] = true
            game.move(who, l.x, l.z, t.dt)
        }
        for (i in 0..1) if (!done[i]) { val m = game.mallets[i]; game.move(i, m.x, m.z, t.dt) }
        if (!duo) game.think(t.dt, level)
        for (e in game.step(t.dt)) when (e) {
            Hockey.Event.HIT -> stage.sounds.play(Sounds.Id.KNOCK, (0.3f + game.puck.speed * 0.3f).coerceAtMost(1f), 1.25f)
            Hockey.Event.WALL -> stage.sounds.play(Sounds.Id.TICK, 0.8f, 0.6f)
            Hockey.Event.GOAL -> { goal = 1f; trail.clear(); stage.sounds.play(Sounds.Id.CHIME, 0.8f) }
            Hockey.Event.WIN -> stage.toast(if (duo) "Победа!" else if (game.winner == 0) "Ты победил!" else "Телефон победил. Ещё раз?", 4f)
        }
        goal = (goal - t.dt * 0.7f).coerceAtLeast(0f)
        trail.addLast(Vec3(game.puck.x, 0.004f, game.puck.z))
        while (trail.size > 9) trail.removeFirst()
    }

    override fun draw(p: Painter, eye: Eye) {
        val m = pose.model(size)
        fun spot(d: Hockey.Disc) = Pose(pose.rot, pose.transform(Vec3(d.x, 0.001f, d.z) * size))
        p.lit(under, m, 0xFF1B2347.toInt(), gloss = 0.5f, bias = 0.25f)
        p.lit(top, m, 0xFFF1F4FA.toInt(), gloss = 0.85f, bias = 0.25f)
        p.lit(red, m, 0xFFE4574F.toInt(), emit = 0.4f, bias = 0.25f)
        p.lit(blue, m, 0xFF3E7BF0.toInt(), emit = 0.4f, bias = 0.25f)
        p.shadowsBegin()
        val n = pose.rotate(Vec3.UP)
        val h = n dot pose.pos
        p.shadow(disc, spot(game.puck).model(game.puck.r * size), n, h, 0.28f)
        for (k in game.mallets) p.shadow(mallet, spot(k).model(k.r * size), n, h, 0.28f)
        p.shadowsEnd()
        p.lit(rim, m, 0xFF2C3A78.toInt(), gloss = 0.7f, bias = 0.25f)
        if (game.puck.speed > 0.7f) {
            p.blend(true)
            for ((i, q) in trail.withIndex()) p.shape(Painter.SOFT, Pose(pose.rot * Painter.FLAT, pose.transform(q * size)), 0.07f * size, 0.07f * size, 0xFFE4574F.toInt(), 0.034f * size, 0.05f * i)
            p.blend(false)
        }
        if (game.pause < 0.95f || game.winner < 0) p.lit(disc, spot(game.puck).model(game.puck.r * size), 0xFF20242F.toInt(), gloss = 0.8f)
        for ((i, k) in game.mallets.withIndex()) p.lit(mallet, spot(k).model(k.r * size), if (i == 0) 0xFFFF9D3C.toInt() else 0xFF3E8BFF.toInt(), gloss = 0.85f, bias = 0.25f)
        p.blend(true)
        val board = pose.transform(Vec3(0f, 0.17f, -Hockey.L * 0.56f) * size)
        val face = Quat.facing(Vec3(eye.pose.pos.x - board.x, 0f, eye.pose.pos.z - board.z))
        p.label(p.text("${game.score[0]} : ${game.score[1]}", if (goal > 0.3f) Stage.AMBER else -1, 0xC0141A2E.toInt(), 70f), Pose(face, board), 0.13f * size * (1 + 0.25f * goal))
        p.blend(false)
    }

    override fun stop() { for (m in listOf(top, under, rim, red, blue, disc, mallet)) m.delete() }
}
