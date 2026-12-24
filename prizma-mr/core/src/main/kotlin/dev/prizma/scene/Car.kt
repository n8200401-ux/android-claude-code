package dev.prizma.scene

import dev.prizma.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Игрушечная машинка на площадке. Единица длины это сама машинка, X вправо, Z к человеку, Y вверх.
 * Угол 0 смотрит от человека (в сторону -Z), растёт по часовой стрелке, если глядеть сверху.
 */
class Race(seed: Int = 1) {
    class Star(val x: Float, val z: Float, val turbo: Boolean) { var age = 0f }
    class Cone(val homeX: Float, val homeZ: Float) { var pos = Vec3(homeX, 0f, homeZ); var vel = Vec3.ZERO; var tilt = 0f; var axis = 0f; var down = 0f }
    /** Трамплин: въезд снизу, обрыв сверху. */
    class Ramp(val x: Float, val z: Float, val angle: Float)
    enum class Event { STAR, TURBO, CONE, WALL, JUMP, LAND, FINISH }

    var x = 0f; private set
    var z = HALF_Z * 0.6f; private set
    var y = 0f; private set
    var angle = 0f; private set
    var speed = 0f; private set
    /** Куда машинку на самом деле несёт: в заносе это не туда, куда смотрит нос. */
    var vx = 0f; private set
    var vz = 0f; private set
    private var vy = 0f
    var steer = 0f; private set
    var pitch = 0f; private set
    var air = 0f; private set
    var turbo = 0f; private set
    /** Скорость скольжения вбок: по ней рисуются следы и пыль. */
    val slip: Float get() = abs(vx * cos(angle) + vz * sin(angle))

    val stars = ArrayList<Star>()
    val cones = listOf(-3.6f to -2.2f, 3.6f to -2.2f, -4.6f to 1.6f, 4.6f to 1.6f, 0f to -0.4f, 1.6f to 2.6f, -1.6f to 2.6f).map { Cone(it.first, it.second) }
    val ramps = listOf(Ramp(-2.2f, 0.6f, 0f), Ramp(2.4f, -0.8f, PI.toFloat()))
    var score = 0; private set
    /** Время заезда. Меньше нуля: свободное катание. */
    var left = -1f; private set
    val racing get() = left >= 0
    var finished = false; private set
    private val r = Random(seed)

    init { stars += born(false) }

    fun start() { left = TIME; score = 0; finished = false; stars.clear(); stars += born(false); turbo = 0f }
    fun free() { left = -1f; finished = false; score = 0 }

    private fun born(turbo: Boolean): Star {
        while (true) {
            val sx = (r.nextFloat() * 2 - 1) * (HALF_X - 0.8f); val sz = (r.nextFloat() * 2 - 1) * (HALF_Z - 0.8f)
            if (hypot(sx - x, sz - z) < 3f || cones.any { hypot(it.homeX - sx, it.homeZ - sz) < 0.9f } || ramps.any { hypot(it.x - sx, it.z - sz) < 1.5f } || stars.any { hypot(it.x - sx, it.z - sz) < 1.5f }) continue
            return Star(sx, sz, turbo)
        }
    }

    /** Высота трамплина под точкой или 0. */
    fun height(px: Float, pz: Float): Float {
        for (k in ramps) {
            val dx = px - k.x; val dz = pz - k.z
            val along = dx * sin(k.angle) - dz * cos(k.angle); val side = dx * cos(k.angle) + dz * sin(k.angle)
            if (abs(along) <= RAMP_L / 2 && abs(side) <= RAMP_W / 2) return (along / RAMP_L + 0.5f) * RAMP_H
        }
        return 0f
    }

    /** Упёрлась в трамплин: немного назад с поворотом, потом в объезд. */
    private var back = 0f
    private var around = 0f
    private var turn = 1f

