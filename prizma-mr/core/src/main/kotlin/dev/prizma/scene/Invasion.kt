package dev.prizma.scene

import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Дыра в стене. Открывается, выпускает дронов и затягивается. */
class Breach(val pos: Vec3, val normal: Vec3) {
    var open = 0f
    var left = 0
    var wait = 0.8f
    var closing = false
}

/**
 * Дроны лезут из стен, человек стоит на месте и отстреливается. Стреляет само, когда цель на прицеле:
 * в коробке часто нет ни рук, ни кнопки, остаётся только взгляд.
 */
class Invasion(seed: Int = 1) {
    enum class Kind(val hp: Int, val radius: Float, val speed: Float, val points: Int) { SCOUT(1, 0.085f, 1.1f, 10), GUNNER(2, 0.11f, 0.75f, 25), TANK(5, 0.16f, 0.45f, 60), BOSS(26, 0.30f, 0.32f, 400) }
    enum class Event { BREACH, SHOT, HIT, BOOM, SPIT, HURT, WAVE, OVER }

    class Drone(val kind: Kind, var pos: Vec3, var goal: Vec3) {
        var vel = Vec3.ZERO
        var hp = kind.hp
        var flash = 0f
        /** 0..1: накопил заряд, сейчас выстрелит. */
        var charge = 0f
        var rest = 1.5f
        var age = 0f
    }

    class Bolt(var pos: Vec3, val vel: Vec3) { var left = 5f }

    val drones = ArrayList<Drone>()
    val bolts = ArrayList<Bolt>()
    val breaches = ArrayList<Breach>()
    var wave = 0; private set
    var score = 0; private set
    var kills = 0; private set
    var shield = FULL; private set
    var over = false; private set
    var combo = 0; private set
    /** Куда попал последний выстрел каждого стрелка: туда рисуется луч. */
    var lastHit: Vec3 = Vec3.ZERO; private set

    private val rnd = Random(seed)
    private var calm = 2.2f
    private val reload = HashMap<Int, Float>()
    private var comboLeft = 0f

    /** Подбирает место для дыры: точка на стене или в воздухе. Второе число: куда она смотрит. */
    var place: (Vec3) -> Pair<Vec3, Vec3>? = { null }

    /** Насколько далеко в стороны прилетают враги, в радианах. На экране телефона обзор уже, чем в очках. */
    var spread = 1.0f

    /** В очках враги держатся на уровне глаз. С телефоном в руке там, куда он смотрит. */
    var level = true

    private fun flat(v: Vec3) = if (!level) v else Vec3(v.x, 0f, v.z).let { if (it.length < 0.1f) Vec3.FORWARD else it.normalized() }

    private fun around(head: Vec3, look: Vec3, dist: Float, wide: Float): Vec3 {
        val a = (rnd.nextFloat() * 2 - 1) * wide
        val up = -0.10f + rnd.nextFloat() * 0.45f
        return head + Quat.axisAngle(Vec3.UP, a).rotate(look) * dist + Vec3.UP * (up * dist * 0.6f)
    }

    private fun nextWave(head: Vec3, look: Vec3) {
        wave++
        if (wave > 1) shield = (shield + 1).coerceAtMost(FULL)
        val boss = wave % 5 == 0
        val holes = if (boss) 1 else (1 + wave / 3).coerceAtMost(3)
        val total = if (boss) 3 else (2 + wave).coerceAtMost(12)
        repeat(holes) { i ->
            val want = Quat.axisAngle(Vec3.UP, if (holes == 1) (rnd.nextFloat() - 0.5f) * spread * 0.5f else spread * 0.8f * (i * 2f / (holes - 1) - 1)).rotate(look)
            val (p, n) = place(want) ?: (head + want * 2.6f + Vec3.UP * (0.1f + rnd.nextFloat() * 0.35f) to -want)
            breaches += Breach(p, n).apply { left = total / holes + if (i < total % holes) 1 else 0; wait = 1f + 0.4f * i }
        }
    }

