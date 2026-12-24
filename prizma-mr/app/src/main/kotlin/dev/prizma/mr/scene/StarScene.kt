package dev.prizma.mr.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.toDeg
import dev.prizma.core.toRad
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.sky.Astro
import dev.prizma.sky.Catalog
import dev.prizma.sky.City
import kotlin.math.roundToInt

/** Небо над головой: звёзды, созвездия и планеты там, где они стоят на самом деле, даже сквозь потолок. */
class StarScene(stage: Stage) : Scene(stage) {
    @Volatile var city: City = home(stage)
    /** Сдвиг времени от настоящего, часы. */
    @Volatile var hours = 0f
    /** Ручная поправка севера, градусы. */
    @Volatile var twist = 0f
    @Volatile var lines = true
    @Volatile var names = true
    @Volatile var through = true
    @Volatile var info = ""; private set

    private val sky = Catalog.load()
    private val points: Mesh
    private val figure: Mesh
    private val named = sky.stars.filter { it.name != null }
    private val press = HashMap<Int, Boolean>()
    private var turn = FloatArray(9)
    private var chosen: Thing? = null
    private var aimed: Thing? = null

    private class Thing(val name: String, val note: String, val dir: () -> Vec3)
    private class Wanderer(val body: Astro.Body) { var dir = Vec3.UP; var local = Vec3.UP }
    private val wanderers = Astro.Body.entries.map(::Wanderer)
    private var movedAt = 0L

    override val dim get() = if (through) 0.22f else 1f
    override val wantsNorth get() = true

    init {
        val v = FloatArray(sky.stars.size * 8)
        for ((i, s) in sky.stars.withIndex()) {
            val d = s.at.dir
            val t = s.tint.coerceIn(-0.3f, 1.8f)
            val k = Math.pow(10.0, -0.16 * (s.mag - 1.0)).toFloat()
            v[i * 8] = d.x; v[i * 8 + 1] = d.y; v[i * 8 + 2] = d.z
            // Голубые, белые и рыжие звёзды: цвет по температуре.
            v[i * 8 + 3] = (0.70f + t * 0.35f).coerceAtMost(1f); v[i * 8 + 4] = 0.86f - maxOf(0f, t - 0.6f) * 0.22f + minOf(t, 0.4f) * 0.2f; v[i * 8 + 5] = (1f - maxOf(0f, t - 0.1f) * 0.42f).coerceIn(0.35f, 1f)
            v[i * 8 + 6] = (k * 1.3f).coerceIn(0.28f, 1f)
            v[i * 8 + 7] = (1.0f * k).coerceIn(0.24f, 1.7f)
        }
        points = Mesh(v, intArrayOf(3, 4, 1), null, android.opengl.GLES30.GL_POINTS)
        val seg = sky.lines.flatMap { l -> l.zipWithNext { a, b -> a.dir to b.dir } }
        val lv = FloatArray(seg.size * 32)
        val li = ShortArray(seg.size * 6)
        for ((i, s) in seg.withIndex()) {
            val side = (s.first cross s.second).normalized() * 0.0011f
            // Линия не доходит до самих звёзд.
            val cut = (0.018f / (s.second - s.first).length.coerceAtLeast(0.01f)).coerceAtMost(0.3f)
            val a = s.first + (s.second - s.first) * cut
            val b = s.second - (s.second - s.first) * cut
            for ((j, p) in listOf(a - side, a + side, b + side, b - side).withIndex()) {
                val o = i * 32 + j * 8
                lv[o] = p.x; lv[o + 1] = p.y; lv[o + 2] = p.z
                lv[o + 3] = 0.52f; lv[o + 4] = 0.66f; lv[o + 5] = 1f; lv[o + 6] = 0.62f; lv[o + 7] = 0f
            }
            for ((j, k) in intArrayOf(0, 1, 2, 0, 2, 3).withIndex()) li[i * 6 + j] = (i * 4 + k).toShort()
        }
        figure = Mesh(lv, intArrayOf(3, 4, 1), li)
    }

    val now get() = System.currentTimeMillis() + (hours * 3_600_000f).toLong()

