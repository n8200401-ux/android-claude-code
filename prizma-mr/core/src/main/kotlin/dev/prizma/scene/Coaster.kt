package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/** Американские горки: замкнутая трасса в метрах, скорость по запасу высоты, крен по силам. Земля на высоте ноль. */
class Coaster(val kind: Kind) {
    enum class Kind(val title: String) { COAST("Берег"), CANYON("Петля"), FOREST("Сияние") }

    val length: Float
    val step: Float
    val size: Int
    val pos: Array<Vec3>
    private val along: Array<Vec3>
    private val up: Array<Vec3>
    /** Скорость, при которой пассажира просто прижимает к сиденью. */
    val pace: FloatArray
    /** Куда смотрит вагон, который всегда стоит ровно. */
    private val level: Array<Vec3>
    /** Во сколько раз человека прижимает сильнее обычного. */
    val force: FloatArray
    val top: Int
    /** Отрезок мёртвой петли или пустой. */
    val loop: IntRange

    init {
        val turn = if (kind == Kind.CANYON) drop(Vec3(66f, 3f, -96f), 17f, 6.5f, 6f) else emptyList()
        val rough = spread(curve(points(kind, turn)))
        val p = spread(soft(soft(rough, 9), 9))
        val n = p.size
        pos = p; size = n
        step = p.indices.sumOf { (p[(it + 1) % n] - p[it]).length.toDouble() }.toFloat() / n
        length = step * n
        along = Array(n) { (p[(it + 1) % n] - p[(it + n - 1) % n]).normalized() }
        val bend = Array(n) { (along[(it + 1) % n] - along[(it + n - 1) % n]) * (0.5f / step) }
        top = p.indices.maxBy { p[it].y }
        loop = if (turn.isEmpty()) IntRange.EMPTY else {
            fun near(v: Vec3) = (0 until n / 2).minBy { (p[it] - v).length }
            near(turn.first()) + 8..near(turn.last()) - 8
        }

        // На подъём тянет цепь, дальше вниз и вниз, трение понемногу съедает запас, в конце тормоз.
        pace = FloatArray(n) { i ->
            val free = if (i <= top) CHAIN else sqrt(max(4.5f * 4.5f, CHAIN * CHAIN + 2 * G * (p[top].y - p[i].y - (i - top) * step * 0.018f)))
            minOf(free, sqrt(1f + 2 * 2.2f * i * step), sqrt(1f + 2 * 6f * (n - i) * step))
        }

        val y = Vec3.UP
        val raw = Array(n) { i ->
            val side = (along[i] cross y).normalized()
            val push = tanh((bend[i] dot side) * pace[i] * pace[i] / G * 0.8f / 1.5f) * 1.5f
            if (i in loop) bend[i].normalized() else ((side cross along[i]) + side * push).normalized()
        }
        val calm = soft(raw, 16)
        up = Array(n) { i -> (calm[i] - along[i] * (calm[i] dot along[i])).normalized() }
        force = FloatArray(n) { (bend[it] * (pace[it] * pace[it] / G) + y).length }

        val flat = Array(n) { i ->
            if (i in loop) { val a = along[loop.first]; Vec3(a.x, 0f, a.z).normalized() } else Vec3(along[i].x, 0f, along[i].z).normalized()
        }
        val even = soft(flat, 20)
        level = Array(n) { Vec3(even[it].x, 0f, even[it].z).normalized() }
    }

    private inline fun <T> between(s: Float, mix: (Int, Int, Float) -> T): T {
        val q = s.mod(length) / step; val i = min(q.toInt(), size - 1)
        return mix(i, (i + 1) % size, q - i)
    }

    /** Место вагона: вперёд по рельсам, верх по крену. */
    fun at(s: Float) = between(s) { a, b, k -> Pose(look(lerp(along[a], along[b], k), lerp(up[a], up[b], k)), lerp(pos[a], pos[b], k)) }

    /** То же место, но вагон стоит ровно и только поворачивает. */
    fun calm(s: Float) = between(s) { a, b, k -> Pose(look(lerp(level[a], level[b], k), Vec3.UP), lerp(pos[a], pos[b], k)) }

    fun speed(s: Float) = between(s) { a, b, k -> lerp(pace[a], pace[b], k) }

    /** Расстояние до ближайшей точки рельсов. */
    fun distance(v: Vec3) = pos.minOf { (it - v).length }

