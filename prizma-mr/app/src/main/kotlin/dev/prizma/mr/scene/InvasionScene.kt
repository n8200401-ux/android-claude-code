package dev.prizma.mr.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.Invasion
import dev.prizma.scene.MeshBuilder
import dev.prizma.scene.hit
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Дроны вылетают из дыр в стенах. Стреляет само, когда цель на прицеле: взгляд, рука или палец. */
class InvasionScene(stage: Stage) : Scene(stage) {
    private class Shard(var pos: Vec3, var vel: Vec3, val color: Int, val size: Float, var left: Float, val hot: Boolean)
    private class Beam(val from: Vec3, val to: Vec3, val color: Int, var age: Float)

    @Volatile var game: Invasion? = null; private set
    @Volatile var playing = false; private set
    @Volatile var record = stage.prefs.invasion; private set
    @Volatile private var paused = false
    private val shards = ArrayList<Shard>()
    private val beams = ArrayList<Beam>()
    private var hurt = 0f
    private var hud = Pose.IDENTITY
    private var banner = 0f
    private var arrow: Float? = null
    private var time = 0f
    private val ring = MeshBuilder().torus(1f, 0.10f, 32, 8).build().upload()
    private val hole = MeshBuilder().apply { gap(this) }.build().upload()
    private val rim = MeshBuilder().apply { crack(this) }.build().upload()
    override val dim get() = if (playing) 0.62f - 0.25f * hurt else 0.85f

    fun start() {
        val g = Invasion(Random.nextInt())
        // Дальше в стороны враги забираются только в очках: крутиться с телефоном в руке неудобно.
        g.spread = if (stage.prefs.stereo) 1.25f else 0.62f
        g.level = stage.prefs.stereo
        g.place = { dir ->
            val h = stage.head.pos
            stage.tracker?.surfaces.orEmpty().filter { kotlin.math.abs(it.normal.y) < 0.3f }
                .mapNotNull { s -> s.hit(Ray(h, (dir + Vec3.UP * 0.12f).normalized()))?.let { it to s.normal } }
                .filter { distance(it.first, h) in 1.4f..4.5f }.minByOrNull { distance(it.first, h) }?.let { (p, n) -> p + n * 0.02f to (if ((h - p) dot n < 0) -n else n) }
        }
        game = g
        shards.clear(); beams.clear()
        hud = above(stage.head)
        hurt = 0f; banner = 0f
        playing = true
        paused = false
        stage.sounds.play(Sounds.Id.ALERT, 0.7f)
    }

    fun halt() { playing = false; game = null; shards.clear(); beams.clear() }
    fun hold(on: Boolean) { paused = on }

    /** Счёт плывёт за взглядом чуть выше него. */
    private fun above(h: Pose): Pose {
        if (!stage.prefs.stereo) { val at = h.transform(Vec3(0f, stage.viewY * 1.9f * 0.78f, -1.9f)); return Pose(Quat.facing(h.pos - at), at) }
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        val at = h.pos + f * 1.9f + Vec3.UP * (minOf(0.62f, stage.viewY * 1.9f * 0.78f))
        return Pose(Quat.facing(h.pos - at), at)
    }

    override fun recenter(head: Pose) { hud = above(head) }

