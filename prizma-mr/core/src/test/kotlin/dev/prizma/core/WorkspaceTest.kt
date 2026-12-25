package dev.prizma.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI

class WorkspaceTest {
    private fun head(yaw: Float, at: Vec3 = Vec3.ZERO, pitch: Float = 0f) = Pose(Quat.axisAngle(Vec3.UP, yaw) * Quat.axisAngle(Vec3.RIGHT, pitch), at)

    /** Окно в [deg] градусах вправо от взгляда на расстоянии [d], лицом к человеку. */
    private fun spot(h: Pose, deg: Float, d: Float, y: Float = 0f, kind: String = "web", arg: String = "") : Workspace.Spot {
        val l = Layout.level(h)
        val dir = l.rot.rotate(Quat.axisAngle(Vec3.UP, -deg.toRad()).rotate(Vec3.FORWARD))
        return Workspace.Spot(kind, arg, Pose(Quat.facing(-dir), l.pos + dir * d + Vec3(0f, y, 0f)), 1.1f)
    }

    private fun angle(h: Pose, p: Vec3) = Layout.level(h).inverse().transform(p).let { kotlin.math.atan2(it.x, -it.z) * 180 / PI.toFloat() }

    @Test fun `окна встают так же вокруг нового места`() {
        val was = head(0.7f, Vec3(1f, 1.5f, 2f))
        val text = Workspace.save(was, listOf(spot(was, -30f, 1.2f, 0.1f, "web", "https://ya.ru/?a=1&b=2"), spot(was, 30f, 1.4f, -0.1f, "clock")))
        val now = head(-2.2f, Vec3(-3f, 1.1f, 0f), 0.5f)
        val back = Workspace.load(now, text)
        assertEquals(listOf("web", "clock"), back.map { it.kind })
        assertEquals("https://ya.ru/?a=1&b=2", back[0].arg)
        assertEquals(-30f, angle(now, back[0].pose.pos), 0.6f)
        assertEquals(30f, angle(now, back[1].pose.pos), 0.6f)
        assertEquals(0.1f, back[0].pose.pos.y - 1.1f, 0.01f)
        assertEquals(1.1f, back[0].width, 0.002f)
        for (s in back) assertTrue(s.pose.normal dot (now.pos - s.pose.pos).normalized() > 0.98f, "окно лицом к человеку")
    }

    @Test fun `взгляд в сторону при выходе ничего не портит`() {
        val was = head(0f)
        val windows = listOf(spot(was, 0f, 1.3f))
        for (yaw in listOf(1.5f, 3.1f, -2f)) {
            val back = Workspace.load(head(0f), Workspace.save(head(yaw, pitch = -1.2f), windows))
            assertEquals(0f, angle(head(0f), back[0].pose.pos), 0.5f)
        }
    }

    @Test fun `на телефоне прямо перед глазами последнее окно`() {
        val h = head(0.4f)
        val back = Workspace.load(head(0f), Workspace.save(h, listOf(spot(h, -50f, 1.2f), spot(h, 10f, 1.2f)), last = true))
        assertEquals(0f, angle(head(0f), back[1].pose.pos), 0.5f)
        assertEquals(-60f, angle(head(0f), back[0].pose.pos), 0.5f)
    }

    @Test fun `ушёл от окон, а они встали рядом`() {
        val was = head(0f)
        val s = spot(was, 0f, 1.3f)
        val back = Workspace.load(head(0f), Workspace.save(Pose(Quat.IDENTITY, Vec3(0f, 0f, 4f)), listOf(s)))
        assertTrue(distance(back[0].pose.pos, Vec3.ZERO) in 1f..1.6f)
    }

    @Test fun `телефон лежит на полу, а окна остаются на высоте глаз`() {
        val s = spot(head(0f, Vec3(0f, 1.6f, 0f)), 0f, 1.3f)
        val back = Workspace.load(head(0f, Vec3(0f, 1.6f, 0f)), Workspace.save(Pose(Quat.IDENTITY, Vec3.ZERO), listOf(s)))
        assertTrue(kotlin.math.abs(back[0].pose.pos.y - 1.6f) < 0.45f)
    }

    @Test fun `мусор не ломает загрузку`() {
        val h = head(0f)
        assertTrue(Workspace.load(h, "").isEmpty())
        assertTrue(Workspace.load(h, "web\t1 2 3\tx\n\t\t\nclock\ta b c d e f g h\t\nweb\t0 0 0 1000 0 0 0 10000\t\nweb\t0 0 -1000 1000 0 0 0 0\t").isEmpty())
        val far = Workspace.load(h, "clock\t0 0 -900000 90000 0 0 0 10000\t")
        assertEquals(5f, distance(far[0].pose.pos, h.pos), 0.01f)
        assertEquals(4f, far[0].width)
        assertEquals("", Workspace.save(h, emptyList()))
    }

    @Test fun `остаются самые новые окна, а адрес с переводом строки не рвёт запись`() {
        val h = head(0f)
        val text = Workspace.save(h, List(9) { spot(h, it * 10f - 40f, 1.2f, arg = "n$it\nx\ty") })
        val back = Workspace.load(h, text)
        assertEquals(Workspace.MAX, back.size)
        assertEquals("n8 x y", back.last().arg)
    }
}
