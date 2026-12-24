package dev.prizma.mr.scene

import android.opengl.GLES30
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.CarShapes
import dev.prizma.scene.Race
import dev.prizma.scene.Race.Event
import dev.prizma.scene.Sparks
import dev.prizma.scene.TintedMesh
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Радиоуправляемая машинка: едет туда, куда показывают рукой, пальцем или взглядом, или слушается джойстика. */
class CarScene(stage: Stage) : Scene(stage) {
    private class Mark(val pos: Vec3, val angle: Float, var age: Float = 0f)

    val race = Race(System.nanoTime().toInt())
    @Volatile var big = false; set(v) { field = v; stage.gl { pose = put(stage.head) } }
    @Volatile var color = COLORS[0]; set(v) { field = v; stage.gl { body.delete(); body = CarShapes.body(v and 0xFFFFFF).load() } }
    private val cell get() = if (big) 0.26f else if (sideways) 0.060f else if (stage.prefs.stereo) 0.066f else 0.052f
    private var pose = put(stage.head)
    private var body = CarShapes.body(COLORS[0] and 0xFFFFFF).load()
    private val wheel = CarShapes.wheel().load()
    private val cone = CarShapes.cone().load()
    private val ramp = CarShapes.ramp().load()
    private val kerb = CarShapes.kerb().load()
    private val star = CarShapes.star().upload()
    private val points = Mesh(FloatArray(8), intArrayOf(3, 4, 1), null, GLES30.GL_POINTS)
    private val sparks = Sparks(700)
    private val marks = ArrayDeque<Mark>()
    private var roll = 0f
    private var time = 0f
    private var says = ""
    private var said = 0f
    private var goal: Vec3? = null
    override val dim get() = if (race.racing) 0.75f else 0.9f

    private fun TintedMesh.load() = Mesh(vertices, intArrayOf(3, 3, 4), indices)

    fun go() { race.start(); say("Поехали!", 1.4f); stage.sounds.play(Sounds.Id.CHIME) }
    fun stopRace() { race.free() }
    private fun say(s: String, t: Float) { says = s; said = t }

    private fun put(head: Pose): Pose {
        if (!big) return onTable(head, Race.HALF_Z * 2 * cell)
        val h = beside(head)
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        val at = h.pos + f * (Race.HALF_Z * cell + 0.7f)
        return Pose(Quat.facing(-f), Vec3(at.x, floorY(stage.tracker?.surfaces.orEmpty(), h), at.z))
    }

    override val focus get() = pose.pos
    override fun recenter(head: Pose) { pose = put(head) }
    internal fun world(v: Vec3) = pose.transform(v * cell)
    internal val car get() = Vec3(race.x, race.y, race.z)

    override val wantsStick get() = true

    override fun update(t: Tick) {
        time += t.dt
        said = (said - t.dt).coerceAtLeast(0f)
        val i = pose.inverse()
        goal = null
        for (p in t.free()) {
            if (p.blocked) continue
            val o = i.transform(p.ray.origin); val d = i.rotate(p.ray.dir)
            if (d.y > -0.02f) continue
            val k = -o.y / d.y
            val at = (o + d * k) * (1 / cell)
            if (abs(at.x) > Race.HALF_X + 0.7f || abs(at.z) > Race.HALF_Z + 0.7f) continue
            t.aims[p.id] = p.ray.at(k); t.taken += p.id
            // Взгляд ведёт машинку сам, без кнопки: иначе с коробкой без пульта не поиграть.
            if (p.press || p.id == Stage.GAZE && goal == null) goal = at
        }
        val (sx, sy) = stage.stick
        val g = goal
        val events = if (hypot(sx, sy) > 0.15f) race.drive(sx, if (abs(sy) > 0.15f) sy else 0.45f, t.dt)
        else if (g != null) race.toward(g.x, g.z, t.dt)
        else race.drive(0f, 0f, t.dt)
        for (e in events) event(e)

        roll += race.speed * t.dt / CarShapes.WHEEL
        if (race.air == 0f && race.slip > 1.1f && race.y < 0.01f) {
            val back = Vec3(-sin(race.angle), 0f, cos(race.angle)) * 0.31f; val side = Vec3(cos(race.angle), 0f, sin(race.angle)) * 0.21f
            for (s in intArrayOf(-1, 1)) marks.addLast(Mark(car + back + side * s.toFloat(), race.angle))
        }
        for (m in marks) m.age += t.dt
        while (marks.isNotEmpty() && (marks.first().age > 3f || marks.size > 160)) marks.removeFirst()
        if (race.turbo > 0) { val b = world(car + Vec3(-sin(race.angle) * 0.52f, 0.14f, cos(race.angle) * 0.52f)); repeat(2) { sparks.sparks += Sparks.Spark(b, pose.rotate(Vec3(-sin(race.angle), 0.1f * it, cos(race.angle))) * (cell * 3), if (it == 0) 0x6FC8FF else 0xFFB13D, cell * 0.16f, 0.28f, 1f, 0f, false) } }
        sparks.step(t.dt)
    }

