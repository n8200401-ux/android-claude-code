package dev.prizma.scene

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HockeyTest {
    /** Игрок-проверка: всегда бьёт навстречу шайбе. */
    private fun play(level: Int, seconds: Int, human: Float): Hockey {
        val g = Hockey()
        val r = Random(level)
        var t = 0f
        while (t < seconds && g.winner < 0) {
            val p = g.puck
            if (p.z > 0) g.move(0, p.x + (r.nextFloat() - 0.5f) * 0.03f, if (g.mallets[0].z > p.z + 0.02f) p.z - 0.02f else p.z + 0.15f, 1 / 60f, human) else g.move(0, p.x * 0.5f, 0.34f, 1 / 60f, human)
            g.think(1 / 60f, level)
            g.step(1 / 60f)
            assertTrue(abs(p.x) <= Hockey.W / 2 && abs(p.z) <= Hockey.L / 2 + 0.1f, "шайба вылетела: ${p.x} ${p.z}")
            for (m in g.mallets) assertTrue(hypot(p.x - m.x, p.z - m.z) > (p.r + m.r) * 0.8f || g.pause > 0, "шайба внутри биты")
            t += 1 / 60f
        }
        return g
    }

    @Test
    fun `партия доигрывается до победы`() {
        val g = play(1, 600, 1.6f)
        assertTrue(g.winner >= 0, "счёт ${g.score.toList()} за десять минут")
        assertEquals(Hockey.GOALS, g.score.max())
    }

    @Test
    fun `сильный соперник забивает чаще слабого`() {
        fun share(level: Int): Float { val g = play(level, 400, 1.0f); return g.score[1].toFloat() / (g.score.sum()).coerceAtLeast(1) }
        val weak = share(0)
        val strong = share(2)
        println("слабый $weak сильный $strong")
        assertTrue(strong > weak, "слабый $weak, сильный $strong")
    }

    @Test
    fun `удар разгоняет шайбу от биты`() {
        val g = Hockey()
        g.puck.x = 0f; g.puck.z = 0.2f
        g.mallets[0].x = 0f; g.mallets[0].z = 0.32f
        g.mallets[1].x = 0.2f
        repeat(8) { g.move(0, 0f, 0.1f, 1 / 60f); g.step(1 / 60f) }
        assertTrue(g.puck.vz < -0.5f, "скорость ${g.puck.vz}")
    }

    @Test
    fun `бита не выходит за свою половину`() {
        val g = Hockey()
        repeat(60) { g.move(0, 9f, -9f, 1 / 60f); g.step(1 / 60f) }
        assertTrue(g.mallets[0].z >= g.mallets[0].r && g.mallets[0].x <= Hockey.W / 2)
    }
}