    companion object {
        const val G = 9.8f
        const val CHAIN = 5.5f

        private fun lerp(a: Vec3, b: Vec3, k: Float) = a + (b - a) * k

        fun look(forward: Vec3, up: Vec3): Quat {
            val z = -forward.normalized(); val x = (up cross z).normalized()
            return Quat.fromBasis(x, z cross x, z)
        }

        /** Плавная кривая через точки по кругу. */
        private fun curve(p: List<Vec3>): Array<Vec3> {
            val out = ArrayList<Vec3>(); val n = p.size
            for (i in 0 until n) {
                val a = p[(i + n - 1) % n]; val b = p[i]; val c = p[(i + 1) % n]; val d = p[(i + 2) % n]
                val t1 = sqrt((b - a).length); val t2 = t1 + sqrt((c - b).length); val t3 = t2 + sqrt((d - c).length)
                for (k in 0 until 40) {
                    val t = t1 + (t2 - t1) * k / 40
                    val a1 = lerp(a, b, t / t1); val a2 = lerp(b, c, (t - t1) / (t2 - t1)); val a3 = lerp(c, d, (t - t2) / (t3 - t2))
                    out += lerp(lerp(a1, a2, t / t2), lerp(a2, a3, (t - t1) / (t3 - t1)), (t - t1) / (t2 - t1))
                }
            }
            return out.toTypedArray()
        }

        /** Точки через равные полметра. */
        private fun spread(p: Array<Vec3>): Array<Vec3> {
            val far = FloatArray(p.size + 1)
            for (i in p.indices) far[i + 1] = far[i] + (p[(i + 1) % p.size] - p[i]).length
            val n = (far.last() / 0.5f).toInt(); var j = 0
            return Array(n) { i ->
                val s = far.last() * i / n
                while (far[j + 1] < s) j++
                lerp(p[j], p[(j + 1) % p.size], (s - far[j]) / (far[j + 1] - far[j]).coerceAtLeast(1e-6f))
            }
        }

        private fun soft(p: Array<Vec3>, w: Int): Array<Vec3> {
            val k = FloatArray(2 * w + 1) { 0.5f - 0.5f * cos(2 * PI.toFloat() * (it + 1) / (2 * w + 2)) }; val sum = k.sum()
            return Array(p.size) { i -> var v = Vec3.ZERO; for (q in k.indices) v += p[(i + q - w).mod(p.size)] * (k[q] / sum); v }
        }

        /** Мёртвая петля каплей: внизу полого, наверху круто. Едет вправо по X и смещается вбок, чтобы не задеть себя. */
        private fun drop(c: Vec3, low: Float, high: Float, shift: Float): List<Vec3> {
            val n = 72; val x = FloatArray(n + 1); val y = FloatArray(n + 1)
            for (i in 0 until n) {
                val m = 2 * PI.toFloat() * (i + 0.5f) / n; val r = low + (high - low) * ((1 - cos(m)) / 2).pow(0.7f)
                x[i + 1] = x[i] + r * 2 * PI.toFloat() / n * cos(m); y[i + 1] = y[i] + r * 2 * PI.toFloat() / n * sin(m)
            }
            return (0..n step 6).map { val t = it.toFloat() / n; c + Vec3(x[it], y[it] - y[n] * t, shift * t * t * (3 - 2 * t)) }
        }

        private fun path(vararg v: Float) = List(v.size / 3) { Vec3(v[it * 3], v[it * 3 + 1], v[it * 3 + 2]) }

        private fun points(k: Kind, loop: List<Vec3>) = when (k) {
            Kind.COAST -> path(
                0f, 3f, 0f, 0f, 3f, -14f, 0f, 9f, -32f, 0f, 18f, -52f, 0f, 24f, -70f, 6f, 24.5f, -84f, 18f, 22f, -92f, 30f, 12f, -88f, 38f, 4f, -74f, 42f, 6f, -58f, 46f, 13f, -42f,
                52f, 14f, -28f, 62f, 9f, -18f, 74f, 5f, -22f, 82f, 5f, -36f, 78f, 9f, -50f, 66f, 13f, -60f, 58f, 12f, -72f, 60f, 7f, -86f, 72f, 3.5f, -98f, 88f, 4f, -100f, 100f, 8f, -90f,
                104f, 11f, -74f, 102f, 8f, -56f, 100f, 4f, -38f, 98f, 6f, -20f, 92f, 10f, -4f, 80f, 9f, 8f, 64f, 5f, 10f, 50f, 3.5f, 6f, 38f, 6f, 10f, 28f, 8f, 20f, 16f, 6f, 28f, 4f, 4f, 24f, 0f, 3f, 12f)
            Kind.CANYON -> path(0f, 3f, 0f, 0f, 3f, -14f, 0f, 10f, -32f, 0f, 20f, -54f, 1f, 27f, -74f, 6f, 30f, -88f, 16f, 28.5f, -96f, 28f, 20f, -98f, 40f, 9f, -97f, 54f, 3.6f, -96f) + loop + loop.last().let { e ->
                path(14f, 4f, 0f, 30f, 8f, 6f, 42f, 13f, 20f, 42f, 14f, 38f, 30f, 11f, 48f, 14f, 7f, 46f, 0f, 5f, 36f, -16f, 6f, 30f, -30f, 10f, 38f, -32f, 11f, 54f, -20f, 9f, 66f, -2f, 5f, 70f,
                    16f, 3.5f, 74f, 28f, 5f, 86f, 24f, 8f, 100f, 8f, 8f, 106f, -10f, 5f, 102f, -28f, 3.5f, 104f, -44f, 4.5f, 112f).map { Vec3(e.x + it.x, it.y, e.z + it.z) }
            } + path(20f, 6f, 26f, 6f, 4f, 24f, 0f, 3f, 12f)
            Kind.FOREST -> path(
                0f, 3f, 0f, 0f, 3f, -12f, -2f, 10f, -28f, -6f, 19f, -44f, -14f, 26f, -58f, -26f, 28f, -66f, -40f, 26f, -66f, -50f, 16f, -60f, -58f, 6f, -50f, -66f, 3.5f, -36f, -78f, 4f, -26f,
                -92f, 7f, -28f, -100f, 10f, -40f, -96f, 13f, -54f, -84f, 14f, -60f, -74f, 12f, -70f, -74f, 8f, -84f, -86f, 5f, -92f, -100f, 4f, -88f, -112f, 5f, -74f, -116f, 8f, -56f, -112f, 10f, -36f,
                -102f, 8f, -16f, -90f, 4.5f, -2f, -76f, 3.5f, 6f, -62f, 5f, 4f, -52f, 8f, -6f, -44f, 9f, -20f, -34f, 7f, -30f, -22f, 4.5f, -28f, -16f, 3.5f, -14f, -20f, 4f, 2f, -26f, 6f, 16f, -20f, 7f, 28f, -8f, 5f, 28f, -1f, 3.5f, 16f)
        }
    }
}

