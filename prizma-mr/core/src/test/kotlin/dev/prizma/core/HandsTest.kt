package dev.prizma.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Sample(val name: String, val hand: HandObservation, val k: Intrinsics)

object Samples {
    val all: List<Sample> = Samples::class.java.getResource("/hands.txt")!!.readText().lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val f = line.split(';')
            val w = f[3].toInt()
            val h = f[4].toInt()
            fun nums(s: String) = s.split(' ').map(String::toFloat).toFloatArray()
            val side = if (f[1] == "Left") Side.LEFT else Side.RIGHT
            Sample(f[0], HandObservation(side, f[2].toFloat(), nums(f[5]), nums(f[6])), Intrinsics(w * 0.72f, w * 0.72f, w / 2f, h / 2f, w, h))
        }

    operator fun get(name: String) = all.first { it.name == name }

    /** Та же кисть, сдвинутая в пространстве и снятая идеальной камерой, с заданным зазором щипка. */
    fun synthetic(center: Vec3, k: Intrinsics, side: Side = Side.RIGHT, gap: Float? = null, from: String = "vid838"): HandObservation {
        val src = this[from].hand
        val m = src.metric.copyOf()
        if (side != src.side) for (i in 0 until Joint.COUNT) m[i * 3] = -m[i * 3]
        if (gap != null) {
            val o = HandObservation(side, 1f, src.px, m)
            val palm = distance(o.m(Joint.WRIST), o.m(Joint.MIDDLE_MCP))
            val index = o.m(Joint.INDEX_TIP)
            val thumb = o.m(Joint.THUMB_TIP)
            val p = index + (thumb - index).normalized() * (gap * palm)
            m[Joint.THUMB_TIP * 3] = p.x; m[Joint.THUMB_TIP * 3 + 1] = p.y; m[Joint.THUMB_TIP * 3 + 2] = p.z
        }
        val px = FloatArray(Joint.COUNT * 2)
        for (i in 0 until Joint.COUNT) {
            val c = Vec3(m[i * 3] + center.x, -m[i * 3 + 1] + center.y, -m[i * 3 + 2] + center.z)
            px[i * 2] = k.projectU(c)
            px[i * 2 + 1] = k.projectV(c)
        }
        return HandObservation(side, 0.95f, px, m)
    }
}

class HandsTest {
    private val k = Intrinsics(480f, 480f, 320f, 240f, 640, 480)
    private val ms = 1_000_000L

    private fun shape(s: Sample) = HandShape(s.hand, assertNotNull(HandSolver.solve(s.hand, s.k)), s.k)

    @Test
    fun `место кисти восстанавливается точно на идеальной камере`() {
        for (z in listOf(0.25f, 0.4f, 0.7f)) {
            val c = Vec3(0.08f, -0.05f, -z)
            val o = Samples.synthetic(c, k)
            val j = assertNotNull(HandSolver.solve(o, k))
            val want = Vec3(o.m(8).x + c.x, -o.m(8).y + c.y, -o.m(8).z + c.z)
            assertTrue(distance(want, j[8]) < 0.002f, "z=$z: $want и ${j[8]}")
        }
    }

    @Test
    fun `на снимках расстояние правдоподобно и точки ложатся обратно на кисть`() {
        for (s in Samples.all) {
            val j = assertNotNull(HandSolver.solve(s.hand, s.k), s.name)
            assertTrue(-j[9].z in 0.12f..0.8f, "${s.name}: ${j[9]}")
            val err = (0 until 21).map { hypot(s.k.projectU(j[it]) - s.hand.px[it * 2], s.k.projectV(j[it]) - s.hand.px[it * 2 + 1]) }.average()
            assertTrue(err < s.k.width * 0.03, "${s.name}: ошибка $err пикс")
        }
    }

    @Test
    fun `кулак и открытая ладонь различаются на снимках`() {
        assertTrue(shape(Samples["fist"]).isFist)
        assertTrue(shape(Samples["thumb_up"]).isFist)
        for (n in listOf("pointing_up", "victory", "woman_hands", "vid838")) assertFalse(shape(Samples[n]).isFist, n)
        assertEquals(4, shape(Samples["vid838"]).openFingers)
    }

    @Test
    fun `на снимках без щипка щипок не срабатывает`() {
        for (s in Samples.all) {
            val t = HandTracker()
            repeat(6) { t.update(listOf(s.hand), Pose.IDENTITY, s.k, (it + 1) * 33 * ms) }
            val h = t.hands.first { it.active }
            assertFalse(h.pinching, s.name)
        }
    }

    @Test
    fun `кулак засчитывается не сразу, а щипком не считается`() {
        val t = HandTracker()
        val s = Samples["fist"]
        t.update(listOf(s.hand), Pose.IDENTITY, s.k, 33 * ms)
        assertFalse(t.right.fist)
        repeat(3) { t.update(listOf(s.hand), Pose.IDENTITY, s.k, (it + 2) * 33 * ms) }
        assertTrue(t.right.fist)
        assertFalse(t.right.pinching)
    }

    @Test
    fun `ладонь к лицу видна по снимку жеста победы`() {
        assertTrue(shape(Samples["victory"]).palmToFace > 0.6f)
        assertTrue(shape(Samples["pointing_up"]).palmToFace > 0.6f)
    }

