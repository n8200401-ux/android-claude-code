package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Домашний кот: сам решает, чем заняться, и отвечает на ласку, лазерную точку, мячик, миску и зов.
 * Размеры настоящего кота в метрах, вперёд это -Z. Рисуют его по точкам [bones], [body], [head], [tail].
 */
class Cat(seed: Int = 1) {
    enum class Act { IDLE, WALK, SIT, SLEEP, EAT, CHASE, PET, JUMP, STRETCH, WASH, COME, FETCH }
    enum class Event { MEOW, PURR, LAND, MUNCH, POUNCE, YAWN, GAVE }

    /** Потребности от 0 до 1. Кот не болеет и не уходит, а только просит. */
    var food = 0.7f
    var joy = 0.6f
    var energy = 0.9f

    var pos = Vec3.ZERO
    /** Куда повёрнут: 0 смотрит в -Z, растёт вправо. */
    var yaw = 0f
    var speed = 0f; private set
    var act = Act.IDLE; private set
    var actAge = 0f; private set

    /** На чём стоит: поверхность или null, если это пол на высоте [floor]. */
    var on: Surface? = null; private set
    var floor = 0f
    var surfaces: List<Surface> = emptyList()

    /** Лазерная точка, миска и мячик. Сцена ставит их сама. */
    var dot: Vec3? = null
    var bowl: Vec3? = null
    var ball: Vec3? = null
    /** Мячик во рту. */
    var carrying = false; private set

    private val random = Random(seed)
    private var target: Vec3? = null
    private var until = 0f
    private var jump: Leap? = null
    private var stroke = 0f
    private var bored = 0f
    private var clock = 0f
    private var blink = 0f
    private var want = Act.IDLE
    /** Чем был занят до прыжка: приземлившись, продолжает. */
    private var resume = Act.IDLE
    private var goalAge = 0f

    /** Котёнок меньше, поэтому и перебирает лапами чаще. */
    var scale = 1f

    private class Leap(val from: Vec3, val to: Vec3, val on: Surface?) { var t = -0.35f }

    // ---------- Мозг ----------

    fun step(dt: Float, me: Vec3): List<Event> {
        val out = ArrayList<Event>()
        clock += dt; actAge += dt; goalAge += dt
        food = (food - dt / 1500).coerceAtLeast(0f)
        joy = (joy - dt / 1800).coerceAtLeast(0f)
        if (act == Act.SLEEP) energy = (energy + dt / 60).coerceAtMost(1f) else energy = (energy - dt / 1200).coerceAtLeast(0f)
        // Стол нашёлся точнее или сдвинулся: кот остаётся на нём, а не под ним.
        if (jump == null) settle()
        stroke = (stroke - dt).coerceAtLeast(0f)
        pounce = if (act == Act.CHASE) (pounce - dt).coerceAtLeast(0f) else 0f
        if (act != Act.FETCH && act != Act.JUMP) carrying = false

        jump?.let { leap(it, dt, out) } ?: run {
            val d = dot
            val b = bowl
            when {
                stroke > 0f && act != Act.EAT -> { if (act != Act.PET) { go(Act.PET); out += Event.PURR }; speed = 0f; joy = (joy + dt / 12).coerceAtMost(1f); face(me, dt, 1.5f) }
                d != null -> chase(d, dt, out)
                act == Act.EAT || b != null && (act == Act.WALK && want == Act.EAT) -> feed(b, dt, out)
                act == Act.FETCH -> fetch(me, dt, out)
                else -> life(dt, me, out)
            }
        }
        pose(dt, me)
        return out
    }

    private fun go(a: Act) { if (a != act) { act = a; actAge = 0f } }

    private fun settle() {
        val s = on
        if (s != null) {
            // ARCore уточняет плоскости: старая могла исчезнуть, тогда берётся та, что на её месте.
            val now = surfaces.firstOrNull { it === s } ?: surfaces.filter { flat(it) }.firstOrNull { inside(it, pos, 0f) && abs(height(it, pos) - pos.y) < 0.12f }
            on = now
            if (now != null) pos = Vec3(pos.x, height(now, pos), pos.z)
        }
        if (on == null) pos = Vec3(pos.x, pos.y + (floor - pos.y) * 0.2f, pos.z)
    }

    private fun flat(s: Surface) = s.normal.y > 0.9f
    private fun height(s: Surface, p: Vec3) = s.pose.pos.y - (s.normal.x * (p.x - s.pose.pos.x) + s.normal.z * (p.z - s.pose.pos.z)) / s.normal.y
    private fun inside(s: Surface, p: Vec3, margin: Float): Boolean {
        val l = s.pose.inverse().transform(Vec3(p.x, height(s, p), p.z))
        return s.contains(l.x, l.z) && (margin == 0f || (0..7).all { val a = it * PI.toFloat() / 4; s.contains(l.x + margin * cos(a), l.z + margin * sin(a)) })
    }

