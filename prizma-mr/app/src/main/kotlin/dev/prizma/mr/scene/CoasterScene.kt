package dev.prizma.mr.scene

import android.opengl.GLES30
import dev.prizma.audio.Ambient
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.scene.Coaster
import dev.prizma.scene.CoasterShapes
import dev.prizma.scene.Ride
import dev.prizma.scene.Sparks
import dev.prizma.scene.TintedMesh
import kotlin.math.abs
import kotlin.math.pow

/** Американские горки: макет на столе, а если сесть в вагон, он вырастает до настоящего. */
class CoasterScene(stage: Stage) : Scene(stage) {
    private class Park(val track: Coaster, val rails: List<Mesh>, val thick: List<Mesh>, val scenery: Mesh) {
        val ride = Ride(track)
        val lo = Vec3(track.pos.minOf { it.x }, 0f, track.pos.minOf { it.z }); val hi = Vec3(track.pos.maxOf { it.x }, 0f, track.pos.maxOf { it.z })
        val mid = (lo + hi) * 0.5f
        val wide = hi.x - lo.x + 2 * EDGE; val deep = hi.z - lo.z + 2 * EDGE
        fun delete() { for (m in rails + thick + scenery) m.delete() }
    }

    private var park: Park? = null
    @Volatile var kind = Coaster.Kind.entries.getOrElse(stage.prefs.coaster) { Coaster.Kind.COAST }; private set
    /** Кабина стоит ровно и едет медленнее: так почти никого не укачивает. */
    @Volatile var calm = stage.prefs.coasterCalm; set(v) { field = v; stage.prefs.coasterCalm = v }
    /** Человек решил ехать. */
    @Volatile var aboard = false; private set
    @Volatile var changed: (() -> Unit)? = null
    val ready get() = park != null
    val going get() = park?.ride?.going == true
    val ride get() = park?.ride

    /** От макета на столе до настоящего размера. */
    private var zoom = 0f
    private val span = if (stage.prefs.stereo) 0.74f else if (sideways) 0.60f else 0.54f
    private var table = onTable(stage.head, span)
    private var home = level(stage.head)
    private var wait = 1.5f
    private var wish = false
    private var closed = false
    private var says = ""
    private var said = 0f
    private var wind = 0f
    private val first = CoasterShapes.car(true).load()
    private val next = CoasterShapes.car(false).load()
    private val points = Mesh(FloatArray(8), intArrayOf(3, 4, 1), null, GLES30.GL_POINTS)
    private val sparks = Sparks(500)
    private var pose = Pose.IDENTITY
    private var scale = 1f

    init { load(kind) }

    private fun TintedMesh.load() = Mesh(vertices, intArrayOf(3, 3, 4), indices)
    /** Куда ехать. В очках ровно вперёд, а телефон в руках держат чуть вниз: горки наклоняются вместе с ним. */
    private fun level(h: Pose): Pose {
        val f = Vec3(h.forward.x, 0f, h.forward.z)
        val yaw = Quat.facing(-(if (f.length < 0.2f) Vec3.FORWARD else f.normalized()))
        val down = if (stage.prefs.stereo) 0f else kotlin.math.asin(h.forward.y.coerceIn(-1f, 1f)).coerceIn(-0.75f, 0.35f)
        // Слева во весь экран стоит пульт, поэтому рельсы уходят в правую половину, а горизонт остаётся ровным.
        val aside = if (sideways) -kotlin.math.atan(0.34f * stage.viewX) else 0f
        return Pose(yaw * Quat.axisAngle(Vec3.RIGHT, down) * Quat.axisAngle(Vec3.UP, aside), h.pos)
    }

