package dev.prizma.core

import kotlin.math.abs
import kotlin.math.hypot

enum class Side(val sign: Float) { LEFT(-1f), RIGHT(1f) }

/** Номера 21 точки кисти в модели MediaPipe. */
object Joint {
    const val WRIST = 0
    const val THUMB_TIP = 4
    const val INDEX_MCP = 5
    const val INDEX_PIP = 6
    const val INDEX_TIP = 8
    const val MIDDLE_MCP = 9
    const val MIDDLE_PIP = 10
    const val MIDDLE_TIP = 12
    const val RING_PIP = 14
    const val RING_TIP = 16
    const val PINKY_MCP = 17
    const val PINKY_PIP = 18
    const val PINKY_TIP = 20
    const val COUNT = 21
}

/**
 * Одна кисть с одного кадра.
 * [px] это x,y точек в пикселях кадра. [metric] это x,y,z точек в метрах относительно центра кисти:
 * X вправо, Y вниз, Z от камеры.
 */
class HandObservation(val side: Side, val score: Float, val px: FloatArray, val metric: FloatArray) {
    init {
        require(px.size == Joint.COUNT * 2 && metric.size == Joint.COUNT * 3)
    }

    fun m(i: Int) = Vec3(metric[i * 3], metric[i * 3 + 1], metric[i * 3 + 2])
}

object HandSolver {
    /**
     * Находит место кисти в пространстве по одному кадру обычной камеры. Размеры кисти в метрах известны
     * из модели, видимый размер в пикселях из кадра, отсюда расстояние. Решается методом наименьших
     * квадратов по всем 21 точкам. Возвращает точки в системе камеры OpenGL или null, если решение неправдоподобно.
     */
    fun solve(o: HandObservation, k: Intrinsics): Array<Vec3>? {
        // Для каждой точки: fx*tx - (u-cx)*tz = (u-cx)*Z - fx*X, и так же по вертикали.
        var a00 = 0.0; var a02 = 0.0; var a11 = 0.0; var a12 = 0.0; var a22 = 0.0
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
        for (i in 0 until Joint.COUNT) {
            val p = o.m(i)
            val u = ((o.px[i * 2] - k.cx) / k.fx).toDouble()
            val v = ((o.px[i * 2 + 1] - k.cy) / k.fy).toDouble()
            val ru = u * p.z - p.x
            val rv = v * p.z - p.y
            a00 += 1.0; a02 -= u
            a11 += 1.0; a12 -= v
            a22 += u * u + v * v
            b0 += ru; b1 += rv
            b2 -= u * ru + v * rv
        }
        val det = a22 - a02 * a02 / a00 - a12 * a12 / a11
        if (abs(det) < 1e-9) return null
        val tz = (b2 - a02 * b0 / a00 - a12 * b1 / a11) / det
        val tx = (b0 - a02 * tz) / a00
        val ty = (b1 - a12 * tz) / a11
        if (tz < 0.08 || tz > 1.6) return null
        return Array(Joint.COUNT) {
            val p = o.m(it)
            Vec3((p.x + tx).toFloat(), -(p.y + ty).toFloat(), -(p.z + tz).toFloat())
        }
    }
}

/** Признаки жеста по форме кисти. Все величины делятся на размер ладони, поэтому не зависят от руки и расстояния. */
class HandShape(o: HandObservation, camJoints: Array<Vec3>, k: Intrinsics) {
    private val palm = distance(o.m(Joint.WRIST), o.m(Joint.MIDDLE_MCP)).coerceAtLeast(1e-3f)

    /** Расстояние кончик–запястье к суставу–запястье: у прямого пальца больше 1.2, у согнутого меньше 0.85. */
    val curl = floatArrayOf(
        reach(o, Joint.INDEX_TIP, Joint.INDEX_PIP),
        reach(o, Joint.MIDDLE_TIP, Joint.MIDDLE_PIP),
        reach(o, Joint.RING_TIP, Joint.RING_PIP),
        reach(o, Joint.PINKY_TIP, Joint.PINKY_PIP),
    )

    /**
     * Зазор между большим и указательным пальцами. Глубина с одной камеры шумит сильнее всего,
     * поэтому объёмное расстояние усредняется с видимым в кадре.
     */
    val pinchGap: Float

    /** 1, если ладонь смотрит на владельца, -1, если видна тыльная сторона. */
    val palmToFace: Float