    /** На какой высоте окажется кот в этой точке: стол, если точка на нём, иначе пол. */
    fun ground(p: Vec3): Surface? = surfaces.filter { flat(it) && it.pose.pos.y > floor + 0.12f && it.pose.pos.y < floor + 1.3f }.firstOrNull { inside(it, p, 0f) && abs(height(it, p) - p.y) < 0.2f }

    /** Верх того, что есть в этом месте комнаты: стол, если он тут стоит, иначе пол. */
    fun stand(x: Float, z: Float): Vec3 {
        val p = Vec3(x, floor, z)
        return Vec3(x, surfaces.filter { flat(it) && it.pose.pos.y > floor + 0.12f && it.pose.pos.y < floor + 1.3f && inside(it, p, 0f) }.maxOfOrNull { height(it, p) } ?: floor, z)
    }

    /** Свободное место рядом на той же высоте, лучше в сторону [dir]. */
    fun near(dir: Vec3, far: Float): Vec3 {
        for (i in 0..12) {
            val a = (i + 1) / 2 * 0.5f * if (i % 2 == 0) 1 else -1
            val d = Quat.axisAngle(Vec3.UP, a).rotate(dir)
            val p = stand(pos.x + d.x * far, pos.z + d.z * far)
            if (abs(p.y - pos.y) < 0.05f && roomy(p, 0.08f)) return p
        }
        return Vec3(pos.x + dir.x * far, pos.y, pos.z + dir.z * far)
    }

    /** На полу место есть всегда, а на столе до края должно оставаться [margin]. */
    fun roomy(p: Vec3, margin: Float) = ground(p)?.let { inside(it, p, margin) } ?: true

    private fun turn(to: Vec3, dt: Float, rate: Float): Float {
        val a = atan2(to.x - pos.x, -(to.z - pos.z))
        val d = wrap(a - yaw)
        yaw = wrap(yaw + d.coerceIn(-rate * dt, rate * dt))
        return abs(d)
    }

    private fun face(p: Vec3, dt: Float, rate: Float) { if (hypot(p.x - pos.x, p.z - pos.z) > 0.15f) turn(p, dt, rate) }

    /** Идёт к точке по той же поверхности, а на другую прыгает. Возвращает true, когда пришёл. */
    private fun move(to: Vec3, run: Float, near: Float, dt: Float): Boolean {
        val there = ground(to)
        val flatDist = hypot(to.x - pos.x, to.z - pos.z)
        if (there !== on && !(there != null && on != null && abs(there.pose.pos.y - on!!.pose.pos.y) < 0.05f)) {
            val y = there?.let { height(it, to) } ?: floor
            if (flatDist < 0.95f || on != null) {
                // Со стола прыгают вперёд, а не сквозь него.
                val land = if (flatDist < 0.95f) to else pos + Vec3(to.x - pos.x, 0f, to.z - pos.z) * (0.9f / flatDist)
                val spot = Vec3(land.x, if (flatDist < 0.95f) y else ground(Vec3(land.x, pos.y, land.z))?.let { height(it, land) } ?: floor, land.z)
                if (turn(to, dt, 7f) < 0.3f) { hop(spot) }
                speed = 0f
                return false
            }
        }
        if (flatDist < near) { speed += (0f - speed) * (1 - exp(-dt * 12)); return true }
        val off = turn(to, dt, if (run > 0.6f) 7f else 3.6f)
        val wish = run * (1 - off / 1.6f).coerceIn(0.05f, 1f) * (flatDist / 0.25f).coerceIn(0.35f, 1f)
        speed += (wish - speed) * (1 - exp(-dt * 7))
        pos += Vec3(sin(yaw), 0f, -cos(yaw)) * (speed * dt)
        // Край стола: дальше только прыжок.
        on?.let { s -> if (!inside(s, pos, 0f)) { val b = pos + Vec3(sin(yaw), 0f, -cos(yaw)) * 0.35f; hop(stand(b.x, b.z).let { if (it.y > pos.y - 0.05f) Vec3(b.x, floor, b.z) else it }) } }
        return false
    }

    private fun hop(to: Vec3) { resume = act; jump = Leap(pos, to, ground(to)); go(Act.JUMP) }

    private fun leap(l: Leap, dt: Float, out: MutableList<Event>) {
        l.t += dt
        speed = 0f
        val time = 0.42f + 0.12f * distance(l.from, l.to)
        val k = (l.t / time).coerceIn(0f, 1f)
        val top = maxOf(l.from.y, l.to.y) + 0.16f
        // Парабола через три высоты: откуда, вершина, куда.
        val a = sqrt(top - l.from.y); val b = sqrt(top - l.to.y)
        val s = k * (a + b) - a
        pos = Vec3(l.from.x + (l.to.x - l.from.x) * k, if (l.t <= 0f) l.from.y else top - s * s, l.from.z + (l.to.z - l.from.z) * k)
        if (l.t >= time) { pos = l.to; on = l.on; jump = null; out += Event.LAND; go(resume); until = 0.25f }
    }