    private fun stuck() {
        if (back > 0 || around > 0) return
        val k = ramps.minByOrNull { hypot(it.x - x, it.z - z) } ?: return
        back = 0.45f; around = 0.55f
        turn = if ((k.x - x) * cos(angle) + (k.z - z) * sin(angle) > 0) -1f else 1f
    }

    /** Ехать к точке площадки. */
    fun toward(tx: Float, tz: Float, dt: Float): List<Event> {
        if (back > 0) { back -= dt; return drive(-turn, -1f, dt) }
        if (around > 0) { around -= dt; return drive(turn * 0.55f, 0.7f, dt) }
        val dx = tx - x; val dz = tz - z
        val d = hypot(dx, dz)
        if (d < 0.45f) return drive(0f, 0f, dt)
        val off = wrap(atan2(dx, -dz) - angle)
        // Цель сзади вплотную: обычный разворот превратился бы в карусель, поэтому сначала отъезд.
        if (d < 1.4f && abs(off) > 1.9f) return drive(-off.coerceIn(-1f, 1f), -0.7f, dt)
        return drive((off * 2.4f).coerceIn(-1f, 1f), min(1f, d * 0.7f) * (1 - 0.45f * abs(off) / PI.toFloat()), dt)
    }

    /** [wheel] от -1 (влево) до 1, [gas] от -1 (назад) до 1. */
    fun drive(wheel: Float, gas: Float, dt: Float): List<Event> {
        val out = ArrayList<Event>()
        var rest = dt.coerceAtMost(0.1f)
        while (rest > 0) { val h = min(rest, 1 / 120f); step(wheel, gas, h, out); rest -= h }
        return out
    }

