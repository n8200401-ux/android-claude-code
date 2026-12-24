package dev.prizma.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReliefTest {
    private val k = Intrinsics(500f, 500f, 320f, 240f, 640, 480)

    @Test
    fun `стол получает своё расстояние, пустота остаётся вдали`() {
        // Камера смотрит вниз под 45 градусов на стол в 0,7 м ниже.
        val cam = Pose(Quat.axisAngle(Vec3.RIGHT, (-45f).toRad()), Vec3(0f, 0.7f, 0f))
        val table = Surface(Pose(Quat.IDENTITY, Vec3(0f, 0f, -0.7f)), floatArrayOf(-2f, -2f, 2f, -2f, 2f, 2f, -2f, 2f))
        val r = Relief()
        repeat(60) { r.update(cam, k, listOf(table), null, emptyList(), 0.05f) }
        val mid = r.inv[12 * 33 + 16]
        assertEquals(0.7f / 0.7071f, 1 / mid, 0.03f)
        assertTrue(r.inv[22 * 33 + 16] > mid && r.inv[2 * 33 + 16] < mid, "ближний край стола ближе")
        repeat(60) { r.update(cam, k, emptyList(), null, emptyList(), 0.05f) }
        assertEquals(Relief.FAR, 1 / r.inv[12 * 33 + 16], 0.02f)
    }

    @Test
    fun `рука поднимает рельеф только возле себя`() {
        val px = FloatArray(42) { if (it % 2 == 0) 320f + it else 240f }
        px[1] = 330f
        val r = Relief()
        repeat(30) { r.update(Pose.IDENTITY, k, emptyList(), { _, _ -> 1.5f }, listOf(HandCut(px, 0.4f)), 0.05f) }
        assertEquals(0.4f, 1 / r.inv[12 * 33 + 17], 0.03f)
        assertEquals(1.5f, 1 / r.inv[0], 0.05f)
    }
}