    /** Взлёт это 0, приземление 1, до прыжка меньше нуля: кот приседает. */
    val leaping get() = jump?.let { it.t / (0.42f + 0.12f * distance(it.from, it.to)) }

    private fun chase(d: Vec3, dt: Float, out: MutableList<Event>) {
        if (act == Act.SLEEP) { out += Event.YAWN }
        if (act != Act.CHASE && act != Act.JUMP) { go(Act.CHASE) }
        val gap = hypot(d.x - pos.x, d.z - pos.z)
        if (pounce > 0f) { speed = 0f; face(d, dt, 5f); return }
        if (gap < 0.27f && abs(d.y - pos.y) < 0.15f) {
            pounce = 0.55f; out += Event.POUNCE; joy = (joy + 0.03f).coerceAtMost(1f); energy = (energy - 0.004f).coerceAtLeast(0f)
        } else if (move(d, 1.25f, 0.2f, dt)) face(d, dt, 5f)
    }

    /** Удар лапой: сколько ещё осталось. */
    var pounce = 0f; private set

    private fun feed(b: Vec3?, dt: Float, out: MutableList<Event>) {
        if (b == null) { go(Act.IDLE); until = 1f; want = Act.IDLE; return }
        if (act != Act.EAT && goalAge > 25f) { bowl = null; want = Act.IDLE; go(Act.SIT); until = 4f; out += Event.MEOW; return }
        if (act != Act.EAT) {
            if (hypot(b.x - pos.x, b.z - pos.z) < 0.3f && on === ground(b)) { if (turn(b, dt, 5f) < 0.15f) { go(Act.EAT); munch = 0f } ; speed = 0f }
            else move(b, 0.9f, 0.24f, dt)
            return
        }
        speed = 0f
        face(b, dt, 3f)
        food = (food + dt / 7).coerceAtMost(1f)
        munch -= dt
        if (munch <= 0f) { munch = 0.42f; out += Event.MUNCH }
        if (food >= 1f && actAge > 3f) { bowl = null; want = Act.IDLE; go(Act.WASH); until = 5f; joy = (joy + 0.1f).coerceAtMost(1f) }
    }

    private var munch = 0f

    private fun fetch(me: Vec3, dt: Float, out: MutableList<Event>) {
        val b = ball ?: run { carrying = false; go(Act.IDLE); return }
        if (!carrying) {
            if (hypot(b.x - pos.x, b.z - pos.z) < 0.27f && abs(b.y - pos.y) < 0.3f) { if (turn(b, dt, 8f) < 0.5f) { carrying = true; out += Event.POUNCE }; speed *= 0.8f }
            else move(Vec3(b.x, ground(b)?.let { height(it, b) } ?: floor, b.z), 1.5f, 0.2f, dt)
            if (goalAge > 25f) { go(Act.IDLE); until = 1f }
            return
        }
        val to = front(me, 0.75f)
        if (move(to, 0.9f, 0.18f, dt) || goalAge > 40f) {
            carrying = false; joy = (joy + 0.12f).coerceAtMost(1f); out += Event.GAVE; out += Event.MEOW; go(Act.SIT); until = 6f
        }
    }

    /** Место перед человеком с той стороны, где сейчас кот. */
    private fun front(me: Vec3, far: Float): Vec3 {
        val d = Vec3(pos.x - me.x, 0f, pos.z - me.z).let { if (it.length < 0.05f) Vec3(0f, 0f, -1f) else it.normalized() }
        return stand(me.x + d.x * far, me.z + d.z * far)
    }

    private fun life(dt: Float, me: Vec3, out: MutableList<Event>) {
        when (act) {
            Act.WALK, Act.COME -> {
                val t = target
                if (t == null || move(t, if (act == Act.COME) 1.2f else 0.34f, 0.12f, dt) || goalAge > 14f) {
                    if (act == Act.COME) { go(Act.SIT); until = 7f; out += Event.MEOW } else { go(Act.IDLE); until = 0.6f + random.nextFloat() * 1.5f }
                }
                return
            }
            Act.CHASE, Act.PET, Act.JUMP -> { go(if (act == Act.PET) Act.SIT else Act.IDLE); until = if (act == Act.SIT) 4f else 1.2f }
            else -> {}
        }
        speed *= exp(-dt * 10)
        if (act == Act.SIT) face(me, dt, 1.2f)
        if (act == Act.SLEEP) { if (energy > 0.98f && actAge > 20f) { go(Act.STRETCH); until = 2.4f; out += Event.YAWN }; return }
        until -= dt
        if (until > 0) return
        if (food < 0.25f && clock - bored > 25f) { bored = clock; out += Event.MEOW }
        val roll = random.nextFloat()
        when {
            energy < 0.2f || roll < 0.05f && energy < 0.6f -> { go(Act.SLEEP) }
            act != Act.IDLE || roll < 0.5f -> wander(me)
            roll < 0.72f -> { go(Act.SIT); until = 4f + random.nextFloat() * 6 }
            roll < 0.86f -> { go(Act.WASH); until = 4f + random.nextFloat() * 3 }
            roll < 0.93f -> { go(Act.STRETCH); until = 2.4f }
            else -> { out += Event.MEOW; go(Act.SIT); until = 4f }
        }
    }

