package dev.prizma.scene

import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Сколько осталось до ближайшего Нового года. */
object NewYear {
    fun left(now: LocalDateTime): Duration = Duration.between(now, LocalDateTime.of(now.year + 1, 1, 1, 0, 0))

    /** Первые сутки января это сам праздник. */
    fun today(now: LocalDateTime) = now.monthValue == 1 && now.dayOfMonth == 1

    fun text(now: LocalDateTime): String {
        if (today(now)) return "С Новым ${now.year} годом!"
        val d = left(now)
        val h = "%d:%02d:%02d".format(d.toHours() % 24, d.toMinutes() % 60, d.seconds % 60)
        return if (d.toDays() > 0) "До Нового года ${d.toDays()} ${plural(d.toDays().toInt(), "день", "дня", "дней")} $h" else "До Нового года $h"
    }

    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = n % 100; val b = n % 10
        return if (a in 11..14) many else when (b) { 1 -> one; in 2..4 -> few; else -> many }
    }
}

/** Ёлка высотой 1: подножие в нуле. Вершина сетки: место, нормаль, цвет и яркость (больше 1.5 светится сама). */
class FirTree(seed: Int = 24) {
    class Ball(val pos: Vec3, val size: Float, val color: Int)

    val green: FloatArray
    val balls: List<Ball>
    /** Лампочки гирлянды по спирали снизу вверх. */
    val lamps: List<Vec3>

    init {
        val r = Random(seed)
        val out = ArrayList<Float>(90000)
        fun put(a: Vec3, b: Vec3, c: Vec3, ca: FloatArray, cb: FloatArray, cc: FloatArray, up: Vec3? = null) {
            val n = up ?: ((b - a) cross (c - a)).normalized()
            for ((v, k) in listOf(a to ca, b to cb, c to cc)) { out += v.x; out += v.y; out += v.z; out += n.x; out += n.y; out += n.z; for (q in k) out += q }
        }
        fun rgb(x: Int, l: Float) = floatArrayOf((x shr 16 and 255) / 255f, (x shr 8 and 255) / 255f, (x and 255) / 255f, l)

        // Ствол.
        val bark = rgb(0x6B4A32, 1f)
        for (i in 0 until 10) {
            val a = 2 * PI.toFloat() * i / 10; val b = 2 * PI.toFloat() * (i + 1) / 10
            fun p(k: Float, y: Float, w: Float) = Vec3(sin(k) * w, y, cos(k) * w)
            put(p(a, 0f, 0.028f), p(b, 0f, 0.028f), p(b, 0.2f, 0.022f), bark, bark, bark)
            put(p(a, 0f, 0.028f), p(b, 0.2f, 0.022f), p(a, 0.2f, 0.022f), bark, bark, bark)
        }
        // Лапы: ярусы веток, каждая ветка это пучок иголок, который свисает и чуть загибается вверх на конце.
        var y = 0.13f
        var tier = 0
        while (y < 0.94f) {
            val reach = radius(y) * 1.12f
            val count = max(5, (22 * sqrt(reach / 0.36f)).toInt())
            val shift = r.nextFloat() * 6.28f
            for (i in 0 until count) {
                val a = shift + 2 * PI.toFloat() * (i + 0.35f * r.nextFloat()) / count
                val len = reach * (0.82f + 0.22f * r.nextFloat())
                val dir = Vec3(sin(a), 0f, cos(a)); val side = Vec3(cos(a), 0f, -sin(a))
                val tone = 0.75f + 0.35f * r.nextFloat()
                val dark = rgb(0x0F3B24, tone); val mid = rgb(0x1F6B3C, tone); val tip = rgb(0x4FA65C, tone)
                fun at(k: Float) = dir * (len * k) + Vec3(0f, y + 0.05f * (1 - k) - 0.075f * k * k * (reach / 0.36f + 0.3f) + 0.03f * k * k * k, 0f)
                val steps = 7
                for (s in 0 until steps) {
                    val k0 = s.toFloat() / steps; val k1 = (s + 1f) / steps
                    val w = 0.052f * (1.1f - 0.75f * k0) * (0.5f + 0.5f * reach / 0.36f)
                    val p0 = at(k0); val p1 = at(k1)
                    val n0 = if (k0 < 0.5f) dark else mid
                    // Три ряда иголок: в стороны и вверх, поэтому ветка объёмная с любого бока.
                    for (q in -1..1) {
                        val out0 = if (q == 0) Vec3(0f, w * 0.75f, 0f) else side * (w * q) + Vec3(0f, -w * 0.25f, 0f)
                        val end = p1 + out0 + dir * (w * 0.55f)
                        val norm = (Vec3.UP * 0.75f + dir * 0.45f + side * (0.35f * q)).normalized()
                        put(p0, p1, end, n0, n0, tip, norm)
                        put(p0, end, (p0 + p1) * 0.5f + out0 * 0.8f, n0, tip, mid, norm)
                    }
                }
            }
            y += 0.052f - 0.018f * y
            tier++
        }
        green = out.toFloatArray()

        balls = List(46) { i ->
            val h = 0.13f + 0.74f * ((i + 0.5f) / 46f).let { 1 - sqrt(1 - it * 0.98f) }
            val a = i * 2.39996f
            val w = radius(h) * 1.02f
            Ball(Vec3(sin(a) * w, h - 0.035f, cos(a) * w), 0.0165f + 0.006f * r.nextFloat(), i % 4)
        }
        lamps = List(LAMPS) { i ->
            val k = i / (LAMPS - 1f)
            val h = 0.12f + 0.80f * (1 - (1 - k) * (1 - k) * 0.55f - (1 - k) * 0.45f)
            val a = 2 * PI.toFloat() * 7.5f * k
            val w = radius(h) * 0.99f + 0.006f
            Vec3(sin(a) * w, h - 0.012f + 0.008f * sin(a * 5), cos(a) * w)
        }
    }