    private fun event(e: Event) {
        val at = world(car + Vec3(0f, 0.3f, 0f))
        val k = cell / 0.26f
        when (e) {
            Event.STAR -> { sparks.confetti(at, 26, 0.35f + 0.7f * k); stage.sounds.play(Sounds.Id.CHIME, 0.7f, 1f + 0.04f * (race.score % 8)) }
            Event.TURBO -> { say("Турбо!", 1f); stage.sounds.play(Sounds.Id.ZAP, 0.8f, 0.6f) }
            Event.CONE -> stage.sounds.play(Sounds.Id.KNOCK, 0.7f, 0.9f)
            Event.WALL -> stage.sounds.play(Sounds.Id.BOUNCE, 0.6f, 0.8f)
            Event.JUMP -> stage.sounds.play(Sounds.Id.POP, 0.5f, 0.6f)
            Event.LAND -> stage.sounds.play(Sounds.Id.BOUNCE, 0.7f, 1f)
            Event.FINISH -> {
                val best = stage.prefs.carBest
                if (race.score > best) { stage.prefs.carBest = race.score; say("Рекорд: ${race.score}!", 6f); sparks.confetti(at, 120, 0.6f + k) } else say("Звёзд: ${race.score}. Рекорд: $best", 6f)
                stage.sounds.play(Sounds.Id.ALERT)
            }
        }
    }

