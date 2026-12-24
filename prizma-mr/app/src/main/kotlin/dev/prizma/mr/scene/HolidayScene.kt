package dev.prizma.mr.scene

import android.opengl.GLES30
import dev.prizma.audio.Melody
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import dev.prizma.mr.Keys
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.scene.FirTree
import dev.prizma.scene.MeshBuilder
import dev.prizma.scene.NewYear
import dev.prizma.scene.Sparks
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** Новый год в комнате: ёлка с гирляндой и подарками, снег, салют и отсчёт до полуночи. */
class HolidayScene(stage: Stage) : Scene(stage) {
    enum class Dress(val title: String, val balls: IntArray, val lamps: IntArray, val star: Int) {
        CLASSIC("Классика", intArrayOf(0xD8263A, 0xE9B13B, 0xD8263A, 0xF3E3B0), intArrayOf(0xFFC86A, 0xFF5A4F, 0xFFC86A, 0x7CFF9A), 0xFFFFC94A.toInt()),
        ICE("Лёд", intArrayOf(0x3C7DE0, 0xDCE9FA, 0x7FC4F5, 0xF6FAFF), intArrayOf(0x8FD0FF, 0xFFFFFF, 0x5AA0FF, 0xD0F0FF), 0xFFE4F2FF.toInt()),
        CANDY("Конфеты", intArrayOf(0xFF6FAE, 0x8E6BFF, 0x4FD8C4, 0xFFD25E), intArrayOf(0xFF7AC8, 0x6FF2E6, 0xC79BFF, 0xFFE27A), 0xFFFF9BD0.toInt()),
    }

    private class Gift(val at: Vec3, val size: Float, val turn: Float, val paper: Int, val ribbon: Int) { var open = 0f; var wish = "" }
    private class Flake(var pos: Vec3, val speed: Float, val phase: Float, val size: Float)

    private val tree = FirTree()
    private val green = Mesh(tree.green, TINTED, null)
    private var balls = dressed(Dress.CLASSIC)
    private val star = star()
    private val bow = MeshBuilder().torus(0.12f, 0.035f, 20, 8).build().upload()
    private val points = Mesh(FloatArray(8), DOTS, null, GLES30.GL_POINTS)
    private val sparks = Sparks()
    private val flakes = ArrayList<Flake>()
    private val keys = Keys(stage.prefs.sounds).start()

    @Volatile var big = true; set(v) { field = v; stage.gl { place(stage.head) } }
    @Volatile var dress = Dress.CLASSIC; set(v) { field = v; stage.gl { balls.delete(); balls = dressed(v) } }
    /** Как мигает гирлянда: 0 переливы, 1 бегущие огни, 2 вспышки, 3 ровный свет. */
    @Volatile var blink = 0
    /** Снег: 0 нет, 1 редкий, 2 метель. */
    @Volatile var snow = 1
    private var pose = Pose.IDENTITY
    private var height = 1.75f
    private var ground = 0f
    private var time = 0f
    private var flash = 0f
    /** Секунды до полуночи, когда её показывают, и сколько ещё греметь салюту. */
    private var midnight = -1f
    private var show = 0f
    private var nextShot = 0f
    private var greeting = 0f
    private var title = ""
    private var second = -1L
    private val busy = HashSet<Int>()
    private var wishes = WISHES.shuffled()
    private var wish = 0
    private val gifts = listOf(
        Gift(Vec3(-0.30f, 0f, 0.36f), 0.135f, 0.3f, 0xFFC92F3B.toInt(), 0xFFF5DFA0.toInt()), Gift(Vec3(0.02f, 0f, 0.44f), 0.110f, -0.2f, 0xFF2F6FD0.toInt(), 0xFFF4F7FF.toInt()),
        Gift(Vec3(0.31f, 0f, 0.34f), 0.150f, 0.55f, 0xFF2E9C5B.toInt(), 0xFFE8434F.toInt()), Gift(Vec3(0.46f, 0f, 0.05f), 0.105f, 0.1f, 0xFF8E5BE0.toInt(), 0xFFFFD25E.toInt()),
        Gift(Vec3(-0.47f, 0f, 0.06f), 0.115f, -0.5f, 0xFFF0B63A.toInt(), 0xFFB92A36.toInt()),
    )
    override val dim get() = if (show > 0 || midnight >= 0) 0.55f else 0.86f

