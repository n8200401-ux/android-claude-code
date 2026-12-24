package dev.prizma.scene

import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToysTest {
    @Test
    fun `линия рисуется, дрожь на месте не копит точки, отмена убирает линию`() {
        val s = Sketch()
        repeat(50) { s.step(1, Vec3(0f, 0f, 0.0001f * it), 1, 0.004f) }
        assertEquals(1, s.strokes[0].points.size)
        repeat(50) { s.step(1, Vec3(it * 0.01f, 0f, 0f), 1, 0.004f) }
        s.step(1, null, 1, 0.004f)
        assertEquals(1, s.strokes.size)
        assertTrue(s.strokes[0].closed)
        s.step(2, Vec3.ZERO, 1, 0.004f); s.step(2, null, 1, 0.004f)
        assertEquals(1, s.strokes.size, "точка без движения не остаётся")
        s.undo()
        assertTrue(s.strokes.isEmpty())
    }

    @Test
    fun `сетка трубки замкнута и без сломанных чисел`() {
        val pts = List(40) { Vec3(kotlin.math.sin(it * 0.3f) * 0.1f, it * 0.01f, kotlin.math.cos(it * 0.5f) * 0.1f) }
        val (v, i) = Sketch.tube(pts, 0.005f)
        assertTrue(v.all { it.isFinite() })
        assertTrue(i.all { it >= 0 && it < v.size / 6 })
        // У замкнутой сетки каждое ребро встречается ровно дважды.
        val edges = HashMap<Pair<Int, Int>, Int>()
        for (t in i.indices step 3) for (e in 0..2) {
            val a = i[t + e].toInt()
            val b = i[t + (e + 1) % 3].toInt()
            edges.merge(minOf(a, b) to maxOf(a, b), 1) { x, y -> x + y }
        }
        assertTrue(edges.values.all { it == 2 })
        assertTrue(Sketch.tube(listOf(Vec3.ZERO, Vec3.UP), 0.01f).first.all { it.isFinite() }, "вертикальная линия")
    }

    @Test
    fun `рулетка меряет двумя касаниями и протягиванием`() {
        val r = Ruler()
        r.step(Vec3.ZERO, true); r.step(Vec3.ZERO, false)
        r.step(Vec3(0.5f, 0f, 0f), false)
        assertEquals(0.5f, assertNotNull(r.current).length)
        r.step(Vec3(1.2f, 0f, 0f), true)
        assertEquals(1.2f, r.segments.single().length)
        r.step(Vec3(1.2f, 0f, 0f), false)
        assertNull(r.current)
        r.step(Vec3.ZERO, true); r.step(Vec3(0f, 0.8f, 0f), true); r.step(Vec3(0f, 0.8f, 0f), false)
        assertEquals(2, r.segments.size)
        r.undo(); r.undo()
        assertTrue(r.segments.isEmpty())
        assertEquals("12,3 см", Ruler.format(0.123f))
        assertEquals("1,20 м", Ruler.format(1.2f))
    }

    @Test
    fun `шарики лопаются пальцем и лучом, раунд заканчивается`() {
        val g = Balloons(Random(2))
        g.start()
        var pops = 0
        var t = 0f
        while (g.running && t < 70f) {
            t += 0.033f
            val live = g.balloons.filter { it.popped < 0 }
            val p = live.firstOrNull()?.let { b ->
                if ((t * 30).toInt() % 20 == 0) ScenePointer(1, Ray(Vec3.ZERO, b.pos.normalized()), true)
                else if (b.pos.length < 0.7f && (t * 30).toInt() % 33 == 0) ScenePointer(1, Ray(Vec3.ZERO, Vec3.UP), false, tip = b.pos)
                else ScenePointer(1, Ray(Vec3.ZERO, Vec3.UP), false)
            }
            pops += g.step(0.033f, Vec3.ZERO, Vec3.FORWARD, listOfNotNull(p))
        }
        assertFalse(g.running)
        assertTrue(pops > 30, "$pops")
        assertTrue(g.score >= pops, "счёт ${g.score}")
        assertEquals(60f, t, 0.5f)
    }

    @Test
    fun `гол засчитывается только сверху вниз и один раз`() {
        val h = Hoop(Vec3(0f, 1f, -2f), 0.2f)
        fun fly(vararg y: Float, x: Float = 0f) = y.count { h.check("мяч", Vec3(x, it, -2f), false) }
        assertEquals(1, fly(1.3f, 1.1f, 0.95f, 0.8f, 0.5f))
        assertEquals(0, fly(0.5f, 0.9f, 1.05f, 1.2f, x = 0.6f))
        assertEquals(0, fly(0.9f, 0.7f))
        assertEquals(1, h.score)
    }

    @Test
    fun `планеты идут по порядку и помещаются в модель`() {
        val o = Planet.ALL.map { it.orbit }
        assertEquals(o.sorted(), o)
        assertEquals(1f, o.last(), 1e-3f)
        for ((a, b) in Planet.ALL.zipWithNext()) assertTrue(b.orbit - a.orbit > a.size + b.size, "${a.name} и ${b.name} не задевают друг друга")
        val e = Planet.ALL[2]
        assertTrue(distance(e.position(0f), e.position(365.26f)) < 1e-3f)
        assertTrue(distance(e.position(0f), e.position(182.6f)) > 1.9f * e.orbit)
    }
}