    private fun step(wheel: Float, gas: Float, dt: Float, out: MutableList<Event>) {
        turbo = max(0f, turbo - dt)
        val top = if (turbo > 0) MAX * 1.55f else MAX
        steer += (wheel - steer) * min(1f, dt * 12)
        val fx = sin(angle); val fz = -cos(angle)
        val ground = air == 0f
        speed = vx * fx + vz * fz
        if (ground) {
            val want = gas * if (gas > 0) top else MAX * 0.45f
            val push = if (abs(want) > abs(speed) && want * speed >= 0) (if (turbo > 0) 16f else 10f) else 13f
            val ns = speed + (want - speed).coerceIn(-push * dt, push * dt)
            // Сцепление гасит скольжение вбок не сразу: на скорости машинку заносит.
            val sx = vx - fx * speed; val sz = vz - fz * speed
            val grip = exp(-dt * (if (abs(ns) > MAX * 0.75f) 4.5f else 8f))
            vx = fx * ns + sx * grip; vz = fz * ns + sz * grip
            speed = ns
            // Упёршись в бортик, машинка буксует и всё равно доворачивает.
            val spin = if (abs(speed) < 0.9f && abs(gas) > 0.3f) 0.4f * if (gas > 0) 1 else -1 else 0f
            angle = wrap(angle + steer * TURN * (speed / MAX * 2.2f).let { if (abs(it) < abs(spin)) spin else it }.coerceIn(-1f, 1f) * dt)
        }
        val ox = x; val oz = z
        val from = height(ox, oz)
        x += vx * dt; z += vz * dt
        var to = height(x, z)
        // Обрыв трамплина спереди это стенка.
        if (to - y > 0.16f && ground) { x = ox; z = oz; vx *= -0.35f; vz *= -0.35f; to = from; out += Event.WALL; stuck() }
        if (ground && to >= y - 0.02f) {
            pitch += (atan2(to - y, max(1e-4f, hypot(x - ox, z - oz))).coerceIn(-0.5f, 0.5f) * (if (speed >= 0) 1 else -1) - pitch) * min(1f, dt * 14)
            vy = (to - y) / dt; y = to
        } else {
            if (ground) { vy = min(vy, 3.4f); if (vy > 0.6f) out += Event.JUMP }
            air += dt
            vy -= GRAVITY * dt; y += vy * dt
            pitch += (-0.25f - pitch) * min(1f, dt * 1.5f)
            if (y <= to) { if (vy < -1.2f) out += Event.LAND; y = to; vy = 0f; air = 0f }
        }

        // Бортик отбрасывает.
        for (s in 0..1) {
            val lim = (if (s == 0) HALF_X else HALF_Z) - 0.42f
            val p = if (s == 0) x else z
            if (abs(p) > lim) {
                val v = if (s == 0) vx else vz
                if (abs(v) > 1.5f && v * p > 0) out += Event.WALL
                if (s == 0) { x = lim * if (p > 0) 1 else -1; if (v * p > 0) vx = -v * 0.35f } else { z = lim * if (p > 0) 1 else -1; if (v * p > 0) vz = -v * 0.35f }
            }
        }
        for (c in cones) {
            if (c.down > 0) {
                c.down -= dt
                c.vel = Vec3(c.vel.x * (1 - 1.8f * dt), c.vel.y - GRAVITY * dt, c.vel.z * (1 - 1.8f * dt))
                c.pos += c.vel * dt
                if (c.pos.y < 0) { c.pos = Vec3(c.pos.x, 0f, c.pos.z); c.vel = Vec3(c.vel.x * 0.6f, -c.vel.y * 0.3f, c.vel.z * 0.6f) }
                c.pos = Vec3(c.pos.x.coerceIn(-HALF_X + 0.3f, HALF_X - 0.3f), c.pos.y, c.pos.z.coerceIn(-HALF_Z + 0.3f, HALF_Z - 0.3f))
                c.tilt = min(PI.toFloat() / 2, c.tilt + dt * 9)
                if (c.down <= 0) { if (hypot(x - c.homeX, z - c.homeZ) < 1.2f) c.down = 0.5f else { c.pos = Vec3(c.homeX, 0f, c.homeZ); c.tilt = 0f; c.vel = Vec3.ZERO } }
            }
            if (c.down <= 0f && y < 0.4f && hypot(x - c.pos.x, z - c.pos.z) < 0.55f && hypot(vx, vz) > 0.6f) {
                c.vel = Vec3(vx * 0.9f + (r.nextFloat() - 0.5f), 2.2f + r.nextFloat(), vz * 0.9f + (r.nextFloat() - 0.5f))
                c.axis = atan2(vx, -vz); c.down = 5f; c.tilt = 0.01f
                vx *= 0.8f; vz *= 0.8f
                out += Event.CONE
            }
        }

        val got = stars.filter { it.age += dt; y < 0.9f && hypot(x - it.x, z - it.z) < 0.75f }
        for (s in got) {
            stars -= s
            if (s.turbo) { turbo = 2.6f; out += Event.TURBO; continue }
            score++; out += Event.STAR
            if (racing) left = min(TIME, left + max(1.2f, 3.4f - score * 0.09f))
            stars += born(false)
            if (score % 4 == 0 && stars.none { it.turbo }) stars += born(true)
        }
        if (racing) { left -= dt; if (left <= 0) { left = -1f; finished = true; out += Event.FINISH } }
    }

    companion object {
        const val HALF_X = 6f
        const val HALF_Z = 4f
        const val MAX = 6.2f
        const val TURN = 3.6f
        const val GRAVITY = 13f
        const val TIME = 40f
        const val RAMP_L = 1.5f
        const val RAMP_W = 1.3f
        const val RAMP_H = 0.42f

        fun wrap(a: Float): Float { var v = a; while (v > PI) v -= 2 * PI.toFloat(); while (v < -PI) v += 2 * PI.toFloat(); return v }
    }
}