    private fun local(d: Vec3) = Astro.apply(turn, d)

    override fun update(t: Tick) {
        val ms = now
        if (t.timeNs - movedAt > 500_000_000L || movedAt == 0L) {
            movedAt = t.timeNs
            for (w in wanderers) w.dir = Astro.place(w.body, ms).dir
        }
        val m = Astro.toLocal(ms, city.lat, city.lon)
        val yaw = Quat.axisAngle(Vec3.UP, stage.north.yaw + declination + twist.toRad())
        for (c in 0..2) { val v = yaw.rotate(Vec3(m[c * 3], m[c * 3 + 1], m[c * 3 + 2])); turn[c * 3] = v.x; turn[c * 3 + 1] = v.y; turn[c * 3 + 2] = v.z }
        for (w in wanderers) w.local = local(w.dir)

        val look = t.pointers.firstOrNull { !it.blocked && it.id !in t.taken && it.id < Stage.GAZE }
        val dir = look?.ray?.dir ?: t.head.forward
        aimed = nearest(dir, if (look != null) 0.06f else 0.05f)
        for (p in t.free()) {
            val was = press[p.id] ?: false
            press[p.id] = p.press
            if (p.blocked || !p.press || was) continue
            nearest(p.ray.dir, if (p.id >= Stage.TOUCH) 0.09f else 0.07f)?.let { chosen = it; stage.sounds.play(Sounds.Id.TICK) }
        }
        val c = chosen ?: aimed
        info = if (c == null) "Наведи взгляд на звезду" else {
            val back = Quat.axisAngle(Vec3.UP, -(stage.north.yaw + declination + twist.toRad())).rotate(c.dir())
            val (alt, az) = Astro.horizon(back)
            "${c.name}: ${c.note}" + (if (alt < 0) ", сейчас за горизонтом" else ", ${Astro.side(az)}, высота ${alt.roundToInt()}°")
        }
    }

    private fun nearest(dir: Vec3, reach: Float): Thing? {
        var best: Thing? = null
        var score = 0f
        fun offer(d: Vec3, weight: Float, make: () -> Thing) {
            val off = (d - dir).length
            if (off > reach) return
            val s = (1 - off / reach) * weight
            if (s > score) { score = s; best = make() }
        }
        for (w in wanderers) offer(w.local, 3f) { Thing(w.body.title, note(w.body)) { w.local } }
        for (s in named) offer(local(s.at.dir), 1.6f - s.mag * 0.2f) { Thing(s.name!!, "звезда " + home(s.at)) { local(s.at.dir) } }
        return best
    }

    private fun home(p: dev.prizma.sky.Place) = sky.constellations.minByOrNull { (it.at.dir - p.dir).length }?.let { "рядом с созвездием ${it.name}" } ?: ""

    private fun note(b: Astro.Body) = when (b) {
        Astro.Body.SUN -> "наша звезда"
        Astro.Body.MOON -> { val (k, _) = Astro.moonPhase(now); "${Astro.moonName(now)}, освещена на ${(k * 100).roundToInt()} %" }
        else -> "планета"
    }

    override fun backdrop(p: Painter, eye: Eye, room: () -> Unit) {
        p.blend(true)
        if (lines) p.dome(figure, turn, false, 1f)
        p.dome(points, turn, true, 1f)
        p.blend(false)
    }