    private fun boom(at: Vec3, color: Int, n: Int, power: Float) = repeat(n) {
        val d = Vec3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.4f, Random.nextFloat() - 0.5f)
        shards += Shard(at + d * 0.08f, d * (3.2f * power), if (it % 3 == 0) 0xFFFFD27A.toInt() else color, 0.012f + 0.024f * Random.nextFloat() * power, 0.5f + 0.6f * Random.nextFloat(), it % 3 != 1)
    }

    override fun update(t: Tick) {
        time += t.dt
        for (s in shards) { s.pos += s.vel * t.dt; s.vel = s.vel * (1 - 1.8f * t.dt) - Vec3(0f, 2.4f * t.dt, 0f); s.left -= t.dt }
        shards.removeAll { it.left <= 0 }
        for (b in beams) b.age += t.dt * 7
        beams.removeAll { it.age >= 1 }
        hurt = (hurt - t.dt * 1.6f).coerceAtLeast(0f)
        banner = (banner - t.dt).coerceAtLeast(0f)
        val want = above(t.head)
        val k = minOf(1f, t.dt * 3.5f)
        hud = Pose(Quat.slerp(hud.rot, want.rot, k), lerp(hud.pos, want.pos, k))
        val g = game ?: return
        if (!playing || paused) return

        val out = ArrayList<Invasion.Event>()
        val was = g.drones.associateWith { it.pos }
        val free = t.free().filter { !it.blocked }
        val hands = free.filter { it.id < Stage.GAZE }
        fun shoot(id: Int, r: Ray, any: Boolean, color: Int) {
            if (!g.fire(id, r, any, out)) return
            val side = r.dir cross Vec3.UP
            beams += Beam(if (id < Stage.GAZE) r.origin else r.origin + side * (if (Random.nextBoolean()) 0.10f else -0.10f) - Vec3.UP * 0.10f + r.dir * 0.45f, g.lastHit, color, 0f)
        }
        for (p in hands) { shoot(p.id, p.ray, p.press, if (p.id == 0) BLUE else Stage.AMBER); t.taken += p.id }
        // Взгляд стреляет, только пока не видно рук: иначе прицелов было бы два.
        if (hands.isEmpty()) shoot(Stage.GAZE, Ray(t.head.pos, t.head.forward), free.any { it.id == Stage.GAZE && it.press }, BLUE)
        for (p in free) if (p.id >= Stage.TOUCH) { if (p.press) shoot(p.id, p.ray, true, Stage.AMBER); t.taken += p.id }

        g.step(t.dt.coerceAtMost(0.05f), t.head.pos, t.head.forward, out)
        for (e in out) when (e) {
            Invasion.Event.SHOT -> stage.sounds.play(Sounds.Id.ZAP, 0.35f, 0.95f + 0.1f * Random.nextFloat())
            Invasion.Event.HIT -> { stage.sounds.play(Sounds.Id.TICK, 0.7f, 0.8f); boom(g.lastHit, BLUE, 5, 0.5f) }
            Invasion.Event.BOOM -> { val d = was.keys.firstOrNull { it !in g.drones && distance(it.pos, g.lastHit) < 0.01f }; stage.sounds.play(Sounds.Id.BOOM, 0.8f, if (d?.kind == Invasion.Kind.BOSS) 0.6f else 1f); boom(g.lastHit, COLORS[(d?.kind ?: Invasion.Kind.SCOUT).ordinal], if (d?.kind == Invasion.Kind.BOSS) 60 else 20, if (d?.kind == Invasion.Kind.BOSS) 1.6f else 1f) }
            Invasion.Event.SPIT -> stage.sounds.play(Sounds.Id.POP, 0.5f, 0.6f)
            Invasion.Event.HURT -> { hurt = 1f; stage.sounds.play(Sounds.Id.KNOCK, 1f, 0.5f) }
            Invasion.Event.WAVE -> { banner = 2.2f; if (g.wave > 1) stage.sounds.play(Sounds.Id.CHIME, 0.6f) }
            Invasion.Event.BREACH -> { stage.sounds.play(Sounds.Id.BOOM, 0.6f, 0.7f); for (b in g.breaches) repeat(14) { val d = Vec3(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f); shards += Shard(b.pos + d * 0.5f, b.normal * (1.2f + Random.nextFloat()) + d, 0xFFD8D2C6.toInt(), 0.02f + 0.03f * Random.nextFloat(), 1.2f, false) } }
            Invasion.Event.OVER -> { playing = false; if (g.score > record) { record = g.score; stage.prefs.invasion = g.score }; stage.sounds.play(Sounds.Id.ALERT) }
        }
        arrow = g.hidden(t.head.pos, t.head.rot, kotlin.math.atan(stage.viewX) * 0.9f)
    }

    override fun backdrop(p: Painter, eye: Eye, room: () -> Unit) {
        val g = game ?: return
        for (b in g.breaches) if (b.open > 0.02f) p.through(hole, Pose(Quat.facing(b.normal), b.pos).model(SIZE * ease(b.open))) { p.space() }
    }

    private fun ease(k: Float) = k * k * (3 - 2 * k)

    override fun draw(p: Painter, eye: Eye) {
        val g = game ?: return
        for (b in g.breaches) if (b.open > 0.02f) p.lit(rim, Pose(Quat.facing(b.normal), b.pos).model(SIZE * ease(b.open)), 0xFF8E8578.toInt(), 0xFF8E8578.toInt(), gloss = 0.05f, bias = 0.3f)
        val me = eye.pose.pos
        for (d in g.drones) {
            val c = COLORS[d.kind.ordinal]
            val r = d.kind.radius
            val lean = Quat.axisAngle(Vec3(0f, 0f, 1f), (-(d.vel dot (Quat.facing(me - d.pos).rotate(Vec3.RIGHT)))).coerceIn(-1f, 1f) * 0.5f)
            val pose = Pose(Quat.facing(me - d.pos) * lean, d.pos)
            val glow = d.flash
            p.lit(p.sphere, pose.model(r * 0.78f), 0xFF2A3047.toInt(), gloss = 0.9f, emit = 0.9f * glow)
            p.lit(ring, Pose(pose.rot * Quat.axisAngle(Vec3.RIGHT, 0.35f + 0.15f * sin(d.age * 2)) * Quat.axisAngle(Vec3.UP, d.age * 1.5f), d.pos).model(r), c, gloss = 0.7f, emit = 0.25f + 0.7f * glow)
            // Глаз краснеет и растёт, когда дрон собирается выстрелить.
            val eyeR = r * (0.30f + 0.14f * d.charge)
            p.lit(p.sphere, Pose(pose.rot, pose.transform(Vec3(0f, 0f, r * 0.62f))).model(eyeR), if (d.charge > 0) blendColor(c, Stage.RED, d.charge) else c, gloss = 0.4f, emit = 0.9f)
            if (d.kind != Invasion.Kind.SCOUT) for (s in intArrayOf(-1, 1)) {
                p.lit(p.box, Pose(pose.rot, pose.transform(Vec3(s * r * 1.05f, -r * 0.1f, r * 0.15f))).model(r * 0.26f, r * 0.26f, r * 0.9f), 0xFF3A4262.toInt(), gloss = 0.8f, emit = 0.7f * glow)
            }
            if (d.kind == Invasion.Kind.BOSS) for (i in 0 until 4) { val a = d.age * 0.9f + i * 1.5708f; p.lit(p.sphere, Pose(pose.rot, pose.transform(Vec3(cos(a) * r * 1.5f, sin(a) * r * 1.5f, 0f))).model(r * 0.16f), Stage.AMBER, emit = 0.7f) }
            if (d.kind.hp > 1 && d.hp < d.kind.hp) {
                val bar = pose.transform(Vec3(0f, r * 1.5f, 0f))
                p.blend(true)
                p.shape(Painter.BAR, Pose(Quat.facing(me - bar), bar), r * 1.8f, r * 0.16f, 0x90101426.toInt())
                val w = r * 1.8f * d.hp / d.kind.hp
                p.shape(Painter.BAR, Pose(Quat.facing(me - bar), bar + (me - bar).normalized() * 0.004f), w, r * 0.16f, c)
                p.blend(false)
            }
        }
        for (b in g.bolts) p.lit(p.sphere, Pose(Quat.IDENTITY, b.pos).model(0.028f), 0xFFFF5D5D.toInt(), emit = 1f)
        for (s in shards) p.lit(p.box, Pose(Quat.axisAngle(Vec3(0.6f, 0.8f, 0f), s.left * 11 + s.size * 300), s.pos).model(s.size * minOf(1f, s.left * 3)), s.color, gloss = 0.2f, emit = if (s.hot) 0.85f else 0f)

        p.blend(true)
        for (b in g.bolts) {
            p.shape(Painter.SOFT, Pose(Quat.facing(me - b.pos), b.pos), 0.17f, 0.17f, Stage.RED, 0.085f, 0.55f)
            p.beam(b.pos, b.pos - b.vel * 0.12f, 0.03f, Stage.RED, 0.45f)
        }
        for (b in beams) p.beam(b.from, b.to, 0.012f * (1 - b.age * 0.5f), b.color, 1 - b.age)
        if (playing) sight(p, eye, g)
        val top = hud
        if (playing) {
            p.label(p.text("${g.score}" + if (g.combo >= 5) "   ×${(1 + g.combo / 5).coerceAtMost(5)}" else "", -1, 0, 60f), top, 0.10f)
            for (i in 0 until Invasion.FULL) p.shape(Painter.BAR, Pose(top.rot, top.transform(Vec3((i - 2) * 0.075f, -0.085f, 0f))), 0.062f, 0.018f, if (i < g.shield) (if (g.shield <= 2) Stage.RED else BLUE) else 0xFF3A4262.toInt(), 0f, 0.9f)
            if (banner > 0) p.label(p.text(if (g.wave % 5 == 0) "Волна ${g.wave}: босс" else "Волна ${g.wave}", Stage.AMBER, 0, 60f), Pose(top.rot, top.transform(Vec3(0f, -0.21f, 0f))), 0.13f, minOf(1f, banner))
        } else {
            val at = Pose(top.rot, top.transform(Vec3(0f, -0.22f, 0f)))
            p.label(p.text("Щит пробит\n${g.score} очков, волна ${g.wave}\nСбито ${g.kills}. " + if (g.score >= record) "Это рекорд!" else "Рекорд $record", -1, 0xD0141A2E.toInt(), 50f), at, 0.36f)
        }
        if (hurt > 0.01f) { val at = eye.pose.pos + eye.pose.forward * 0.3f; p.shape(Painter.SOFT, Pose(eye.pose.rot, at), 2.4f, 2.4f, Stage.RED, 1.2f, 0.45f * hurt) }
        p.blend(false)
    }

    /** Перекрестие и стрелка к тому, кого не видно. */
    private fun sight(p: Painter, eye: Eye, g: Invasion) {
        val h = stage.head
        val r = Ray(h.pos, h.forward)
        val on = g.target(r)
        val at = r.at(on?.let { distance(it.pos, h.pos) } ?: 2.2f)
        val s = distance(at, h.pos) * 0.045f
        if (stage.hands?.idle != false || !stage.prefs.stereo) p.shape(Painter.CURSOR, Pose(h.rot, at), s * 1.4f, s * 1.4f, if (on != null) Stage.RED else -1, 0f, if (on != null) 1f else 0.55f)
        val a = arrow ?: return
        val side = if (a > 0) 1f else -1f
        val c = h.transform(Vec3(side * 0.55f * minOf(1f, stage.viewX), 0f, -1.2f))
        for (i in 0..2) p.shape(Painter.SOFT, Pose(h.rot, c + h.rotate(Vec3(side * i * 0.05f, 0f, 0f))), 0.05f - i * 0.012f, 0.05f - i * 0.012f, Stage.RED, 0.025f - i * 0.006f, 0.5f + 0.5f * sin(time * 9 - i))
    }

    private fun blendColor(a: Int, b: Int, k: Float): Int {
        fun c(s: Int) = ((((a shr s) and 255) * (1 - k) + ((b shr s) and 255) * k).toInt().coerceIn(0, 255)) shl s
        return (255 shl 24) or c(16) or c(8) or c(0)
    }

    override fun stop() { ring.delete(); hole.delete(); rim.delete() }

    private companion object {
        const val SIZE = 0.46f
        val BLUE = 0xFF6FC3FF.toInt()
        val COLORS = intArrayOf(0xFF5CE0A8.toInt(), 0xFFFFB454.toInt(), 0xFFB48CFF.toInt(), 0xFFFF5D8A.toInt())

        /** Рваный край: радиус гуляет от зуба к зубу, но всегда одинаково. */
        fun edge(i: Int) = 0.80f + 0.20f * ((sin(i * 12.9898f) * 43758.5453f).let { it - kotlin.math.floor(it) })
        const val TEETH = 26

        fun point(j: Int, k: Float, z: Float): Vec3 { val a = j * 6.2831853f / TEETH; val r = edge(j % TEETH) * k; return Vec3(cos(a) * r, sin(a) * r, z) }

        fun gap(b: MeshBuilder) { for (i in 0 until TEETH) b.tri(Vec3.ZERO, point(i, 1f, 0f), point(i + 1, 1f, 0f)) }

        fun crack(b: MeshBuilder) {
            for (i in 0 until TEETH) {
                // Скол толщиной в палец и осыпавшаяся кромка вокруг.
                b.quad(point(i, 1f, 0.01f), point(i, 1.10f + 0.08f * (i % 3), 0f), point(i + 1, 1.10f + 0.08f * ((i + 1) % TEETH % 3), 0f), point(i + 1, 1f, 0.01f))
                b.quad(point(i + 1, 1f, 0.01f), point(i + 1, 0.93f, -0.16f), point(i, 0.93f, -0.16f), point(i, 1f, 0.01f))
            }
        }
    }
}