    private fun kind(): Kind {
        if (wave % 5 == 0 && drones.none { it.kind == Kind.BOSS } && breaches[0].left == 3) return Kind.BOSS
        val r = rnd.nextFloat()
        return if (wave >= 3 && r < 0.10f + wave * 0.012f) Kind.TANK else if (wave >= 2 && r < 0.45f) Kind.GUNNER else Kind.SCOUT
    }

    /** На кого смотрит луч. Чем дальше цель, тем строже прицел, но промахнуться чуть-чуть можно. */
    fun target(r: Ray, ease: Float = 0.055f): Drone? = drones.filter { val v = it.pos - r.origin; val d = v.length; val c = (v dot r.dir) / d; c > 0 && sqrt((1 - c * c).coerceAtLeast(0f)) < it.kind.radius / d + ease }
        .minByOrNull { val v = it.pos - r.origin; -(v dot r.dir) / v.length }

    private fun shot(r: Ray, ease: Float): Bolt? = bolts.firstOrNull { val v = it.pos - r.origin; val d = v.length; val c = (v dot r.dir) / d; c > 0 && sqrt((1 - c * c).coerceAtLeast(0f)) < 0.05f / d + ease }

    /** Выстрел стрелка [who], если он перезарядился и цель на прицеле. [free]: стрелять и мимо цели. */
    fun fire(who: Int, r: Ray, free: Boolean, out: MutableList<Event>): Boolean {
        if (over || (reload[who] ?: 0f) > 0) return false
        val bolt = shot(r, 0.05f)
        val d = target(r)
        if (bolt == null && d == null && !free) return false
        reload[who] = if (free) 0.16f else 0.24f
        out += Event.SHOT
        if (bolt != null) { lastHit = bolt.pos; bolts.remove(bolt); score += 5; out += Event.HIT; return true }
        if (d == null) { lastHit = r.at(4f); combo = 0; return true }
        lastHit = d.pos
        d.hp--
        d.flash = 1f
        d.vel += r.dir * (0.6f * 0.1f / d.kind.radius)
        out += Event.HIT
        if (d.hp <= 0) {
            drones.remove(d)
            kills++; combo++; comboLeft = 3f
            score += d.kind.points * (1 + combo / 5).coerceAtMost(5)
            out += Event.BOOM
        }
        return true
    }

