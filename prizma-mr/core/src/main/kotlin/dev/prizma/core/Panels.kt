package dev.prizma.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

enum class Region { CONTENT, BAR, CLOSE, CORNER_BL, CORNER_BR, CORNER_TL, CORNER_TR;

    val isCorner get() = ordinal >= CORNER_BL.ordinal
    val sx get() = if (this == CORNER_BL || this == CORNER_TL) -1f else 1f
    val sy get() = if (this == CORNER_BL || this == CORNER_BR) -1f else 1f
}

/** Окно, висящее в комнате. Начало координат в центре, лицевая сторона вдоль +Z. */
class Panel(val id: Int, pose: Pose, width: Float, val pxW: Int, val pxH: Int) {
    var pose = pose; private set
    var width = width; private set
    var targetPose = pose
    var targetWidth = width
    var movable = true
    var resizable = true
    var closable = true
    var visible = true
    /** Поверх всего, даже если что-то стоит ближе: главное меню. */
    var top = false
    var minWidth = 0.35f
    var maxWidth = 4f

    /** Рукоятки растут с расстоянием, чтобы в них было одинаково легко попасть. */
    var handleScale = 1f; internal set

    /** Что подсвечивать. */
    var hover: Region? = null; internal set
    var held = false; internal set

    val aspect get() = pxW.toFloat() / pxH
    val height get() = width / aspect

    val barHalfWidth get() = maxOf(0.12f * handleScale, width * 0.15f)
    val barY get() = -height / 2 - 0.05f * handleScale
    val closeX get() = -barHalfWidth - 0.065f * handleScale

    fun place(p: Pose, w: Float = targetWidth) {
        pose = p; targetPose = p
        width = w; targetWidth = w
    }

    fun regionAt(x: Float, y: Float): Region? {
        val hw = width / 2
        val hh = height / 2
        if (abs(x) <= hw && abs(y) <= hh) return Region.CONTENT
        val s = handleScale
        if (movable && abs(x) <= barHalfWidth && abs(y - barY) <= 0.035f * s) return Region.BAR
        if (closable && hypot(x - closeX, y - barY) <= 0.04f * s) return Region.CLOSE
        if (resizable) for (c in CORNERS) {
            if (hypot(x - c.sx * hw, y - c.sy * hh) <= 0.06f * s) return c
        }
        return null
    }

    fun toPxX(x: Float) = (x / width + 0.5f) * pxW
    fun toPxY(y: Float) = (0.5f - y / height) * pxH

    internal fun settle(dt: Float) {
        val a = 1 - exp(-dt * 18f)
        pose = Pose(Quat.slerp(pose.rot, targetPose.rot, a), lerp(pose.pos, targetPose.pos, a))
        width = lerp(width, targetWidth, a)
    }

    private companion object {
        val CORNERS = listOf(Region.CORNER_BL, Region.CORNER_BR, Region.CORNER_TL, Region.CORNER_TR)
    }
}

/** Указатель за один кадр: рука или взгляд. */
class PointerInput(
    val id: Int,
    val ray: Ray,
    val press: Boolean,
    val strength: Float = 0f,
    val fist: Boolean = false,
    /** Точка, за которой следует окно, взятое кулаком. */
    val anchor: Vec3 = ray.origin,
    /** Кончик указательного пальца для нажатия вблизи. */
    val tip: Vec3? = null,
)

sealed interface UiEvent {
    val panel: Int

    data class Hover(override val panel: Int, val x: Float, val y: Float) : UiEvent
    data class HoverExit(override val panel: Int) : UiEvent
    data class Down(override val panel: Int, val x: Float, val y: Float) : UiEvent
    data class Move(override val panel: Int, val x: Float, val y: Float) : UiEvent
    data class Up(override val panel: Int, val x: Float, val y: Float) : UiEvent
    data class Cancel(override val panel: Int) : UiEvent
    data class Close(override val panel: Int) : UiEvent
    data class Grabbed(override val panel: Int, val byFist: Boolean) : UiEvent
    data class Released(override val panel: Int) : UiEvent
}