    fun load(k: Coaster.Kind) {
        kind = k; stage.prefs.coaster = k.ordinal
        // Тысячи деталей считаются в стороне, кадры не ждут.
        Thread {
            val t = Coaster(k); val thin = CoasterShapes.rails(t, 1f); val fat = CoasterShapes.rails(t, FAT); val trees = CoasterShapes.scenery(t)
            stage.gl {
                if (closed || kind != k) return@gl
                park?.delete()
                park = Park(t, thin.map { it.load() }, fat.map { it.load() }, trees.load())
                sparks.sparks.clear(); wait = 1.5f
                if (aboard && zoom >= 1f) wait = 1f
                if (wish) { wish = false; sit() } else changed?.invoke()
            }
        }.start()
    }

    /** Сесть в вагон или поехать ещё раз. */
    fun sit() {
        // Горки ещё строятся: человек поедет, как только они будут готовы.
        val p = park ?: run { wish = true; return }
        if (!aboard) { home = level(stage.head); p.ride.stop(); p.ride.start(); p.ride.stop(); stage.sounds.play(Sounds.Id.CHIME, 0.6f, 0.7f) }
        aboard = true; wait = 1f; says = ""; said = 0f
        changed?.invoke()
    }

    fun leave() {
        aboard = false; wish = false; wait = 1.5f; said = 0f
        park?.ride?.stop()
        changed?.invoke()
    }

    private fun say(s: String, t: Float) { says = s; said = t }

    private fun seat(p: Park): Pose { val s = p.ride.s; return if (calm) p.track.calm(s) else p.track.at(s) }

    /** Где в комнате лежит мир горок. */
    private fun settle(p: Park) {
        val small = span / maxOf(p.wide, p.deep)
        val rest = table.pos - table.rotate(p.mid * small) + table.rotate(Vec3(0f, BASE, 0f))
        if (zoom <= 0f) { pose = Pose(table.rot, rest); scale = small; return }
        val k = zoom * zoom * (3 - 2 * zoom)
        val c = seat(p); val eye = c.transform(SEAT)
        scale = small.pow(1 - k)
        val rot = Quat.slerp(table.rot, home.rot * c.rot.inverse(), k)
        // Место пассажира плавно переезжает со стола к глазам.
        val at = (rest + table.rotate(eye * small)).let { it + (home.pos - it) * k }
        pose = Pose(rot, at - rot.rotate(eye * scale))
    }

    override val focus get() = if (aboard || zoom > 0f) null else table.pos
    override val away get() = zoom > BIG
    override val dim get() = if (aboard) 0.6f else 0.9f
    override fun recenter(head: Pose) { if (aboard) home = level(head) else table = onTable(head, span) }

    override fun update(t: Tick) {
        val p = park ?: return
        said = (said - t.dt).coerceAtLeast(0f)
        zoom = (zoom + if (aboard) t.dt / 1.8f else -t.dt / 1.2f).coerceIn(0f, 1f)
        val r = p.ride
        if (!r.going && (zoom <= 0f || zoom >= 1f)) {
            // На станции поезд ждёт. После поездки ждёт решения человека.
            if (wait > 0f) { wait -= t.dt; if (wait <= 0f) { r.start(); changed?.invoke() } }
        }
        for (e in r.step(t.dt, if (aboard && calm) 0.65f else 1f)) if (aboard) event(e, r) else if (e == Ride.Event.FINISH) wait = 2.5f
        settle(p)

        if (aboard && zoom >= 1f && r.going) {
            val i = pose.inverse()
            r.aim(i.transform(t.head.pos), i.rotate(t.head.forward), t.dt)?.let { pop(it) }
            for (q in t.free()) if (q.press && !q.blocked) r.aim(i.transform(q.ray.origin), i.rotate(q.ray.dir), t.dt, true)?.let { pop(it); t.taken += q.id }
        }
        val w = if (aboard && zoom >= 1f) (r.speed / 24f).coerceIn(0.05f, 1f) else 0f
        if (abs(w - wind) > 0.04f || w == 0f && wind != 0f) { wind = w; stage.ambience.world(Ambient.Kind.WIND, w) }
        sparks.step(t.dt)
    }

    /** Где в комнате точка мира горок. */
    internal fun place(v: Vec3) = pose.transform(v * scale)