/** Сетки игрушечной машинки. Длина 1, нос смотрит в -Z, колёса стоят на нуле. */
object CarShapes {
    fun body(color: Int): TintedMesh {
        val t = TintedMesh()
        // Силуэты сбоку: пары (z, y).
        val hull = listOf(
            -0.50f to 0.13f, -0.47f to 0.09f, 0.46f to 0.09f, 0.50f to 0.14f, 0.50f to 0.26f, 0.46f to 0.30f, 0.30f to 0.305f, 0.00f to 0.30f, -0.18f to 0.285f, -0.40f to 0.235f, -0.49f to 0.19f,
        )
        t.add(MeshBuilder().pillow(hull, 0.245f, { 1f }, 0.035f).build(), color)
        val cabin = listOf(-0.19f to 0.27f, 0.34f to 0.28f, 0.27f to 0.385f, 0.17f to 0.425f, 0.02f to 0.42f, -0.06f to 0.385f)
        t.add(MeshBuilder().pillow(cabin, 0.195f, { y -> 1f - (y - 0.27f) * 1.1f }, 0.03f).build(), 0x18202E)
        val roof = listOf(0.00f to 0.408f, 0.19f to 0.41f, 0.17f to 0.434f, 0.03f to 0.432f)
        t.add(MeshBuilder().pillow(roof, 0.160f, { 1f }, 0.02f).build(), color)
        // Две полосы по капоту и крыше.
        for (s in intArrayOf(-1, 1)) {
            t.add(MeshBuilder().box(Vec3(0.045f * s - 0.022f, 0.430f, 0.035f), Vec3(0.045f * s + 0.022f, 0.4365f, 0.165f)).build(), 0xF7F7F2)
            t.add(MeshBuilder().apply { val a = 0.045f * s - 0.022f; val b = a + 0.044f; quad(Vec3(a, 0.240f, -0.40f), Vec3(b, 0.240f, -0.40f), Vec3(b, 0.2895f, -0.18f), Vec3(a, 0.2895f, -0.18f)) }.build(), 0xF7F7F2)
            // Фары, стоп-сигналы, стойки крыла.
            t.add(MeshBuilder().ball(Vec3(0.16f * s, 0.185f, -0.478f), 0.034f, 12, 8).build(), 0xFFF6D8, 2f)
            t.add(MeshBuilder().box(Vec3(0.15f * s - 0.05f, 0.20f, 0.492f), Vec3(0.15f * s + 0.05f, 0.235f, 0.504f)).build(), 0xFF3B30, 2f)
            t.add(MeshBuilder().box(Vec3(0.15f * s - 0.012f, 0.29f, 0.42f), Vec3(0.15f * s + 0.012f, 0.37f, 0.455f)).build(), 0x20242E)
        }
        t.add(MeshBuilder().box(Vec3(-0.225f, 0.365f, 0.395f), Vec3(0.225f, 0.383f, 0.495f)).build(), color)
        t.add(MeshBuilder().box(Vec3(-0.12f, 0.115f, -0.492f), Vec3(0.12f, 0.150f, -0.482f)).build(), 0x14161C)
        return t
    }

    const val WHEEL = 0.105f
    /** Колесо с осью вдоль X. */
    fun wheel(): TintedMesh {
        fun turn(b: MeshBuilder): Shape { val s = b.build(); for (i in s.vertices.indices step 3) { val x = s.vertices[i]; s.vertices[i] = s.vertices[i + 1]; s.vertices[i + 1] = -x }; return s }
        val t = TintedMesh()
        t.add(turn(MeshBuilder().lathe(listOf(0f to -0.045f, 0.085f to -0.045f, WHEEL to -0.030f, WHEEL to 0.030f, 0.085f to 0.045f, 0f to 0.045f), 24)), 0x1B1D22)
        for (s in intArrayOf(-1, 1)) for (k in 0 until 5) {
            val a = k * 2 * PI.toFloat() / 5
            t.add(turn(MeshBuilder().apply { val c = Vec3(sin(a), 0f, cos(a)); val d = Vec3(cos(a), 0f, -sin(a)); val h = Vec3(0f, 0.047f * s, 0f)
                val p = listOf(c * 0.008f - d * 0.014f, c * 0.070f - d * 0.010f, c * 0.070f + d * 0.010f, c * 0.008f + d * 0.014f).map { it + h }
                if (s > 0) quad(p[0], p[1], p[2], p[3]) else quad(p[3], p[2], p[1], p[0]) }), 0xD5DAE4)
        }
        return t
    }