/** Поездка: разгон, подъём, спуски, тормоз. Шары вдоль трассы лопаются от взгляда. */
class Ride(val track: Coaster, seed: Int = 5) {
    enum class Event { CLICK, TOP, DROP, FINISH }
    class Balloon(val at: Vec3, val color: Int, val s: Float) { var hot = 0f; var popped = false }

    var s = 0f; private set
    var speed = 0f; private set
    var going = false; private set
    var score = 0; private set
    val height get() = track.at(s).pos.y
    val balloons: List<Balloon>
    private var tooth = 0

    init {
        val r = Random(seed); val out = ArrayList<Balloon>()
        var d = track.top * track.step + 12f
        while (d < track.length - 55f) {
            val c = track.at(d); val side = if (r.nextBoolean()) 1f else -1f
            // Немного выше взгляда и в стороне: вагон пролетает рядом, а не сквозь шар.
            for (far in floatArrayOf(4.2f, 6.5f, 9f)) {
                val v = c.pos + Vec3(c.right.x, 0f, c.right.z).normalized() * (side * far) + Vec3(0f, 1.5f + 2.5f * r.nextFloat(), 0f)
                if (v.y > 1.5f && track.distance(v) > 3.2f) { out += Balloon(v, COLORS[r.nextInt(COLORS.size)], d); break }
            }
            d += 15f + 6f * r.nextFloat()
        }
        balloons = out
    }

    fun start() { s = 0f; speed = 0f; going = true; score = 0; tooth = 0; for (b in balloons) { b.popped = false; b.hot = 0f } }
    fun stop() { going = false; speed = 0f }

