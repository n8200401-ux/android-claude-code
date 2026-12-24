package dev.prizma.core

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

fun assertNear(a: Vec3, b: Vec3, eps: Float = 1e-3f) = assertTrue(distance(a, b) < eps, "ожидалось $a, получено $b")

class MathTest {
    @Test
    fun `повороты и позы обратимы и совпадают с матрицей`() {
        val r = Random(7)
        repeat(200) {
            fun v() = Vec3(r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1)
            val p = Pose(Quat.axisAngle(v(), r.nextFloat() * 6), v())
            val q = Pose(Quat.axisAngle(v(), r.nextFloat() * 6), v())
            val x = v()
            assertNear(x, p.inverse().transform(p.transform(x)))
            assertNear(p.transform(q.transform(x)), (p * q).transform(x))
            val m = p.toMatrix()
            assertNear(p.transform(x), Vec3(m[0] * x.x + m[4] * x.y + m[8] * x.z + m[12], m[1] * x.x + m[5] * x.y + m[9] * x.z + m[13], m[2] * x.x + m[6] * x.y + m[10] * x.z + m[14]))
            val b = p.rot
            assertNear(b.rotate(x), Quat.fromBasis(b.rotate(Vec3.RIGHT), b.rotate(Vec3.UP), b.rotate(Vec3(0f, 0f, 1f))).rotate(x))
        }
    }

    @Test
    fun `окно смотрит на человека и не заваливается набок`() {
        val n = Vec3(0.4f, -0.3f, 0.8f).normalized()
        val q = Quat.facing(n)
        assertNear(n, q.rotate(Vec3(0f, 0f, 1f)))
        assertEquals(0f, q.rotate(Vec3.RIGHT).y, 1e-5f)
        assertTrue(q.rotate(Vec3.UP).y > 0)
    }

    @Test
    fun `фильтр убирает дрожь и почти не отстаёт от быстрой руки`() {
        val r = Random(3)
        val still = OneEuroVec3(1.3f, 14f)
        var jitterIn = 0f
        var jitterOut = 0f
        var t = 0L
        repeat(300) {
            t += 33_000_000
            val n = Vec3((r.nextFloat() - .5f) * 0.008f, 0f, 0f)
            val o = still.filter(n, t)
            if (it > 30) { jitterIn += n.x * n.x; jitterOut += o.x * o.x }
        }
        assertTrue(sqrt(jitterOut) < sqrt(jitterIn) * 0.55f, "дрожь ${sqrt(jitterOut / jitterIn)}")

        val fast = OneEuroVec3(1.3f, 14f)
        var lag = 0f
        t = 0
        repeat(60) {
            t += 33_000_000
            val x = it * 0.033f
            lag = x - fast.filter(Vec3(x, 0f, 0f), t).x
        }
        assertTrue(lag < 0.02f, "отставание на скорости 1 м/с: $lag м")
    }

    @Test
    fun `история гироскопа даёт поворот между снимком и показом`() {
        val h = ImuHistory()
        val w = 2f // рад/с
        for (i in 0..100) h.addRotation(i * 5_000_000L, Quat.axisAngle(Vec3.UP, i * 0.005f * w))
        h.setGyro(Vec3(0f, w, 0f))
        val d = h.delta(400_000_000L, 480_000_000L)
        assertEquals(0.08f * w, d.angle, 1e-3f)
        assertTrue(d.y > 0)
        // Прогноз на 20 мс вперёд последнего замера.
        assertEquals(0.12f * w, h.delta(400_000_000L, 520_000_000L).angle, 2e-3f)
        // Прогноз не улетает, если датчик замолчал.
        assertTrue(h.delta(400_000_000L, 5_000_000_000L).angle < 0.17f * w)
    }

    @Test
    fun `история гироскопа переживает переполнение буфера`() {
        val h = ImuHistory(16)
        for (i in 0..99) h.addRotation(i * 1000L, Quat.axisAngle(Vec3.UP, i * 0.01f))
        assertEquals(0.05f, h.delta(90_000, 95_000).angle, 2e-3f)
    }
}

class LensTest {
    private val screen = Screen(2400, 1080, 15.55f, 15.55f)

    @Test
    fun `у всех очков из списка правдоподобный обзор и сетка`() {
        for (v in Viewer.PRESETS) {
            val l = LensModel(v, screen)
            assertTrue(l.horizontalFovDeg in 60f..105f, "${v.id}: ${l.horizontalFovDeg}")
            val (w, h) = l.eyeTextureSize(1f, 2048)
            assertTrue(w in 600..2048 && h in 600..2048, "${v.id}: $w x $h")
            for (eye in 0..1) {
                val m = l.mesh(eye)
                assertEquals(41 * 41 * 9, m.size)
                for (i in m.indices step 9) {
                    assertTrue(m[i] in (if (eye == 0) -1.001f..0.001f else -0.001f..1.001f))
                    assertTrue(m[i + 1] in -1.001f..1.001f)
                }
            }
        }
    }