/** Где сейчас курсор указателя. */
class Cursor(val panel: Panel, val region: Region, val x: Float, val y: Float, val near: Boolean, val pressed: Boolean) {
    val world get() = panel.pose.transform(Vec3(x, y, 0.004f))
}

class Interaction {
    private enum class Mode { IDLE, PRESS, DRAG, RESIZE, FIST, SCALE }

    private class Hit(val panel: Panel, val region: Region, val x: Float, val y: Float, val t: Float)
    private class Past(val time: Long, val strength: Float, val hit: Hit?)

    private class State {
        var mode = Mode.IDLE
        var panel: Panel? = null
        var press = false
        var fist = false
        var poke = false
        var armed = false
        var near = false
        var pressNear = false
        val past = ArrayDeque<Past>()
        var startDir = Vec3.FORWARD
        var startX = 0f
        var startY = 0f
        var moved = false
        var offX = 0f
        var offY = 0f
        var grabLocal = Vec3.ZERO
        var grabT = 1f
        var reach = 1f
        var region = Region.CONTENT
        var startPose = Pose.IDENTITY
        var startWidth = 1f
        var partner: State? = null
        var anchor = Vec3.ZERO
        var startSpan = 1f
        var cursor: Cursor? = null
        var hovered: Panel? = null
    }

    private val states = HashMap<Int, State>()
    private var lastTime = 0L

    fun cursor(id: Int): Cursor? = states[id]?.cursor
    fun busy(id: Int) = states[id]?.let { it.mode != Mode.IDLE } ?: false

    fun step(head: Pose, inputs: List<PointerInput>, panels: List<Panel>, timeNs: Long): List<UiEvent> {
        val out = ArrayList<UiEvent>()
        val dt = if (lastTime == 0L) 0.016f else ((timeNs - lastTime) * 1e-9f).coerceIn(0f, 0.1f)
        lastTime = timeNs
        for (p in panels) {
            p.handleScale = (distance(p.pose.pos, head.pos) / 1.3f).coerceIn(0.6f, 2.5f)
            p.hover = null
        }
        for ((id, s) in states) if (inputs.none { it.id == id }) release(s, out, cancel = true)
        for (i in inputs) handle(states.getOrPut(i.id) { State() }, i, head, panels, timeNs, out)
        for (p in panels) {
            p.held = states.values.any { it.panel === p && it.mode != Mode.IDLE && it.mode != Mode.PRESS }
            p.settle(dt)
        }
        return out
    }

    /** Окно закрыли, пока его держали. */
    fun forget(panel: Panel) {
        for (s in states.values) {
            if (s.panel === panel) { s.mode = Mode.IDLE; s.panel = null; s.partner = null }
            if (s.hovered === panel) s.hovered = null
            if (s.cursor?.panel === panel) s.cursor = null
            s.past.clear()
        }
    }

    private fun handle(s: State, i: PointerInput, head: Pose, panels: List<Panel>, t: Long, out: MutableList<UiEvent>) {
        s.anchor = i.anchor
        val hit = nearHit(s, i, panels) ?: rayHit(i.ray, panels.filter { it.top }) ?: rayHit(i.ray, panels)
        val press = i.press || s.poke
        val pressStart = press && !s.press
        val fistStart = i.fist && !s.fist
        s.press = press
        s.fist = i.fist

        if (s.mode == Mode.IDLE) {
            val aimed = if (s.near) hit else steadyHit(s, i, hit, t)
            when {
                pressStart && aimed != null -> begin(s, i, aimed, head, out)
                fistStart && aimed != null && aimed.panel.movable -> grab(s, i, aimed, head, byFist = true, out)
            }
        } else if (when (s.mode) { Mode.FIST, Mode.SCALE -> !i.fist; else -> !press }) {
            release(s, out, cancel = false)
        }

        when (s.mode) {
            Mode.PRESS -> track(s, i, out)
            Mode.DRAG, Mode.FIST -> drag(s, i, head)
            Mode.RESIZE -> resize(s, i)
            Mode.SCALE -> scale(s)
            Mode.IDLE -> {}
        }

        s.past.addLast(Past(t, maxOf(i.strength, if (i.fist) 1f else 0f), hit))
        while (s.past.size > 40 || (s.past.isNotEmpty() && t - s.past.first().time > 400_000_000L)) s.past.removeFirst()
        hover(s, hit, press, out)
    }