    /** Та же кисть, повёрнутая к камере тыльной стороной. */
    private fun back(o: HandObservation, side: Side = o.side): HandObservation {
        val m = o.metric.copyOf()
        for (i in 0 until Joint.COUNT) { m[i * 3] = -m[i * 3]; m[i * 3 + 2] = -m[i * 3 + 2] }
        val px = FloatArray(Joint.COUNT * 2) { i -> val j = i / 2; if (i % 2 == 0) k.projectU(Vec3(m[j * 3], -m[j * 3 + 1], -m[j * 3 + 2] - 0.45f)) else k.projectV(Vec3(m[j * 3], -m[j * 3 + 1], -m[j * 3 + 2] - 0.45f)) }
        return HandObservation(side, o.score, px, m)
    }

    @Test
    fun `тыльная сторона не путается с ладонью, даже если модель перепутала руки`() {
        for (s in Samples.all) {
            val o = back(s.hand)
            val right = HandShape(o, assertNotNull(HandSolver.solve(o, k)), k)
            assertTrue(right.palmToFace < 0f, "${s.name}: ${right.palmToFace}")
        }
        // Согнутые пальцы выдают тыльную сторону и при неверной метке.
        for (name in listOf("fist", "victory", "woman_hands")) {
            val s = Samples[name]
            val o = back(s.hand, if (s.hand.side == Side.LEFT) Side.RIGHT else Side.LEFT)
            assertTrue(HandShape(o, assertNotNull(HandSolver.solve(o, k)), k).palmToFace < 0.35f, name)
        }
    }

    @Test
    fun `щипок включается и выключается с запасом, без дребезга`() {
        val t = HandTracker()
        val c = Vec3(0.05f, -0.05f, -0.4f)
        var now = 0L
        fun feed(gap: Float): Boolean {
            now += 33 * ms
            t.update(listOf(Samples.synthetic(c, k, gap = gap)), Pose.IDENTITY, k, now)
            return t.right.pinching
        }
        assertFalse(feed(0.9f))
        assertFalse(feed(0.4f))
        assertTrue(feed(0.2f))
        assertTrue(feed(0.4f), "между порогами щипок держится")
        assertFalse(feed(0.6f))
        assertFalse(feed(0.4f), "между порогами заново не включается")
    }

    @Test
    fun `короткая потеря руки щипок не обрывает, долгая обрывает`() {
        val t = HandTracker()
        t.update(listOf(Samples.synthetic(Vec3(0f, 0f, -0.4f), k, gap = 0.1f)), Pose.IDENTITY, k, 100 * ms)
        t.expire(300 * ms)
        assertTrue(t.right.pinching)
        t.expire(400 * ms)
        assertFalse(t.right.active)
        assertFalse(t.right.pinching)
    }

    @Test
    fun `скачок метки левая-правая не меняет руку`() {
        val t = HandTracker()
        val c = Vec3(0.1f, 0f, -0.4f)
        t.update(listOf(Samples.synthetic(c, k)), Pose.IDENTITY, k, 33 * ms)
        val o = Samples.synthetic(c, k)
        t.update(listOf(HandObservation(Side.LEFT, 0.9f, o.px, o.metric)), Pose.IDENTITY, k, 66 * ms)
        assertTrue(t.right.active)
        assertFalse(t.left.active)
    }

    @Test
    fun `две руки ведутся одновременно`() {
        val t = HandTracker()
        t.update(
            listOf(Samples.synthetic(Vec3(0.12f, 0f, -0.4f), k), Samples.synthetic(Vec3(-0.12f, 0f, -0.4f), k, Side.LEFT)),
            Pose.IDENTITY, k, 33 * ms,
        )
        assertTrue(t.left.active && t.right.active)
        assertTrue(t.left.palm.x < 0 && t.right.palm.x > 0)
    }

    @Test
    fun `луч накрывает всё окно, пока рука видна камере`() {
        // Окно в 1.35 м, вертикальный обзор камеры 41 градус: рука доступна примерно на ±20 градусов от взгляда.
        fun cursorY(handY: Float): Float {
            val t = HandTracker()
            val o = Samples.synthetic(Vec3(0.08f, handY, -0.42f), k)
            repeat(5) { t.update(listOf(o), Pose.IDENTITY, k, (it + 1) * 33 * ms) }
            val r = t.right.ray
            return r.at((-1.35f - r.origin.z) / r.dir.z).y
        }
        assertTrue(cursorY(-0.15f) < -0.22f, "низ окна: ${cursorY(-0.15f)}")
        assertTrue(cursorY(0.03f) > 0.22f, "верх окна: ${cursorY(0.03f)}")
    }

    @Test
    fun `рука следует за движением камеры в пространстве`() {
        val t = HandTracker()
        val cam = Pose(Quat.axisAngle(Vec3.UP, 90f.toRad()), Vec3(1f, 0f, 0f))
        t.update(listOf(Samples.synthetic(Vec3(0f, 0f, -0.5f), k)), cam, k, 33 * ms)
        assertTrue(abs(t.right.palm.x - 0.5f) < 0.06f, "${t.right.palm}")
    }

    @Test
    fun `слишком близкая и вывернутая кисть отбрасывается`() {
        assertNull(HandSolver.solve(Samples.synthetic(Vec3(0f, 0f, -3f), k), k))
    }
}
