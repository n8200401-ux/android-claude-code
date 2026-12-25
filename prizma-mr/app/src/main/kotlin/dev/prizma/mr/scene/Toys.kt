package dev.prizma.mr.scene

import dev.prizma.core.BallWorld
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.Balloons
import dev.prizma.scene.Hoop
import dev.prizma.scene.MeshBuilder
import dev.prizma.scene.Planet
import dev.prizma.scene.Ruler
import dev.prizma.scene.Shoal
import dev.prizma.scene.ScenePointer
import dev.prizma.scene.Sketch
import dev.prizma.scene.hit
import kotlin.math.PI
import kotlin.random.Random

private val PALETTE = intArrayOf(0xFFFF5D5D.toInt(), 0xFFFFB454.toInt(), 0xFFFFE066.toInt(), 0xFF52E0B8.toInt(), 0xFF5C9DFF.toInt(), 0xFFB08CFF.toInt())

private fun flat(f: Vec3) = Vec3(f.x, 0f, f.z).let { if (it.length < 0.15f) Vec3.FORWARD else it.normalized() }

/** Мячи: отскакивают от настоящего пола и стола, их ловят, бросают, забрасывают в кольцо. */
class BallScene(stage: Stage) : Scene(stage) {
    internal val world = BallWorld()
    private val kinds = HashMap<Any, Int>()
    private var hoop: Hoop? = null
    private var hoopPose = Pose.IDENTITY
    private val ring = MeshBuilder().torus(1f, 0.045f).build().upload()
    private val press = HashMap<Int, Boolean>()
    private var wasSpeed = HashMap<Any, Float>()
    @Volatile var score = 0; private set
    @Volatile var withHoop = false

    fun add(kind: Int) {
        val h = stage.head
        val r = floatArrayOf(0.033f, 0.095f, 0.055f)[kind]
        val b = world.spawn(h.pos + flat(h.forward) * 0.65f + Vec3((Random.nextFloat() - 0.5f) * 0.3f, 0.05f, 0f), r, PALETTE[Random.nextInt(PALETTE.size)])
        b.vel = Vec3.UP * 1.2f
        kinds[b] = kind
    }

    fun clear() { world.balls.clear(); kinds.clear() }

    fun hoop(on: Boolean) {
        withHoop = on
        if (!on) { hoop = null; return }
        val h = stage.head
        val f = flat(h.forward)
        // На стену, если она перед глазами, иначе в воздух в двух метрах.
        val wall = stage.tracker?.surfaces.orEmpty().filter { kotlin.math.abs(it.normal.y) < 0.3f }.mapNotNull { s -> s.hit(Ray(h.pos, (f + Vec3.UP * 0.15f).normalized()))?.let { it to s.normal } }.filter { distance(it.first, h.pos) in 1.2f..5f }.minByOrNull { distance(it.first, h.pos) }
        val n = wall?.second?.let(::flat) ?: -f
        val at = (wall?.first ?: (h.pos + f * 2f)).let { Vec3(it.x, h.pos.y + 0.45f, it.z) }
        hoopPose = Pose(Quat.facing(n), at + n * 0.02f)
        hoop = Hoop(hoopPose.transform(Vec3(0f, -0.13f, 0.27f)), 0.21f)
        score = 0
    }

    override fun recenter(head: Pose) { if (withHoop) hoop(true) }

    override fun update(t: Tick) {
        val floor = t.surfaces.filter { it.normal.y > 0.9f }.minOfOrNull { it.pose.pos.y }
        world.fallbackFloor = floor?.takeIf { it < t.head.pos.y - 0.6f } ?: (t.head.pos.y - 1.45f).coerceAtMost(-0.9f)
        val extra = if (hoop != null) listOf(Surface(Pose(hoopPose.rot * UPRIGHT, hoopPose.pos), floatArrayOf(-0.36f, -0.26f, 0.36f, -0.26f, 0.36f, 0.26f, -0.36f, 0.26f))) else emptyList()
        world.surfaces = t.surfaces + extra

        for (p in t.pointers) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            if (p.press && !was && !p.blocked && p.id !in t.taken) world.tryGrab(p.id, p.pinch ?: p.ray.origin, p.ray)
            val mine = world.balls.any { it.heldBy == p.id }
            if (!mine) continue
            t.taken += p.id
            world.hold(p.id, p.pinch ?: p.ray.at(0.75f), t.timeNs, t.dt)
            if (!p.press) release(p, t.head)
        }
        for (id in press.keys.toList()) if (t.pointers.none { it.id == id }) { world.drop(id); press.remove(id) }

