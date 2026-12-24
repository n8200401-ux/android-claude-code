package dev.prizma.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InteractionTest {
    private val head = Pose.IDENTITY
    private val panel = Panel(1, Layout.inFront(head, 0f, 1.35f, 0f), 1.2f, 1200, 750)
    private val ui = Interaction()
    private var now = 0L
    private val hand = Vec3(0.1f, -0.1f, -0.4f)

    private fun towards(local: Vec3, from: Vec3 = hand, p: Panel = panel) = Ray(from, (p.pose.transform(local) - from).normalized())

    private fun step(vararg i: PointerInput, panels: List<Panel> = listOf(panel), h: Pose = head): List<UiEvent> {
        now += 16_000_000
        return ui.step(h, i.toList(), panels, now)
    }

    private fun at(x: Float, y: Float, press: Boolean = false, strength: Float = if (press) 1f else 0f) =
        PointerInput(1, towards(Vec3(x, y, 0f)), press, strength)

    private fun settle(vararg i: PointerInput, n: Int = 60) = repeat(n) { step(*i) }

    @Test
    fun `наведение и нажатие попадают в нужный пиксель`() {
        val h = step(at(0.3f, 0.1f)).filterIsInstance<UiEvent.Hover>().single()
        assertEquals(900f, h.x, 1f)
        assertEquals(275f, h.y, 1f)
        val d = step(at(0.3f, 0.1f, true)).filterIsInstance<UiEvent.Down>().single()
        assertEquals(900f, d.x, 1f)
        val u = step(at(0.3f, 0.1f)).filterIsInstance<UiEvent.Up>().single()
        assertEquals(900f, u.x, 1f)
    }

    @Test
    fun `курсор, съехавший во время щипка, не сбивает нажатие`() {
        repeat(10) { step(at(0f, 0f, strength = 0.2f)) }
        // Пальцы смыкаются, и луч за 5 кадров уезжает на 8 см.
        for (n in 1..5) step(at(0f, -0.016f * n, strength = 0.55f + n * 0.08f))
        val d = step(at(0f, -0.08f, true)).filterIsInstance<UiEvent.Down>().single()
        assertEquals(375f, d.y, 2f)
    }

    @Test
    fun `дрожь во время удержания не превращается в прокрутку`() {
        step(at(0f, 0f))
        step(at(0f, 0f, true))
        val ev = (0 until 20).flatMap { step(at(0.01f * (it % 2), 0f, true)) }
        assertTrue(ev.none { it is UiEvent.Move })
        val up = step(at(0.01f, 0f)).filterIsInstance<UiEvent.Up>().single()
        assertEquals(600f, up.x, 0.5f)
    }

    @Test
    fun `прокрутка идёт плавно, без скачка в начале`() {
        step(at(0f, 0f))
        step(at(0f, 0f, true))
        var last = 375f
        for (n in 1..30) for (m in step(at(0f, 0.01f * n, true)).filterIsInstance<UiEvent.Move>()) {
            assertTrue(abs(m.y - last) < 12f, "скачок ${m.y - last}")
            last = m.y
        }
        assertTrue(last < 250f)
        val up = step(at(0f, 0.3f)).filterIsInstance<UiEvent.Up>().single()
        assertEquals(last, up.y, 1f)
    }

    @Test
    fun `окно за белую полосу переносится и остаётся лицом к человеку`() {
        step(at(0f, panel.barY))
        val before = panel.pose
        assertTrue(step(at(0f, panel.barY, true)).any { it is UiEvent.Grabbed })
        repeat(10) { step(PointerInput(1, towards(Vec3(0f, before.pos.y - 1f, 0f)).let { r -> r }, true, 1f, anchor = hand)) }
        val dir = Quat.axisAngle(Vec3.UP, 50f.toRad()).rotate(Vec3.FORWARD)
        settle(PointerInput(1, Ray(hand, dir), true, 1f, anchor = hand), n = 120)
        assertTrue(panel.pose.pos.x < -0.5f, "${panel.pose.pos}")
        val toHead = (head.pos - panel.pose.pos).normalized()
        assertTrue(angleBetween(panel.pose.normal, toHead) < 0.03f)
        assertEquals(0f, panel.pose.right.y, 1e-3f)
        assertTrue(step(PointerInput(1, Ray(hand, dir), false)).any { it is UiEvent.Released })
    }

    @Test
    fun `в момент захвата окно не прыгает`() {
        val before = panel.pose.pos
        step(at(0.1f, panel.barY))
        val r = at(0.1f, panel.barY, true)
        settle(r, n = 30)
        assertTrue(distance(before, panel.pose.pos) < 0.02f, "${panel.pose.pos}")
    }

    @Test
    fun `кулаком окно берётся за любое место, а рука к себе приближает его`() {
        fun fist(anchor: Vec3, on: Boolean) = PointerInput(1, towards(Vec3(0.2f, 0.1f, 0f)), false, 0f, on, anchor)
        step(fist(hand, false))
        assertTrue(step(fist(hand, true)).any { it is UiEvent.Grabbed && it.byFist })
        settle(fist(hand, true), n = 30)
        val d0 = panel.pose.pos.length
        settle(fist(hand * 0.7f, true), n = 90)
        assertTrue(panel.pose.pos.length < d0 * 0.7f, "$d0 -> ${panel.pose.pos.length}")
        assertTrue(step(fist(hand * 0.7f, false)).any { it is UiEvent.Released })
    }

    @Test
    fun `если отойти, окно остаётся в комнате`() {
        val before = panel.pose
        val away = Pose(Quat.IDENTITY, Vec3(0f, 0f, 2f))
        repeat(60) { step(h = away) }
        assertNear(before.pos, panel.pose.pos)
        assertTrue(panel.handleScale > 2f)
    }

    @Test
    fun `за угол окно растягивается, противоположный угол на месте`() {
        val (hw, hh) = panel.width / 2 to panel.height / 2
        val fixed = panel.pose.transform(Vec3(-hw, hh, 0f))
        val out = 0.02f
        val start = panel.pose
        fun ray(k: Float) = Ray(hand, (start.transform(Vec3(-hw + 2 * hw * k + out, hh - 2 * hh * k - out, 0f)) - hand).normalized())
        step(PointerInput(1, ray(1f), false))
        assertEquals(Region.CORNER_BR, ui.cursor(1)?.region)
        step(PointerInput(1, ray(1f), true, 1f))
        settle(PointerInput(1, ray(1.5f), true, 1f), n = 90)
        assertEquals(1.8f, panel.width, 0.03f)
        assertNear(fixed, panel.pose.transform(Vec3(-panel.width / 2, panel.height / 2, 0f)), 0.01f)
        settle(PointerInput(1, ray(9f), true, 1f), n = 90)
        assertTrue(panel.width <= panel.maxWidth + 0.01f)
    }

    @Test
    fun `двумя руками окно растягивается`() {
        fun two(span: Float, on: Boolean) = arrayOf(
            PointerInput(1, towards(Vec3(0.3f, 0f, 0f)), false, 0f, on, Vec3(span / 2, -0.1f, -0.4f)),
            PointerInput(2, towards(Vec3(-0.3f, 0f, 0f)), false, 0f, on, Vec3(-span / 2, -0.1f, -0.4f)),
        )
        step(*two(0.3f, false))
        step(*two(0.3f, true))
        settle(*two(0.45f, true), n = 90)
        assertEquals(1.8f, panel.width, 0.03f)
        step(*two(0.45f, false))
        assertFalse(ui.busy(1) || ui.busy(2))
    }

    @Test
    fun `вблизи палец нажимает касанием, но только подойдя спереди`() {
        fun tip(z: Float) = PointerInput(1, towards(Vec3.ZERO), false, tip = panel.pose.transform(Vec3(0.2f, 0.05f, z)))
        assertTrue(step(tip(0.06f)).none { it is UiEvent.Down })
        assertTrue(assertNotNull(ui.cursor(1)).near)
        assertTrue(step(tip(0.01f)).none { it is UiEvent.Down })
        val d = step(tip(-0.01f)).filterIsInstance<UiEvent.Down>().single()
        assertEquals(800f, d.x, 1f)
        assertTrue(step(tip(0.01f)).none { it is UiEvent.Up }, "дрожь у поверхности не отпускает")
        assertTrue(step(tip(0.04f)).any { it is UiEvent.Up })
        // Палец появился уже за стеклом.
        repeat(3) { step() }
        assertTrue(step(tip(-0.03f)).none { it is UiEvent.Down })
    }

    @Test
    fun `потеря руки отменяет нажатие`() {
        step(at(0f, 0f))
        step(at(0f, 0f, true))
        val ev = step()
        assertTrue(ev.any { it is UiEvent.Cancel } && ev.any { it is UiEvent.HoverExit })
        assertNull(ui.cursor(1))
    }

    @Test
    fun `крестик закрывает, за обратную сторону нажать нельзя`() {
        step(at(panel.closeX, panel.barY))
        assertEquals(Region.CLOSE, panel.hover)
        assertTrue(step(at(panel.closeX, panel.barY, true)).any { it is UiEvent.Close })
        val behind = Ray(Vec3(0f, 0f, -3f), Vec3(0f, 0f, 1f))
        step()
        assertTrue(step(PointerInput(1, behind, true, 1f)).isEmpty())
    }

    @Test
    fun `ближнее окно закрывает дальнее`() {
        val front = Panel(2, Layout.inFront(head, 0f, 0.9f, 0f), 0.6f, 600, 400)
        val ev = step(PointerInput(1, Ray(Vec3.ZERO, Vec3.FORWARD), false), panels = listOf(panel, front))
        assertEquals(2, ev.filterIsInstance<UiEvent.Hover>().single().panel)
    }

    @Test
    fun `новые окна встают рядом и не перекрываются`() {
        val all = ArrayList<Panel>()
        repeat(4) { all += Panel(it, Layout.place(head, all, 1.1f), 1.1f, 1100, 700) }
        for (a in all) for (b in all) if (a !== b) {
            assertTrue(distance(a.pose.pos, b.pose.pos) > 1.05f, "${a.pose.pos} и ${b.pose.pos}")
        }
        assertTrue(abs(all[0].pose.pos.x) < 0.01f)
    }

    @Test
    fun `возврат окон к человеку сохраняет расстановку`() {
        val a = Panel(1, Layout.inFront(head, 0f, 1.35f), 1f, 100, 100)
        val b = Panel(2, Layout.inFront(head, 50f, 1.35f), 1f, 100, 100)
        val gap = distance(a.pose.pos, b.pose.pos)
        val moved = Pose(Quat.axisAngle(Vec3.UP, 120f.toRad()) * Quat.axisAngle(Vec3.RIGHT, 0.4f), Vec3(2f, 0.1f, 1f))
        Layout.recenter(Layout.level(head), moved, listOf(a, b))
        assertEquals(gap, distance(a.pose.pos, b.pose.pos), 1e-3f)
        val flat = Layout.level(moved).forward
        assertTrue(angleBetween(flat, a.pose.pos - Vec3(2f, 0.1f, 1f)) < 0.06f)
    }

    @Test
    fun `меню нажимается, даже если другое окно стоит ближе`() {
        val near = Panel(2, Layout.inFront(head, 0f, 0.8f, 0f), 1.2f, 1200, 750)
        val i = at(0.1f, 0.05f)
        assertEquals(2, step(i, panels = listOf(panel, near)).filterIsInstance<UiEvent.Hover>().single().panel)
        panel.top = true
        assertEquals(1, step(i, panels = listOf(panel, near)).filterIsInstance<UiEvent.Hover>().single().panel)
    }
}