    /**
     * Когда пальцы смыкаются, кисть чуть поворачивается и курсор съезжает с кнопки. Поэтому нажатие
     * берётся там, куда человек целился за мгновение до щипка.
     */
    private fun steadyHit(s: State, i: PointerInput, now: Hit?, t: Long): Hit? {
        if (i.strength == 0f && !i.fist) return now
        val before = s.past.lastOrNull { it.strength < 0.55f && t - it.time < 250_000_000L }?.hit ?: return now
        if (!before.panel.visible) return now
        return before
    }

    private fun nearHit(s: State, i: PointerInput, panels: List<Panel>): Hit? {
        val tip = i.tip
        // Нажатие, начатое лучом, лучом и заканчивается, даже если палец по пути подошёл к окну вплотную.
        if (tip == null || (s.mode == Mode.PRESS && !s.pressNear) || (s.mode != Mode.PRESS && s.mode != Mode.IDLE)) {
            s.poke = false; s.near = false
            return null
        }
        var best: Hit? = null
        var depth = 0f
        for (p in panels) {
            if (!p.visible || (s.mode == Mode.PRESS && s.panel !== p)) continue
            val l = p.pose.inverse().transform(tip)
            if (l.z < -0.07f || l.z > (if (s.near) 0.12f else 0.09f)) continue
            val r = p.regionAt(l.x, l.y) ?: continue
            if (best == null || abs(l.z) < abs(depth)) { best = Hit(p, r, l.x, l.y, 0f); depth = l.z }
        }
        s.near = best != null
        if (best == null) { s.poke = false; s.armed = false; return null }
        // Нажатие засчитывается, только если палец подошёл спереди: иначе окно, взятое рукой, нажималось бы само.
        if (depth > 0.02f) { s.armed = true; s.poke = false }
        if (depth < 0f && s.armed && best.region == Region.CONTENT) { s.poke = true; s.armed = false }
        return best
    }

    private fun rayHit(ray: Ray, panels: List<Panel>): Hit? {
        var best: Hit? = null
        for (p in panels) {
            if (!p.visible) continue
            val (x, y, t) = onPlane(ray, p.pose) ?: continue
            if (best != null && t >= best.t) continue
            val r = p.regionAt(x, y) ?: continue
            best = Hit(p, r, x, y, t)
        }
        return best
    }

    private fun onPlane(ray: Ray, pose: Pose): Vec3? {
        val n = pose.normal
        val den = ray.dir dot n
        if (den > -0.05f) return null
        val t = ((pose.pos - ray.origin) dot n) / den
        if (t <= 0.02f) return null
        val l = pose.inverse().transform(ray.at(t))
        return Vec3(l.x, l.y, t)
    }

    private fun begin(s: State, i: PointerInput, hit: Hit, head: Pose, out: MutableList<UiEvent>) {
        val p = hit.panel
        when {
            hit.region == Region.CONTENT -> {
                if (states.values.any { it !== s && it.mode == Mode.PRESS && it.panel === p }) return
                s.mode = Mode.PRESS
                s.panel = p
                s.moved = false
                s.pressNear = s.near
                s.startDir = i.ray.dir
                s.startX = hit.x
                s.startY = hit.y
                out += UiEvent.Down(p.id, p.toPxX(hit.x), p.toPxY(hit.y))
            }
            hit.region == Region.CLOSE -> out += UiEvent.Close(p.id)
            hit.region == Region.BAR -> grab(s, i, hit, head, byFist = false, out)
            else -> {
                val q = if (s.near) Vec3(hit.x, hit.y, 0f) else onPlane(i.ray, p.pose) ?: return
                s.mode = Mode.RESIZE
                s.panel = p
                s.region = hit.region
                s.startPose = p.pose
                s.startWidth = p.width
                s.startX = q.x
                s.startY = q.y
                out += UiEvent.Grabbed(p.id, false)
            }
        }
    }