    override fun draw(p: Painter, eye: Eye) {
        val up = pose.rotate(Vec3.UP)
        val m = pose.model(cell)
        fun at(v: Vec3, r: Quat) = pose * Pose(r, v * cell)
        val yaw = Quat.axisAngle(Vec3.UP, -race.angle)
        val whole = at(car, yaw * Quat.axisAngle(Vec3.RIGHT, race.pitch))
        // Площадка чуть темнее стола, бортик с тенью.
        p.blend(true)
        p.lit(p.box, at(Vec3(0f, 0.004f, 0f), Quat.IDENTITY).model(Race.HALF_X * 2 * cell, 0.0015f, Race.HALF_Z * 2 * cell), 0xFF1B2130.toInt(), gloss = 0.1f, alpha = 0.42f, bias = 0.25f)
        for (k in marks) p.shape(Painter.SOFT, Pose((pose.rot * Quat.axisAngle(Vec3.UP, -k.angle)) * Painter.FLAT, world(k.pos + Vec3(0f, 0.03f, 0f))), cell * 0.11f, cell * 0.24f, 0xFF05070C.toInt(), cell * 0.05f, 0.5f * (1 - k.age / 3f))
        p.blend(false)
        p.shadowsBegin()
        val d = up dot pose.pos
        p.shadow(kerb, m, up, d, 0.28f)
        p.shadow(body, whole.model(cell), up, d + 0.006f * cell, 0.34f)
        for (r in race.ramps) p.shadow(ramp, at(Vec3(r.x, 0f, r.z), Quat.axisAngle(Vec3.UP, -r.angle)).model(cell), up, d + 0.006f * cell, 0.3f)
        for (c in race.cones) p.shadow(cone, conePose(c).model(cell), up, d + 0.006f * cell, 0.3f)
        p.shadowsEnd()
        p.lit(kerb, m, -1, style = Style.TINT, gloss = 0.5f, bias = 0.2f)
        for (r in race.ramps) p.lit(ramp, at(Vec3(r.x, 0f, r.z), Quat.axisAngle(Vec3.UP, -r.angle)).model(cell), -1, style = Style.TINT, gloss = 0.4f)
        for (c in race.cones) p.lit(cone, conePose(c).model(cell), -1, style = Style.TINT, gloss = 0.3f)
        p.lit(body, whole.model(cell), -1, style = Style.TINT, gloss = 1.0f)
        for (f in intArrayOf(-1, 1)) for (s in intArrayOf(-1, 1)) {
            val turn = if (f < 0) Quat.axisAngle(Vec3.UP, -race.steer * 0.45f) else Quat.IDENTITY
            p.lit(wheel, (whole * Pose(turn * Quat.axisAngle(Vec3.RIGHT, -roll), Vec3(0.215f * s, CarShapes.WHEEL, 0.30f * f) * cell)).model(cell), -1, style = Style.TINT, gloss = 0.4f)
        }
        for (s in race.stars) {
            val rise = 0.55f + 0.08f * sin(time * 3 + s.x)
            p.lit(star, at(Vec3(s.x, rise, s.z), Quat.axisAngle(Vec3.UP, time * 2.2f)).model(cell * 0.32f * minOf(1f, s.age * 4)), if (s.turbo) 0xFF55B8FF.toInt() else 0xFFFFC73A.toInt(), gloss = 0.9f, emit = 0.45f)
        }
        p.blend(true)
        for (s in race.stars) { val c = world(Vec3(s.x, 0.55f, s.z)); p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - c), c), cell * 1.5f, cell * 1.5f, if (s.turbo) 0xFF55B8FF.toInt() else 0xFFFFC73A.toInt(), cell * 0.75f, 0.28f) }
        // Свет фар на площадке.
        if (race.y < 0.05f) p.shape(Painter.SOFT, Pose(pose.rot * yaw * Painter.FLAT, world(car + Vec3(sin(race.angle), 0.02f, -cos(race.angle)) * 1.15f)), cell * 0.9f, cell * 1.5f, 0xFFFFE9B0.toInt(), cell * 0.45f, 0.13f)
        goal?.let { g -> if (hypot(g.x - race.x, g.z - race.z) > 0.6f) p.shape(Painter.CURSOR, Pose(pose.rot * Painter.FLAT, world(Vec3(g.x, 0.03f, g.z))), cell * (0.55f + 0.08f * sin(time * 8)), cell * (0.55f + 0.08f * sin(time * 8)), Stage.AMBER, 0f, 0.8f) }
        if (sparks.sparks.isNotEmpty()) { points.update(fire(), null); p.dots(points, true) }

        val far = pose.transform(Vec3(0f, 0.9f, -Race.HALF_Z) * cell)
        fun put(s: String, v: Vec3, h: Float, a: Float = 1f, c: Int = -1) { val e = eye.pose.pos - v; p.label(p.text(s, c, size = 72f), Pose(Quat.facing(e), v), h, a) }
        val h = cell * 0.75f
        if (race.racing) {
            val low = race.left < 8
            put("★ ${race.score}", far + pose.rotate(Vec3(-2.2f, 0f, 0f)) * cell, h, 1f, 0xFFFFC73A.toInt())
            put("0:%02d".format(race.left.toInt()), far + pose.rotate(Vec3(2.2f, 0f, 0f)) * cell, h * if (low) 1.1f + 0.1f * sin(time * 10) else 1f, 1f, if (low) Stage.RED else -1)
        }
        if (said > 0) put(says, far + pose.rotate(Vec3.UP) * (cell * 1.1f), h * 1.25f, minOf(1f, said * 2))
        p.blend(false)
    }

    private fun conePose(c: Race.Cone) = pose * Pose(Quat.axisAngle(Vec3(cos(c.axis), 0f, sin(c.axis)), -c.tilt), (c.pos + Vec3(0f, 0.16f * sin(c.tilt), 0f)) * cell)

    private fun fire(): FloatArray {
        val o = FloatArray(sparks.sparks.size * 8)
        for ((i, s) in sparks.sparks.withIndex()) {
            val k = i * 8
            o[k] = s.pos.x; o[k + 1] = s.pos.y; o[k + 2] = s.pos.z
            for (c in 0..2) o[k + 3 + c] = (s.color shr (16 - 8 * c) and 255) / 255f
            o[k + 6] = minOf(1f, (1 - s.age / s.life) * 1.6f); o[k + 7] = s.size
        }
        return o
    }

    override fun stop() { for (m in listOf(body, wheel, cone, ramp, kerb, star, points)) m.delete() }

    companion object { val COLORS = intArrayOf(0xFFE33B36.toInt(), 0xFFFF9A2E.toInt(), 0xFF2FA35B.toInt(), 0xFF2E6BE6.toInt(), 0xFF8A4FE0.toInt(), 0xFFF2F2EE.toInt(), 0xFF2A2E3A.toInt()) }
}