        world.step(t.dt)
        for (b in world.balls) {
            val v = b.vel.y
            val before = wasSpeed[b] ?: 0f
            if (b.heldBy < 0 && before < -0.45f && v > 0.05f) stage.sounds.play(Sounds.Id.BOUNCE, (-before / 5f).coerceIn(0.05f, 1f), if (b.radius > 0.08f) 0.8f else 1.4f)
            wasSpeed[b] = v
            if (hoop?.check(b, b.pos, b.heldBy >= 0) == true) { score = hoop!!.score; stage.sounds.play(Sounds.Id.CHIME); stage.toast(listOf("Есть!", "Попал!", "Чисто!").random(), 1.2f) }
        }
        kinds.keys.retainAll(world.balls.toSet())
        wasSpeed.keys.retainAll(world.balls.toSet())
    }

    private fun release(p: ScenePointer, head: Pose) {
        val ball = world.balls.firstOrNull { it.heldBy == p.id }
        world.drop(p.id)
        // Палец на экране движется только вбок и вверх, вперёд мяч летит от силы взмаха.
        if (ball != null && p.pinch == null) ball.vel = ball.vel * 0.7f + head.forward * (ball.vel.length * 0.9f).coerceAtMost(5f)
    }

    override fun draw(p: Painter, eye: Eye) {
        p.shadowsBegin()
        for (b in world.balls) {
            val under = world.surfaces.filter { it.normal.y > 0.9f }.mapNotNull { it.hit(Ray(b.pos, Vec3(0f, -1f, 0f))) }.maxOfOrNull { it.y } ?: world.fallbackFloor
            val far = ((b.pos.y - under) / 1.2f).coerceIn(0f, 1f)
            p.shadow(p.sphere, Pose(Quat.IDENTITY, b.pos).model(b.radius), Vec3.UP, under + 0.002f, 0.4f * (1 - far * 0.7f))
        }
        p.shadowsEnd()
        for (b in world.balls) {
            val spin = Quat.axisAngle(Vec3(1f, 0.2f, 0.3f), b.pos.z * 7f + b.pos.y * 3f)
            val m = Pose(spin, b.pos).model(b.radius)
            when (kinds[b]) {
                1 -> p.lit(p.sphere, m, 0xFFE07B35.toInt(), 0xFF2A1509.toInt(), Style.BASKETBALL, 0.25f)
                0 -> p.lit(p.sphere, m, 0xFFD6EF4A.toInt(), 0xFFF4F7DC.toInt(), Style.BASKETBALL, 0.1f)
                else -> p.lit(p.sphere, m, b.color, gloss = 0.95f)
            }
        }
        val h = hoop ?: return
        p.lit(p.box, hoopPose.model(0.72f, 0.52f, 0.025f), 0xFFF4F1EA.toInt(), gloss = 0.6f, bias = 0f)
        p.lit(p.box, Pose(hoopPose.rot, hoopPose.transform(Vec3(0f, -0.03f, 0.014f))).model(0.26f, 0.19f, 0.004f), Stage.RED, bias = 0f)
        p.lit(p.box, Pose(hoopPose.rot, hoopPose.transform(Vec3(0f, -0.03f, 0.016f))).model(0.23f, 0.16f, 0.004f), 0xFFF4F1EA.toInt(), bias = 0f)
        p.lit(ring, Pose(Quat.IDENTITY, h.pos).model(h.radius), 0xFFFF7A3D.toInt(), gloss = 0.7f)
        val at = hoopPose.transform(Vec3(0f, 0.36f, 0f))
        p.blend(true)
        p.label(p.text("${h.score}", -1, 0xC0141A2E.toInt(), 80f), Pose(hoopPose.rot, at), 0.13f)
        p.blend(false)
    }

    override fun stop() = ring.delete()

    private companion object { val UPRIGHT = Quat.axisAngle(Vec3.RIGHT, (PI / 2).toFloat()) }
}