    /** [rate] замедляет всё время поездки, если человеку так спокойнее. */
    fun step(dt: Float, rate: Float = 1f): List<Event> {
        if (!going) return emptyList()
        val out = ArrayList<Event>(2); val was = s; val high = track.top * track.step
        speed = track.speed(s) * rate
        s += speed * dt
        if (s < high && (s / 1.1f).toInt() != tooth) { tooth = (s / 1.1f).toInt(); out += Event.CLICK }
        if (was < high && s >= high) out += Event.TOP
        if (was < high + 9 && s >= high + 9) out += Event.DROP
        if (s >= track.length - 0.6f) { s = 0f; going = false; speed = 0f; out += Event.FINISH }
        return out
    }

    /** Человек смотрит из [eye] вдоль [dir]. Шар лопается, если задержать на нём взгляд на миг, а по нажатию сразу. */
    fun aim(eye: Vec3, dir: Vec3, dt: Float, press: Boolean = false): Balloon? {
        for (b in balloons) {
            if (b.popped) continue
            val v = b.at - eye; val d = v.length
            val near = max(if (press) 0.12f else 0.07f, 1.1f / d)
            if (d < REACH && (v dot dir) > 0 && (v cross dir).length < near * d) {
                if (!press) b.hot += dt
                if (press || b.hot > 0.12f) { b.popped = true; score++; return b }
            } else if (!press) b.hot = 0f
        }
        return null
    }

    companion object {
        const val REACH = 34f
        val COLORS = intArrayOf(0xFF5A5F, 0xFFB454, 0x4ED6A0, 0x55B8FF, 0xC58BFF, 0xFF7DB8)
    }
}

/** Сетки горок. [fat] толще рельсы и вагон: на столе настоящие были бы тоньше волоса. */
object CoasterShapes {
    /** Рельсы кусками, чтобы не упереться в число вершин. */
    fun rails(t: Coaster, fat: Float): List<TintedMesh> {
        val (rail, spine, post) = COLORS[t.kind.ordinal]
        val n = t.size; val piece = 90; val skip = if (fat > 1) 2 else 1
        return (0 until n step piece).map { from ->
            val m = TintedMesh(); val to = min(from + piece, n)
            val f = (from..to step skip).toMutableList().also { if (it.last() != to) it += to }.map { t.at(if (it == n) 0f else it * t.step) }
            for (x in floatArrayOf(-GAUGE, GAUGE)) m.add(tube(f, x * fat, 0f, 0.075f * fat, 6), rail)
            m.add(tube(f, 0f, -0.55f * fat, 0.17f * fat, 8), spine)
            val gap = (1.5f * fat / t.step).toInt()
            for (i in from until to) if (i % gap == 0) {
                val c = t.at(i * t.step)
                m.add(bar(c.transform(Vec3(-GAUGE * fat, -0.02f, 0f)), c.transform(Vec3(0f, -0.5f * fat, 0f)), 0.055f * fat, 4), spine)
                m.add(bar(c.transform(Vec3(GAUGE * fat, -0.02f, 0f)), c.transform(Vec3(0f, -0.5f * fat, 0f)), 0.055f * fat, 4), spine)
            }
            val leg = (9f / t.step).toInt()
            for (i in from until to) if (i % leg == leg / 2) legs(t, i, fat)?.let { m.add(it, post) }
            if (!t.loop.isEmpty()) for (k in floatArrayOf(0.36f, 0.5f, 0.64f)) { val i = (t.loop.first + (t.loop.last - t.loop.first) * k).toInt(); if (i in from until to) for (b in mast(t, i, fat)) m.add(b, post) }
            m
        }
    }

    /** Петлю держат мачты сбоку: рука от хребта в сторону, дальше стойка до земли. */
    private fun mast(t: Coaster, i: Int, fat: Float): List<Shape> {
        val c = t.at(i * t.step); val head = c.transform(Vec3(0f, -0.62f * fat, 0f)); val side = Vec3(c.right.x, 0f, c.right.z).normalized()
        return floatArrayOf(-1f, 1f).flatMap { s ->
            val arm = head + side * (s * 3.6f); val foot = head + side * (s * 5.6f)
            listOf(bar(head, arm, 0.16f * fat, 6), bar(arm, Vec3(foot.x, -0.4f, foot.z), 0.18f * fat, 6))
        }
    }