    private fun grab(s: State, i: PointerInput, hit: Hit, head: Pose, byFist: Boolean, out: MutableList<UiEvent>) {
        val p = hit.panel
        val holder = states.values.firstOrNull { it !== s && it.panel === p && (it.mode == Mode.FIST || it.mode == Mode.DRAG) }
        s.panel = p
        if (holder != null) {
            // Второй рукой взяли то же окно: теперь расстояние между руками меняет размер.
            if (!p.resizable) { s.panel = null; return }
            s.mode = Mode.SCALE
            s.partner = holder
            s.startSpan = distance(s.anchor, holder.anchor).coerceAtLeast(0.05f)
            s.startWidth = p.targetWidth
            return
        }
        s.mode = if (byFist) Mode.FIST else Mode.DRAG
        val ray = grabRay(s, i, head)
        val point = p.pose.transform(Vec3(hit.x, hit.y, 0f))
        s.grabT = ((point - ray.origin) dot ray.dir).coerceAtLeast(0.2f)
        // Окно держится за ту точку, куда указывает луч сейчас, поэтому в момент захвата не прыгает.
        s.grabLocal = p.pose.inverse().transform(ray.at(s.grabT))
        s.reach = distance(i.anchor, head.pos).coerceAtLeast(0.12f)
        out += UiEvent.Grabbed(p.id, byFist)
    }

    private fun grabRay(s: State, i: PointerInput, head: Pose) =
        if (s.mode == Mode.FIST) Ray(head.pos, (i.anchor - head.pos).normalized()) else i.ray

    private fun drag(s: State, i: PointerInput, head: Pose) {
        val p = s.panel ?: return
        val ray = grabRay(s, i, head)
        // Притянуть руку к себе на треть значит придвинуть окно примерно вдвое.
        val pull = (distance(i.anchor, head.pos) / s.reach).coerceIn(0.4f, 2.5f)
        val t = (s.grabT * pull * pull).coerceIn(0.35f, 8f)
        val point = ray.at(t)
        var center = point - p.targetPose.rotate(s.grabLocal)
        val rot = Quat.facing(head.pos - center)
        center = point - rot.rotate(s.grabLocal)
        p.targetPose = Pose(rot, center)
    }

    private fun resize(s: State, i: PointerInput) {
        val p = s.panel ?: return
        val q = onPlane(i.ray, s.startPose) ?: return
        val h0 = s.startWidth / p.aspect
        val vx = s.region.sx * s.startWidth
        val vy = s.region.sy * h0
        val k = 1 + ((q.x - s.startX) * vx + (q.y - s.startY) * vy) / (vx * vx + vy * vy)
        val w = (s.startWidth * k).coerceIn(p.minWidth, p.maxWidth)
        val real = w / s.startWidth
        // Противоположный угол стоит на месте.
        p.targetWidth = w
        p.targetPose = Pose(s.startPose.rot, s.startPose.transform(Vec3(-vx / 2 + vx / 2 * real, -vy / 2 + vy / 2 * real, 0f)))
    }

    private fun scale(s: State) {
        val p = s.panel ?: return
        val other = s.partner ?: return
        if (other.panel !== p || other.mode == Mode.IDLE) { s.mode = Mode.IDLE; s.panel = null; s.partner = null; return }
        p.targetWidth = (s.startWidth * distance(s.anchor, other.anchor) / s.startSpan).coerceIn(p.minWidth, p.maxWidth)
    }

    private fun track(s: State, i: PointerInput, out: MutableList<UiEvent>) {
        val p = s.panel ?: return
        val (x, y) = pressPoint(s, i, p) ?: return
        if (!s.moved) {
            val drift = if (s.near) hypot(x - s.startX, y - s.startY) > 0.015f else angleBetween(i.ray.dir, s.startDir) > SLOP
            if (!drift) return
            s.moved = true
            s.offX = s.startX - x
            s.offY = s.startY - y
        }
        val (cx, cy) = clampToContent(p, x + s.offX, y + s.offY)
        out += UiEvent.Move(p.id, p.toPxX(cx), p.toPxY(cy))
    }

    private fun pressPoint(s: State, i: PointerInput, p: Panel): Pair<Float, Float>? {
        val v = if (s.near && i.tip != null) p.pose.inverse().transform(i.tip) else onPlane(i.ray, p.pose) ?: return null
        return v.x to v.y
    }