/** «Лопни шарик»: минута, шарики вокруг, серии дают множитель. */
class BalloonScene(stage: Stage) : Scene(stage) {
    val game = Balloons()
    private var was = false
    private val knot = MeshBuilder().lathe(listOf(0.12f to 0f, 0.02f to 0.14f, 0f to 0.15f), 10).build().upload()
    @Volatile var score = 0; private set
    @Volatile var left = 0f; private set
    @Volatile var running = false; private set

    fun start() { game.start(); was = true }

    override fun update(t: Tick) {
        val n = game.step(t.dt, t.head.pos, t.head.forward, t.free())
        if (n > 0) stage.sounds.play(Sounds.Id.POP, 0.9f, 0.85f + Random.nextFloat() * 0.35f)
        score = game.score; left = game.timeLeft; running = game.running
        if (was && !game.running) {
            was = false
            val best = stage.prefs.bestBalloons
            stage.sounds.play(Sounds.Id.CHIME)
            if (game.score > best) { stage.prefs.bestBalloons = game.score; stage.toast("Рекорд! ${game.score}", 5f) } else stage.toast("Итог ${game.score}. Рекорд $best", 5f)
        }
    }

    override fun draw(p: Painter, eye: Eye) {
        p.blend(true, writeDepth = true)
        for (b in game.balloons.sortedByDescending { distance(it.pos, eye.pose.pos) }) {
            if (b.popped >= 0) {
                // Клочья разлетаются четверть секунды.
                val k = b.popped / 0.25f
                for (i in 0 until 9) {
                    val a = i * 2.4f
                    val d = Vec3(kotlin.math.cos(a), kotlin.math.sin(a * 1.7f), kotlin.math.sin(a)).normalized()
                    p.lit(p.sphere, Pose(Quat.IDENTITY, b.pos + d * (b.radius * (0.7f + k * 1.8f))).model(b.radius * 0.16f * (1 - k)), color(b), emit = 0.4f)
                }
                continue
            }
            p.lit(p.sphere, Pose(Quat.IDENTITY, b.pos).model(b.radius, b.radius * 1.2f, b.radius), color(b), style = Style.GLASS, gloss = 1f, alpha = 0.86f)
            p.lit(knot, Pose(Quat.IDENTITY, b.pos - Vec3.UP * (b.radius * 1.3f)).model(b.radius), color(b))
        }
        p.blend(true)
        if (game.running && game.combo >= 4) {
            val h = Pose(eye.pose.rot, eye.pose.transform(Vec3(0f, eye.fov.top * 0.5f, -1f)))
            p.label(p.text("серия ${game.combo}", Stage.AMBER, 0, 50f), h, 0.06f)
        }
        p.blend(false)
    }

    private fun color(b: Balloons.Balloon) = if (b.gold) 0xFFFFD35A.toInt() else PALETTE[b.color]
    override fun stop() = knot.delete()
}

/** Рисование в воздухе светящимися лентами. */
class SketchScene(stage: Stage) : Scene(stage) {
    internal val sketch = Sketch()
    private class Ribbon(val mesh: Mesh, var version: Int)
    private val ribbons = HashMap<Sketch.Stroke, Ribbon>()
    @Volatile var color = PALETTE[3]
    @Volatile var radius = 0.005f

    private val album = Album(java.io.File(stage.activity.filesDir, "sketches"))
    private var saved = 0
    private var idle = 0f
    val page get() = album.number
    val pages get() = album.count

    init { show() }

    private fun show() { sketch.load(album.read(), stage.head); saved = mark(); idle = 0f }

    /** По этому числу видно, менялся ли рисунок. */
    private fun mark() = sketch.strokes.fold(sketch.strokes.size) { h, s -> h * 31 + s.points.size * 7 + s.color }

    private fun store() { val m = mark(); if (m != saved) { saved = m; album.write(sketch.save(stage.head)) } }

    fun undo() = sketch.undo()
    fun clear() = sketch.clear()

    /** Соседний рисунок альбома. */
    fun turn(d: Int) { store(); album.turn(d); show() }

    /** Чистый лист. */
    fun fresh() { store(); album.fresh(); show() }

