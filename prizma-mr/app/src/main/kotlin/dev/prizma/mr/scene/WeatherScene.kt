package dev.prizma.mr.scene

import dev.prizma.audio.Ambient
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.lerp
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.weather.Sky
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Погода за окном приходит в комнату: облачком над столом или настоящим снегопадом вокруг. */
class WeatherScene(stage: Stage) : Scene(stage) {
    private class Drop(var pos: Vec3, val speed: Float, val phase: Float, val snow: Boolean)
    private class Splash(val pos: Vec3, var age: Float, val snow: Boolean)

    /** 0 спрятать, 1 облачко, 2 вся комната. */
    @Volatile var mode = 1
    private var sky = Sky.CLOUDY
    private var force = 0.5f
    private var night = false
    private var cloud = Vec3.ZERO
    private var want = Vec3.ZERO
    private var floor = 0f
    private var time = 0f
    private var bolt = 0f
    private var next = 3f
    private val drops = ArrayList<Drop>()
    private val splashes = ArrayList<Splash>()
    private var held = -1
    private var reach = 1f
    override val dim get() = if (mode == 0 || sky < Sky.CLOUDY) 1f else if (mode == 2) 0.72f + 0.5f * bolt else 0.92f

    init { recenter(stage.head) }

    fun set(s: Sky, f: Float, dark: Boolean) { sky = s; force = f; night = dark; drops.clear(); splashes.clear() }

