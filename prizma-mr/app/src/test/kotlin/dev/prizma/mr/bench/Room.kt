package dev.prizma.mr.bench

import dev.prizma.core.HandObservation
import dev.prizma.core.Intrinsics
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.YuvFrame
import dev.prizma.core.toRad
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.track.Anchor
import dev.prizma.mr.track.CameraFrame
import dev.prizma.mr.track.Tracker
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** Нарисованная комната со столом и окном: вместо камеры, с точно известными расстояниями. */
class RoomTracker(private val rotation: () -> Int, private val now: () -> Long) : Tracker {
    /** Голова человека. Камера при этом может быть повёрнута вместе с телефоном. */
    var head = Pose(Quat.IDENTITY, Vec3.ZERO)
    var measured = true
    var planes = true
    var lost = false
    override var marker: Pose? = null
    override var hint: String? = null
    override var light = 1f
    override val sixDof = true
    override val name = "Стенд"
    override var textureId = 0; private set
    override val sensorOrientation = 90
    val k = Intrinsics(460f, 460f, 320f, 240f, 640, 480)

    /** Кисти в системе камеры: рисуются поверх комнаты цветом кожи. */
    var hands: List<Pair<HandObservation, Float>> = emptyList()

    private val w = 960
    private val h = 720
    private val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    private val far = FloatArray(w * h)
    private var drawn: Any? = null
    private var frame: CameraFrame? = null

    override fun createGl() { textureId = Gl.externalTexture() }
    override fun resume() {}
    override fun pause() {}
    override fun close() {}
    override fun setDisplay(rotation: Int, width: Int, height: Int) {}

