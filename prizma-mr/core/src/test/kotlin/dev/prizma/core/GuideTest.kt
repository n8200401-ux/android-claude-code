package dev.prizma.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuideTest {
    private val g = Guide()
    private fun look(downDeg: Float, yawDeg: Float = 0f) = Pose(Quat.axisAngle(Vec3.UP, (yawDeg * PI / 180).toFloat()) * Quat.axisAngle(Vec3.RIGHT, (-downDeg * PI / 180).toFloat()), Vec3.ZERO)
    private fun run(head: Pose, at: Vec3, seconds: Float = 1f): Guide.Way? { repeat((seconds * 60).toInt()) { g.step(head, at, 0.7f, 0.36f, 1 / 60f) }; return g.way }

    @Test
    fun `зовёт вниз к столу и замолкает, когда его увидели`() {
        val table = Vec3(0f, -0.42f, -0.6f)
        assertEquals(Guide.Way.DOWN, run(look(0f), table))
        assertEquals(-PI.toFloat() / 2, g.angle, 0.01f)
        assertNull(run(look(32f), table))
        assertNull(run(look(0f), table), "второй раз не пристаёт")
        g.reset()
        assertEquals(Guide.Way.DOWN, run(look(0f), table), "после «Ко мне» зовёт снова")
    }

    @Test
    fun `различает стороны и спину`() {
        assertEquals(Guide.Way.RIGHT, run(look(0f), Vec3(2f, 0f, -1f))); g.reset()
        assertEquals(Guide.Way.LEFT, run(look(0f), Vec3(-2f, 0.1f, 0.1f))); g.reset()
        assertEquals(Guide.Way.BACK, run(look(0f), Vec3(0.2f, 0f, 2f))); assertEquals(0f, g.angle); g.reset()
        assertEquals(Guide.Way.UP, run(look(0f), Vec3(0f, 2f, -1f))); g.reset()
        assertNull(run(look(0f), Vec3(0.1f, 0.1f, -1f)))
    }

    @Test
    fun `не мигает, если вещь мелькнула у края`() { assertNull(run(look(0f), Vec3(2f, 0f, -1f), 0.3f)) }
}