    fun step(dt: Float, head: Vec3, forward: Vec3, out: MutableList<Event>) {
        for (k in reload.keys.toList()) reload[k] = reload[k]!! - dt
        if (over) return
        val look = flat(forward)
        comboLeft -= dt
        if (comboLeft < 0) combo = 0
        if (drones.isEmpty() && breaches.all { it.left == 0 }) {
            for (b in breaches) b.closing = true
            calm -= dt
            if (calm < 0 && breaches.isEmpty()) { calm = 2.4f; nextWave(head, look); out += Event.WAVE; out += Event.BREACH }
        }
        for (b in breaches) {
            b.open = (b.open + dt * if (b.closing) -1.6f else 1.4f).coerceIn(0f, 1f)
            b.wait -= dt
            if (b.left > 0 && b.open >= 1f && b.wait < 0 && drones.size < 6) {
                val k = kind()
                b.left--
                b.wait = (1.5f - wave * 0.05f).coerceAtLeast(0.55f)
                drones += Drone(k, b.pos - b.normal * 0.15f, b.pos + b.normal * 0.5f).apply { vel = b.normal * 1.4f; rest = 1.6f + rnd.nextFloat() }
            }
        }
        breaches.removeAll { it.closing && it.open <= 0f }

        for (d in drones) {
            d.age += dt
            d.flash = (d.flash - dt * 5).coerceAtLeast(0f)
            val away = distance(d.pos, head)
            if (distance(d.pos, d.goal) < 0.18f || rnd.nextFloat() < dt * 0.35f) d.goal = around(head, look, (if (d.kind == Kind.SCOUT) 1.3f else 1.7f) + rnd.nextFloat() * 0.6f, spread * 0.75f)
            val to = (d.goal - d.pos).let { it * (1 / it.length.coerceAtLeast(0.05f)) }
            var acc = to * (d.kind.speed * 3.2f) - d.vel * 2.6f
            // Не сбиваются в кучу и не влетают в лицо.
            for (o in drones) if (o !== d) { val v = d.pos - o.pos; val l = v.length.coerceAtLeast(0.02f); val near = d.kind.radius + o.kind.radius + 0.12f; if (l < near) acc += v * ((near - l) / l * 30f) }
            if (away < 0.9f) acc += (d.pos - head) * ((0.9f - away) / away.coerceAtLeast(0.1f) * 25f)
            acc += Vec3(sin(d.age * 3.1f), cos(d.age * 2.3f), 0f) * 0.5f
            d.vel += acc * dt
            d.pos += d.vel * dt
            // Стреляют только те, кого человек может увидеть: удар в спину нечестный.
            val seen = (d.pos - head).normalized() dot look > cos(spread.coerceAtMost(1.2f))
            d.rest -= dt
            if (d.charge > 0 || d.rest < 0 && seen && d.age > 1.2f) {
                d.charge += dt / (if (d.kind == Kind.SCOUT) 1.1f else 0.9f)
                if (d.charge >= 1) {
                    d.charge = 0f
                    d.rest = when (d.kind) { Kind.SCOUT -> 4.5f; Kind.GUNNER -> 3f; Kind.TANK -> 3.2f; Kind.BOSS -> 2.0f } * (0.8f + 0.5f * rnd.nextFloat()) * (1.5f - 0.12f * wave).coerceAtLeast(0.6f)
                    val dir = (head - d.pos).normalized()
                    val n = if (d.kind == Kind.BOSS) 3 else 1
                    for (i in 0 until n) bolts += Bolt(d.pos + dir * d.kind.radius, Quat.axisAngle(Vec3.UP, (i - (n - 1) / 2f) * 0.14f).rotate(dir) * (1.15f + 0.03f * wave).coerceAtMost(1.9f))
                    out += Event.SPIT
                }
            }
        }
        val gone = ArrayList<Bolt>()
        for (b in bolts) {
            val was = b.pos
            b.pos += b.vel * dt
            b.left -= dt
            // Проверяется отрезок, а не точка: на медленном телефоне кадр длинный.
            val v = b.pos - was
            val k = (((head - was) dot v) / (v dot v).coerceAtLeast(1e-9f)).coerceIn(0f, 1f)
            if (distance(was + v * k, head) < 0.15f) {
                gone += b
                shield--; combo = 0
                out += Event.HURT
                if (shield <= 0) { over = true; out += Event.OVER; break }
            } else if (b.left < 0) gone += b
        }
        bolts.removeAll(gone.toSet())
        if (over) { bolts.clear() }
    }

    /** Угол от взгляда до ближайшего врага: стрелка подсказывает, куда повернуться. null, если все на виду. */
    fun hidden(head: Vec3, rot: Quat, half: Float): Float? {
        val inv = rot.inverse()
        val at = (drones.map { it.pos } + breaches.filter { it.left > 0 }.map { it.pos }).map { inv.rotate(it - head) }
        if (at.isEmpty() || at.any { -it.z > 0 && abs(atan2(it.x, -it.z)) < half }) return null
        val v = at.minByOrNull { abs(atan2(it.x, -it.z)) }!!
        return atan2(v.x, -v.z)
    }

    /** Высота над взглядом, для проверок. */
    fun rise(p: Vec3, head: Vec3) = asin(((p.y - head.y) / distance(p, head)).coerceIn(-1f, 1f))

    companion object { const val FULL = 5 }
}