    override fun update(): CameraFrame {
        val roll = Quat.axisAngle(Vec3(0f, 0f, 1f), (sensorOrientation - rotation() * 90).toFloat().toRad())
        val cam = Pose((head.rot * roll.inverse()).normalized(), head.pos)
        val key = listOf(cam.rot, cam.pos, hands.map { it.first.px.contentHashCode() })
        if (key != drawn) { drawn = key; shoot(cam) }
        return CameraFrame(cam, now(), k, floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), !lost).also { frame = it }
    }

    private val blank = YuvFrame(k.width, k.height)
    override fun grabImage() = frame?.let { blank to it }

    private fun flat(y: Float, x0: Float, x1: Float, z0: Float, z1: Float) =
        Surface(Pose(Quat.IDENTITY, Vec3((x0 + x1) / 2, y, (z0 + z1) / 2)), (x1 - x0).div(2).let { a -> (z1 - z0).div(2).let { b -> floatArrayOf(-a, -b, a, -b, a, b, -a, b) } })

    private val all = listOf(flat(FLOOR, -2.2f, 2.2f, -3f, 1.6f), flat(TABLE, -0.7f, 0.7f, -1.4f, -0.5f))
    override val surfaces get() = if (planes) all else emptyList()

    override fun hit(ray: Ray): Vec3? { val s = cast(ray); return if (s.t < 50f) ray.at(s.t) else null }
    override fun anchor(pose: Pose) = object : Anchor { override val pose = pose; override fun release() {} }

    override val depth: ((Float, Float) -> Float)? get() = if (!measured) null else { u, v ->
        far[(v * h).toInt().coerceIn(0, h - 1) * w + (u * w).toInt().coerceIn(0, w - 1)]
    }

    fun color(r: Ray) = cast(r).rgb
    private class Hit(val t: Float, val rgb: Vec3)

    private fun cast(r: Ray): Hit {
        var t = 60f
        var c = Vec3(0.6f, 0.75f, 0.95f)
        fun plane(at: Float, o: Float, d: Float, color: (Vec3) -> Vec3?) {
            if (abs(d) < 1e-5f) return
            val s = (at - o) / d
            if (s < 0.02f || s >= t) return
            val x = color(r.at(s)) ?: return
            t = s; c = x
        }
        val o = r.origin
        val d = r.dir
        plane(FLOOR, o.y, d.y) { p ->
            if (abs(p.x) > 2.2f || p.z < -3f || p.z > 1.6f) null else {
                val row = floor(p.x / 0.14f)
                val joint = abs(p.x / 0.14f - row - 0.5f) > 0.47f || abs((p.z + row * 0.37f) / 0.9f - floor((p.z + row * 0.37f) / 0.9f) - 0.5f) > 0.495f
                val rug = hypot(p.x + 1.1f, (p.z + 1.9f) * 1.3f) < 0.75f
                val n = 0.06f * sin(p.z * 31f + row * 7f + sin(p.x * 90f)) + 0.05f * sin(row * 12.7f)
                if (rug) Vec3(0.32f, 0.36f, 0.45f) * (1f + n) else if (joint) Vec3(0.22f, 0.14f, 0.08f) else Vec3(0.55f, 0.38f, 0.24f) * (1f + n)
            }
        }
        plane(-3f, o.z, d.z) { p ->
            if (abs(p.x) > 2.2f || p.y < FLOOR || p.y > 1.3f) null else {
                val win = p.x in 0.5f..1.7f && p.y in -0.3f..0.95f
                val frame = win && (abs(p.x - 1.1f) < 0.025f || p.x < 0.55f || p.x > 1.65f || p.y < -0.25f || p.y > 0.9f)
                val art = p.x in -1.3f..-0.5f && p.y in -0.1f..0.5f
                when {
                    frame -> Vec3(0.93f, 0.93f, 0.92f)
                    win -> Vec3(0.55f, 0.75f, 0.98f) + Vec3(0.25f, 0.12f, 0f) * (0.6f - p.y).coerceIn(0f, 1f)
                    art -> Vec3(0.75f + 0.2f * sin(p.x * 9f), 0.4f + 0.2f * sin(p.y * 11f), 0.35f)
                    p.y < FLOOR + 0.09f -> Vec3(0.86f, 0.85f, 0.82f)
                    else -> Vec3(0.74f, 0.72f, 0.67f) * (1f - 0.04f * abs(p.x))
                }
            }
        }
        plane(1.6f, o.z, d.z) { p -> if (abs(p.x) > 2.2f || p.y < FLOOR || p.y > 1.3f) null else Vec3(0.6f, 0.58f, 0.56f) }
        for (s in floatArrayOf(-2.2f, 2.2f)) plane(s, o.x, d.x) { p -> if (p.z < -3f || p.z > 1.6f || p.y < FLOOR || p.y > 1.3f) null else Vec3(0.62f, 0.62f, 0.6f) }
        plane(1.3f, o.y, d.y) { p -> if (abs(p.x) > 2.2f || p.z < -3f || p.z > 1.6f) null else Vec3(0.88f, 0.88f, 0.87f) }
        plane(TABLE, o.y, d.y) { p ->
            if (abs(p.x) > 0.7f || p.z < -1.4f || p.z > -0.5f) null else {
                val cup = hypot(p.x - 0.52f, p.z + 1.2f)
                if (cup < 0.045f) Vec3(0.9f, 0.9f, 0.95f) else Vec3(0.68f, 0.52f, 0.36f) * (1f + 0.05f * sin(p.x * 60f + 3 * sin(p.z * 9f)))
            }
        }
        plane(-0.5f, o.z, d.z) { p -> if (abs(p.x) > 0.7f || p.y > TABLE || p.y < TABLE - 0.05f) null else Vec3(0.45f, 0.33f, 0.22f) }
        for (x in floatArrayOf(-0.66f, 0.66f)) for (z in floatArrayOf(-0.54f, -1.36f)) plane(z, o.z, d.z) { p -> if (abs(p.x - x) > 0.03f || p.y > TABLE || p.y < FLOOR) null else Vec3(0.36f, 0.27f, 0.18f) }
        return Hit(t, c)
    }

    private fun shoot(cam: Pose) {
        val sx = k.width.toFloat() / w
        IntStream.range(0, h).parallel().forEach { y ->
            for (x in 0 until w) {
                val dir = k.unproject((x + 0.5f) * sx, (y + 0.5f) * sx, 1f)
                val s = cast(Ray(cam.pos, cam.rotate(dir)))
                far[y * w + x] = s.t
                put(x, y, s.rgb)
            }
        }
        for ((o, z) in hands) hand(o, z)
        BenchGL.rgba(textureId, w, h, pixels)
    }

    private fun put(x: Int, y: Int, c: Vec3) {
        val i = (y * w + x) * 4
        pixels.put(i, (c.x.coerceIn(0f, 1f) * 255).toInt().toByte()).put(i + 1, (c.y.coerceIn(0f, 1f) * 255).toInt().toByte()).put(i + 2, (c.z.coerceIn(0f, 1f) * 255).toInt().toByte()).put(i + 3, -1)
    }

    private fun hand(o: HandObservation, z: Float) {
        val s = w.toFloat() / k.width
        val unit = k.fx * s / z
        fun p(i: Int) = o.px[i * 2] * s to o.px[i * 2 + 1] * s
        fun bone(a: Int, b: Int, r0: Float, r1: Float) {
            val (ax, ay) = p(a); val (bx, by) = p(b)
            val r = maxOf(r0, r1) * unit
            for (y in (minOf(ay, by) - r).toInt().coerceAtLeast(0)..(maxOf(ay, by) + r).toInt().coerceAtMost(h - 1)) for (x in (minOf(ax, bx) - r).toInt().coerceAtLeast(0)..(maxOf(ax, bx) + r).toInt().coerceAtMost(w - 1)) {
                val l = ((bx - ax) * (bx - ax) + (by - ay) * (by - ay)).coerceAtLeast(1f)
                val t = (((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / l).coerceIn(0f, 1f)
                val d = hypot(x - ax - (bx - ax) * t, y - ay - (by - ay) * t) / ((r0 + (r1 - r0) * t) * unit)
                if (d < 1f) { put(x, y, Vec3(0.86f, 0.64f, 0.52f) * (1.05f - 0.4f * d * d)); far[y * w + x] = z }
            }
        }
        for (i in intArrayOf(1, 5, 9, 13, 17)) bone(0, i, 0.03f, 0.013f)
        for ((a, b) in listOf(5 to 9, 9 to 13, 13 to 17, 1 to 5, 2 to 9)) bone(a, b, 0.018f, 0.018f)
        for (f in 0..4) for (j in 1..3) bone(f * 4 + j, f * 4 + j + 1, 0.0105f, 0.009f)
    }

    companion object { const val FLOOR = -1.15f; const val TABLE = -0.45f }
}