    init {
        val d3 = distance(o.m(Joint.THUMB_TIP), o.m(Joint.INDEX_TIP))
        val z = -(camJoints[Joint.THUMB_TIP].z + camJoints[Joint.INDEX_TIP].z) / 2
        val d2 = hypot(
            (o.px[Joint.THUMB_TIP * 2] - o.px[Joint.INDEX_TIP * 2]) / k.fx,
            (o.px[Joint.THUMB_TIP * 2 + 1] - o.px[Joint.INDEX_TIP * 2 + 1]) / k.fy,
        ) * z
        pinchGap = (d3 + d2) / 2 / palm
        val n = (o.m(Joint.INDEX_MCP) - o.m(Joint.WRIST)) cross (o.m(Joint.PINKY_MCP) - o.m(Joint.WRIST))
        var face = if (n.length < 1e-9f) 0f else -n.z / n.length * o.side.sign
        // Пальцы гнутся только в сторону ладони. Если они уходят от камеры, видна тыльная сторона, даже когда модель перепутала руки.
        val toCamera = if (n.z < 0) n else n * -1f
        var bend = 0f
        for (f in 1..4) bend += (o.m(f * 4 + 4) - o.m(f * 4 + 1)) dot toCamera
        if (n.length > 1e-9f && face > 0 && -bend / n.length / palm > 0.35f) face = -face
        palmToFace = face
    }

    val isFist get() = curl.all { it < 0.95f }
    val openFingers get() = curl.count { it > 1.08f }

    private fun reach(o: HandObservation, tip: Int, pip: Int) =
        distance(o.m(tip), o.m(Joint.WRIST)) / distance(o.m(pip), o.m(Joint.WRIST)).coerceAtLeast(1e-3f)
}

/** Рука, за которой следим от кадра к кадру. */
class Hand(val side: Side) {
    var active = false; internal set
    var pinching = false; internal set
    var fist = false; internal set
    var palmToFace = false; internal set

    /** 0 пальцы разведены, 1 сомкнуты. */
    var pinchStrength = 0f; internal set
    var ray = Ray(Vec3.ZERO, Vec3.FORWARD); internal set
    var palm = Vec3.ZERO; internal set
    var indexTip = Vec3.ZERO; internal set
    var pinchPoint = Vec3.ZERO; internal set

    /** Точки кисти в кадре и их скорость (пикс/с): для вырезания руки поверх окон. */
    var px = FloatArray(Joint.COUNT * 2); internal set
    var pxSpeed = FloatArray(Joint.COUNT * 2); internal set

    /** Расстояние от камеры до ладони. */
    var depth = 0.4f; internal set
    var seenAt = 0L; internal set

    internal val originFilter = OneEuroVec3(1.3f, 14f)
    internal val dirFilter = OneEuroVec3(1.0f, 7f)
    internal val palmFilter = OneEuroVec3(1.5f, 14f)
    internal val tipFilter = OneEuroVec3(2.5f, 16f)
    internal var fistFrames = 0
    internal var openFrames = 0

    internal fun drop() {
        active = false
        pinching = false
        fist = false
        palmToFace = false
        pinchStrength = 0f
        fistFrames = 0
        openFrames = 0
        originFilter.reset(); dirFilter.reset(); palmFilter.reset(); tipFilter.reset()
        pxSpeed.fill(0f)
    }
}

class HandTracker {
    val left = Hand(Side.LEFT)
    val right = Hand(Side.RIGHT)
    val hands = listOf(left, right)

    /** Поправка наклона луча вверх, радианы. Настройка пользователя. */
    var rayPitch = 0f

    /** Порог смыкания пальцев, 1 = обычный. Больше: щипок срабатывает легче. */
    var pinchEase = 1f

    /**
     * Новый результат распознавания. [camera] это положение камеры в момент съёмки того же кадра.
     */
    fun update(observations: List<HandObservation>, camera: Pose, k: Intrinsics, timeNs: Long) {
        for ((hand, o) in assign(observations.filter { it.score > 0.4f }.take(2), camera, k)) {
            val cam = HandSolver.solve(o, k) ?: continue
            apply(hand, o, cam, camera, k, timeNs)
        }
        expire(timeNs)
    }

    /** Модель теряет руку на кадр-другой почти постоянно. Короткий пропуск не должен обрывать перетаскивание. */
    fun expire(timeNs: Long) {
        for (h in hands) if (h.active && timeNs - h.seenAt > LOST_NS) h.drop()
    }

