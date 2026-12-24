package dev.prizma.scene

import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InvasionTest {
    private val head = Vec3(0f, 0f, 0f)

    /** Игрок поворачивает взгляд к ближайшей угрозе не быстрее [turn] радиан в секунду. */
    private fun play(seed: Int, seconds: Float, turn: Float): Invasion {
        val g = Invasion(seed)
        var look = Vec3.FORWARD
        val dt = 1 / 60f
        var t = 0f
        while (t < seconds && !g.over) {
            val out = ArrayList<Invasion.Event>()
            val goal = g.bolts.minByOrNull { distance(it.pos, head) }?.takeIf { distance(it.pos, head) < 1.2f }?.pos ?: g.drones.minByOrNull { -(it.pos.normalized() dot look) }?.pos
            if (goal != null) {
                val to = goal.normalized()
                val a = kotlin.math.acos((look dot to).coerceIn(-1f, 1f))
                if (a > 1e-3f) look = Quat.axisAngle((look cross to).normalized(), minOf(a, turn * dt)).rotate(look).normalized()
            }
            g.fire(0, Ray(head, look), false, out)
            g.step(dt, head, Vec3.FORWARD, out)
            for (d in g.drones) {
                assertTrue(d.pos.x.isFinite() && distance(d.pos, head) < 6f, "дрон улетел: ${d.pos}")
                assertTrue(distance(d.pos, head) > 0.35f, "дрон влетел в лицо")
            }
            t += dt
        }
        return g
    }

    @Test
    fun `внимательный игрок проходит дальше рассеянного`() {
        val good = (1..4).map { play(it, 240f, 3.5f) }
        val bad = (1..4).map { play(it, 240f, 0.25f) }
        println("ловкий: волны ${good.map { it.wave }} очки ${good.map { it.score }}; медленный: волны ${bad.map { it.wave }} очки ${bad.map { it.score }}")
        assertTrue(good.all { it.wave >= 5 }, "ловкий дошёл до волны ${good.map { it.wave }}")
        assertTrue(good.sumOf { it.score } > bad.sumOf { it.score } * 1.5)
    }

    @Test
    fun `кто не стреляет, проигрывает, но не мгновенно`() {
        val g = Invasion(2)
        var t = 0f
        val seen = HashSet<Invasion.Event>()
        while (!g.over && t < 200) { val out = ArrayList<Invasion.Event>(); g.step(1 / 60f, head, Vec3.FORWARD, out); seen += out; t += 1 / 60f }
        println("без стрельбы продержался $t с")
        assertTrue(g.over && t in 12f..120f, "$t")
        assertTrue(Invasion.Event.HURT in seen && Invasion.Event.OVER in seen)
        assertEquals(1, g.wave)
    }

    @Test
    fun `стрелка показывает на врага за спиной`() {
        val g = Invasion(1)
        assertNull(g.hidden(head, Quat.IDENTITY, 0.5f))
        g.drones += Invasion.Drone(Invasion.Kind.SCOUT, Vec3(2f, 0f, 0.1f), Vec3(2f, 0f, 0f))
        assertTrue(g.hidden(head, Quat.IDENTITY, 0.5f)!! > 1.4f)
        assertNull(g.hidden(head, Quat.axisAngle(Vec3.UP, -1.6f), 0.5f))
    }

    @Test
    fun `прицел прощает промах в пару градусов, но не больше`() {
        val g = Invasion(1)
        val d = Invasion.Drone(Invasion.Kind.SCOUT, Vec3(0f, 0f, -2f), Vec3.ZERO)
        g.drones += d
        fun at(deg: Double) = g.target(Ray(head, Vec3(kotlin.math.sin(Math.toRadians(deg)).toFloat(), 0f, -kotlin.math.cos(Math.toRadians(deg)).toFloat())))
        assertEquals(d, at(0.0)); assertEquals(d, at(4.5)); assertNull(at(9.0)); assertNull(at(180.0))
    }
}