    override fun update(t: Tick) {
        // Приложение могут закрыть в любой миг, поэтому рисунок сохраняется сам, как только рука остановилась.
        if (t.pointers.any { it.press }) idle = 0f else { idle += t.dt; if (idle > 1.5f) { idle = 0f; store() } }
        for (p in t.pointers) {
            val busy = p.blocked || p.id in t.taken
            // Рукой рисуют там, где пальцы, касанием и взглядом на расстоянии вытянутой руки.
            val at = if (p.press && !busy) p.pinch ?: p.ray.at(0.75f) else null
            sketch.step(p.id, at, color, radius)
            if (at != null) t.taken += p.id
        }
        for (id in active - t.pointers.map { it.id }.toSet()) sketch.step(id, null, color, radius)
        active = t.pointers.map { it.id }.toSet()
        val live = sketch.strokes.toSet()
        for ((s, r) in ribbons.toList()) if (s !in live) { r.mesh.delete(); ribbons.remove(s) }
        var fresh = 0
        for (s in sketch.strokes) {
            val r = ribbons[s]
            if (r?.version == s.version || s.points.size < 2) continue
            // Рисунок из альбома появляется линия за линией, будто его рисуют заново.
            if (r == null && ++fresh > 2) break
            val (v, i) = Sketch.tube(s.points, s.radius)
            if (r == null) ribbons[s] = Ribbon(Mesh(v, intArrayOf(3, 3), i), s.version) else { r.mesh.update(v, i); r.version = s.version }
        }
    }

    private var active = emptySet<Int>()

    override fun draw(p: Painter, eye: Eye) {
        for ((s, r) in ribbons) p.lit(r.mesh, IDENTITY, s.color, gloss = 0.5f, emit = 0.45f)
    }

    override fun stop() { store(); for (r in ribbons.values) r.mesh.delete() }

    private companion object { val IDENTITY = Pose.IDENTITY.toMatrix() }
}

/** Рулетка: показать две точки и узнать расстояние. Точность даёт ARCore, без него размеров не узнать. */
class RulerScene(stage: Stage) : Scene(stage) {
    private val ruler = Ruler()
    private var user = -1
    @Volatile var lengths: List<Float> = emptyList(); private set

    fun undo() = ruler.undo()
    fun clear() = ruler.clear()

    override fun update(t: Tick) {
        val free = t.free().filter { !it.blocked }
        val p = free.firstOrNull { it.id == user && it.press } ?: free.firstOrNull { it.press } ?: free.firstOrNull { it.id == user } ?: free.firstOrNull()
        // Без нажатия меряем от середины экрана: так видно, куда попадёт точка.
        val ray = p?.ray ?: Ray(t.head.pos, t.head.forward)
        user = p?.id ?: -1
        val at = stage.tracker?.hit(ray) ?: t.surfaces.mapNotNull { it.hit(ray) }.minByOrNull { distance(it, ray.origin) }
        ruler.step(at ?: if (stage.tracker?.sixDof == true) null else ray.at(1f), p?.press == true)
        if (p != null) { t.taken += p.id; at?.let { t.aims[p.id] = it } }
        lengths = ruler.segments.map { it.length } + listOfNotNull(ruler.current?.length)
    }

    override fun draw(p: Painter, eye: Eye) {
        for (s in ruler.segments + listOfNotNull(ruler.current)) {
            dot(p, s.a); dot(p, s.b)
            val d = s.b - s.a
            val l = d.length
            if (l < 0.004f) continue
            val y = d * (1 / l)
            val x = (y cross (if (kotlin.math.abs(y.y) > 0.9f) Vec3.RIGHT else Vec3.UP)).normalized()
            p.lit(p.box, Pose(Quat.fromBasis(x, y, x cross y), lerp(s.a, s.b, 0.5f)).model(0.004f, l, 0.004f), Stage.AMBER, emit = 0.8f)
            val mid = lerp(s.a, s.b, 0.5f)
            val far = distance(mid, eye.pose.pos)
            p.blend(true)
            p.label(p.text(Ruler.format(l), 0xFF12172A.toInt(), 0xFFFFB454.toInt()), Pose(Quat.facing(eye.pose.pos - mid), mid + Vec3.UP * 0.05f * far), 0.055f * far.coerceIn(0.4f, 4f))
            p.blend(false)
        }
        ruler.cursor?.let { dot(p, it) }
    }

    private fun dot(p: Painter, at: Vec3) = p.lit(p.sphere, Pose(Quat.IDENTITY, at).model(0.007f), -1, emit = 0.7f)
}