    /** Опора от хребта до земли, если под ней нет другой ветки. */
    private fun legs(t: Coaster, i: Int, fat: Float): Shape? {
        val c = t.at(i * t.step); val head = c.transform(Vec3(0f, -0.62f * fat, 0f))
        if (c.transform(Vec3.UP).y - c.pos.y < 0.25f || head.y < 0.6f) return null
        for (k in 0 until t.size step 2) {
            val o = t.pos[k]; val gap = abs(k - i).let { min(it, t.size - it) } * t.step; val near = hypot(o.x - head.x, o.z - head.z)
            // Рядом другая ветка или крутая стенка петли.
            if (gap > 8 && o.y < head.y && near < 2.6f * max(1f, fat * 0.7f) || o.y < head.y - 2.5f && near < 1.6f) return null
        }
        return bar(head, Vec3(head.x, -0.4f, head.z), 0.16f * fat, 6)
    }

    /** Труба вдоль трассы со сдвигом вбок и вверх. */
    private fun tube(f: List<Pose>, x: Float, y: Float, r: Float, sides: Int): Shape {
        val v = FloatArray(f.size * sides * 6); val idx = ShortArray((f.size - 1) * sides * 6); var q = 0
        for ((i, c) in f.withIndex()) for (k in 0 until sides) {
            val a = 2 * PI.toFloat() * k / sides; val d = Vec3(cos(a), sin(a), 0f)
            val p = c.transform(Vec3(x, y, 0f) + d * r); val n = c.rotate(d); val o = (i * sides + k) * 6
            v[o] = p.x; v[o + 1] = p.y; v[o + 2] = p.z; v[o + 3] = n.x; v[o + 4] = n.y; v[o + 5] = n.z
        }
        for (i in 0 until f.size - 1) for (k in 0 until sides) {
            val a = i * sides + k; val b = i * sides + (k + 1) % sides
            for (e in intArrayOf(a, a + sides, b + sides, a, b + sides, b)) idx[q++] = e.toShort()
        }
        return Shape(v, idx)
    }

    private fun bar(a: Vec3, b: Vec3, r: Float, sides: Int): Shape {
        val d = (b - a).normalized(); val u = if (abs(d.y) < 0.9f) Vec3.UP else Vec3.RIGHT
        val q = Coaster.look(d, u)
        return tube(listOf(Pose(q, a), Pose(q, b)), 0f, 0f, r, sides)
    }

    /** Вагон: нос смотрит в -Z, рельсы в начале координат. [front] первый в поезде. */
    fun car(front: Boolean): TintedMesh {
        val m = TintedMesh()
        // Ванна: пол, борта, спинка, а спереди скруглённый нос.
        m.add(MeshBuilder().soft(Vec3(-0.72f, 0.10f, -1.05f), Vec3(0.72f, 0.30f, 1.05f), 0.07f).build(), 0x20243A)
        for (s in intArrayOf(-1, 1)) m.add(MeshBuilder().soft(Vec3(min(0.62f * s, 0.76f * s), 0.16f, -1.0f), Vec3(max(0.62f * s, 0.76f * s), 0.66f, 1.05f), 0.06f).build(), BODY)
        m.add(MeshBuilder().soft(Vec3(-0.62f, 0.28f, 0.62f), Vec3(0.62f, 1.18f, 0.88f), 0.10f).build(), 0x2A2E48)
        m.add(MeshBuilder().soft(Vec3(-0.60f, 0.28f, 0.02f), Vec3(0.60f, 0.52f, 0.66f), 0.08f).build(), 0x3A4068)
        m.add(MeshBuilder().soft(Vec3(-0.76f, 0.14f, if (front) -1.75f else -1.12f), Vec3(0.76f, if (front) 0.62f else 0.70f, -0.92f), if (front) 0.22f else 0.08f, 5).build(), BODY)
        // Полоса и фары.
        if (front) {
            m.add(MeshBuilder().soft(Vec3(-0.11f, 0.60f, -1.55f), Vec3(0.11f, 0.635f, -0.96f), 0.015f).build(), 0xFFF3DC)
            for (s in intArrayOf(-1, 1)) m.add(MeshBuilder().ball(Vec3(0.46f * s, 0.42f, -1.69f), 0.11f, 12, 8).build(), 0xFFF0C0, 2f)
        }
        // Поручень.
        m.add(bar(Vec3(-0.6f, 0.80f, -0.42f), Vec3(0.6f, 0.80f, -0.42f), 0.035f, 8), 0xFFC73A)
        for (s in intArrayOf(-1, 1)) m.add(bar(Vec3(0.6f * s, 0.80f, -0.42f), Vec3(0.68f * s, 0.45f, -0.60f), 0.03f, 8), 0xFFC73A)
        for (s in intArrayOf(-1, 1)) for (z in floatArrayOf(-0.7f, 0.7f)) m.add(bar(Vec3((GAUGE - 0.05f) * s, 0.09f, z), Vec3((GAUGE + 0.09f) * s, 0.09f, z), 0.15f, 12), 0x15171F)
        return m
    }