    /** Новое место: чаще рядом на том же полу, иногда на столе. Ближе вытянутой ноги к человеку не подходит сам. */
    private fun wander(me: Vec3) {
        val tables = surfaces.filter { flat(it) && it.pose.pos.y > floor + 0.12f && it.pose.pos.y < floor + 1.2f && distance(it.pose.pos, me) < 3f }
        repeat(24) {
            val table = if (tables.isNotEmpty() && random.nextFloat() < 0.4f) tables.random(random) else null
            val p = if (table != null) {
                val i = random.nextInt(table.polygon.size / 2) * 2
                val k = random.nextFloat() * 0.75f
                table.pose.transform(Vec3(table.polygon[i] * k, 0f, table.polygon[i + 1] * k)).takeIf { inside(table, it, 0.14f) }
            } else {
                val a = random.nextFloat() * 2 * PI.toFloat(); val r = 0.4f + random.nextFloat() * 1.3f
                Vec3(home.x + sin(a) * r, floor, home.z - cos(a) * r)
            }
            if (p != null && hypot(p.x - me.x, p.z - me.z) > 0.55f && (table != null || under(p) == null)) { target = p; go(Act.WALK); goalAge = 0f; return }
        }
        go(Act.SIT); until = 3f
    }

    /** Стол над этим местом пола: под ним кота не видно. */
    private fun under(p: Vec3) = surfaces.firstOrNull { flat(it) && it.pose.pos.y > floor + 0.12f && inside(it, p, 0f) }

    /** Вокруг этого места кот гуляет. */
    var home = Vec3.ZERO

    // ---------- Чего хочет человек ----------

    fun place(at: Vec3, yaw: Float) { pos = stand(at.x, at.z).let { if (abs(it.y - at.y) < 0.1f) it else Vec3(at.x, floor, at.z) }; home = Vec3(at.x, floor, at.z); this.yaw = yaw; on = ground(pos); jump = null; stroke = 0f; carrying = false; go(Act.SIT); until = 4f }
    fun call(me: Vec3) { wake(); target = front(me, 0.8f); go(Act.COME); goalAge = 0f }
    fun pet() { stroke = 0.7f }
    fun eat() { wake(); want = Act.EAT; go(Act.WALK); goalAge = 0f }
    fun fetch() { wake(); carrying = false; go(Act.FETCH); goalAge = 0f }
    fun sleep() { wake(); go(Act.SLEEP); speed = 0f; energy = minOf(energy, 0.7f) }
    private fun wake() { stroke = 0f; if (jump == null) go(Act.IDLE) }

    /** Приложение было закрыто [hours] часов: кот проголодался и соскучился, зато выспался. */
    fun away(hours: Float) {
        food = (food - hours / 14).coerceAtLeast(minOf(food, 0.12f))
        joy = (joy - hours / 30).coerceAtLeast(minOf(joy, 0.15f))
        energy = (energy + hours / 5).coerceAtMost(1f)
    }

    /** Попал ли луч в кота. */
    fun touched(origin: Vec3, dir: Vec3): Float? {
        var best: Float? = null
        for ((c, r) in listOf(body.pos to 0.15f, head.pos to 0.11f)) {
            val k = (c - origin) dot dir
            if (k > 0 && distance(origin + dir * k, c) < r + k * 0.012f && (best == null || k < best)) best = k
        }
        return best
    }

    // ---------- Тело ----------

    private var high = 0.205f
    private var pitch = 0f
    private var phase = 0f
    private var headYaw = 0f
    private var headPitch = 0f
    private var curl = 0f

    var body = Pose.IDENTITY; private set
    var head = Pose.IDENTITY; private set
    /** 1 глаза открыты, 0 закрыты. */
    var eyes = 1f; private set
    /** Лапы: перед-лево, перед-право, зад-лево, зад-право; в каждой плечо, локоть, ступня. */
    val bones = Array(4) { Array(3) { Vec3.ZERO } }
    val tail = Array(9) { Vec3.ZERO }

