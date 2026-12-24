package dev.prizma.core

import kotlin.math.abs
import kotlin.math.sqrt

/** Найденная в комнате плоская поверхность: пол, стол, стена. [polygon] это пары x,z в её системе, нормаль вдоль +Y. */
class Surface(val pose: Pose, val polygon: FloatArray) {
    val normal = pose.rotate(Vec3.UP)

    fun contains(x: Float, z: Float): Boolean {
        var inside = false
        var j = polygon.size - 2
        for (i in polygon.indices step 2) {
            val zi = polygon[i + 1]
            val zj = polygon[j + 1]
            if ((zi > z) != (zj > z) && x < (polygon[j] - polygon[i]) * (z - zi) / (zj - zi) + polygon[i]) inside = !inside
            j = i
        }
        return inside
    }
}

class Ball(var pos: Vec3, val radius: Float, val color: Int) {
    var vel = Vec3.ZERO
    var heldBy = -1
    internal val trail = ArrayDeque<Pair<Long, Vec3>>()
}

/** Мячи, которые отскакивают от настоящего пола и стола. */
class BallWorld {
    val balls = ArrayList<Ball>()
    var surfaces: List<Surface> = emptyList()

    /** Запасной пол, пока камера не нашла настоящий. */
    var fallbackFloor = -1.4f

    fun spawn(pos: Vec3, radius: Float, color: Int): Ball {
        if (balls.size >= MAX) balls.removeAt(0)
        return Ball(pos, radius, color).also { balls += it }
    }

    /** Берёт мяч рукой вплотную либо лучом издалека. */
    fun tryGrab(pointer: Int, hand: Vec3, ray: Ray): Ball? {
        val free = balls.filter { it.heldBy < 0 }
        val b = free.filter { distance(it.pos, hand) < it.radius + 0.05f }.minByOrNull { distance(it.pos, hand) }
            ?: free.filter {
                val to = it.pos - ray.origin
                val along = to dot ray.dir
                along > 0f && distance(it.pos, ray.at(along)) < it.radius + 0.02f + along * 0.03f
            }.minByOrNull { distance(it.pos, ray.origin) }
        b?.heldBy = pointer
        b?.trail?.clear()
        return b
    }

    fun hold(pointer: Int, target: Vec3, timeNs: Long, dt: Float) {
        for (b in balls) if (b.heldBy == pointer) {
            b.pos = lerp(b.pos, target, (dt * 16f).coerceAtMost(1f))
            b.vel = Vec3.ZERO
            b.trail.addLast(timeNs to b.pos)
            while (b.trail.size > 2 && timeNs - b.trail.first().first > 100_000_000L) b.trail.removeFirst()
        }
    }

    fun drop(pointer: Int) {
        for (b in balls) if (b.heldBy == pointer) {
            b.heldBy = -1
            if (b.trail.size >= 2) {
                val (t0, p0) = b.trail.first()
                val (t1, p1) = b.trail.last()
                val dt = (t1 - t0) * 1e-9f
                if (dt > 0.01f) b.vel = ((p1 - p0) * (1 / dt)).let { if (it.length > 9f) it.normalized() * 9f else it }
            }
        }
    }

    fun step(dt: Float) {
        val n = (dt / STEP).toInt().coerceIn(1, 8)
        repeat(n) { sub(dt / n) }
        balls.removeAll { it.pos.length > 40f }
    }

    private fun sub(dt: Float) {
        for (b in balls) {
            if (b.heldBy >= 0) continue
            b.vel = (b.vel - Vec3.UP * (9.8f * dt)) * (1 - 0.12f * dt)
            val from = b.pos
            b.pos = b.pos + b.vel * dt
            for (s in surfaces) collide(b, from, s)
            if (b.pos.y < fallbackFloor + b.radius) bounce(b, Vec3.UP, fallbackFloor + b.radius - b.pos.y)
        }
        for (i in balls.indices) for (j in i + 1 until balls.size) {
            val a = balls[i]
            val b = balls[j]
            val d = b.pos - a.pos
            val l = d.length
            val gap = a.radius + b.radius - l
            if (gap <= 0 || l < 1e-5f) continue
            val n = d * (1 / l)
            if (a.heldBy < 0) a.pos = a.pos - n * (gap / 2)
            if (b.heldBy < 0) b.pos = b.pos + n * (gap / 2)
            val rel = (b.vel - a.vel) dot n
            if (rel < 0) {
                if (a.heldBy < 0) a.vel = a.vel + n * (rel * 0.9f)
                if (b.heldBy < 0) b.vel = b.vel - n * (rel * 0.9f)
            }
        }
    }

    private fun collide(b: Ball, from: Vec3, s: Surface) {
        val inv = s.pose.inverse()
        val now = inv.transform(b.pos)
        val was = inv.transform(from)
        // Снизу мяч проходит насквозь: плоскость, найденная камерой, односторонняя.
        if (now.y >= b.radius || was.y < -0.02f || !s.contains(now.x, now.z)) return
        bounce(b, s.normal, b.radius - now.y)
    }

    private fun bounce(b: Ball, n: Vec3, push: Float) {
        b.pos = b.pos + n * push
        val vn = b.vel dot n
        if (vn >= 0) return
        val side = b.vel - n * vn
        val up = if (abs(vn) < 0.25f) 0f else -vn * 0.72f
        b.vel = side * 0.985f + n * up
        if (up == 0f && sqrt(side dot side) < 0.03f) b.vel = Vec3.ZERO
    }

    companion object {
        const val MAX = 14
        private const val STEP = 1f / 120f
    }
}
