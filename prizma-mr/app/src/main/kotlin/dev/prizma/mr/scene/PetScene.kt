package dev.prizma.mr.scene

import dev.prizma.core.BallWorld
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.scene.Cat
import dev.prizma.scene.CatShapes
import dev.prizma.scene.Coat
import dev.prizma.scene.TintedMesh
import dev.prizma.scene.hit
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sin

/** Кот в комнате. Гладят его лучом или рукой, на полу ему светят лазером, мячик он приносит обратно. */
class PetScene(stage: Stage) : Scene(stage) {
    private class Puff(val text: String, var pos: Vec3, val color: Int, var age: Float = 0f)

    val cat = Cat(System.nanoTime().toInt())
    @Volatile var coat = Coat.GINGER; private set
    @Volatile var kitten = false
    @Volatile var name = ""

    private val world = BallWorld()
    private var skin = Skin(coat)
    private val bowl = CatShapes.bowl().load()
    private val puffs = ArrayList<Puff>()
    private var bubble = ""
    private var bubbleLeft = 0f
    private var purr = 0f
    private var puffAt = 0f
    private var clock = 0f
    private var saved = 0f
    private val press = HashMap<Int, Boolean>()
    private var laser: Vec3? = null
    private var laserFrom: Vec3? = null
    private val size get() = if (kitten) 0.66f else 1f

    private inner class Skin(c: Coat) {
        val body = CatShapes.body(c).load()
        val head = CatShapes.head(c).load()
        val eye = CatShapes.eye(c).load()
        val thigh = CatShapes.thigh(if (c.points) Coat.mix(c.base, c.stripe, 0.15f) else c.base).load()
        val shin = CatShapes.limb(if (c.points) Coat.mix(c.base, c.stripe, 0.5f) else c.base, c.sock).load()
        val paw = CatShapes.paw(c.sock).load()
        val tail = listOf(c.base, c.stripe).map { CatShapes.link(if (c.points) c.stripe else Coat.mix(c.base, it, 0.75f)).load() }
        fun delete() { for (m in listOf(body, head, eye, thigh, shin, paw) + tail) m.delete() }
    }

    init {
        load()
        put(stage.head)
    }

    private fun TintedMesh.load() = Mesh(vertices, intArrayOf(3, 3, 4), indices)

    fun dress(c: Coat) { if (c == coat) return; coat = c; skin.delete(); skin = Skin(c); save() }

    // ---------- Память между запусками ----------

    private fun load() {
        val p = stage.prefs.pet.split('|')
        if (p.size < 7) return
        coat = Coat.entries.firstOrNull { it.name == p[0] } ?: coat
        skin.delete(); skin = Skin(coat)
        kitten = p[1] == "1"; name = p[6]
        cat.food = p[2].toFloatOrNull() ?: cat.food; cat.joy = p[3].toFloatOrNull() ?: cat.joy; cat.energy = p[4].toFloatOrNull() ?: cat.energy
        val gone = System.currentTimeMillis() - (p[5].toLongOrNull() ?: System.currentTimeMillis())
        cat.away((gone / 3_600_000f).coerceIn(0f, 2000f))
        if (gone > 6 * 3_600_000L) { bubble = "Я скучал!"; bubbleLeft = 5f }
    }

    private fun save() { stage.prefs.pet = "${coat.name}|${if (kitten) 1 else 0}|${cat.food}|${cat.joy}|${cat.energy}|${System.currentTimeMillis()}|${name.replace('|', ' ')}" }

    private fun put(head: Pose) {
        val h = beside(head)
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        cat.surfaces = stage.tracker?.surfaces.orEmpty()
        cat.floor = floorY(cat.surfaces, head)
        cat.place(spot(h.pos, f), kotlin.math.atan2(-f.x, f.z) + 0.5f)
        world.balls.clear()
    }

    /** Стол перед глазами закрыл бы кота на полу, тогда кот сидит на столе. */
    private fun spot(me: Vec3, f: Vec3): Vec3 {
        fun at(r: Float, a: Float) = Quat.axisAngle(Vec3.UP, a).rotate(f).let { cat.stand(me.x + it.x * r, me.z + it.z * r) }
        val table = (5..16).map { at(it * 0.1f, 0f) }.filter { it.y > cat.floor + 0.1f && cat.roomy(it, 0.2f) }
        if (table.isNotEmpty()) return table.minByOrNull { kotlin.math.abs(hypot(it.x - me.x, it.z - me.z) - 1.1f) }!!
        for (a in floatArrayOf(0f, 0.45f, -0.45f, 0.9f, -0.9f)) for (r in floatArrayOf(1.7f, 1.3f, 2.1f)) at(r, a).let { if (it.y < cat.floor + 0.05f) return it }
        return Vec3(me.x + f.x * 1.7f, cat.floor, me.z + f.z * 1.7f)
    }