    override fun recenter(head: Pose) {
        val f = Vec3(head.forward.x, 0f, head.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        // Пульт слева снизу, поэтому облако чуть правее середины.
        val side = f cross Vec3.UP
        cloud = head.pos + f * 0.95f + side * (0.30f * minOf(1f, stage.viewX)) + Vec3(0f, 0.08f * minOf(1f, stage.viewY / 0.5f), 0f)
        want = cloud
    }

    private fun ground(at: Vec3, t: Tick): Float {
        var y = t.head.pos.y - (if (mode == 2) 1.5f else 0.62f)
        for (s in t.surfaces) if (s.normal.y > 0.9f && s.pose.pos.y < at.y - 0.1f) { val l = s.pose.inverse().transform(at); if (s.contains(l.x, l.z)) y = maxOf(y, s.pose.pos.y) }
        return y
    }

    override fun update(t: Tick) {
        time += t.dt
        bolt = (bolt - t.dt * 3.5f).coerceAtLeast(0f)
        if (sky == Sky.THUNDER && mode > 0) { next -= t.dt; if (next < 0) { next = 3f + Random.nextFloat() * 6; bolt = 1f; stage.sounds.play(dev.prizma.mr.Sounds.Id.KNOCK, 0.6f, 0.5f) } }
        // Облако можно схватить и перевесить.
        if (mode == 1) for (p in t.free()) {
            if (p.blocked) continue
            val k = ((cloud - p.ray.origin) dot p.ray.dir).coerceAtLeast(0.1f)
            val near = p.pinch?.let { (it - cloud).length < 0.2f } == true || (p.ray.at(k) - cloud).length < 0.2f
            if (p.press && (held == p.id || held < 0 && near)) { if (held < 0) reach = k; held = p.id; want = p.pinch?.takeIf { (it - cloud).length < 0.35f } ?: p.ray.at(reach); t.taken += p.id }
            else if (held == p.id) held = -1
            if (near) { t.aims[p.id] = cloud; t.taken += p.id }
        } else held = -1
        cloud = lerp(cloud, want, minOf(1f, t.dt * 10))
        // Во всей комнате льёт там, куда человек смотрит: за спиной рисовать незачем.
        val f = t.head.forward
        val home = if (mode == 2) t.head.pos + Vec3(f.x, 0f, f.z) * 1.15f else cloud
        floor = ground(home, t)
        val count = if (mode == 0 || sky < Sky.RAIN) 0 else ((if (mode == 2) 260 else 60) * (0.45f + 0.55f * force)).toInt()
        while (drops.size > count) drops.removeAt(drops.size - 1)
        while (drops.size < count) drops += born(home, true)
        for (i in drops.indices) {
            val d = drops[i]
            val sway = if (d.snow) Vec3(sin(time * 1.3f + d.phase) * 0.10f, 0f, cos(time * 1.1f + d.phase * 2) * 0.10f) else Vec3.ZERO
            d.pos += (sway - Vec3.UP * d.speed) * t.dt
            val far = mode == 2 && (abs(d.pos.x - home.x) > R + 0.4f || abs(d.pos.z - home.z) > R + 0.4f)
            if (d.pos.y < floor || far || mode == 2 && (d.pos - t.head.pos).length < 0.3f) { if (!far && d.pos.y < floor && splashes.size < 60) splashes += Splash(Vec3(d.pos.x, floor + 0.002f, d.pos.z), 0f, d.snow); drops[i] = born(home, far) }
        }
        for (s in splashes) s.age += t.dt * (if (s.snow) 0.5f else 3f)
        splashes.removeAll { it.age >= 1 }
        stage.ambience.world(if (mode > 0 && sky.wet) Ambient.Kind.RAIN else null, 0.25f + 0.35f * force)
    }

    private fun born(home: Vec3, anywhere: Boolean): Drop {
        val snow = sky == Sky.SNOW || sky == Sky.SLEET && Random.nextBoolean()
        val a = Random.nextFloat() * 6.2832f
        val r = kotlin.math.sqrt(Random.nextFloat())
        val top = if (mode == 2) home.y + 1.0f else home.y - 0.02f
        val at = if (mode == 2) Vec3(home.x + cos(a) * r * R, top, home.z + sin(a) * r * R) else Vec3(home.x + cos(a) * r * 0.17f, top, home.z + sin(a) * r * 0.10f)
        val y = if (anywhere) floor + (top - floor) * Random.nextFloat() else top
        val speed = if (snow) 0.22f + 0.16f * Random.nextFloat() else (if (mode == 2) 4.2f else 1.5f) * (0.85f + 0.3f * Random.nextFloat())
        return Drop(Vec3(at.x, y, at.z), speed, a * 3, snow)
    }

    override fun draw(p: Painter, eye: Eye) {
        if (mode == 0) return
        if (mode == 1) {
            val sun = sky == Sky.CLEAR || sky == Sky.PARTLY
            if (sun) {
                val at = cloud + (if (sky == Sky.CLEAR) Vec3.ZERO else Vec3(-0.09f, 0.07f, -0.10f))
                p.lit(p.sphere, Pose(Quat.axisAngle(Vec3.UP, time * 0.1f), at).model(0.085f), if (night) 0xFFF3EBC8.toInt() else 0xFFFFC24A.toInt(), if (night) 0xFFB9B49C.toInt() else 0xFFFF8A2A.toInt(), if (night) Style.PLAIN else Style.SUN, emit = if (night) 0.5f else 1f)
                p.blend(true)
                p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - at), at), 0.42f, 0.42f, if (night) 0xFFCFD8FF.toInt() else 0xFFFFB347.toInt(), 0.21f, 0.35f)
                p.blend(false)
            }
            if (sky != Sky.CLEAR) {
                val c = when (sky) { Sky.THUNDER -> 0xFF6D7690.toInt(); Sky.RAIN, Sky.SLEET -> 0xFFA9B3C9.toInt(); Sky.PARTLY, Sky.SNOW -> 0xFFF4F6FB.toInt(); else -> 0xFFC9D0DF.toInt() }
                for ((i, b) in PUFFS.withIndex()) p.lit(p.sphere, Pose(Quat.IDENTITY, cloud + Vec3(b[0], b[1] + 0.004f * sin(time * 1.2f + i), b[2])).model(b[3], b[3] * 0.82f, b[3]), c, gloss = 0.05f, emit = (if (sky == Sky.SNOW || sky == Sky.PARTLY) 0.42f else 0.18f) + 0.6f * bolt)
            }
        }
        for (d in drops) if (d.snow) p.lit(p.sphere, Pose(Quat.IDENTITY, d.pos).model(if (mode == 2) 0.007f else 0.0045f), -1, gloss = 0f, emit = 0.55f)
        p.blend(true)
        for (d in drops) if (!d.snow) p.beam(d.pos, d.pos + Vec3.UP * (if (mode == 2) 0.16f else 0.045f), if (mode == 2) 0.007f else 0.0045f, 0xFFBFD8FF.toInt(), 0.55f)
        for (s in splashes) {
            val w = if (s.snow) 0.014f else (0.012f + 0.05f * s.age) * (if (mode == 2) 1.6f else 1f)
            p.shape(if (s.snow) Painter.SOFT else Painter.CURSOR, Pose(Painter.FLAT, s.pos), w, w, if (s.snow) -1 else 0xFFBFD8FF.toInt(), if (s.snow) w / 2 else 0f, 0.5f * (1 - s.age))
        }
        if (sky == Sky.FOG) for (i in 0 until 12) {
            val a = i * 2.4f + time * 0.05f
            val c = if (mode == 2) eye.pose.pos + Vec3(cos(a) * (1.2f + 0.1f * i), -0.5f + 0.09f * i, sin(a) * (1.2f + 0.1f * i)) else cloud + Vec3(cos(a) * 0.16f, -0.12f + 0.02f * i, sin(a) * 0.10f)
            val w = if (mode == 2) 2.2f else 0.34f
            p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - c), c), w, w * 0.5f, 0xFFDDE4F0.toInt(), w * 0.25f, 0.16f)
        }
        p.blend(false)
        if (sky == Sky.THUNDER && bolt > 0.3f && mode == 1) {
            var a = cloud - Vec3.UP * 0.04f
            p.blend(true)
            for (i in 0 until 5) { val b = Vec3(cloud.x + (if (i % 2 == 0) 0.035f else -0.02f), a.y - (cloud.y - floor) / 5.5f, cloud.z); p.beam(a, b, 0.016f, 0xFFFFE9A0.toInt(), bolt); a = b }
            p.blend(false)
        }
    }

    override fun stop() { stage.ambience.world(null, 0f) }

    private companion object {
        const val R = 1.5f
        val PUFFS = arrayOf(floatArrayOf(-0.13f, 0f, 0f, 0.062f), floatArrayOf(-0.05f, 0.035f, 0.01f, 0.085f), floatArrayOf(0.05f, 0.045f, -0.01f, 0.092f), floatArrayOf(0.13f, 0.005f, 0f, 0.066f), floatArrayOf(0f, -0.005f, 0.05f, 0.075f), floatArrayOf(-0.08f, -0.008f, -0.04f, 0.062f), floatArrayOf(0.08f, -0.008f, 0.045f, 0.060f), floatArrayOf(0.02f, 0f, -0.06f, 0.068f))
    }
}