    private fun pop(b: Ride.Balloon) {
        sparks.confetti(b.at, 34, 5f)
        stage.sounds.play(Sounds.Id.POP, 0.9f, 0.9f + 0.03f * ((park?.ride?.score ?: 0) % 10))
        changed?.invoke()
    }

    private fun event(e: Ride.Event, r: Ride) {
        when (e) {
            Ride.Event.CLICK -> stage.sounds.play(Sounds.Id.TICK, 0.35f, 0.6f)
            Ride.Event.TOP -> say("Держись!", 1.6f)
            Ride.Event.DROP -> stage.sounds.play(Sounds.Id.ZAP, 0.35f, 0.4f)
            Ride.Event.FINISH -> {
                val best = stage.prefs.coasterBest
                if (r.score > best) stage.prefs.coasterBest = r.score
                say("Шаров: ${r.score} из ${r.balloons.size}" + if (r.score > best && best > 0) ". Рекорд!" else "", 7f)
                stage.sounds.play(Sounds.Id.ALERT)
                changed?.invoke()
            }
        }
    }

    override fun backdrop(p: Painter, eye: Eye, room: () -> Unit) {
        if (!away || park == null) return
        val i = pose.inverse(); val at = i.transform(eye.pose.pos) * (1 / scale)
        p.world(kind.ordinal, Vec3(at.x, at.y.coerceAtLeast(0.3f), at.z), i.rot)
    }

    override fun draw(p: Painter, eye: Eye) {
        val q = park ?: return
        val big = zoom > BIG
        val m = pose.model(scale); val up = pose.rotate(Vec3.UP); val ground = up dot pose.pos
        val k = kind.ordinal
        val rails = if (zoom > 0.75f) q.rails else q.thick
        val sun = if (big) pose.rotate(SUN[k]) else p.light
        if (!big) {
            // Подставка макета.
            val h = BASE * (scale / (span / maxOf(q.wide, q.deep)))
            fun slab(x: Float, z: Float, w: Float, d: Float, top: Float) = Pose(pose.rot, pose.transform(Vec3(x * scale, top - h / 2, z * scale))).model(w * scale, h, d * scale)
            val base = slab(q.mid.x, q.mid.z, q.wide, q.deep, 0f)
            p.shadowsBegin()
            p.shadow(p.box, base, up, (up dot table.pos) + 0.001f, 0.35f)
            p.shadowsEnd()
            p.lit(p.box, base, GROUND[k], gloss = if (k == 0) 1f else 0.2f)
            // У моря есть берег: станция стоит на песке.
            if (k == 0) { val z = q.hi.z + EDGE; p.lit(p.box, slab(q.mid.x, (z - 5f) / 2, q.wide, z + 5f, 0.0012f), 0xFFE0BC86.toInt(), gloss = 0.1f) }
        }
        p.shadowsBegin()
        val dark = if (big) DARK[k] else 0.28f
        val lift = if (big) 0.02f else 0.0016f
        for (r in rails) p.shadow(r, m, up, ground + lift, dark, sun)
        p.shadow(q.scenery, m, up, ground + lift, dark, sun)
        p.shadowsEnd()

        if (big) { p.haze = HAZE[k]; p.thick = 0.0075f / scale; p.ambient = LIGHT[k] }
        for (r in rails) p.lit(r, m, -1, style = Style.TINT, gloss = 0.7f, lightDir = sun)
        p.lit(q.scenery, m, -1, style = Style.TINT, gloss = 0.15f, lightDir = sun)
        val s = q.ride.s; val fat = if (rails === q.thick) FAT else 1f
        for (n in 0..2) {
            val c = if (n == 0 && aboard && zoom >= 0.75f) seat(q) else q.track.at(s - n * 2.55f * fat)
            p.lit(if (n == 0) first else next, (pose * Pose(c.rot, c.pos * scale)).model(scale * fat), -1, style = Style.TINT, gloss = 0.9f, lightDir = sun)
        }
        if (big) for (b in q.ride.balloons) {
            if (b.popped || b.s < s - 6 || b.s > s + 90) continue
            val at = pose.transform(b.at * scale)
            p.lit(p.sphere, Pose(pose.rot, at).model(0.52f * scale, 0.62f * scale, 0.52f * scale), 0xFF000000.toInt() or b.color, gloss = 1f, emit = 0.25f, lightDir = sun)
            p.lit(p.box, Pose(pose.rot, pose.transform((b.at - Vec3(0f, 1.25f, 0f)) * scale)).model(0.02f * scale, 1.3f * scale, 0.02f * scale), 0xFFF2F2F2.toInt(), lightDir = sun)
        }
        p.haze = Painter.CLEAR; p.thick = 0f; p.ambient = 1f

        p.blend(true)
        if (sparks.sparks.isNotEmpty()) { points.update(fire(), null); p.dots(points, true) }
        if (aboard && zoom >= 1f) {
            fun put(t: String, v: Vec3, h: Float, a: Float = 1f, c: Int = -1) { val at = home.transform(v); val e = eye.pose.pos - at; p.label(p.text(t, c, size = 72f), Pose(Quat.facing(e), at), h, a) }
            // Прицел: какой шар лопнет.
            q.ride.balloons.firstOrNull { !it.popped && it.hot > 0f }?.let { b -> val at = pose.transform(b.at * scale); p.shape(Painter.CURSOR, Pose(Quat.facing(eye.pose.pos - at), at), 2.2f, 2.2f, 0xFFFFB454.toInt()) }
            if (q.ride.going) put("${(q.ride.speed * 3.6f).toInt()} км/ч   ●  ${q.ride.score}", Vec3(0f, if (stage.prefs.stereo) 0.72f else minOf(0.72f, stage.viewY * 2f), -2.4f), if (stage.prefs.stereo) 0.15f else 0.10f, 0.9f)
            if (said > 0) put(says, Vec3(0f, 0.22f, -1.9f), 0.17f, minOf(1f, said * 2), 0xFFFFC73A.toInt())
        }
        p.blend(false)
    }