    private fun clampToContent(p: Panel, x: Float, y: Float) =
        x.coerceIn(-p.width / 2, p.width / 2) to y.coerceIn(-p.height / 2, p.height / 2)

    private fun release(s: State, out: MutableList<UiEvent>, cancel: Boolean) {
        val p = s.panel
        if (p != null) when (s.mode) {
            Mode.PRESS -> {
                val c = s.cursor
                val x = if (s.moved && c != null) c.x else s.startX
                val y = if (s.moved && c != null) c.y else s.startY
                out += if (cancel) UiEvent.Cancel(p.id) else UiEvent.Up(p.id, p.toPxX(x), p.toPxY(y))
            }
            Mode.DRAG, Mode.FIST, Mode.RESIZE -> out += UiEvent.Released(p.id)
            else -> {}
        }
        s.mode = Mode.IDLE
        s.panel = null
        s.partner = null
        if (cancel) {
            s.hovered?.let { out += UiEvent.HoverExit(it.id) }
            s.hovered = null
            s.cursor = null
            s.press = false
            s.fist = false
            s.poke = false
            s.armed = false
            s.near = false
            s.past.clear()
        }
    }

    private fun hover(s: State, hit: Hit?, press: Boolean, out: MutableList<UiEvent>) {
        val p = s.panel
        when (s.mode) {
            Mode.PRESS -> {
                val c = s.cursor
                val last = out.lastOrNull { it is UiEvent.Move && it.panel == p!!.id } as? UiEvent.Move
                val x = if (last != null) (last.x / p!!.pxW - 0.5f) * p.width else if (s.moved && c != null) c.x else s.startX
                val y = if (last != null) (0.5f - last.y / p!!.pxH) * p.height else if (s.moved && c != null) c.y else s.startY
                s.cursor = Cursor(p!!, Region.CONTENT, x, y, s.near, true)
            }
            Mode.IDLE -> {
                s.cursor = hit?.let { Cursor(it.panel, it.region, it.x, it.y, s.near, press) }
                hit?.let { if (it.region != Region.CONTENT) it.panel.hover = it.region }
                val target = hit?.takeIf { it.region == Region.CONTENT }?.panel
                if (s.hovered !== target) {
                    s.hovered?.let { out += UiEvent.HoverExit(it.id) }
                    s.hovered = target
                }
                if (target != null) out += UiEvent.Hover(target.id, target.toPxX(hit.x), target.toPxY(hit.y))
            }
            else -> {
                val r = if (s.mode == Mode.RESIZE) s.region else Region.BAR
                p?.hover = r
                s.cursor = null
            }
        }
    }

    companion object {
        /** Пока луч не ушёл дальше этого угла, нажатие остаётся нажатием и не превращается в прокрутку. */
        val SLOP = 1.4f.toRad()
    }
}

object Layout {
    /** Голова без наклона: только место и поворот по горизонтали. */
    fun level(head: Pose): Pose {
        val f = head.forward
        val flat = Vec3(f.x, 0f, f.z)
        // Смотрит почти отвесно: направление берётся по макушке.
        val dir = if (flat.length > 0.25f) flat else head.rotate(Vec3.UP).let { Vec3(it.x, 0f, it.z) } * (if (f.y < 0) 1f else -1f)
        return Pose(Quat.facing(-dir.normalized()), head.pos)
    }

    /**
     * Насколько вверх или вниз смотрит человек, в радианах. В очках окна вешают на уровень глаз, а телефон в руке
     * обычно наклонён вниз: окно на уровне глаз вылезло бы за верх экрана.
     */
    fun tilt(head: Pose) = kotlin.math.asin(head.forward.y.coerceIn(-1f, 1f)).coerceIn(-MAX_TILT, MAX_TILT)

    fun inFront(head: Pose, yawDeg: Float, dist: Float, drop: Float = 0.06f, tilt: Float = 0f): Pose {
        val base = level(head)
        // Сначала наклон, потом поворот: окно сбоку стоит ровно относительно экрана, а не горизонта.
        val turn = base.rot * Quat.axisAngle(Vec3.RIGHT, tilt) * Quat.axisAngle(Vec3.UP, yawDeg.toRad())
        return Pose((turn * Quat.axisAngle(Vec3.RIGHT, -atan2(drop, dist))).normalized(), base.pos + turn.rotate(Vec3(0f, -drop, -dist)))
    }