/** Солнечная система на ладони: планеты летят с настоящими соотношениями лет. */
class PlanetScene(stage: Stage) : Scene(stage) {
    private var pose = Pose(Quat.IDENTITY, place(stage.head))
    private val ringMesh = MeshBuilder().torus(1f, 0.0011f, 96, 4).build().upload()
    private var days = 0f
    private var held = -1
    private var shift = Vec3.ZERO
    private var reach = 1f
    private var hot = -1
    private val press = HashMap<Int, Boolean>()
    @Volatile var chosen = 2
    @Volatile var daysPerSecond = 20f
    @Volatile var size = 0.62f
    @Volatile var names = true

    private fun place(h: Pose): Vec3 {
        // На экране телефона слева стоит пульт, модель сдвигается вправо.
        val aside = if (!stage.prefs.stereo && stage.viewX > stage.viewY) 0.3f else 0f
        val f = flat(h.forward)
        return h.pos + f * 1.3f + (f cross Vec3.UP) * aside - Vec3.UP * 0.22f
    }
    override val focus get() = pose.pos
    override fun recenter(head: Pose) { pose = Pose(Quat.IDENTITY, place(head)) }

    private fun spot(i: Int) = pose.transform(TILT.rotate(Planet.ALL[i].position(days)) * size)

    override fun update(t: Tick) {
        days += daysPerSecond * t.dt
        hot = -1
        for (p in t.pointers) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            if (held == p.id) {
                t.taken += p.id
                if (!p.press) { held = -1; continue }
                pose = Pose(pose.rot, lerp(pose.pos, (p.pinch ?: p.ray.at(reach)) + shift, 0.4f))
                continue
            }
            if (p.blocked || p.id in t.taken) continue
            val near = Planet.ALL.indices.mapNotNull { i ->
                val c = spot(i)
                val k = (c - p.ray.origin) dot p.ray.dir
                val off = distance(p.ray.at(k), c)
                val touch = p.tip != null && distance(p.tip!!, c) < 0.05f
                if (touch || (k > 0 && off < Planet.ALL[i].size * size + 0.02f * k)) i to off else null
            }.minByOrNull { it.second }
            val sun = run { val k = (pose.pos - p.ray.origin) dot p.ray.dir; k > 0 && distance(p.ray.at(k), pose.pos) < SUN * size + 0.03f * k }
            if (near != null) {
                hot = near.first
                t.aims[p.id] = spot(hot); t.taken += p.id
                if (p.press && !was) { chosen = hot; stage.sounds.play(Sounds.Id.TICK) }
            } else if (sun) {
                t.aims[p.id] = pose.pos; t.taken += p.id
                if (p.press && !was) { held = p.id; reach = distance(pose.pos, p.ray.origin); shift = pose.pos - (p.pinch ?: p.ray.at(reach)) }
            }
        }
        if (t.pointers.none { it.id == held }) held = -1
    }

    override fun draw(p: Painter, eye: Eye) {
        p.lit(p.sphere, pose.model(SUN * size), 0xFFFFC04A.toInt(), style = Style.SUN, param = p.time)
        p.blend(true)
        p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - pose.pos), pose.pos), SUN * size * 6, SUN * size * 6, 0x50FFB040, SUN * size * 2.6f)
        p.blend(false)
        for ((i, pl) in Planet.ALL.withIndex()) {
            p.lit(ringMesh, Pose(TILT, pose.pos).model(pl.orbit * size), 0xFF7F8BB5.toInt(), emit = 1f, alpha = 1f)
            globe(p, i, spot(i), pl.size * size)
        }
        // Выбранная планета крупно, с подписью.
        val c = chosen.coerceIn(Planet.ALL.indices)
        val pl = Planet.ALL[c]
        val side = Quat.facing(Vec3(eye.pose.pos.x - pose.pos.x, 0f, eye.pose.pos.z - pose.pos.z)).rotate(Vec3.RIGHT)
        val big = pose.pos + Vec3.UP * (size * 0.52f) - side * (size * 0.42f)
        globe(p, c, big, size * 0.17f)
        p.blend(true)
        val face = Quat.facing(eye.pose.pos - big)
        val km = String.format(java.util.Locale.ROOT, "%,d", (pl.radiusKm * 2).toInt()).replace(',', ' ')
        val year = if (pl.periodDays < 700) "${pl.periodDays.toInt()} дней" else "${String.format(java.util.Locale.ROOT, "%.1f", pl.periodDays / 365.25f).replace('.', ',')} лет"
        p.label(p.text("${pl.name}\n${pl.fact}\nПоперечник $km км, год $year", -1, 0xD0141A2E.toInt(), 44f), Pose(face, big + side * (size * 0.66f)), size * 0.22f)
        if (names) for (i in Planet.ALL.indices) {
            // Ближние к Солнцу планеты мелкие и стоят тесно: их имена видны вблизи или по наведению.
            if (i < 4 && i != hot && i != c && distance(eye.pose.pos, pose.pos) > 0.8f) continue
            val at = spot(i)
            p.label(p.text(Planet.ALL[i].name, if (i == hot || i == c) Stage.AMBER else -1, 0, 40f), Pose(Quat.facing(eye.pose.pos - at), at + Vec3.UP * (Planet.ALL[i].size * size + 0.022f * size / 0.6f)), 0.028f * size / 0.6f)
        }
        p.blend(false)
    }

    private fun globe(p: Painter, i: Int, at: Vec3, r: Float) {
        val pl = Planet.ALL[i]
        val spin = Quat.axisAngle(Vec3(0f, 0f, 1f), 0.4f) * Quat.axisAngle(Vec3.UP, p.time * (24f / pl.spinHours).coerceIn(-1.5f, 1.5f) * 0.5f)
        val sun = (pose.pos - at).normalized()
        val dir = if (distance(at, pose.pos) > size * 1.2f) p.light else (sun * 0.8f + p.light * 0.45f).normalized()
        p.lit(p.sphere, Pose(spin, at).model(r), pl.colorA or OPAQUE, pl.colorB or OPAQUE, Style.PLANET, 0.15f, param = if (i == 2) -1f else pl.bands, lightDir = dir)
        if (pl.ring) {
            p.blend(true)
            p.lit(p.disc, Pose(Quat.axisAngle(Vec3(1f, 0f, 0.4f), 0.42f), at).model(r), 0xFFD9C49A.toInt(), style = Style.RING, emit = 0.5f, alpha = 0.95f)
            p.blend(false)
        }
    }

    override fun stop() = ringMesh.delete()

    private companion object {
        const val SUN = 0.085f
        const val OPAQUE = 0xFF000000.toInt()
        val TILT = Quat.axisAngle(Vec3.RIGHT, 0.12f)
    }
}