    /** Искры живут в мире горок и остаются позади вагона. */
    private fun fire(): FloatArray {
        val o = FloatArray(sparks.sparks.size * 8)
        for ((i, s) in sparks.sparks.withIndex()) {
            val k = i * 8; val v = pose.transform(s.pos * scale)
            o[k] = v.x; o[k + 1] = v.y; o[k + 2] = v.z
            for (c in 0..2) o[k + 3 + c] = (s.color shr (16 - 8 * c) and 255) / 255f
            o[k + 6] = minOf(1f, (1 - s.age / s.life) * 1.6f); o[k + 7] = s.size * 9 * scale
        }
        return o
    }

    override fun stop() {
        closed = true
        park?.delete(); for (m in listOf(first, next, points)) m.delete()
        stage.ambience.world(null, 0f)
    }

    companion object {
        private const val EDGE = 8f
        private const val BASE = 0.018f
        private const val FAT = 3f
        /** С этого места вместо комнаты виден мир горок. */
        private const val BIG = 0.7f
        private val SEAT = Vec3(0f, 1.3f, 0.32f)
        private val GROUND = intArrayOf(0xFF2F7D9E.toInt(), 0xFFA45A3E.toInt(), 0xFFC4D8E8.toInt())
        private val SUN = listOf(Vec3(0.25f, 0.55f, -0.8f).normalized(), Vec3(0.75f, 0.6f, -0.35f).normalized(), Vec3(0.3f, 0.9f, 0.25f).normalized())
        private val HAZE = listOf(Vec3(0.93f, 0.52f, 0.30f), Vec3(0.88f, 0.57f, 0.48f), Vec3(0.045f, 0.09f, 0.17f))
        private val LIGHT = floatArrayOf(0.85f, 0.95f, 0.60f)
        private val DARK = floatArrayOf(0.16f, 0.34f, 0.35f)
    }
}