    fun cone(): TintedMesh = TintedMesh()
        .add(MeshBuilder().lathe(listOf(0f to 0f, 0.20f to 0f, 0.20f to 0.04f, 0.13f to 0.045f), 20).build(), 0xE8602C)
        .add(MeshBuilder().lathe(listOf(0.13f to 0.045f, 0.095f to 0.18f), 20).build(), 0xFF7A33)
        .add(MeshBuilder().lathe(listOf(0.095f to 0.18f, 0.065f to 0.30f), 20).build(), 0xFFFFFF)
        .add(MeshBuilder().lathe(listOf(0.065f to 0.30f, 0.03f to 0.44f, 0f to 0.45f), 20).build(), 0xFF7A33)

    fun ramp(): TintedMesh {
        val l = Race.RAMP_L / 2; val w = Race.RAMP_W / 2; val h = Race.RAMP_H
        val t = TintedMesh()
        t.add(MeshBuilder().apply {
            val a = Vec3(-w, 0f, l); val b = Vec3(w, 0f, l); val c = Vec3(w, h, -l); val d = Vec3(-w, h, -l); val e = Vec3(w, 0f, -l); val f = Vec3(-w, 0f, -l)
            quad(a, b, c, d); tri(b, e, c); tri(a, d, f); quad(e, f, d, c)
        }.build(), 0x3E7BFA)
        for (k in 0..2) t.add(MeshBuilder().apply {
            fun p(x: Float, q: Float) = Vec3(x, h * q + 0.006f, l - 2 * l * q)
            val q = 0.18f + k * 0.26f
            // Стрелки «сюда».
            quad(p(-0.42f, q), p(0f, q + 0.13f), p(0f, q + 0.22f), p(-0.42f, q + 0.09f)); quad(p(0f, q + 0.13f), p(0.42f, q), p(0.42f, q + 0.09f), p(0f, q + 0.22f))
        }.build(), 0xFFFFFF)
        return t
    }

    /** Красно-белый бортик вокруг площадки. */
    fun kerb(): TintedMesh {
        val t = TintedMesh()
        val x = Race.HALF_X; val z = Race.HALF_Z; val w = 0.16f; val h = 0.13f
        fun line(n: Int, f: (Int) -> Pair<Vec3, Vec3>) { for (i in 0 until n) { val (a, b) = f(i); t.add(MeshBuilder().box(a, b).build(), if (i % 2 == 0) 0xE2453C else 0xF5F3EC) } }
        for (s in intArrayOf(-1, 1)) {
            line(24) { i -> val a = -x + i * 0.5f; Vec3(a, 0f, z * s - w / 2) to Vec3(a + 0.5f, h, z * s + w / 2) }
            line(16) { i -> val a = -z + i * 0.5f; Vec3(x * s - w / 2, 0f, a) to Vec3(x * s + w / 2, h, a + 0.5f) }
        }
        return t
    }

    /** Пятиконечная звезда радиусом 1 в плоскости XY. */
    fun star(): Shape {
        val b = MeshBuilder()
        fun p(i: Int): Vec3 { val a = i * PI.toFloat() / 5; val r = if (i % 2 == 0) 1f else 0.45f; return Vec3(sin(a) * r, cos(a) * r, 0f) }
        for (i in 0 until 10) { b.tri(Vec3(0f, 0f, 0.3f), p(i + 1), p(i)); b.tri(Vec3(0f, 0f, -0.3f), p(i), p(i + 1)) }
        return b.build(5f)
    }
}