    private fun pose(dt: Float, me: Vec3) {
        val l = leaping
        val sit = act == Act.SIT || act == Act.PET || act == Act.WASH
        val low = act == Act.SLEEP
        var wantHigh = 0.205f; var wantPitch = 0f
        when {
            l != null && l < 0 -> { wantHigh = 0.135f; wantPitch = 0.12f }
            l != null -> { wantHigh = 0.205f; wantPitch = if (l < 0.5f) 0.5f - l else (0.5f - l) * 0.9f }
            pounce > 0.25f -> { wantHigh = 0.17f; wantPitch = 0.28f }
            sit -> { wantHigh = 0.142f; wantPitch = 0.68f }
            low -> { wantHigh = 0.075f }
            act == Act.EAT -> { wantHigh = 0.152f; wantPitch = -0.4f }
            act == Act.STRETCH -> { val k = sin((actAge / 2.4f).coerceIn(0f, 1f) * PI.toFloat()); wantHigh = 0.205f - 0.05f * k; wantPitch = -0.42f * k }
            act == Act.CHASE && speed < 0.1f -> { wantHigh = 0.14f; wantPitch = -0.12f }
        }
        val a = 1 - exp(-dt * if (l != null) 16f else 7f)
        high += (wantHigh - high) * a
        pitch += (wantPitch - pitch) * a
        curl += ((if (low) 1f else 0f) - curl) * (1 - exp(-dt * 3))

        val run = (speed / 1.2f).coerceIn(0f, 1f)
        val stride = 0.2f + 0.26f * run
        phase = (phase + speed / scale * dt / stride) % 1f
        val gait = (speed / 0.12f).coerceIn(0f, 1f)
        val breath = sin(clock * if (low) 1.6f else 3f) * (if (low) 0.004f else 0.0015f)
        val bob = sin(phase * 4 * PI.toFloat()) * 0.006f * gait
        val rock = sin(phase * 2 * PI.toFloat()) * 0.10f * run * gait

        val stand = Pose(Quat.axisAngle(Vec3.UP, -yaw), pos)
        val trunk = Pose(Quat.axisAngle(Vec3.RIGHT, pitch + rock), Vec3(0f, high + bob + breath, 0f))
        body = stand * trunk

        // Голова смотрит на точку, на мячик, в миску или на человека.
        val look = dot ?: (if (act == Act.FETCH && !carrying) ball else null) ?: (if (act == Act.EAT) bowl else null) ?: me.takeIf { act != Act.WALK && act != Act.FETCH && !low }
        val neck = trunk.transform(NECK)
        var y = 0f; var p = if (act == Act.EAT) -0.75f + 0.1f * sin(clock * 15) else if (low) -0.35f else 0f
        if (look != null && act != Act.EAT) {
            val v = stand.inverse().transform(look) - neck
            val side = atan2(v.x, -v.z)
            if (abs(side) < 2.2f) { y = side.coerceIn(-1.15f, 1.15f); p = atan2(v.y, hypot(v.x, v.z)).coerceIn(-0.8f, 0.75f) }
        }
        if (act == Act.WASH) { y = 0.35f + 0.1f * sin(clock * 7); p = -0.55f + 0.16f * sin(clock * 7) }
        if (act == Act.PET) { p += 0.25f + 0.08f * sin(clock * 2.2f); y += 0.18f * sin(clock * 1.3f) }
        val q = 1 - exp(-dt * 6)
        headYaw += (y - headYaw) * q; headPitch += (p - headPitch) * q
        val at = Vec3(0f, if (low) -0.012f else if (act == Act.EAT) -0.055f else 0.035f, -0.045f)
        head = stand * Pose(Quat.axisAngle(Vec3.UP, -headYaw) * Quat.axisAngle(Vec3.RIGHT, headPitch), neck + trunk.rot.rotate(at * 0.4f) + at * 0.6f)

        if (clock > blink) blink = clock + 2f + random.nextFloat() * 4
        val open = when { low -> 0f; act == Act.PET -> 0.16f; blink - clock < 0.14f -> 0.1f; dot != null -> 1f; energy < 0.25f -> 0.55f; else -> 0.92f }
        eyes += (open - eyes) * (1 - exp(-dt * 22))

        for (i in 0..3) leg(i, stand, trunk, sit, low, run, stride, gait, l, dt)
        tail(stand, trunk, sit, low, dt)
    }

