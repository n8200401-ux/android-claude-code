package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin

class SketchTest {
    private fun ring(s: Sketch, at: Vec3, r: Float, color: Int = 0xFFFF0000.toInt()) {
        for (i in 0..60) s.step(0, at + Vec3(cos(i * 0.1f) * r, sin(i * 0.1f) * r, 0f), color, 0.005f)
        s.step(0, null, color, 0.005f)
    }

    @Test fun `рисунок возвращается той же формы и встаёт перед человеком`() {
        val a = Sketch(); ring(a, Vec3(0f, 0f, -0.8f), 0.2f); ring(a, Vec3(0.1f, 0f, -0.8f), 0.1f, 0xFF00FF00.toInt())
        val text = a.save(Pose(Quat.IDENTITY, Vec3.ZERO))
        val head = Pose(Quat.axisAngle(Vec3.UP, 2f), Vec3(3f, 1f, -2f))
        val b = Sketch(); b.load(text, head)
        assertEquals(2, b.strokes.size)
        assertEquals(a.strokes.map { it.color }, b.strokes.map { it.color })
        assertEquals(0.005f, b.strokes[0].radius, 1e-5f)
        val p = a.strokes[0].points; val q = b.strokes[0].points
        assertEquals(p.size, q.size)
        for (i in 1 until p.size) assertEquals(distance(p[0], p[i]), distance(q[0], q[i]), 0.003f)
        // Правая сторона осталась правой, а рисунок впереди.
        val back = head.inverse()
        assertTrue(back.transform(q[0]).x > back.transform(q[30]).x)
        for (v in q) assertTrue(back.transform(v).z < -0.4f)
    }

    @Test fun `мусор пропускается, пустой рисунок пуст`() {
        val s = Sketch()
        assertEquals("", s.save(Pose.IDENTITY))
        s.load("1 2 3\nабв 1 2 3 4 5 6 7\n-1 500 0 0 0 10 0 0 20 0 0\n-1 500 0 0", Pose.IDENTITY)
        assertEquals(1, s.strokes.size)
        s.load("", Pose.IDENTITY)
        assertTrue(s.strokes.isEmpty())
    }
}