    /** Деревья, скалы, острова. Ни одно не стоит на пути вагона. */
    fun scenery(t: Coaster, seed: Int = 9): TintedMesh {
        val r = Random(seed); val m = TintedMesh()
        val lo = Vec3(t.pos.minOf { it.x }, 0f, t.pos.minOf { it.z }); val hi = Vec3(t.pos.maxOf { it.x }, 0f, t.pos.maxOf { it.z })
        val taken = ArrayList<Vec3>()
        /** Место, где вещь радиуса [w] и высоты [h] ничего не задевает. */
        fun spot(w: Float, h: Float, edge: Float, shore: Float = 1e6f): Vec3? {
            repeat(40) {
                val v = Vec3(lo.x - edge + r.nextFloat() * (hi.x - lo.x + 2 * edge), 0f, lo.z - edge + r.nextFloat() * (hi.z - lo.z + 2 * edge))
                if (v.z > shore) return@repeat
                val free = t.pos.all { p -> hypot(p.x - v.x, p.z - v.z) > w + CLEAR || p.y > h + 3.5f } && taken.all { hypot(it.x - v.x, it.z - v.z) > w + it.y }
                if (free) { taken += Vec3(v.x, w, v.z); return v }
            }
            return null
        }
        when (t.kind) {
            Coaster.Kind.FOREST -> repeat(120) { val h = 5f + 8f * r.nextFloat(); spot(h * 0.22f, h, 8f)?.let { pine(m, it, h, r) } }
            Coaster.Kind.CANYON -> repeat(46) { val h = 4f + 22f * r.nextFloat() * r.nextFloat(); val w = 1.6f + h * 0.16f; spot(w, h, 8f)?.let { rock(m, it, w, h, r) } }
            Coaster.Kind.COAST -> {
                repeat(9) { val w = 4.5f + 3f * r.nextFloat(); spot(w, 8f, 6f)?.let { island(m, it, w, r) } }
                repeat(9) { spot(2.2f, 6f, 5f, -14f)?.let { boat(m, it, r) } }
            }
        }
        return m
    }

    private fun pine(m: TintedMesh, at: Vec3, h: Float, r: Random) {
        m.add(MeshBuilder().lathe(listOf(0.16f * h * 0.2f to 0f, 0.12f * h * 0.2f to h * 0.3f), 6, at).build(), 0x3A2A22)
        val shade = if (r.nextBoolean()) 0x1F4A40 else 0x27573F
        for (k in 0 until 3) {
            val y = h * (0.16f + 0.25f * k); val w = h * (0.22f - 0.055f * k)
            // Низ яруса зелёный, макушка в снегу.
            m.add(MeshBuilder().lathe(listOf(0f to y, w to y - h * 0.02f, w * 0.42f to y + h * 0.20f, 0f to y + h * 0.34f), 8, at).build()) { v -> if (v.y > y + h * 0.14f) 0xDCE9F4 else shade }
        }
    }

    private fun rock(m: TintedMesh, at: Vec3, w: Float, h: Float, r: Random) {
        val rows = 7; val turn = r.nextFloat() * 6.28f; val seed = r.nextFloat() * 50
        fun p(i: Int, j: Int): Vec3 {
            val a = turn + 2 * PI.toFloat() * (j % 9) / 9; val t = i / (rows - 1f)
            val k = (1.05f - 0.35f * t + 0.18f * sin(t * 9 + seed)) * (0.82f + 0.18f * sin((j % 9) * 2.4f + seed)) * w
            return at + Vec3(k * sin(a), h * t - 0.3f, k * cos(a))
        }
        val b = MeshBuilder()
        for (i in 0 until rows - 1) for (j in 0 until 9) b.quad(p(i, j), p(i, j + 1), p(i + 1, j + 1), p(i + 1, j))
        val cap = at + Vec3(0f, h - 0.1f, 0f)
        for (j in 0 until 9) b.tri(p(rows - 1, j), p(rows - 1, j + 1), cap)
        // Слои породы.
        m.add(b.build(20f)) { v -> val k = (v.y * 0.9f + sin(v.y * 2.1f) * 0.6f).toInt() % 3; if (k == 0) 0xB5623F else if (k == 1) 0x8E4536 else 0xD08A5A }
    }