    @Test
    fun `центр линзы показывает центр взгляда, левый и правый глаз зеркальны`() {
        val v = Viewer.byId("cardboard1")
        val l = LensModel(v, screen)
        assertEquals(-l.leftEye.left, l.rightEye.right)
        // Точка экрана ровно напротив линзы: тангенс угла 0.
        val m = l.mesh(0, cols = 200, rows = 200)
        val lensX = -1f + (2400 / 15.55f / 2 - v.lensGapMm / 2) / (2400 / 15.55f / 2)
        val i = (m.indices step 9).minByOrNull { abs(m[it] - lensX) + abs(m[it + 1]) }!!
        val u = l.leftEye.left + m[i + 4] * (l.leftEye.right - l.leftEye.left)
        val w = l.leftEye.bottom + m[i + 5] * (l.leftEye.top - l.leftEye.bottom)
        assertEquals(0f, u, 0.01f)
        assertEquals(0f, w, 0.01f)
    }

    @Test
    fun `узкий экран не ломает расчёт`() {
        val l = LensModel(Viewer.byId("vrbox"), Screen(1280, 720, 13f, 13f), 3f)
        assertTrue(l.leftEye.left < -0.3f && l.leftEye.top > 0.3f)
    }
}

class BallsTest {
    private val square = floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f)

    @Test
    fun `мяч отскакивает от стола, успокаивается и лежит на нём`() {
        val w = BallWorld()
        w.surfaces = listOf(Surface(Pose(Quat.IDENTITY, Vec3(0f, -0.6f, -1f)), square))
        val b = w.spawn(Vec3(0.1f, 0.2f, -1f), 0.06f, 0)
        var top = -9f
        var bounced = false
        repeat(1200) {
            w.step(1 / 60f)
            if (b.vel.y > 0.5f) bounced = true
            if (bounced && it > 60) top = maxOf(top, b.pos.y)
        }
        assertTrue(bounced)
        assertEquals(-0.54f, b.pos.y, 0.01f)
        assertEquals(0f, b.vel.length, 0.05f)
    }

    @Test
    fun `мимо стола мяч падает на пол`() {
        val w = BallWorld()
        w.surfaces = listOf(Surface(Pose(Quat.IDENTITY, Vec3(0f, -0.6f, -1f)), square))
        val b = w.spawn(Vec3(0.8f, 0.2f, -1f), 0.06f, 0)
        repeat(900) { w.step(1 / 60f) }
        assertEquals(w.fallbackFloor + 0.06f, b.pos.y, 0.01f)
    }

    @Test
    fun `мяч отскакивает от стены`() {
        val w = BallWorld()
        val wall = Pose(Quat.axisAngle(Vec3.RIGHT, 90f.toRad()), Vec3(0f, 0f, -2f))
        assertNear(Vec3(0f, 0f, 1f), wall.rotate(Vec3.UP))
        w.surfaces = listOf(Surface(wall, FloatArray(8) { square[it] * 4 }))
        val b = w.spawn(Vec3(0f, 0f, -1f), 0.06f, 0)
        b.vel = Vec3(0f, 1.5f, -5f)
        repeat(30) { w.step(1 / 60f) }
        assertTrue(b.vel.z > 1f, "${b.vel}")
        assertTrue(b.pos.z > -1.95f)
    }

    @Test
    fun `бросок сохраняет скорость руки`() {
        val w = BallWorld()
        w.spawn(Vec3(0f, 0f, -0.5f), 0.05f, 0)
        val b = w.tryGrab(1, Vec3(0f, 0f, -0.48f), Ray(Vec3.ZERO, Vec3.FORWARD))!!
        var t = 0L
        repeat(30) {
            t += 16_000_000
            w.hold(1, Vec3(0f, 0f, -0.5f - it * 0.032f), t, 0.016f)
        }
        w.drop(1)
        assertEquals(-2f, b.vel.z, 0.35f)
        assertEquals(-1, b.heldBy)
    }

    @Test
    fun `столкновение мячей раздвигает их`() {
        val w = BallWorld()
        val a = w.spawn(Vec3(0f, 0f, 0f), 0.05f, 0)
        val b = w.spawn(Vec3(0.02f, 0f, 0f), 0.05f, 0)
        w.step(1 / 60f)
        assertTrue(distance(a.pos, b.pos) >= 0.095f)
        repeat(BallWorld.MAX + 3) { w.spawn(Vec3(sin(it.toFloat()), 1f, 0f), 0.05f, 0) }
        assertEquals(BallWorld.MAX, w.balls.size)
    }
}