    override fun recenter(head: Pose) = put(head)
    override val focus get() = cat.pos + Vec3.UP * 0.15f

    // ---------- Просьбы ----------

    fun feed() {
        val me = stage.head.pos
        val d = Vec3(me.x - cat.pos.x, 0f, me.z - cat.pos.z).let { if (it.length < 0.1f) Vec3.FORWARD else it.normalized() }
        cat.bowl = cat.near(d, 0.42f)
        cat.eat()
        stage.sounds.play(Sounds.Id.KNOCK, 0.6f, 1.5f)
    }

    fun call() { cat.call(stage.head.pos); stage.sounds.play(Sounds.Id.TICK) }
    fun sleep() = cat.sleep()

    fun toss() {
        world.balls.clear()
        val h = beside(stage.head)
        val f = Vec3(h.forward.x, 0f, h.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        val b = world.spawn(h.pos + f * 0.35f - Vec3.UP * 0.15f, 0.034f, 0xFFE8465A.toInt())
        b.vel = f * 2.3f + Vec3.UP * 1.1f + (f cross Vec3.UP) * (kotlin.random.Random.nextFloat() - 0.5f)
        cat.ball = b.pos
        cat.fetch()
        stage.sounds.play(Sounds.Id.POP, 0.6f)
    }

    // ---------- Кадр ----------

    private fun inner(p: Vec3) = cat.pos + (p - cat.pos) * (1 / size)
    internal fun outer(p: Vec3) = cat.pos + (p - cat.pos) * size

    override fun update(t: Tick) {
        clock += t.dt
        val floor = floorY(t.surfaces, t.head)
        cat.surfaces = t.surfaces
        cat.floor = floor
        cat.scale = size
        world.surfaces = t.surfaces; world.fallbackFloor = floor

        var dot: Vec3? = null; laserFrom = null
        for (p in t.free()) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            if (p.blocked) continue
            // Рука рядом с котом: гладит без всякого щипка.
            val tip = p.tip
            if (tip != null && (distance(tip, outer(cat.head.pos)) < 0.13f || distance(tip, outer(cat.body.pos)) < 0.17f)) { cat.pet(); t.taken += p.id; continue }
            if (p.press && !was) world.tryGrab(p.id, p.pinch ?: p.ray.origin, p.ray)
            if (world.balls.any { it.heldBy == p.id }) {
                t.taken += p.id
                world.hold(p.id, p.pinch ?: p.ray.at(0.75f), t.timeNs, t.dt)
                if (!p.press) {
                    val b = world.balls.first { it.heldBy == p.id }
                    world.drop(p.id)
                    if (p.pinch == null) b.vel = b.vel * 0.7f + t.head.forward * (b.vel.length * 0.9f).coerceAtMost(5f)
                    cat.ball = b.pos; cat.fetch()
                }
                continue
            }
            val k = cat.touched(inner(p.ray.origin), p.ray.dir)?.times(size)
            val spot = ground(p.ray, floor)
            if (k != null) {
                t.aims[p.id] = p.ray.at(k); t.taken += p.id
                if (p.press) cat.pet()
            } else if (spot != null) {
                t.aims[p.id] = spot
                if (p.press) { dot = spot; t.taken += p.id; if (p.id < Stage.GAZE) laserFrom = p.ray.at(0.05f) }
            }
        }
        press.keys.retainAll(t.pointers.map { it.id }.toSet())
        laser = dot
        // Лазер светит на миллиметр выше пола, а кот бежит по полу.
        cat.dot = dot

        world.step(t.dt)
        val b = world.balls.firstOrNull()
        cat.ball = b?.pos
        for (e in cat.step(t.dt, t.head.pos)) event(e)
        if (b != null && cat.carrying) { b.heldBy = MOUTH; b.pos = outer(cat.head.transform(Vec3(0f, -0.036f, -0.088f))); b.vel = Vec3.ZERO }
        else if (b != null && b.heldBy == MOUTH) { b.heldBy = -1; b.vel = Vec3(0f, 0.3f, 0f) }

        if (cat.act == Cat.Act.PET) {
            purr -= t.dt
            if (purr <= 0f) { purr = 1.12f; stage.sounds.play(Sounds.Id.PURR, 0.9f, if (kitten) 1.25f else 1f) }
        }
        puffAt -= t.dt
        if (puffAt <= 0f) when (cat.act) {
            Cat.Act.PET -> { puffAt = 0.45f; puffs += Puff("♥", outer(cat.head.pos) + Vec3(sin(clock * 9) * 0.07f, 0.08f, 0f), 0xFFFF6B8A.toInt()) }
            Cat.Act.SLEEP -> { puffAt = 1.3f; puffs += Puff("z", outer(cat.head.pos) + Vec3(0.03f, 0.07f, 0f), 0xFFBFD4FF.toInt()) }
            else -> {}
        }
        for (p in puffs) { p.age += t.dt; p.pos += Vec3(sin(p.age * 4 + p.pos.x * 20) * 0.03f, 0.13f, 0f) * t.dt }
        puffs.removeAll { it.age > 1.7f }
        bubbleLeft = (bubbleLeft - t.dt).coerceAtLeast(0f)
        saved += t.dt
        if (saved > 20f) { saved = 0f; save() }
    }

