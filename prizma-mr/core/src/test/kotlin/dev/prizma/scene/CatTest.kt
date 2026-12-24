package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatTest {
    private val me = Vec3(0f, 0f, 0f)
    private val table = Surface(Pose(Quat.IDENTITY, Vec3(0.9f, -0.7f, -1.4f)), floatArrayOf(-0.6f, -0.4f, 0.6f, -0.4f, 0.6f, 0.4f, -0.6f, 0.4f))
    private val cat = Cat(3).apply { floor = -1.4f; surfaces = listOf(table); place(Vec3(0f, 0f, -1.3f), 0f) }
    private val seen = HashMap<Cat.Event, Int>()

    private fun run(seconds: Float, check: () -> Unit = {}) = repeat((seconds * 60).toInt()) { for (e in cat.step(1 / 60f, me)) seen.merge(e, 1, Int::plus); check() }

    @Test
    fun `живёт сам и не проваливается`() {
        val acts = HashSet<Cat.Act>()
        var onTable = false
        var last = cat.pos
        run(600f) {
            acts += cat.act
            if (cat.on != null) onTable = true
            assertTrue(cat.pos.y > -1.41f && cat.pos.y < -0.2f, "${cat.pos}")
            assertTrue(distance(cat.pos, last) < 0.12f, "скачок ${distance(cat.pos, last)} при ${cat.act}"); last = cat.pos
            assertTrue(hypot(cat.pos.x, cat.pos.z) < 4.5f, "ушёл в ${cat.pos}")
            for (b in cat.bones) {
                assertEquals(Cat.UP, distance(b[0], b[1]), 0.004f); assertEquals(Cat.LOW, distance(b[1], b[2]), 0.004f)
            }
        }
        assertTrue(acts.containsAll(listOf(Cat.Act.WALK, Cat.Act.SIT, Cat.Act.WASH, Cat.Act.JUMP)), "$acts")
        assertTrue(onTable, "ни разу не запрыгнул на стол")
    }

    @Test
    fun `ловит точку на полу и на столе`() {
        cat.dot = Vec3(-1f, -1.4f, -1.8f); run(5f)
        assertTrue(seen.getOrDefault(Cat.Event.POUNCE, 0) > 1, "$seen")
        assertTrue(hypot(cat.pos.x + 1f, cat.pos.z + 1.8f) < 0.3f, "${cat.pos}")
        seen.clear(); cat.dot = Vec3(0.9f, -0.7f, -1.4f); run(9f)
        assertNotNull(cat.on, "на столе, а не под ним"); assertEquals(-0.7f, cat.pos.y, 0.01f)
        assertTrue(seen.getOrDefault(Cat.Event.POUNCE, 0) > 0)
        cat.dot = Vec3(0.2f, -1.4f, -0.8f); run(6f)
        assertNull(cat.on); assertEquals(-1.4f, cat.pos.y, 0.02f)
    }

    @Test
    fun `ест из миски, пока не наестся`() {
        cat.food = 0.2f; cat.bowl = Vec3(-0.5f, -1.4f, -1.1f); cat.eat(); run(16f)
        assertTrue(cat.food > 0.95f, "${cat.food}"); assertNull(cat.bowl); assertTrue(seen[Cat.Event.MUNCH]!! > 5)
    }

    @Test
    fun `прыжок не сбивает с цели`() {
        cat.place(Vec3(0.9f, -0.7f, -1.4f), 0f); assertNotNull(cat.on)
        cat.food = 0.3f; cat.bowl = Vec3(-0.4f, -1.4f, -1.2f); cat.eat(); run(14f)
        assertTrue(cat.food > 0.6f, "спрыгнул и поел: ${cat.food}")
        cat.place(Vec3(0.9f, -0.7f, -1.4f), 0f); cat.call(me); run(7f)
        assertNull(cat.on); assertEquals(0.8f, hypot(cat.pos.x, cat.pos.z), 0.3f)
        cat.place(Vec3(0.9f, -0.7f, -1.4f), 0f); val b = cat.near(Vec3(1f, 0f, 0f), 0.4f); assertEquals(-0.7f, b.y, 0.01f)
    }

    @Test
    fun `приносит мячик к ногам`() {
        cat.ball = Vec3(-1.6f, -1.37f, -2.4f); cat.fetch()
        run(25f) { if (cat.carrying) cat.ball = cat.head.transform(Vec3(0f, -0.03f, -0.09f)) }
        assertEquals(1, seen[Cat.Event.GAVE]); assertTrue(hypot(cat.ball!!.x, cat.ball!!.z) < 1.2f, "${cat.ball}")
    }

    @Test
    fun `мурлычет, когда гладят, и приходит на зов`() {
        val joy = cat.joy
        repeat(180) { cat.pet(); cat.step(1 / 60f, me).forEach { seen.merge(it, 1, Int::plus) } }
        assertEquals(Cat.Act.PET, cat.act); assertTrue(cat.joy > joy); assertTrue(cat.eyes < 0.3f, "жмурится"); assertEquals(1, seen[Cat.Event.PURR])
        cat.place(Vec3(1.5f, 0f, -2.5f), 0f); cat.call(me); run(6f)
        assertEquals(0.8f, hypot(cat.pos.x, cat.pos.z), 0.25f); assertEquals(Cat.Act.SIT, cat.act)
        assertNotNull(cat.touched(me, (cat.body.pos - me).normalized())); assertNull(cat.touched(me, Vec3.UP))
    }

    @Test
    fun `ложится спать даже посреди игры`() {
        cat.dot = Vec3(-1f, -1.4f, -1.8f); run(5f); while (cat.pounce < 0.3f) run(0.02f)
        cat.dot = null; cat.sleep(); run(3f)
        assertEquals(Cat.Act.SLEEP, cat.act); assertTrue(cat.body.pos.y - cat.pos.y < 0.1f, "лёг: ${cat.body.pos.y - cat.pos.y}")
    }

    @Test
    fun `после долгой разлуки голодный, но не до слёз`() {
        cat.away(200f)
        assertTrue(cat.food in 0.05f..0.2f && cat.joy in 0.1f..0.2f); assertEquals(1f, cat.energy)
        cat.energy = 0.1f; run(15f); assertEquals(Cat.Act.SLEEP, cat.act); assertTrue(cat.eyes < 0.05f)
    }

    @Test
    fun `голова смотрит на человека, лапы на полу`() {
        run(2f)
        val f = cat.head.rotate(Vec3(0f, 0f, -1f))
        assertTrue((f dot (me - cat.head.pos).normalized()) > 0.5f, "$f")
        assertTrue(cat.bones.all { it[2].y < -1.4f + 0.05f && it[2].y > -1.4f - 0.01f }, cat.bones.joinToString { "${it[2]}" })
    }

    @Test
    fun `туловище освещается снаружи`() {
        val v = CatShapes.body(Coat.GINGER).vertices
        var out = 0; var all = 0
        for (i in v.indices step 10) { if (hypot(v[i], v[i + 1]) < 0.03f) continue; all++; if (v[i] * v[i + 3] + v[i + 1] * v[i + 4] > 0) out++ }
        assertTrue(out > all * 0.97f, "$out из $all")
    }

    @Test
    fun `сетки всех окрасов собираются`() {
        for (c in Coat.entries) for (m in listOf(CatShapes.body(c), CatShapes.head(c), CatShapes.eye(c), CatShapes.limb(c.base, c.sock), CatShapes.thigh(c.base), CatShapes.paw(c.sock))) {
            val v = m.vertices
            assertTrue(v.isNotEmpty() && v.all { it.isFinite() })
            assertTrue(m.indices.isNotEmpty() && abs(v[0]) < 2f)
        }
    }
}