    /** Луч попал в ёлку: расстояние до места или null. Меряется в долях высоты. */
    fun cast(ray: Ray): Float? {
        var t = 0f
        for (i in 0 until 240) {
            val p = ray.at(t)
            if (p.y in 0.06f..1.02f) { val d = sqrt(p.x * p.x + p.z * p.z); if (d < radius(p.y) + 0.01f) return t }
            t += 0.02f * max(1f, (sqrt(p.x * p.x + p.z * p.z) - 0.6f) * 8)
            if (t > 40f) return null
        }
        return null
    }

    companion object {
        const val LAMPS = 150
        /** Толщина кроны на высоте [y]. */
        fun radius(y: Float) = (0.36f * (1.0f - (y - 0.10f) / 0.90f)).coerceIn(0.012f, 0.36f)
    }
}

/** Салют и конфетти. Всё летает в метрах комнаты. */
class Sparks(private val limit: Int = 2600) {
    class Spark(var pos: Vec3, var vel: Vec3, val color: Int, val size: Float, val life: Float, val drag: Float, val fall: Float, val twinkle: Boolean) { var age = 0f }
    class Rocket(var pos: Vec3, var vel: Vec3, var left: Float, val color: Int, val kind: Int, val force: Float)

    val sparks = ArrayList<Spark>()
    val rockets = ArrayList<Rocket>()
    private val r = Random(7)

    /** Ракета летит из [from] и раскрывается в [to]. */
    fun launch(from: Vec3, to: Vec3, force: Float = 1f, kind: Int = r.nextInt(KINDS), color: Int = COLORS[r.nextInt(COLORS.size)]) {
        val time = 0.65f + 0.25f * r.nextFloat()
        rockets += Rocket(from, (to - from) * (1 / time), time, color, kind, force)
    }

    private fun add(s: Spark) { if (sparks.size < limit) sparks += s }
    private fun dir(): Vec3 { while (true) { val v = Vec3(r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1); val l = v.length; if (l in 0.1f..1f) return v * (1 / l) } }

    fun burst(at: Vec3, color: Int, kind: Int, force: Float) {
        val second = COLORS[r.nextInt(COLORS.size)]
        when (kind) {
            // Шар.
            0 -> repeat(150) { add(Spark(at, dir() * (1.55f * force * (0.9f + 0.1f * r.nextFloat())), if (it % 3 == 0) second else color, 0.022f, 1.3f + 0.5f * r.nextFloat(), 1.9f, 0.35f, false)) }
            // Ива: золотые нити, которые долго падают.
            1 -> repeat(130) { add(Spark(at, dir() * (1.25f * force * (0.5f + 0.5f * r.nextFloat())), 0xFFC860, 0.018f, 2.2f + 0.8f * r.nextFloat(), 1.5f, 0.55f, true)) }
            // Кольцо с ядром.
            2 -> {
                val x = dir(); val y = (x cross dir()).normalized()
                repeat(70) { val a = it * 6.2832f / 70; add(Spark(at, (x * cos(a) + y * sin(a)) * (1.7f * force), color, 0.024f, 1.4f, 1.9f, 0.3f, false)) }
                repeat(50) { add(Spark(at, dir() * (0.6f * force), second, 0.022f, 1.2f, 1.8f, 0.3f, true)) }
            }
            // Пальма: несколько толстых хвостов.
            else -> repeat(11) { val d = dir(); repeat(14) { k -> add(Spark(at, d * (1.75f * force * (0.35f + 0.65f * k / 13f)), if (k > 10) 0xFFFFFF else color, 0.026f - 0.0009f * (13 - k), 1.5f + 0.4f * k / 13f, 1.8f, 0.5f, k < 7)) } }
        }
    }

    /** Хлопушка: бумажки летят вверх и медленно падают. */
    fun confetti(at: Vec3, count: Int = 90, force: Float = 1f) = repeat(count) {
        val d = (dir() * 0.55f + Vec3.UP).normalized()
        add(Spark(at, d * ((1.3f + 1.6f * r.nextFloat()) * force), COLORS[r.nextInt(COLORS.size)], 0.012f, 1.6f + 1.2f * r.nextFloat(), 2.2f, 1.1f, true))
    }

    /** Возвращает места, где только что раскрылись ракеты: там должен бахнуть звук. */
    fun step(dt: Float): List<Vec3> {
        val done = ArrayList<Vec3>()
        val it = rockets.iterator()
        while (it.hasNext()) {
            val k = it.next()
            k.pos += k.vel * dt; k.left -= dt
            add(Spark(k.pos, dir() * 0.08f, 0xFFD9A0, 0.013f, 0.45f, 1f, 0.4f, true))
            if (k.left <= 0) { it.remove(); done += k.pos; burst(k.pos, k.color, k.kind, k.force) }
        }
        val i = sparks.iterator()
        while (i.hasNext()) {
            val s = i.next()
            s.age += dt
            if (s.age >= s.life) { i.remove(); continue }
            s.vel = s.vel * exp(-s.drag * dt) - Vec3.UP * (s.fall * dt)
            s.pos += s.vel * dt
        }
        return done
    }

    companion object {
        const val KINDS = 4
        val COLORS = intArrayOf(0xFF5A5F, 0xFFB13D, 0x5CE07A, 0x4FA8FF, 0xC77BFF, 0xFF7AC8, 0x6FF2E6, 0xFFF1B8)
    }
}