    private fun leg(i: Int, stand: Pose, trunk: Pose, sit: Boolean, low: Boolean, run: Float, stride: Float, gait: Float, l: Float?, dt: Float) {
        val front = i < 2
        val side = if (i % 2 == 0) -1f else 1f
        val hip = trunk.transform(Vec3((if (front) 0.036f else 0.042f) * side, -0.022f, if (front) -0.115f else 0.115f))
        // Рысь: лапы по диагонали ступают вместе. На бегу пары передних и задних сближаются.
        val t = (phase + (if (front == (side < 0)) 0f else 0.5f) + (if (front) 0f else 0.08f)) % 1f
        val support = 0.62f - 0.2f * run
        var z = if (front) -0.118f else 0.105f; var y = 0.012f; var x = (if (front) 0.034f else 0.044f) * side
        val swing = if (t < support) 0.5f - t / support else -0.5f + (t - support) / (1 - support)
        z -= swing * stride * support * gait
        if (t >= support) y += sin((t - support) / (1 - support) * PI.toFloat()) * (0.03f + 0.045f * run) * gait
        if (sit && !front) { z = -0.012f; x = 0.066f * side }
        if (sit && front) z = hip.z - 0.004f
        if (low) { z = if (front) -0.165f else 0.126f; x = (if (front) 0.03f else 0.064f) * side }
        if (act == Act.STRETCH && front) z -= 0.09f * sin((actAge / 2.4f).coerceIn(0f, 1f) * PI.toFloat())
        if (act == Act.WASH && i == 1) { val k = sin(clock * 7); z = -0.2f - 0.012f * k; y = 0.215f + 0.022f * k; x = 0.03f }
        if (pounce > 0f && i == 0) { val k = sin(((0.55f - pounce) / 0.55f).coerceIn(0f, 1f) * PI.toFloat()); z -= 0.1f * k; y += 0.13f * k * (if (pounce > 0.3f) 1f else 0.3f) }
        if (l != null && l > 0) { z = if (front) hip.z - 0.12f + 0.06f * l else hip.z + 0.15f - 0.22f * l; y = hip.y - 0.1f - 0.06f * l }
        val foot = Vec3(x, y, z)
        val v = foot - hip
        val d = v.length.coerceIn(LOW - UP + 0.004f, UP + LOW - 0.002f)
        val end = hip + v.normalized() * d
        // Локоть назад, колено вперёд: треугольник по трём сторонам.
        val along = (UP * UP - LOW * LOW + d * d) / (2 * d)
        val bend = sqrt((UP * UP - along * along).coerceAtLeast(0f))
        val axis = v.normalized()
        val out = if (sit && !front) Vec3(side * 0.22f, 0.75f, -1f) else Vec3(if (low) side * 0.25f else 0f, 0f, if (front) 1f else -1f)
        val perp = (out - axis * (out dot axis)).normalized()
        bones[i][0] = stand.transform(hip); bones[i][1] = stand.transform(hip + axis * along + perp * bend); bones[i][2] = stand.transform(end)
    }

    private fun tail(stand: Pose, trunk: Pose, sit: Boolean, low: Boolean, dt: Float) {
        var p = trunk.transform(Vec3(0f, 0.028f, 0.165f))
        // Хвост трубой это радость, у спящего и сидящего он обвивает лапы.
        val up = if (sit || low) 0f else 0.35f + 0.9f * joy - 0.8f * (speed / 1.2f).coerceIn(0f, 1f)
        var pitchT = if (sit) -0.75f else if (low) -0.2f else 0.15f + up * 0.35f
        var yawT = if (sit || low) 0.5f else 0f
        val wag = if (act == Act.CHASE) 7f else if (act == Act.PET) 2f else 1.4f
        for (i in tail.indices) {
            tail[i] = stand.transform(Vec3(p.x, maxOf(p.y, 0.016f), p.z))
            val sway = sin(clock * wag - i * 0.55f) * (if (low) 0.03f else 0.13f) * (0.3f + i * 0.12f)
            yawT += sway + if (sit || low) 0.34f else 0f
            pitchT += if (sit || low) (if (p.y < 0.03f) -pitchT * 0.8f else -0.1f) else up * 0.2f - (if (i > 5) 0.28f else 0f)
            p += Vec3(-sin(yawT) * cos(pitchT), sin(pitchT), cos(yawT) * cos(pitchT)) * 0.034f
        }
    }

    companion object {
        const val UP = 0.085f
        const val LOW = 0.106f
        val NECK = Vec3(0f, 0.05f, -0.155f)
        fun wrap(a: Float): Float { var x = a; while (x > PI) x -= 2 * PI.toFloat(); while (x < -PI) x += 2 * PI.toFloat(); return x }
    }
}

/** Окрас и сетки кота. Полоски и пятна рисует цвет вершин. */
enum class Coat(val title: String, val base: Int, val stripe: Int, val belly: Int, val sock: Int, val eye: Int) {
    GINGER("Рыжий", 0xE58E37, 0xB9591B, 0xFFEEDA, 0xFFF3E4, 0x9BD35A),
    GREY("Полосатый", 0x8C929C, 0x454B57, 0xE7EAEE, 0xE7EAEE, 0xF3C24B),
    BLACK("Чёрный", 0x2C2E38, 0x22242C, 0x2C2E38, 0x2C2E38, 0xF4DA4C),
    SIAM("Сиамский", 0xEADCC6, 0x574236, 0xF5EBDC, 0x574236, 0x6DB8F4),
    WHITE("Белый", 0xF4F2EE, 0xE6E2DB, 0xFFFFFF, 0xF4F2EE, 0x7CC0EE);

    /** У сиамского тёмные только мордочка, уши, лапы и хвост. */
    val points get() = this == SIAM

    companion object {
        fun mix(a: Int, b: Int, k: Float): Int {
            val t = k.coerceIn(0f, 1f)
            fun c(s: Int) = ((a shr s and 255) * (1 - t) + (b shr s and 255) * t).toInt() shl s
            return c(16) or c(8) or c(0)
        }
    }
}