    private fun island(m: TintedMesh, at: Vec3, w: Float, r: Random) {
        m.add(MeshBuilder().lathe(listOf(w to -0.4f, w * 0.86f to 0.25f, w * 0.5f to 0.8f, 0f to 1.0f), 16, at).build()) { v -> if (v.y > 0.6f) 0x5C8A3E else 0xD9B27A }
        repeat(2 + r.nextInt(2)) {
            val a = r.nextFloat() * 6.28f; val base = at + Vec3(sin(a), 0f, cos(a)) * (w * 0.35f) + Vec3(0f, 0.7f, 0f)
            val lean = Vec3(sin(a), 0f, cos(a)); val h = 4.5f + 1.8f * r.nextFloat()
            var c = base
            for (k in 1..5) { val n = base + Vec3(0f, h * k / 5, 0f) + lean * (0.09f * k * k * 0.5f); m.add(bar(c, n, 0.2f - 0.02f * k, 6), 0x7A5638); c = n }
            val b = MeshBuilder()
            for (k in 0 until 8) {
                // Лист с изломом: поднимается и свисает.
                val q = a + k * 0.785f; val d = Vec3(sin(q), 0f, cos(q)); val side = Vec3(d.z, 0f, -d.x) * 0.38f
                val mid = c + d * 1.4f + Vec3(0f, 0.35f, 0f); val end = c + d * 2.7f - Vec3(0f, 0.7f, 0f)
                b.tri(c, mid + side, mid - side); b.tri(mid - side, mid + side, end)
                b.tri(c, mid - side, mid + side); b.tri(mid + side, mid - side, end)
            }
            m.add(b.build(), 0x3E8A46)
        }
    }

    private fun boat(m: TintedMesh, at: Vec3, r: Random) {
        val a = r.nextFloat() * 6.28f; val f = Vec3(sin(a), 0f, cos(a)); val s = Vec3(f.z, 0f, -f.x)
        fun v(x: Float, y: Float, z: Float) = at + s * x + f * z + Vec3(0f, y, 0f)
        val hull = MeshBuilder().apply {
            val l = v(-0.8f, 0.7f, -1.7f); val k = v(0.8f, 0.7f, -1.7f); val nose = v(0f, 0.9f, 2.3f); val dl = v(-0.5f, -0.3f, -1.5f); val dr = v(0.5f, -0.3f, -1.5f); val dn = v(0f, -0.3f, 1.6f)
            quad(l, dl, dn, nose); quad(nose, dn, dr, k); quad(k, dr, dl, l); tri(l, nose, k)
        }.build()
        m.add(hull, 0xF4F1E8)
        m.add(bar(v(0f, 0.6f, 0.2f), v(0f, 5.6f, 0.2f), 0.06f, 6), 0x6B4A32)
        val c = intArrayOf(0xFF6B5E, 0xFFFFFF, 0xFFC35A)[r.nextInt(3)]
        m.add(MeshBuilder().apply { val p = v(0f, 1.2f, 0.1f); val q = v(0.35f, 1.2f, -1.8f); val t = v(0f, 5.4f, 0.1f); tri(p, q, t); tri(q, p, t); val j = v(0f, 1.1f, 2.0f); val e = v(0.25f, 1.2f, 0.35f); val o = v(0f, 4.6f, 0.3f); tri(j, e, o); tri(e, j, o) }.build(), c)
    }

    const val GAUGE = 0.55f
    /** Столько места остаётся до пассажира с вытянутой рукой. */
    const val CLEAR = 2.4f
    private const val BODY = 0xE33B4E
    private val COLORS = listOf(Triple(0xFFF3DC, 0xFF6B4A, 0xE9EDF5), Triple(0xFFD27A, 0x3A9FB5, 0x5B4A66), Triple(0xBFE9FF, 0x6A5BE0, 0x8FA6C4))
}