/** Комната под водой: рыбы плавают вокруг, плывут на корм и шарахаются от рук. */
class FishScene(stage: Stage) : Scene(stage) {
    internal val shoal = Shoal(home(stage.head))
    private val body = MeshBuilder().ball(Vec3.ZERO, 1f, 18, 14).build().upload()
    private val fin = MeshBuilder().apply {
        // Хвост: два треугольника с обеих сторон.
        val r = Vec3(0f, 0f, 0f); val a = Vec3(0f, 0.9f, 1f); val b = Vec3(0f, 0.12f, 0.62f); val c = Vec3(0f, -0.9f, 1f)
        tri(r, a, b); tri(r, b, c); tri(r, b, a); tri(r, c, b)
    }.build().upload()
    private val press = HashMap<Int, Boolean>()
    private var time = 0f
    private var fed = 0
    private val palms = arrayOfNulls<Vec3>(2)
    @Volatile var water = true
    override val dim get() = if (water) 0.72f else 1f

    init { for (k in Shoal.KINDS) shoal.add(k, if (k.shoal) (if (k.name == "Неон") 14 else 6) else 3) }

    private fun home(h: Pose) = h.pos + flat(h.forward) * 0.9f + Vec3(0f, 0.05f, 0f)
    override fun recenter(head: Pose) { shoal.center = home(head) }

    fun feed() { val h = stage.head; shoal.feed(h.pos + flat(h.forward) * 0.8f + Vec3.UP * 0.25f) }