    private fun assign(obs: List<HandObservation>, camera: Pose, k: Intrinsics): List<Pair<Hand, HandObservation>> {
        if (obs.isEmpty()) return emptyList()
        fun hand(s: Side) = if (s == Side.LEFT) left else right
        // Метка «левая/правая» изредка скачет. Уже найденная рука рядом с этим местом важнее метки.
        fun pick(o: HandObservation): Hand {
            val near = hands.filter { it.active && distPx(it, o) < k.width * 0.12f }.minByOrNull { distPx(it, o) }
            return near ?: hand(o.side)
        }
        val first = pick(obs[0])
        if (obs.size == 1) return listOf(first to obs[0])
        val other = if (first === left) right else left
        return listOf(first to obs[0], other to obs[1])
    }

    private fun distPx(h: Hand, o: HandObservation): Float {
        val i = Joint.MIDDLE_MCP * 2
        return hypot(h.px[i] - o.px[i], h.px[i + 1] - o.px[i + 1])
    }

    private fun apply(h: Hand, o: HandObservation, cam: Array<Vec3>, camera: Pose, k: Intrinsics, t: Long) {
        val shape = HandShape(o, cam, k)
        val dt = (t - h.seenAt) * 1e-9f
        val continuous = h.active && dt > 0.001f && dt < 0.2f
        for (i in o.px.indices) {
            val v = if (continuous) (o.px[i] - h.px[i]) / dt else 0f
            h.pxSpeed[i] = lerp(h.pxSpeed[i], v, 0.5f)
        }
        h.px = o.px.copyOf()
        h.depth = -cam[Joint.MIDDLE_MCP].z

        // Кулак и щипок похожи расстоянием между пальцами, различает их согнутость остальных пальцев.
        if (shape.isFist) { h.fistFrames++; h.openFrames = 0 } else if (shape.openFingers >= 2) { h.openFrames++; h.fistFrames = 0 }
        if (!h.fist && !h.pinching && h.fistFrames >= 3) h.fist = true
        if (h.fist && h.openFrames >= 2) h.fist = false

        val close = PINCH_CLOSE * pinchEase
        val open = PINCH_OPEN * pinchEase
        h.pinchStrength = if (h.fist) 0f else ((PINCH_FAR - shape.pinchGap) / (PINCH_FAR - close)).coerceIn(0f, 1f)
        h.pinching = when {
            h.fist || (shape.isFist && !h.pinching) -> false
            h.pinching -> shape.pinchGap < open
            else -> shape.pinchGap < close
        }
        h.palmToFace = shape.palmToFace > if (h.palmToFace) 0.35f else 0.6f

        val steady = if (h.pinchStrength > 0.6f) 0.5f else 1f
        val knuckle = camera.transform(cam[Joint.INDEX_MCP])
        h.ray = aim(h, knuckle, camera, t, steady)
        h.palm = h.palmFilter.filter(camera.transform(lerp(cam[Joint.WRIST], cam[Joint.MIDDLE_MCP], 0.6f)), t)
        h.indexTip = h.tipFilter.filter(camera.transform(cam[Joint.INDEX_TIP]), t)
        h.pinchPoint = h.indexTip + camera.rotate((cam[Joint.THUMB_TIP] - cam[Joint.INDEX_TIP]) * 0.5f)
        h.seenAt = t
        h.active = true
    }

    /**
     * Луч идёт от воображаемой точки у плеча через костяшку указательного пальца. Направление самого пальца
     * с одной камеры дрожит на 5–10 градусов, а линия «плечо–кисть» спокойная. Точка поднята ближе к голове,
     * чем настоящее плечо: камера телефона видит только верх рабочей зоны рук.
     */
    private fun aim(h: Hand, knuckle: Vec3, camera: Pose, t: Long, steady: Float): Ray {
        val f = camera.forward
        val flat = Vec3(f.x, 0f, f.z).let { if (it.length < 0.2f) camera.rotate(Vec3.UP).let { u -> Vec3(u.x, 0f, u.z) } else it }.normalized()
        val right = (flat cross Vec3.UP).normalized()
        val pivot = camera.pos + right * (0.10f * h.side.sign) - Vec3.UP * 0.07f - flat * 0.10f
        val origin = h.originFilter.filter(knuckle, t, steady)
        var dir = (origin - pivot).normalized()
        if (rayPitch != 0f) dir = Quat.axisAngle(right, rayPitch).rotate(dir)
        return Ray(origin, h.dirFilter.filter(dir, t, steady).normalized())
    }

    companion object {
        const val PINCH_CLOSE = 0.30f
        const val PINCH_OPEN = 0.48f
        const val PINCH_FAR = 0.90f
        const val LOST_NS = 250_000_000L
    }
}