object CatShapes {
    private fun soft(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Туловище: трубка вдоль спины с грудью, животом и бёдрами. */
    fun body(c: Coat): TintedMesh {
        // z, полуширина, полувысота, сдвиг вверх
        val rings = listOf(
            floatArrayOf(-0.188f, 0.004f, 0.004f, 0.030f), floatArrayOf(-0.180f, 0.030f, 0.032f, 0.028f), floatArrayOf(-0.158f, 0.047f, 0.054f, 0.014f),
            floatArrayOf(-0.120f, 0.056f, 0.066f, 0.000f), floatArrayOf(-0.070f, 0.057f, 0.064f, -0.004f), floatArrayOf(-0.010f, 0.056f, 0.060f, -0.004f),
            floatArrayOf(0.050f, 0.059f, 0.062f, -0.002f), floatArrayOf(0.105f, 0.062f, 0.066f, 0.000f), floatArrayOf(0.145f, 0.051f, 0.055f, 0.004f),
            floatArrayOf(0.172f, 0.028f, 0.031f, 0.012f), floatArrayOf(0.181f, 0.004f, 0.004f, 0.016f),
        )
        val smooth = ArrayList<FloatArray>()
        for (i in 0 until rings.size - 1) for (k in 0 until 4) {
            fun at(j: Int) = rings[j.coerceIn(0, rings.size - 1)]
            val t = k / 4f
            smooth += FloatArray(4) { q ->
                val p0 = at(i - 1)[q]; val p1 = at(i)[q]; val p2 = at(i + 1)[q]; val p3 = at(i + 2)[q]
                0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t)
            }.also { it[1] = it[1].coerceAtLeast(0.002f); it[2] = it[2].coerceAtLeast(0.002f) }
        }
        smooth += rings.last()
        val n = 24
        val b = MeshBuilder()
        fun p(r: FloatArray, j: Int): Vec3 { val a = 2 * PI.toFloat() * (j % n) / n; return Vec3(r[1] * sin(a), r[3] + r[2] * cos(a), r[0]) }
        for (i in 0 until smooth.size - 1) for (j in 0 until n) b.quad(p(smooth[i], j), p(smooth[i + 1], j), p(smooth[i + 1], j + 1), p(smooth[i], j + 1))
        return TintedMesh().add(b.build(80f)) { v ->
            val up = v.y / 0.066f
            val bands = soft(0.15f, 0.75f, sin(v.z * 105f + 2.2f * abs(v.x) * 30f) * 0.5f + 0.5f) * soft(-0.55f, 0.1f, up)
            val spine = soft(0.022f, 0.006f, abs(v.x)) * soft(0.6f, 0.9f, up)
            val tint = if (c.points) Coat.mix(c.base, c.stripe, soft(0.13f, 0.19f, v.z) * 0.6f) else Coat.mix(c.base, c.stripe, maxOf(bands * 0.85f, spine))
            val chest = soft(-0.115f, -0.16f, v.z) * soft(0.75f, 0.2f, up)
            Coat.mix(tint, c.belly, maxOf(soft(-0.35f, -0.8f, up), chest))
        }
    }

    /** Голова: начало в её середине, нос смотрит в -Z. */
    fun head(c: Coat): TintedMesh {
        val m = TintedMesh()
        val dark = c.stripe
        val skull = MeshBuilder().ball(Vec3.ZERO, 0.061f, 30, 20, 0.88f)
        m.add(skull.build(80f)) { v ->
            val f = -v.z / 0.061f
            if (c.points) Coat.mix(c.base, dark, soft(0.35f, 0.8f, f) * soft(0.055f, 0.02f, abs(v.x)))
            else {
                // Буква «М» на лбу и полоски на щеках.
                val brow = soft(0.55f, 0.95f, sin(v.x * 340f + PI.toFloat() / 2) * 0.5f + 0.5f) * soft(0.012f, 0.03f, v.y)
                val cheek = soft(0.6f, 0.95f, sin(v.y * 300f) * 0.5f + 0.5f) * soft(0.036f, 0.05f, abs(v.x)) * soft(0.03f, 0.0f, v.y)
                val muzzle = soft(0.5f, 0.85f, f) * soft(0.0f, -0.012f, v.y)
                Coat.mix(Coat.mix(c.base, dark, maxOf(brow, cheek) * 0.9f), c.belly, muzzle)
            }
        }
        val snout = if (c.points) dark else c.belly
        for (s in intArrayOf(-1, 1)) {
            m.add(MeshBuilder().ball(Vec3(0.0125f * s, -0.017f, -0.0535f), 0.0165f, 16, 10, 0.82f).build(80f), snout)
            // Ухо: пирамидка с розовой серединой.
            val ear = MeshBuilder(); val inner = MeshBuilder()
            val a = Vec3(0.014f * s, 0.044f, -0.008f); val b = Vec3(0.052f * s, 0.024f, -0.002f); val back = Vec3(0.034f * s, 0.032f, 0.026f); val tip = Vec3(0.045f * s, 0.087f, -0.004f)
            val mid = (a + b + back + tip) * 0.25f
            // Грань смотрит наружу, иначе свет ложится на неё с изнанки.
            fun face(k: MeshBuilder, x: Vec3, y: Vec3, z: Vec3) { if ((((y - x) cross (z - x)) dot ((x + y + z) * (1 / 3f) - mid)) > 0) k.tri(x, y, z) else k.tri(x, z, y) }
            face(ear, a, b, tip); face(ear, b, back, tip); face(ear, back, a, tip)
            fun into(v: Vec3) = v + (Vec3(0.036f * s, 0.045f, -0.005f) - v) * 0.3f + Vec3(0f, 0f, -0.0016f)
            face(inner, into(a), into(b), into(tip))
            m.add(ear.build(10f), if (c.points) dark else Coat.mix(c.base, dark, 0.25f))
            m.add(inner.build(10f), 0xE9A7A0)
            for (k in -1..1) { // Усы.
                val from = Vec3(0.02f * s, -0.018f + 0.004f * k, -0.062f); val to = Vec3(0.082f * s, -0.014f + 0.017f * k, -0.05f)
                val w = MeshBuilder(); val h = Vec3(0f, 0.0006f, 0f); val z = Vec3(0f, 0f, 0.0006f)
                w.quad(from - h, to, to, from + h); w.quad(from + h, to, to, from - h); w.quad(from - z, to, to, from + z); w.quad(from + z, to, to, from - z)
                w.tri(from - h, to, from + h); w.tri(from + h, to, from - h); w.tri(from - z, to, from + z); w.tri(from + z, to, from - z)
                m.add(w.build(10f), if (c == Coat.BLACK) 0xB8BBC6 else 0xF7F7F7)
            }
        }
        m.add(MeshBuilder().ball(Vec3(0f, -0.0055f, -0.0685f), 0.0062f, 12, 8, 0.72f).build(80f), if (c == Coat.BLACK || c.points) 0x3A2A2C else 0xE88F92)
        m.add(MeshBuilder().ball(Vec3(0f, -0.031f, -0.05f), 0.012f, 12, 8, 0.7f).build(80f), snout)
        return m
    }