    override fun update(t: Tick) {
        time += t.dt
        val scare = ArrayList<Pair<Vec3, Float>>()
        scare += t.head.pos to 0.42f
        var lure: Vec3? = null
        for ((i, h) in t.hands.withIndex()) if (h.active) {
            val speed = palms[i]?.let { distance(it, h.palm) / t.dt.coerceAtLeast(0.005f) } ?: 0f
            palms[i] = h.palm
            if (speed > 0.9f) scare += h.palm to 0.32f else lure = h.indexTip
        } else palms[i] = null
        for (p in t.free()) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            if (p.blocked || !p.press || was) continue
            shoal.feed(p.pinch ?: p.ray.at(0.9f))
            stage.sounds.play(Sounds.Id.POP, 0.35f, 0.8f)
        }
        shoal.step(t.dt, time, scare, lure)
        if (shoal.eaten != fed) { fed = shoal.eaten; stage.sounds.play(Sounds.Id.TICK, 0.25f, 0.7f) }
        stage.ambience.world(if (water) dev.prizma.audio.Ambient.Kind.DEEP else null, 0.5f)
    }

    override fun draw(p: Painter, eye: Eye) {
        for (f in shoal.fish) {
            val k = f.kind
            val v = f.vel
            val pitch = kotlin.math.asin((v.y / v.length.coerceAtLeast(1e-4f)).coerceIn(-0.6f, 0.6f))
            val wag = kotlin.math.sin(f.beat)
            val rot = Quat.axisAngle(Vec3.UP, Shoal.yaw(v) + wag * 0.09f) * Quat.axisAngle(Vec3.RIGHT, pitch)
            val pose = Pose(rot, f.pos)
            val l = k.length / 2
            // Рыбка-клоун и скалярия полосатые, у остальных тёмная спина и светлое брюхо.
            val stripes = if (k.name == "Клоун") 2.6f else if (k.name == "Скалярия") 3.4f else 0f
            p.lit(body, pose.model(l * 0.34f, l * k.tall, l), k.top, k.belly, Style.FISH, 0.7f, param = stripes)
            val tail = Pose(rot * Quat.axisAngle(Vec3.UP, wag * 0.55f + f.bend), pose.transform(Vec3(0f, 0f, l * 0.86f)))
            p.lit(fin, tail.model(l * 0.6f, l * (0.35f + k.tall * 0.35f), l * 0.62f), k.top, gloss = 0.4f)
            // Верхний плавник и глаза.
            val back = Pose(rot * Quat.axisAngle(Vec3.RIGHT, -1.15f), pose.transform(Vec3(0f, l * k.tall * 0.72f, l * 0.15f)))
            p.lit(fin, back.model(l * 0.5f, l * 0.22f, l * (0.35f + k.tall * 0.45f)), if (stripes > 0) k.top else k.belly, gloss = 0.3f)
            for (s in floatArrayOf(-1f, 1f)) {
                val at = pose.transform(Vec3(s * l * 0.20f, l * k.tall * 0.18f, -l * 0.68f))
                p.lit(p.sphere, Pose(rot, at).model(l * 0.105f), 0xFFF4F4F4.toInt(), gloss = 0.9f)
                p.lit(p.sphere, Pose(rot, pose.transform(Vec3(s * l * 0.265f, l * k.tall * 0.18f, -l * 0.72f))).model(l * 0.062f), 0xFF0A0A12.toInt(), gloss = 0.9f)
            }
        }
        for (c in shoal.crumbs) p.lit(p.sphere, Pose(Quat.IDENTITY, c.pos).model(0.006f), 0xFFB5713A.toInt())
        p.blend(true)
        if (water) for (i in 0 until 26) {
            // Пузырьки поднимаются от пола к потолку.
            val s = i * 2.39996f
            val k = (time * (0.05f + 0.03f * ((i * 0.618f) % 1f)) + i * 0.377f) % 1f
            val r = 0.5f + 1.5f * ((i * 0.754f) % 1f)
            val at = shoal.center + Vec3(kotlin.math.cos(s) * r + 0.03f * kotlin.math.sin(time * 2 + s), -1.2f + 2.4f * k, kotlin.math.sin(s) * r)
            p.lit(p.sphere, Pose(Quat.IDENTITY, at).model(0.008f + 0.010f * ((i * 0.29f) % 1f)), 0xFFCFEFFF.toInt(), style = Style.GLASS, gloss = 0.9f, alpha = 0.10f)
        }
        p.blend(false)
    }

    override fun stop() { body.delete(); fin.delete(); stage.ambience.world(null, 0f) }
}
