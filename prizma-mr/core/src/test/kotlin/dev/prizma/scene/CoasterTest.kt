package dev.prizma.scene

import dev.prizma.core.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class CoasterTest {
    private val tracks = Coaster.Kind.entries.map { Coaster(it) }

    @Test fun `трасса гладкая и не бьёт пассажира`() {
        for (t in tracks) {
            assertTrue(t.length in 500f..700f, "${t.kind} ${t.length}")
            assertTrue(t.pos.minOf { it.y } > 2.4f, "${t.kind} задела землю")
            println("${t.kind}: ${t.length} м, перегрузка до ${t.force.max()}, скорость до ${t.pace.max() * 3.6f} км/ч, петля ${t.loop}")
            assertTrue(t.force.max() < 4.6f, "${t.kind} перегрузка ${t.force.max()}")
            var worst = 0f
            for (i in 0 until t.size) {
                val a = t.at(i * t.step); val b = t.at((i + 1) * t.step)
                assertTrue(abs(a.forward dot a.rotate(Vec3.UP)) < 1e-3f)
                worst = maxOf(worst, (a.rot.inverse() * b.rot).normalized().angle * 57.3f / (t.step / t.pace[i].coerceAtLeast(1f)))
            }
            println("  поворот до $worst °/с")
            assertTrue(worst < 260f, "${t.kind} вертит $worst")
        }
    }

    @Test fun `петля перевернула вагон, а ровный вагон не наклонился ни разу`() {
        val t = tracks[Coaster.Kind.CANYON.ordinal]
        assertTrue(t.loop.any { t.at(it * t.step).rotate(Vec3.UP).y < -0.9f })
        for (q in tracks) {
            var turn = 0f
            for (i in 0 until q.size) {
                val a = q.calm(i * q.step); val b = q.calm((i + 1) * q.step)
                assertEquals(1f, a.rotate(Vec3.UP).y, 1e-4f); assertEquals(0f, a.forward.y, 1e-4f)
                turn = maxOf(turn, (a.rot.inverse() * b.rot).normalized().angle * 57.3f / (q.step / q.pace[i].coerceAtLeast(1f)))
            }
            assertTrue(turn < 110f, "${q.kind} ровный вертит $turn")
        }
    }

    @Test fun `поездка начинается и кончается на станции`() {
        for (t in tracks) for (rate in listOf(1f, 0.65f)) {
            val r = Ride(t); assertTrue(r.step(0.1f).isEmpty())
            r.start(); var time = 0f; val seen = ArrayList<Ride.Event>()
            while (r.going && time < 200) { seen += r.step(1 / 60f, rate); time += 1 / 60f }
            println("${t.kind} x$rate: $time с, шаров ${r.balloons.size}")
            assertTrue(time in 35f..90f, "${t.kind} $time")
            assertEquals(1, seen.count { it == Ride.Event.TOP }); assertEquals(1, seen.count { it == Ride.Event.DROP }); assertEquals(Ride.Event.FINISH, seen.last())
            assertEquals(0f, r.s)
        }
    }

    @Test fun `шар лопается от взгляда, а не сам`() {
        for (t in tracks) {
            val r = Ride(t); assertTrue(r.balloons.size >= 15, "${t.kind} ${r.balloons.size}")
            r.start(); var time = 0f; var got = 0
            while (r.going && time < 200) {
                r.step(1 / 60f); time += 1 / 60f
                val eye = t.at(r.s).transform(Vec3(0f, 1.25f, 0f))
                // Человек смотрит на ближайший шар впереди.
                val b = r.balloons.filter { !it.popped && (it.at - eye).length < Ride.REACH }.minByOrNull { (it.at - eye).length } ?: continue
                if (r.aim(eye, (b.at - eye).normalized(), 1 / 60f) != null) got++
            }
            assertEquals(got, r.score); assertTrue(got >= r.balloons.size - 1, "${t.kind} $got из ${r.balloons.size}")
            val e = r.balloons.first().at + Vec3(0f, 0f, 10f)
            r.start(); assertEquals(0, r.score)
            assertEquals(null, r.aim(e, Vec3.UP, 1f)); assertEquals(null, r.aim(e, Vec3(0f, 0f, 1f), 1f, true))
            assertNotNull(r.aim(e, Vec3.FORWARD, 0.01f, true)); assertFalse(r.balloons.first().popped.not())
        }
    }

    @Test fun `на пути вагона ничего не стоит`() {
        for (t in tracks) {
            val s = CoasterShapes.scenery(t).vertices
            assertTrue(s.size / 10 in 2000..60000, "${t.kind} ${s.size / 10}")
            val rider = (0 until t.size).map { t.at(it * t.step).transform(Vec3(0f, 1.1f, 0f)) }
            for (i in s.indices step 10) { val v = Vec3(s[i], s[i + 1], s[i + 2]); assertTrue(rider.minOf { val d = it - v; d dot d } > 1.9f * 1.9f, "${t.kind} $v") }
            var points = 0
            for (m in CoasterShapes.rails(t, 1f) + CoasterShapes.rails(t, 3f)) { points += m.vertices.size / 10; assertTrue(m.vertices.all { it.isFinite() }) }
            println("${t.kind}: декорации ${s.size / 10}, рельсы $points вершин")
        }
        // Мачты петли и всё остальное железо не бьют пассажира: вокруг головы и плеч пусто.
        for (t in tracks) for (m in CoasterShapes.rails(t, 1f)) {
            val v = m.vertices
            val rider = (0 until t.size step 2).map { t.at(it * t.step).transform(Vec3(0f, 1.2f, 0f)) }
            for (i in v.indices step 10) { val p = Vec3(v[i], v[i + 1], v[i + 2]); assertTrue(rider.minOf { val d = it - p; d dot d } > 1.1f, "${t.kind} железо у головы $p") }
        }
        // Опоры не протыкают ветку, которая проходит ниже.
        for (t in tracks) for (m in CoasterShapes.rails(t, 1f)) {
            val v = m.vertices
            val feet = v.indices.step(10).filter { v[it + 1] < -0.2f }
            for (i in feet) {
                // Опора шестигранная: сначала шесть верхних вершин, потом шесть нижних.
                val head = v[i - 59]
                if (kotlin.math.hypot(v[i] - v[i - 60], v[i + 2] - v[i - 58]) > 0.05f) continue
                val under = t.pos.filter { kotlin.math.hypot(it.x - v[i], it.z - v[i + 2]) < 1.2f && it.y < head - 5f }
                assertTrue(under.isEmpty(), "${t.kind} опора ${v[i]} ${v[i + 2]} высотой $head задела $under")
            }
        }
    }
}