    private fun ground(r: Ray, floor: Float): Vec3? {
        val table = cat.surfaces.filter { it.normal.y > 0.9f }.mapNotNull { it.hit(r) }.minByOrNull { distance(it, r.origin) }
        val k = if (r.dir.y < -0.05f) (floor - r.origin.y) / r.dir.y else -1f
        val low = if (k > 0) r.at(k) else null
        return listOfNotNull(table, low).minByOrNull { distance(it, r.origin) }?.takeIf { hypot(it.x - r.origin.x, it.z - r.origin.z) < 5f }
    }

    private fun event(e: Cat.Event) {
        val high = if (kitten) 1.35f else 1f
        when (e) {
            Cat.Event.MEOW -> {
                stage.sounds.play(Sounds.Id.MEOW, 0.9f, high * (0.92f + 0.16f * kotlin.random.Random.nextFloat()))
                if (bubbleLeft <= 0f) { bubble = if (cat.food < 0.25f) "Хочу есть" else if (cat.joy < 0.25f) "Поиграй со мной" else "Мяу"; bubbleLeft = 2.6f }
            }
            Cat.Event.PURR -> { purr = 0f; puffAt = 0f }
            Cat.Event.LAND -> stage.sounds.play(Sounds.Id.BOUNCE, 0.3f, 0.7f)
            Cat.Event.MUNCH -> stage.sounds.play(Sounds.Id.TAKE, 0.25f, 1.7f)
            Cat.Event.POUNCE -> stage.sounds.play(Sounds.Id.TICK, 0.6f, 0.6f)
            Cat.Event.YAWN -> stage.sounds.play(Sounds.Id.MEOW, 0.35f, 0.62f * high)
            Cat.Event.GAVE -> {}
        }
    }

    private fun bone(a: Vec3, b: Vec3, r: Float): FloatArray {
        val v = b - a; val l = v.length.coerceAtLeast(1e-4f); val d = v * (1 / l)
        val axis = Vec3.UP cross d
        val q = if (axis.length < 1e-4f) (if (d.y > 0) Quat.IDENTITY else Quat.axisAngle(Vec3.RIGHT, Math.PI.toFloat())) else Quat.axisAngle(axis.normalized(), acos(d.y.coerceIn(-1f, 1f)))
        return Pose(q, outer(a)).model(r * size, l * size, r * size)
    }

    /** Все части кота: сетка и её место. Одни и те же для тени и для тела. */
    private fun parts(put: (Mesh, FloatArray) -> Unit) {
        val s = skin
        put(s.body, Pose(cat.body.rot, outer(cat.body.pos)).model(size))
        // У котёнка голова крупнее.
        val hs = size * if (kitten) 1.28f else 1f
        val head = Pose(cat.head.rot, outer(cat.head.pos))
        put(s.head, head.model(hs))
        for (i in 0..3) {
            val b = cat.bones[i]
            put(s.thigh, bone(b[0], b[1], if (i < 2) 0.024f else 0.034f)); put(s.shin, bone(b[1], b[2], 0.0165f))
            put(s.paw, Pose(Quat.axisAngle(Vec3.UP, -cat.yaw), outer(b[2])).model(size))
        }
        for (i in 0 until cat.tail.size - 1) put(s.tail[i / 2 % 2], bone(cat.tail[i], cat.tail[i + 1], 0.0145f - i * 0.0004f))
    }