    /** Свободное место рядом с уже открытыми окнами. */
    fun place(head: Pose, others: List<Panel>, width: Float, dist: Float = 1.35f, tilt: Float = 0f): Pose {
        val half = atan2(width / 2, dist).toDeg()
        val base = level(head)
        val taken = others.filter { it.visible }.map {
            val l = base.inverse().transform(it.targetPose.pos)
            val yaw = -atan2(l.x, -l.z).toDeg()
            yaw to atan2(it.targetWidth / 2, hypot(l.x, l.z).coerceAtLeast(0.3f)).toDeg()
        }
        var yaw = 0f
        for (step in 0..36) {
            yaw = (if (step % 2 == 0) 1f else -1f) * ((step + 1) / 2) * 6f
            if (taken.all { (y, h) -> abs(wrap(y - yaw)) >= h + half + 2f }) return inFront(head, yaw, dist, tilt = tilt)
        }
        return inFront(head, 0f, dist * 0.8f, tilt = tilt)
    }

    /**
     * Место прямо перед глазами, а окна, которые там висели, разъезжаются в стороны.
     * Для телефона в руке: он показывает узкий кусок комнаты, и окно сбоку осталось бы незамеченным.
     */
    fun makeRoom(head: Pose, others: List<Panel>, width: Float, dist: Float, tilt: Float = 0f): Pose {
        val base = level(head)
        val half = atan2(width / 2, dist).toDeg() + 2f
        fun yaw(p: Panel): Float { val l = base.inverse().transform(p.targetPose.pos); return -atan2(l.x, -l.z).toDeg() }
        fun size(p: Panel): Float { val l = base.inverse().transform(p.targetPose.pos); return atan2(p.targetWidth / 2, hypot(l.x, l.z).coerceAtLeast(0.3f)).toDeg() + 1f }
        for (side in floatArrayOf(1f, -1f)) {
            var edge = half
            for (p in others.filter { it.visible && (if (side > 0) yaw(it) >= 0 else yaw(it) < 0) }.sortedBy { abs(yaw(it)) }) {
                val y = abs(yaw(p))
                val s = size(p)
                if (y - s < edge) {
                    val turn = Quat.axisAngle(Vec3.UP, (side * (edge + s - y)).toRad())
                    p.targetPose = Pose((turn * p.targetPose.rot).normalized(), head.pos + turn.rotate(p.targetPose.pos - head.pos))
                    edge += 2 * s
                } else edge = y + s
            }
        }
        return inFront(head, 0f, dist, tilt = tilt)
    }

    /** Переносит все окна за человеком, сохраняя их расстановку. */
    fun recenter(oldFrame: Pose, head: Pose, panels: List<Panel>): Pose {
        val now = level(head)
        val move = now * oldFrame.inverse()
        for (p in panels) p.place(move * p.targetPose)
        return now
    }

    /** Поворачивает всю расстановку вокруг человека так, чтобы ближайшее к взгляду окно оказалось прямо перед ним. */
    fun center(head: Pose, panels: List<Panel>, tilt: Float) {
        val f = head.forward
        val main = panels.filter { it.visible }.maxByOrNull { (it.targetPose.pos - head.pos).normalized() dot f } ?: return
        val base = level(head)
        val l = base.inverse().transform(main.targetPose.pos)
        val yaw = Quat.axisAngle(Vec3.UP, atan2(l.x, -l.z))
        val lift = tilt - atan2(l.y, hypot(l.x, l.z))
        for (p in panels) {
            val off = yaw.rotate(p.targetPose.pos - head.pos)
            val side = Vec3(-off.z, 0f, off.x).let { if (it.length < 0.05f) base.rotate(Vec3.RIGHT) else it.normalized() }
            val turn = Quat.axisAngle(side, lift)
            p.place(Pose((turn * yaw * p.targetPose.rot).normalized(), head.pos + turn.rotate(off)))
        }
    }

    private const val MAX_TILT = 1.4f

    private fun wrap(d: Float): Float {
        var a = d % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
