package dev.prizma.scene

import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.random.Random

class FishKind(val name: String, val length: Float, val speed: Float, val shoal: Boolean, val top: Int, val belly: Int, val tall: Float)

/** Одна рыба. Направление и изгиб хвоста считаются из её движения. */
class Fish(val kind: FishKind, var pos: Vec3, seed: Float) {
    var vel = Vec3(0.1f, 0f, 0f)
    var beat = seed * 6.28f
    /** Насколько круто поворачивает: туда же изгибается тело. */
    var bend = 0f
    val phase = seed
    var hungry = 1f
}

class Crumb(var pos: Vec3) { var left = 14f }

/**
 * Рыбы, которые плавают по комнате: держатся стаей, не врезаются, сторонятся резких рук, плывут на корм
 * и обходят голову человека. [center] и [half] ограничивают воду.
 */
class Shoal(var center: Vec3, var half: Vec3 = Vec3(1.7f, 0.75f, 1.7f), seed: Int = 3) {
    val fish = ArrayList<Fish>()
    val crumbs = ArrayList<Crumb>()
    var eaten = 0; private set
    private val rnd = Random(seed)

    private fun spot() = center + Vec3((rnd.nextFloat() * 2 - 1) * half.x * 0.8f, (rnd.nextFloat() * 2 - 1) * half.y * 0.8f, (rnd.nextFloat() * 2 - 1) * half.z * 0.8f)

    fun add(kind: FishKind, count: Int) {
        val at = spot()
        repeat(count) {
            val f = Fish(kind, if (kind.shoal) at + Vec3(rnd.nextFloat() - 0.5f, (rnd.nextFloat() - 0.5f) * 0.4f, rnd.nextFloat() - 0.5f) * 0.5f else spot(), rnd.nextFloat())
            f.vel = Vec3(rnd.nextFloat() - 0.5f, 0f, rnd.nextFloat() - 0.5f).normalized() * kind.speed
            fish += f
        }
    }

    fun feed(at: Vec3) { repeat(5) { crumbs += Crumb(at + Vec3(rnd.nextFloat() - 0.5f, rnd.nextFloat() * 0.5f, rnd.nextFloat() - 0.5f) * 0.12f) }; while (crumbs.size > 60) crumbs.removeAt(0) }

    /** [scare]: точки, которых рыбы сторонятся, вместе с радиусом. [lure]: куда плыть из любопытства. */
    fun step(dt: Float, time: Float, scare: List<Pair<Vec3, Float>>, lure: Vec3?) {
        for (c in crumbs) { c.left -= dt; if (c.pos.y > center.y - half.y) c.pos -= Vec3(0f, 0.05f * dt, 0f) }
        crumbs.removeAll { it.left <= 0 }
        for (f in fish) {
            val k = f.kind
            var push = Vec3.ZERO
            var mates = 0
            var middle = Vec3.ZERO
            var heading = Vec3.ZERO
            for (o in fish) {
                if (o === f) continue
                val d = f.pos - o.pos
                val r = d.length
                val room = (k.length + o.kind.length) * 0.9f
                if (r < room && r > 1e-4f) push += d * ((room - r) / (room * r) * 2.4f)
                if (k.shoal && o.kind === k && r < 0.7f) { mates++; middle += o.pos; heading += o.vel }
            }
            if (mates > 0) { push += (middle * (1f / mates) - f.pos) * 0.9f; push += (heading * (1f / mates) - f.vel) * 1.4f }
            // Своё настроение: плавные блуждания, у каждой рыбы свои.
            val p = f.phase * 40
            push += Vec3(sin(time * 0.5f + p) + sin(time * 0.23f + p * 2), 0.35f * sin(time * 0.37f + p * 3), sin(time * 0.43f + p * 1.7f) + sin(time * 0.19f + p)) * 0.10f
            // Мягкие стены.
            val l = f.pos - center
            push += Vec3(wall(l.x, half.x), wall(l.y, half.y), wall(l.z, half.z)) * 1.6f
            val food = crumbs.minByOrNull { distance(it.pos, f.pos) }
            var fast = 1f
            if (food != null && distance(food.pos, f.pos) < 1.6f) {
                val d = food.pos - f.pos
                push += d.normalized() * (1.3f * f.hungry)
                fast = 1.7f
                if (d.length < k.length * 0.55f + 0.02f) { crumbs.remove(food); eaten++; f.hungry = 0.35f }
            } else if (lure != null && distance(lure, f.pos) < 1.4f) push += (lure - f.pos) * 0.35f
            f.hungry = (f.hungry + dt * 0.1f).coerceAtMost(1f)
            for ((at, r) in scare) {
                val d = f.pos - at
                if (d.length < r) { push += d.normalized() * ((1 - d.length / r) * 6f); fast = 2.2f }
            }
            val old = f.vel
            var v = f.vel + push * dt
            // Рыбы почти не плавают вертикально.
            v = Vec3(v.x, v.y * (1 - 1.2f * dt), v.z)
            val want = k.speed * fast
            val s = v.length.coerceAtLeast(1e-4f)
            v = v * (lerp(s, want, (dt * 2.5f).coerceAtMost(1f)) / s)
            f.vel = v
            f.pos += v * dt
            val turn = (old.z * v.x - old.x * v.z) / (old.length * v.length).coerceAtLeast(1e-5f) / dt.coerceAtLeast(1e-3f)
            f.bend = lerp(f.bend, (turn * 0.25f).coerceIn(-0.7f, 0.7f), (dt * 5f).coerceAtMost(1f))
            f.beat += dt * (4f + 9f * v.length / k.length * 0.35f)
        }
    }

    private fun wall(x: Float, h: Float): Float { val over = abs(x) - h * 0.75f; return if (over <= 0) 0f else -kotlin.math.sign(x) * over / (h * 0.25f) }

    companion object {
        val KINDS = listOf(
            FishKind("Клоун", 0.085f, 0.13f, false, 0xFFF7762B.toInt(), 0xFFFFFFFF.toInt(), 0.52f),
            FishKind("Хирург", 0.12f, 0.17f, false, 0xFF2C62E8.toInt(), 0xFF142052.toInt(), 0.62f),
            FishKind("Неон", 0.045f, 0.22f, true, 0xFF35C9F2.toInt(), 0xFFF0465A.toInt(), 0.34f),
            FishKind("Скалярия", 0.13f, 0.10f, false, 0xFFF2E7C4.toInt(), 0xFF3A3A44.toInt(), 0.95f),
            FishKind("Золотая", 0.10f, 0.14f, true, 0xFFFFA928.toInt(), 0xFFFFE08A.toInt(), 0.50f),
        )

        fun yaw(v: Vec3) = atan2(-v.x, -v.z)
    }
}