    override fun draw(p: Painter, eye: Eye) {
        val under = cat.stand(cat.pos.x, cat.pos.z).y.takeIf { it <= cat.pos.y + 0.03f } ?: cat.floor
        val fade = 1 - ((cat.pos.y - under) / 0.8f).coerceIn(0f, 0.8f)
        p.shadowsBegin()
        parts { m, at -> p.shadow(m, at, Vec3.UP, under + 0.002f, 0.36f * fade) }
        cat.bowl?.let { p.shadow(bowl, Pose(Quat.IDENTITY, it).model(1f), Vec3.UP, it.y + 0.002f, 0.3f) }
        for (b in world.balls) { val y = cat.stand(b.pos.x, b.pos.z).y.takeIf { it < b.pos.y + 0.02f } ?: cat.floor; p.shadow(p.sphere, Pose(Quat.IDENTITY, b.pos).model(b.radius), Vec3.UP, y + 0.002f, 0.34f * (1 - ((b.pos.y - y) / 1.2f).coerceIn(0f, 1f) * 0.7f)) }
        p.shadowsEnd()

        parts { m, at -> p.lit(m, at, -1, style = Style.FUR, gloss = 0.08f, param = if (m === skin.body || m === skin.head || m === skin.paw) 0f else 1f) }
        val head = Pose(cat.head.rot, outer(cat.head.pos)); val hs = size * if (kitten) 1.28f else 1f
        val shut = cat.eyes < 0.12f
        for (s in intArrayOf(-1, 1)) p.lit(skin.eye, (head * Pose(Quat.axisAngle(Vec3.UP, -s * 0.36f), Vec3(0.0245f * s, 0.0065f, -0.0475f) * hs)).model(hs, hs * cat.eyes.coerceIn(0.09f, 1f), hs), if (shut) 0xFF2A1714.toInt() else -1, style = if (shut) Style.PLAIN else Style.TINT, gloss = if (shut) 0f else 1f)
        cat.bowl?.let {
            p.lit(bowl, Pose(Quat.IDENTITY, it).model(1f), -1, style = Style.TINT, gloss = 0.8f)
            p.lit(p.sphere, Pose(Quat.IDENTITY, it + Vec3.UP * 0.012f).model(0.052f, 0.02f, 0.052f), 0xFF8A5A34.toInt(), gloss = 0.2f)
        }
        for (b in world.balls) p.lit(p.sphere, Pose(Quat.axisAngle(Vec3(1f, 0.2f, 0.3f), b.pos.z * 20f), b.pos).model(b.radius), b.color, 0xFFFFE9C8.toInt(), Style.BASKETBALL, 0.2f)

        p.blend(true)
        laser?.let { d ->
            val at = d + Vec3.UP * 0.004f
            p.shape(Painter.SOFT, Pose(Painter.FLAT, at), 0.075f, 0.075f, Stage.RED, 0.037f, 0.75f)
            p.shape(Painter.SOFT, Pose(Painter.FLAT, at + Vec3.UP * 0.001f), 0.022f, 0.022f, 0xFFFFE4E4.toInt(), 0.008f, 1f)
            laserFrom?.let { p.beam(it, at, 0.004f, Stage.RED, 0.5f) }
        }
        for (q in puffs) p.label(p.text(q.text, q.color, plain = true, size = 80f), Pose(Quat.facing(eye.pose.pos - q.pos), q.pos), 0.045f * (0.6f + q.age * 0.4f), minOf(1f, (1.7f - q.age) * 1.5f, q.age * 6))
        val top = outer(cat.head.pos) + Vec3.UP * (0.15f * size + 0.03f)
        if (bubbleLeft > 0) p.label(p.text(bubble, 0xFF1A2036.toInt(), 0xF2FFFFFF.toInt()), Pose(Quat.facing(eye.pose.pos - top), top + Vec3.UP * 0.02f), 0.075f, minOf(1f, bubbleLeft * 3))
        p.blend(false)
    }

    override fun stop() { save(); skin.delete(); bowl.delete() }

    private companion object { const val MOUTH = 99 }
}