    override fun draw(p: Painter, eye: Eye) {
        val o = eye.pose.pos
        val sun = wanderers[0].local
        p.blend(true)
        for (w in wanderers) {
            if (w.local.y < -0.05f) continue
            val at = o + w.local * R
            when (w.body) {
                Astro.Body.SUN -> {
                    p.shape(Painter.SOFT, Pose(Quat.facing(-w.local), at), R * 0.34f, R * 0.34f, 0x70FFC860, R * 0.15f)
                    p.lit(p.sphere, Pose(Quat.IDENTITY, at).model(R * 0.022f), -1, style = Style.SUN, param = p.time)
                }
                Astro.Body.MOON -> p.solid { p.lit(p.sphere, Pose(Quat.facing(-w.local), at).model(R * 0.022f), 0xFFE9E6DA.toInt(), 0xFFB4B0A4.toInt(), Style.PLANET, 0f, lightDir = (sun - w.local).normalized()) }
                else -> {
                    val size = when (w.body) { Astro.Body.VENUS -> 0.017f; Astro.Body.JUPITER -> 0.015f; else -> 0.011f }
                    val c = when (w.body) { Astro.Body.MARS -> 0xFFFF9A6A.toInt(); Astro.Body.SATURN -> 0xFFFFE3A6.toInt(); Astro.Body.JUPITER -> 0xFFFFF0D8.toInt(); else -> -1 }
                    p.shape(Painter.SOFT, Pose(Quat.facing(-w.local), at), R * size * 1.6f, R * size * 1.6f, c, R * size * 0.7f)
                }
            }
        }
        val up = eye.pose.up
        fun label(text: String, d: Vec3, argb: Int, deg: Float, drop: Float, alpha: Float = 1f) {
            val at = d - up * drop
            p.label(p.text(text, argb, 0, 44f), Pose(eye.pose.rot, o + at * R), R * deg.toRad(), alpha)
        }
        val f = eye.pose.forward
        if (names) {
            for (c in sky.constellations) {
                val d = local(c.at.dir)
                val near = d dot f
                if (d.y < 0.02f || near < 0.80f || c.rank > 2) continue
                label(c.name.uppercase(), d, 0xFF8FA6E8.toInt(), if (c.rank == 1) 2.0f else 1.6f, 0f, ((near - 0.80f) * 10).coerceIn(0f, 0.8f))
            }
            for (s in named) {
                if (s.mag > 2.1f) continue
                val d = local(s.at.dir)
                if (d.y < 0f || (d dot f) < 0.82f) continue
                label(s.name!!, d, 0xFFE8ECFF.toInt(), 1.35f, 0.022f)
            }
        }
        for (w in wanderers) if (w.local.y > -0.02f && (w.local dot f) > 0.6f) label(w.body.title, w.local, Stage.AMBER, 1.6f, 0.045f)
        for (i in 0 until 8) {
            val d = Quat.axisAngle(Vec3.UP, stage.north.yaw + declination + twist.toRad() - i * 0.7853982f).rotate(Vec3.FORWARD)
            if ((d dot f) > 0.5f) label(SIDES[i], d + Vec3.UP * 0.02f, if (i == 0) 0xFFFF7A6A.toInt() else 0xFFFFD9A0.toInt(), if (i % 2 == 0) 2.6f else 1.5f, 0f)
        }
        (chosen ?: aimed)?.let { c ->
            val d = c.dir()
            if (d.y > -0.05f) p.shape(Painter.CURSOR, Pose(Quat.facing(-d), o + d * R), R * 0.05f, R * 0.05f, Stage.AMBER, 0f, 0.35f)
        }
        p.blend(false)
    }

    fun release() { chosen = null }

    /** Магнитный север не совпадает с настоящим: в Сибири разница доходит до 20 градусов. */
    private val declination: Float get() {
        val c = city
        if (c != declinedFor) { declinedFor = c; declined = android.hardware.GeomagneticField(c.lat.toFloat(), c.lon.toFloat(), 100f, System.currentTimeMillis()).declination.toRad() }
        return if (stage.north.known) declined else 0f
    }
    private var declinedFor: City? = null
    private var declined = 0f

    override fun stop() { points.delete(); figure.delete() }

    companion object {
        private const val R = 30f
        private val SIDES = listOf("Север", "СВ", "Восток", "ЮВ", "Юг", "ЮЗ", "Запад", "СЗ")

        fun home(stage: Stage): City {
            val z = java.util.TimeZone.getDefault()
            val saved = stage.prefs.city
            if (saved.startsWith("@")) { val p = saved.substring(1).split(','); return City("Здесь", p[0].toDouble(), p[1].toDouble(), z.id) }
            return City.ALL.firstOrNull { it.name == saved } ?: City.guess(z.id, z.rawOffset / 3_600_000.0)
        }
    }
}