    /** Глаз: радужка, зрачок и блик. Середина в начале координат, смотрит в -Z. */
    fun eye(c: Coat): TintedMesh = TintedMesh()
        .add(MeshBuilder().ball(Vec3.ZERO, 0.0125f, 20, 12).build(80f)) { v -> if (hypot(v.x, v.y) > 0.0112f) 0x1B1720 else Coat.mix(c.eye, 0x1B1720, soft(0.0f, 1f, (v.y + 0.006f) / 0.03f) * 0.5f) }
        .add(MeshBuilder().ball(Vec3(0f, 0f, -0.0067f), 0.0066f, 16, 10, 1.32f).build(80f), 0x0C0A10)
        .add(MeshBuilder().ball(Vec3(0.0035f, 0.0045f, -0.0122f), 0.0021f, 8, 6).build(80f), 0xFFFFFF, 1.6f)

    /** Бедро или плечо: вытянутое яйцо вокруг кости от 0 до 1. */
    fun thigh(rgb: Int): TintedMesh = TintedMesh().add(
        MeshBuilder().lathe((0..14).map { val t = it / 14f; val a = PI.toFloat() * (t - 0.5f); cos(a) * (1.08f - 0.36f * t) to 0.42f + 0.74f * sin(a) }, 18).build(80f), rgb)

    /** Кость с закруглёнными концами вдоль Y от 0 до 1, радиус 1. */
    fun limb(rgb: Int, end: Int = rgb): TintedMesh = TintedMesh().add(
        MeshBuilder().lathe(
            (0..5).map { val a = PI.toFloat() / 2 * (it / 5f - 1); cos(a) to 0.17f * sin(a) } + listOf(0.96f to 0.3f, 0.86f to 0.65f) + (0..5).map { val a = PI.toFloat() / 2 * it / 5f; 0.8f * cos(a) to 1f + 0.14f * sin(a) }, 14).build(80f)) { v -> Coat.mix(rgb, end, soft(0.45f, 0.7f, v.y)) }

    /** Звено хвоста: концы круглые и той же толщины, поэтому стыков не видно. */
    fun link(rgb: Int): TintedMesh = TintedMesh().add(MeshBuilder().lathe(
        (0..5).map { val a = PI.toFloat() / 2 * (it / 5f - 1); cos(a) to 0.42f * sin(a) } + (0..5).map { val a = PI.toFloat() / 2 * it / 5f; cos(a) to 1f + 0.42f * sin(a) }, 14).build(80f), rgb)

    fun paw(rgb: Int): TintedMesh = TintedMesh().add(MeshBuilder().ball(Vec3(0f, 0.004f, -0.008f), 0.019f, 16, 10, 0.72f).build(80f), rgb)

    fun bowl(): TintedMesh = TintedMesh()
        .add(MeshBuilder().lathe(listOf(0f to 0f, 0.075f to 0f, 0.07f to 0.03f, 0.062f to 0.032f, 0.056f to 0.012f, 0f to 0.01f), 32).build(), 0x3E7BE0)
}