    init { place(stage.head) }

    fun music(m: Melody?) = keys.play(m)
    /** Залп на несколько секунд. */
    fun salute(seconds: Float = 7f) { show = maxOf(show, seconds); nextShot = 0f }
    /** Полночь по заказу: десять секунд отсчёта и праздник. */
    fun strikeMidnight() { midnight = 10.99f; greeting = 0f }

    private fun place(look: Pose) {
        val head = beside(look)
        val s = stage.tracker?.surfaces.orEmpty()
        ground = floorY(s, head)
        height = if (big) 1.75f else 0.42f
        if (!big) { pose = onTable(look, 0.42f); return }
        val f = Vec3(head.forward.x, 0f, head.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
        val at = head.pos + f * 2.35f
        pose = Pose(Quat.facing(-f), Vec3(at.x, ground, at.z))
    }

    override val focus get() = pose.pos + Vec3.UP * (if (big) 0.9f else 0.12f)
    override fun recenter(head: Pose) = place(head)
    internal fun world(v: Vec3) = pose.transform(v * height)
    internal fun gift(i: Int) = world(gifts[i].at + Vec3.UP * (gifts[i].size * 0.5f))
    internal val opened get() = gifts.count { it.open > 0 }
    internal val flying get() = sparks.sparks.size + sparks.rockets.size

    override fun update(t: Tick) {
        time += t.dt
        keys.alive()
        flash = (flash - t.dt * 1.5f).coerceAtLeast(0f)
        val now = LocalDateTime.now()
        if (now.second.toLong() != second) { second = now.second.toLong(); title = NewYear.text(now); if (midnight < 0 && greeting <= 0 && NewYear.left(now).seconds < 10) midnight = NewYear.left(now).toMillis() / 1000f }
        if (midnight >= 0) {
            val was = floor(midnight)
            midnight -= t.dt
            if (floor(midnight) != was && midnight >= 1) stage.sounds.play(Sounds.Id.KNOCK, 0.9f, 0.8f)
            if (midnight < 1) { midnight = -1f; greeting = 24f; salute(20f); flash = 1f; stage.sounds.play(Sounds.Id.CHIME); for (g in 0..1) sparks.confetti(world(Vec3(if (g == 0) -0.5f else 0.5f, 0.1f, 0.2f)), 120, if (big) 1.6f else 1f) }
        }
        greeting -= t.dt

        // Салют гремит перед человеком, на разной высоте и глубине.
        if (show > 0) {
            show -= t.dt; nextShot -= t.dt
            if (nextShot <= 0) {
                nextShot = 0.22f + 0.4f * Random.nextFloat()
                val f = Vec3(t.head.forward.x, 0f, t.head.forward.z).let { if (it.length < 0.2f) Vec3.FORWARD else it.normalized() }
                val at = t.head.pos + Quat.axisAngle(Vec3.UP, (Random.nextFloat() - 0.5f) * 1.5f).rotate(f) * (2.2f + 1.3f * Random.nextFloat()) + Vec3.UP * (0.15f + 0.65f * Random.nextFloat())
                rocket(at)
            }
        }
        for (at in sparks.step(t.dt)) { flash = maxOf(flash, 0.35f); stage.sounds.play(Sounds.Id.BOOM, 0.65f, 0.8f + 0.5f * Random.nextFloat()) }

        for (g in gifts) if (g.open > 0) { g.open += t.dt; if (g.open > 9f) g.open = 0f }
        for (p in t.free()) {
            if (p.blocked) continue
            val i = pose.inverse()
            val r = Ray(i.transform(p.ray.origin) * (1 / height), i.rotate(p.ray.dir))
            val g = gifts.filter { it.open == 0f }.mapNotNull { g -> sphere(r, g.at + Vec3.UP * (g.size * 0.5f), g.size * 0.75f)?.let { g to it } }.minByOrNull { it.second }
            val crown = tree.cast(r)
            val near = g?.second ?: crown
            if (near != null) { t.aims[p.id] = p.ray.at(near * height); t.taken += p.id }
            val pressed = p.press && busy.add(p.id)
            if (!p.press) busy -= p.id
            if (!pressed) continue
            t.taken += p.id
            when {
                g != null -> { val b = g.first; b.open = 0.001f; b.wish = wishes[wish++ % wishes.size]; sparks.confetti(world(b.at + Vec3.UP * b.size), 70, if (big) 1.1f else 0.6f); stage.sounds.play(Sounds.Id.POP); stage.sounds.play(Sounds.Id.CHIME, 0.7f) }
                crown != null -> { flash = 1f; keys.voices.strike(CHORD[(crown * 1000).toInt().mod(CHORD.size)], 0.7f, dev.prizma.audio.Timbre.BOX) }
                // В пустоте: ракета туда, куда показали.
                else -> rocket(p.ray.at(2.6f))
            }
        }
        busy.retainAll { id -> t.pointers.any { it.id == id } }
        snowfall(t)
    }

    private fun rocket(at: Vec3) {
        val from = Vec3(at.x + (Random.nextFloat() - 0.5f) * 0.4f, ground + 0.05f, at.z)
        sparks.launch(from, at, 0.8f + 0.4f * Random.nextFloat())
        stage.sounds.play(Sounds.Id.ZAP, 0.18f, 0.55f)
    }

    private fun sphere(r: Ray, c: Vec3, radius: Float): Float? {
        val k = (c - r.origin) dot r.dir
        return if (k > 0 && (r.at(k) - c).length < radius) k else null
    }

    private fun snowfall(t: Tick) {
        val count = intArrayOf(0, 420, 1100)[snow]
        while (flakes.size > count) flakes.removeAt(flakes.size - 1)
        val c = t.head.pos
        while (flakes.size < count) flakes += Flake(c + Vec3((Random.nextFloat() - 0.5f) * 2 * R, (Random.nextFloat() - 0.5f) * 2.6f, (Random.nextFloat() - 0.5f) * 2 * R), 0.22f + 0.22f * Random.nextFloat(), Random.nextFloat() * 6.28f, 0.012f + 0.012f * Random.nextFloat())
        val wind = if (snow == 2) 0.35f else 0.05f
        for (f in flakes) {
            var p = f.pos + Vec3(sin(time * 1.2f + f.phase) * 0.12f + wind, -f.speed * (if (snow == 2) 1.6f else 1f), cos(time + f.phase * 2) * 0.12f) * t.dt
            // Снег идёт вокруг человека: вышедшая за край снежинка возвращается с другой стороны.
            if (p.y < ground) p = Vec3(p.x, c.y + 1.2f, p.z)
            p = Vec3(wrap(p.x, c.x), p.y, wrap(p.z, c.z))
            f.pos = p
        }
    }

    private fun wrap(x: Float, c: Float): Float = if (x - c > R) x - 2 * R else if (x - c < -R) x + 2 * R else x

    override fun draw(p: Painter, eye: Eye) {
        val m = pose.model(height)
        val up = pose.rotate(Vec3.UP)
        p.shadowsBegin()
        p.shadow(green, m, up, up dot pose.pos, 0.26f)
        for (g in gifts) p.shadow(p.box, box(g, 0.5f, g.size, g.size), up, up dot pose.pos, 0.26f)
        p.shadowsEnd()
        p.lit(green, m, -1, style = Style.TINT, gloss = 0.08f, emit = 0.10f * flash)
        p.lit(balls, m, -1, style = Style.TINT, gloss = 1.1f, emit = 0.12f + 0.3f * flash)
        val tip = Pose(Quat.axisAngle(Vec3.UP, time * 0.7f), world(Vec3(0f, 1.02f, 0f)))
        p.lit(star, tip.model(height * 0.055f), dress.star, gloss = 0.8f, emit = 0.55f)
        for (g in gifts) gift(p, g)

        p.blend(true)
        val at = tip.pos
        p.shape(Painter.SOFT, Pose(Quat.facing(eye.pose.pos - at), at), height * 0.34f, height * 0.34f, dress.star, height * 0.17f, 0.30f + 0.10f * sin(time * 2))
        p.dots(points.also { it.update(lamps(), null) }, true)
        if (sparks.sparks.isNotEmpty()) p.dots(points.also { it.update(fire(), null) }, true)
        if (flakes.isNotEmpty()) p.dots(points.also { it.update(white(), null) }, false)
        words(p, eye)
        p.blend(false)
    }

    private fun words(p: Painter, eye: Eye) {
        val above = world(Vec3(0f, 1.02f, 0f)) + Vec3.UP * (if (big) 0.20f else 0.10f)
        fun put(s: String, at: Vec3, h: Float, a: Float, color: Int = -1) { val d = eye.pose.pos - at; p.label(p.text(s, color, size = 72f), Pose(Quat.facing(Vec3(d.x, 0f, d.z)), at), h, a) }
        val h = if (big) 0.115f else 0.055f
        if (midnight >= 0) {
            val k = midnight - floor(midnight)
            put("${floor(midnight).toInt()}", above + Vec3.UP * h, h * (3.2f + 0.8f * k), minOf(1f, k * 3), dress.star)
        } else if (greeting > 0) {
            val y = LocalDateTime.now().let { if (NewYear.today(it)) it.year else it.year + 1 }
            put("С Новым $y годом!", above + Vec3.UP * h * 0.4f, h * 1.6f, minOf(1f, greeting), dress.star)
        } else put(title, above, h, 0.95f)
        for (g in gifts) if (g.open > 0) {
            val k = minOf(1f, g.open * 1.4f)
            put(g.wish, world(g.at) + Vec3.UP * (height * (0.24f + 0.16f * k)) + pose.rotate(Vec3(0f, 0f, 1f)) * (0.12f * height), if (big) 0.085f else 0.036f, minOf(k, (9f - g.open).coerceIn(0f, 1f)))
        }
    }

    private fun box(g: Gift, y: Float, w: Float, h: Float) = (pose * Pose(Quat.axisAngle(Vec3.UP, g.turn), (g.at + Vec3.UP * (y * g.size)) * height)).model(w * height, h * height, w * height)

    private fun gift(p: Painter, g: Gift) {
        val s = g.size
        val body = 0.78f
        p.lit(p.box, box(g, body / 2, s, s * body), g.paper, gloss = 0.5f)
        p.lit(p.box, (pose * Pose(Quat.axisAngle(Vec3.UP, g.turn), (g.at + Vec3.UP * (s * body / 2)) * height)).model(s * 0.18f * height, s * body * 1.002f * height, s * 1.01f * height), g.ribbon, gloss = 0.7f)
        p.lit(p.box, (pose * Pose(Quat.axisAngle(Vec3.UP, g.turn), (g.at + Vec3.UP * (s * body / 2)) * height)).model(s * 1.01f * height, s * body * 1.002f * height, s * 0.18f * height), g.ribbon, gloss = 0.7f)
        // Крышка подлетает, кувыркается и падает обратно.
        val k = g.open
        val jump = if (k in 0f..1.3f) sin(k / 1.3f * 3.1416f) else 0f
        val away = if (k > 0) minOf(1f, k / 1.3f).let { a -> if (k > 8.2f) (9f - k) / 0.8f else a } else 0f
        val lid = pose * Pose(Quat.axisAngle(Vec3.UP, g.turn), (g.at + Vec3(0f, s * (body + 0.11f) * (1 - away) + s * 0.11f * away + 0.34f * jump, s * 1.12f * away)) * height) * Pose(Quat.axisAngle(Vec3.RIGHT, jump * 2.6f), Vec3.ZERO)
        p.lit(p.box, lid.model(s * 1.08f * height, s * 0.22f * height, s * 1.08f * height), g.paper, gloss = 0.5f)
        p.lit(p.box, lid.model(s * 0.18f * height, s * 0.224f * height, s * 1.09f * height), g.ribbon, gloss = 0.7f)
        p.lit(p.box, lid.model(s * 1.09f * height, s * 0.224f * height, s * 0.18f * height), g.ribbon, gloss = 0.7f)
        for (q in intArrayOf(-1, 1)) p.lit(bow, (lid * Pose(Quat.axisAngle(Vec3.FORWARD, q * 0.55f) * Quat.axisAngle(Vec3.RIGHT, 1.5708f), Vec3(q * s * 0.13f, s * 0.21f, 0f) * height)).model(s * 1.25f * height), g.ribbon, gloss = 0.7f)
    }

    private fun lamps(): FloatArray {
        val out = FloatArray(tree.lamps.size * 8)
        for ((i, l) in tree.lamps.withIndex()) {
            val c = dress.lamps[i % 4]
            val k = when (blink) {
                0 -> 0.45f + 0.55f * sin(time * 1.6f + i % 4 * 1.57f)
                1 -> { val d = (i / 150f * 6 - time * 0.8f).mod(1f); 1f - d * 1.4f }
                2 -> if (Random(i * 31 + (time * 5).toInt()).nextFloat() < 0.35f) 1f else 0.15f
                else -> 0.85f
            }.coerceIn(0.12f, 1f).let { maxOf(it, flash) }
            dot(out, i, world(l), c, k, height * (0.016f + 0.016f * k))
        }
        return out
    }

    private fun fire(): FloatArray {
        val out = FloatArray(sparks.sparks.size * TAIL * 8)
        for ((i, s) in sparks.sparks.withIndex()) {
            val k = 1 - s.age / s.life
            val a = (if (k > 0.6f) 1f else k / 0.6f) * (if (s.twinkle && k < 0.5f) 0.45f + 0.55f * abs(sin(s.age * 31 + i)) else 1f)
            // В начале искра белая от жара, потом набирает цвет. За ней тянется хвост.
            for (q in 0 until TAIL) dot(out, i * TAIL + q, s.pos - s.vel * (0.028f * q), s.color, a * (1f - 0.27f * q), s.size * (1.1f + 1.3f * k) * (1f - 0.2f * q), white = if (q == 0) ((k - 0.88f) * 7).coerceIn(0f, 0.8f) else 0f)
        }
        return out
    }

    private fun white(): FloatArray {
        val out = FloatArray(flakes.size * 8)
        for ((i, f) in flakes.withIndex()) dot(out, i, f.pos, 0xFFFFFF, 0.85f * (((f.pos - stage.head.pos).length - 0.35f) * 4).coerceIn(0f, 1f), f.size)
        return out
    }

    private fun dot(o: FloatArray, i: Int, at: Vec3, rgb: Int, a: Float, size: Float, white: Float = 0f) {
        val k = i * 8
        o[k] = at.x; o[k + 1] = at.y; o[k + 2] = at.z
        for (c in 0..2) { val v = (rgb shr (16 - 8 * c) and 255) / 255f; o[k + 3 + c] = v + (1 - v) * white }
        o[k + 6] = a; o[k + 7] = size
    }

    private fun dressed(d: Dress): Mesh {
        val v = ArrayList<Float>(); val idx = ArrayList<Short>()
        for (b in tree.balls) {
            val s = MeshBuilder().ball(b.pos, b.size, 14, 10).build()
            val base = v.size / 10
            for (i in s.vertices.indices step 6) { for (q in 0..5) v += s.vertices[i + q]; val c = d.balls[b.color]; v += (c shr 16 and 255) / 255f; v += (c shr 8 and 255) / 255f; v += (c and 255) / 255f; v += 1f }
            for (i in s.indices) idx += (base + i).toShort()
        }
        return Mesh(v.toFloatArray(), TINTED, idx.toShortArray())
    }

    private fun star(): Mesh {
        val b = MeshBuilder()
        fun p(i: Int): Vec3 { val a = i * 0.62832f; val r = if (i % 2 == 0) 1f else 0.42f; return Vec3(sin(a) * r, cos(a) * r, 0f) }
        for (i in 0 until 10) for (z in floatArrayOf(0.28f, -0.28f)) if (z > 0) b.tri(Vec3(0f, 0f, z), p(i + 1), p(i)) else b.tri(Vec3(0f, 0f, z), p(i), p(i + 1))
        return b.build(5f).upload()
    }

    override fun stop() { keys.stop(); green.delete(); balls.delete(); star.delete(); bow.delete(); points.delete() }

    private companion object {
        const val R = 2.4f
        const val TAIL = 4
        val TINTED = intArrayOf(3, 3, 4)
        val DOTS = intArrayOf(3, 4, 1)
        val CHORD = intArrayOf(72, 76, 79, 84, 88, 91)
        val WISHES = listOf(
            "Пусть сбудется то,\nо чём давно мечтаешь", "Крепкого здоровья\nтебе и близким", "В этом году всё\nполучится с первого раза", "Больше поводов\nсмеяться до слёз",
            "Путешествие, которое\nзапомнится навсегда", "Рядом всегда будут\nсвои люди", "Удача уже в пути,\nоткрой ей дверь", "Время на себя\nкаждую неделю",
            "Смелости начать то,\nчто откладывал", "Тёплых вечеров\nи хороших новостей", "Денег хватит на всё,\nи ещё останется", "Новое увлечение,\nот которого горят глаза",
        )
    }
}
