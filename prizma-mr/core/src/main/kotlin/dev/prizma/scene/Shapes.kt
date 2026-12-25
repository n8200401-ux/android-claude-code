package dev.prizma.scene

import dev.prizma.chess.Piece
import dev.prizma.core.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Готовая сетка: 6 чисел на вершину (место, нормаль) и треугольники против часовой стрелки снаружи. */
class Shape(val vertices: FloatArray, val indices: ShortArray)

/** Копит треугольники и сам считает нормали: пологие стыки сглаживает, острые рёбра оставляет. */
class MeshBuilder {
    private val tris = ArrayList<Vec3>()

    fun tri(a: Vec3, b: Vec3, c: Vec3) {
        if (((b - a) cross (c - a)).length < 1e-9f) return
        tris += a; tris += b; tris += c
    }

    fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3) { tri(a, b, c); tri(a, c, d) }

    /** Тело вращения вокруг Y. Профиль от низа к верху: радиус и высота. */
    fun lathe(profile: List<Pair<Float, Float>>, sides: Int = 28, at: Vec3 = Vec3.ZERO) = apply {
        for (i in 0 until profile.size - 1) {
            val (r0, y0) = profile[i]
            val (r1, y1) = profile[i + 1]
            for (s in 0 until sides) {
                val a = 2 * PI.toFloat() * s / sides
                val b = 2 * PI.toFloat() * ((s + 1) % sides) / sides
                fun p(r: Float, y: Float, t: Float) = if (r < 1e-5f) at + Vec3(0f, y, 0f) else at + Vec3(r * sin(t), y, r * cos(t))
                quad(p(r0, y0, a), p(r0, y0, b), p(r1, y1, b), p(r1, y1, a))
            }
        }
    }

    fun ball(c: Vec3, r: Float, sides: Int = 14, rings: Int = 8, squash: Float = 1f) = apply {
        lathe((0..rings).map { val a = PI.toFloat() * (it.toFloat() / rings - 0.5f); r * cos(a) to r * sin(a) * squash }, sides, c)
    }

    fun box(lo: Vec3, hi: Vec3) = apply {
        fun p(i: Int) = Vec3(if (i and 1 == 0) lo.x else hi.x, if (i and 2 == 0) lo.y else hi.y, if (i and 4 == 0) lo.z else hi.z)
        quad(p(0), p(2), p(3), p(1)); quad(p(4), p(5), p(7), p(6))
        quad(p(0), p(1), p(5), p(4)); quad(p(2), p(6), p(7), p(3))
        quad(p(0), p(4), p(6), p(2)); quad(p(1), p(3), p(7), p(5))
    }

    /** Ящик со скруглёнными рёбрами радиуса [r]: подушка, столешница, дверца. */
    fun soft(lo: Vec3, hi: Vec3, r: Float, seg: Int = 3) = apply {
        val c = (lo + hi) * 0.5f; val h = (hi - lo) * 0.5f
        val q = minOf(r, h.x * 0.98f, minOf(h.y, h.z) * 0.98f)
        val rows = 2 * (seg + 1); val cols = 4 * (seg + 1)
        fun p(i: Int, j: Int): Vec3 {
            val up = i > seg
            val lat = PI.toFloat() / 2 * if (up) (i - seg - 1) / seg.toFloat() else i / seg.toFloat() - 1
            val k = (j % cols) / (seg + 1); val lon = PI.toFloat() / 2 * (k + (j % cols) % (seg + 1) / seg.toFloat())
            val mid = PI.toFloat() / 2 * (k + 0.5f)
            fun s(v: Float) = if (v > 0) 1f else -1f
            return c + Vec3(s(sin(mid)) * (h.x - q) + q * cos(lat) * sin(lon), (if (up) 1f else -1f) * (h.y - q) + q * sin(lat), s(cos(mid)) * (h.z - q) + q * cos(lat) * cos(lon))
        }
        for (i in 0 until rows - 1) for (j in 0 until cols) quad(p(i, j), p(i, j + 1), p(i + 1, j + 1), p(i + 1, j))
        val e = seg + 1
        quad(p(rows - 1, 0), p(rows - 1, e), p(rows - 1, 2 * e), p(rows - 1, 3 * e))
        quad(p(0, 3 * e), p(0, 2 * e), p(0, e), p(0, 0))
    }

    /** Кусок кольца от угла [a0] до [a1]. */
    fun arc(rIn: Float, rOut: Float, y0: Float, y1: Float, a0: Float, a1: Float, steps: Int = 4) = apply {
        fun p(r: Float, y: Float, a: Float) = Vec3(r * sin(a), y, r * cos(a))
        for (i in 0 until steps) {
            val a = a0 + (a1 - a0) * i / steps
            val b = a0 + (a1 - a0) * (i + 1) / steps
            quad(p(rOut, y0, a), p(rOut, y0, b), p(rOut, y1, b), p(rOut, y1, a))
            quad(p(rIn, y0, b), p(rIn, y0, a), p(rIn, y1, a), p(rIn, y1, b))
            quad(p(rOut, y1, a), p(rOut, y1, b), p(rIn, y1, b), p(rIn, y1, a))
            quad(p(rIn, y0, a), p(rIn, y0, b), p(rOut, y0, b), p(rOut, y0, a))
        }
        quad(p(rIn, y0, a0), p(rOut, y0, a0), p(rOut, y1, a0), p(rIn, y1, a0))
        quad(p(rOut, y0, a1), p(rIn, y0, a1), p(rIn, y1, a1), p(rOut, y1, a1))
    }

    fun torus(r: Float, tube: Float, sides: Int = 40, around: Int = 10) = apply {
        fun p(i: Int, j: Int): Vec3 {
            val a = 2 * PI.toFloat() * (i % sides) / sides
            val b = 2 * PI.toFloat() * (j % around) / around
            val k = r + tube * cos(b)
            return Vec3(k * sin(a), tube * sin(b), k * cos(a))
        }
        for (i in 0 until sides) for (j in 0 until around) quad(p(i, j), p(i + 1, j), p(i + 1, j + 1), p(i, j + 1))
    }

    /** Объёмная фигура по силуэту сбоку (z вперёд, y вверх): к бокам контур плавно сжимается. */
    fun pillow(outline: List<Pair<Float, Float>>, half: Float, thickness: (Float) -> Float, inset: Float) = apply {
        val n = outline.size
        val area = outline.indices.sumOf { i -> val (x0, y0) = outline[i]; val (x1, y1) = outline[(i + 1) % n]; (x0 * y1 - x1 * y0).toDouble() }
        val pts = if (area > 0) outline else outline.reversed()
        val normals = List(n) { i ->
            val a = pts[(i + n - 1) % n]
            val b = pts[(i + 1) % n]
            val dx = b.first - a.first
            val dy = b.second - a.second
            val l = kotlin.math.hypot(dx, dy).coerceAtLeast(1e-6f)
            -dy / l to dx / l
        }
        val layers = 7
        fun ring(l: Int): List<Vec3> {
            val t = -1f + 2f * l / (layers - 1)
            val w = sin(t * PI.toFloat() / 2)
            val shrink = (1 - cos(t * PI.toFloat() / 2)) * inset
            return pts.indices.map { i ->
                val z = pts[i].first + normals[i].first * shrink
                val y = pts[i].second + normals[i].second * shrink
                Vec3(w * half * thickness(y), y, z)
            }
        }
        val rings = (0 until layers).map(::ring)
        // Контур обходится против часовой стрелки в плоскости (z, y), если смотреть со стороны -X.
        for (l in 0 until layers - 1) for (i in 0 until n) {
            val j = (i + 1) % n
            quad(rings[l][i], rings[l + 1][i], rings[l + 1][j], rings[l][j])
        }
        for ((a, b, c) in triangulate(pts)) {
            tri(rings[0][a], rings[0][b], rings[0][c])
            tri(rings[layers - 1][a], rings[layers - 1][c], rings[layers - 1][b])
        }
    }

    /** Сшивает треугольники в сетку. Всё на простых массивах: сцены собирают сетки на ходу, и задержка была бы видна рывком. */
    fun build(creaseDeg: Float = 38f): Shape {
        val limit = cos(creaseDeg * PI.toFloat() / 180f)
        val n = tris.size
        // Грани: нормаль по площади и она же единичной длины.
        val f = FloatArray(n); val u = FloatArray(n)
        for (i in 0 until n step 3) {
            val c = (tris[i + 1] - tris[i]) cross (tris[i + 2] - tris[i]); val e = c.normalized()
            f[i] = c.x; f[i + 1] = c.y; f[i + 2] = c.z; u[i] = e.x; u[i + 1] = e.y; u[i + 2] = e.z
        }
        // Одинаковые точки получают общий номер.
        var size = 64
        while (size < n * 2) size *= 2
        val table = IntArray(size) { -1 }
        val at = IntArray(n * 3); var points = 0
        val id = IntArray(n)
        for (i in 0 until n) {
            val x = (tris[i].x * 20000).toInt(); val y = (tris[i].y * 20000).toInt(); val z = (tris[i].z * 20000).toInt()
            var h = x * 73856093 xor y * 19349663 xor z * 83492791
            h = (h xor (h ushr 15)) and size - 1
            while (true) {
                val q = table[h]
                if (q < 0) { table[h] = points; at[points * 3] = x; at[points * 3 + 1] = y; at[points * 3 + 2] = z; id[i] = points++; break }
                if (at[q * 3] == x && at[q * 3 + 1] == y && at[q * 3 + 2] == z) { id[i] = q; break }
                h = h + 1 and size - 1
            }
        }
        // Какие грани сходятся в каждой точке.
        val first = IntArray(points + 1)
        for (q in id) first[q + 1]++
        for (q in 0 until points) first[q + 1] += first[q]
        val fill = first.copyOf(); val around = IntArray(n)
        for (i in 0 until n) around[fill[id[i]]++] = i / 3 * 3

        val out = FloatArray(n * 6); var count = 0
        val head = IntArray(points) { -1 }; val next = IntArray(n); val turn = LongArray(n)
        val idx = ShortArray(n)
        for (i in 0 until n) {
            val o = i / 3 * 3; val q = id[i]
            var sum = Vec3.ZERO
            for (k in first[q] until first[q + 1]) {
                val g = around[k]
                if (u[g] * u[o] + u[g + 1] * u[o + 1] + u[g + 2] * u[o + 2] > limit) sum += Vec3(f[g], f[g + 1], f[g + 2])
            }
            sum = sum.normalized()
            val key = side(sum.x) shl 42 or (side(sum.y) shl 21) or side(sum.z)
            var v = head[q]
            while (v >= 0 && turn[v] != key) v = next[v]
            if (v < 0) {
                v = count++
                turn[v] = key; next[v] = head[q]; head[q] = v
                val p = tris[i]
                out[v * 6] = p.x; out[v * 6 + 1] = p.y; out[v * 6 + 2] = p.z; out[v * 6 + 3] = sum.x; out[v * 6 + 4] = sum.y; out[v * 6 + 5] = sum.z
            }
            idx[i] = v.toShort()
        }
        check(count < 65536)
        return Shape(out.copyOf(count * 6), idx)
    }

    private fun side(v: Float) = (v * 0.05f * 20000).toInt().toLong() and 0x1FFFFF

    companion object {
        /** Отрезание ушей: многоугольник без самопересечений, обход против часовой стрелки. */
        fun triangulate(p: List<Pair<Float, Float>>): List<Triple<Int, Int, Int>> {
            fun cross(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) =
                (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)
            val left = p.indices.toMutableList()
            val out = ArrayList<Triple<Int, Int, Int>>()
            var guard = 0
            while (left.size > 3 && guard++ < 10000) {
                val n = left.size
                val i = left.indices.firstOrNull { i ->
                    val a = left[(i + n - 1) % n]
                    val b = left[i]
                    val c = left[(i + 1) % n]
                    cross(p[a], p[b], p[c]) > 0 && left.none { q ->
                        q != a && q != b && q != c && cross(p[a], p[b], p[q]) >= 0 && cross(p[b], p[c], p[q]) >= 0 && cross(p[c], p[a], p[q]) >= 0
                    }
                } ?: break
                out += Triple(left[(i + n - 1) % n], left[i], left[(i + 1) % n])
                left.removeAt(i)
            }
            if (left.size == 3) out += Triple(left[0], left[1], left[2])
            return out
        }
    }
}

/** Шахматные фигуры в духе классического набора Стаунтона. Единица длины это клетка. */
object ChessShapes {
    fun piece(kind: Int): Shape {
        val b = MeshBuilder()
        when (kind) {
            Piece.PAWN -> {
                b.lathe(foot(0.29f) + listOf(0.15f to 0.27f, 0.115f to 0.36f, 0.10f to 0.47f, 0.105f to 0.53f, 0.17f to 0.56f, 0.175f to 0.585f, 0.10f to 0.61f) + dome(0.76f, 0.155f, -0.93f))
            }
            Piece.KNIGHT -> {
                b.lathe(foot(0.32f) + listOf(0.24f to 0.26f, 0.235f to 0.30f, 0f to 0.31f))
                b.pillow(HORSE, 0.155f, { y -> if (y < 0.55f) 1.15f - 0.3f * (y - 0.25f) else 1.06f - 0.45f * (y - 0.55f) }, 0.055f)
                for (s in intArrayOf(-1, 1)) {
                    b.ball(Vec3(0.105f * s, 0.93f, -0.055f), 0.024f, 8, 5)
                    b.ball(Vec3(0.052f * s, 0.745f, -0.305f), 0.014f, 6, 4)
                }
            }
            Piece.BISHOP -> {
                b.lathe(
                    foot(0.31f) + listOf(0.17f to 0.28f, 0.125f to 0.40f, 0.105f to 0.58f, 0.105f to 0.72f, 0.19f to 0.755f, 0.195f to 0.78f, 0.12f to 0.81f, 0.13f to 0.83f, 0.105f to 0.85f) +
                        listOf(0.150f to 0.90f, 0.172f to 0.97f, 0.160f to 1.05f, 0.115f to 1.14f, 0.062f to 1.20f, 0.036f to 1.215f) + dome(1.255f, 0.045f, -0.6f),
                )
            }
            Piece.ROOK -> {
                b.lathe(
                    foot(0.33f) + listOf(0.21f to 0.28f, 0.180f to 0.42f, 0.168f to 0.64f, 0.178f to 0.72f, 0.235f to 0.76f, 0.24f to 0.79f, 0.25f to 0.92f, 0.17f to 0.92f, 0.165f to 0.86f, 0f to 0.85f),
                )
                for (i in 0 until 6) {
                    val a = i * PI.toFloat() / 3
                    b.arc(0.17f, 0.25f, 0.918f, 1.02f, a - 0.34f, a + 0.34f)
                }
            }
            Piece.QUEEN -> {
                b.lathe(
                    foot(0.34f) + listOf(0.19f to 0.30f, 0.140f to 0.46f, 0.118f to 0.70f, 0.115f to 0.90f, 0.205f to 0.94f, 0.21f to 0.965f, 0.135f to 1.0f, 0.145f to 1.02f, 0.115f to 1.045f) +
                        listOf(0.130f to 1.12f, 0.165f to 1.24f, 0.222f to 1.35f, 0.205f to 1.365f, 0.165f to 1.34f, 0.12f to 1.39f, 0.05f to 1.43f, 0.035f to 1.44f) + dome(1.495f, 0.055f, -0.75f),
                )
                for (i in 0 until 8) {
                    val a = i * PI.toFloat() / 4
                    b.ball(Vec3(0.205f * sin(a), 1.375f, 0.205f * cos(a)), 0.034f, 8, 6)
                }
            }
            Piece.KING -> {
                b.lathe(
                    foot(0.35f) + listOf(0.20f to 0.31f, 0.150f to 0.48f, 0.128f to 0.74f, 0.125f to 0.98f, 0.215f to 1.02f, 0.22f to 1.045f, 0.145f to 1.08f, 0.155f to 1.10f, 0.125f to 1.125f) +
                        listOf(0.140f to 1.20f, 0.180f to 1.34f, 0.215f to 1.43f, 0.200f to 1.45f, 0.15f to 1.49f, 0.08f to 1.525f, 0.045f to 1.535f, 0.05f to 1.555f, 0f to 1.565f),
                )
                b.box(Vec3(-0.024f, 1.55f, -0.024f), Vec3(0.024f, 1.75f, 0.024f))
                b.box(Vec3(-0.075f, 1.635f, -0.0235f), Vec3(0.075f, 1.685f, 0.0235f))
            }
        }
        return b.build()
    }

    private fun foot(r: Float) = listOf(0f to 0f, r to 0f, r + 0.01f to 0.025f, r to 0.075f, r - 0.045f to 0.10f, r - 0.055f to 0.12f, r - 0.04f to 0.14f, r - 0.05f to 0.17f, r - 0.09f to 0.20f)

    /** Верх шара, начиная с высоты [from] (доля радиуса от центра). */
    private fun dome(cy: Float, r: Float, from: Float): List<Pair<Float, Float>> {
        val a0 = kotlin.math.asin(from)
        return (0..10).map { val a = a0 + (PI.toFloat() / 2 - a0) * it / 10; r * cos(a) to cy + r * sin(a) }
    }

    /** Профиль головы коня: z (морда в сторону -Z), y. */
    private val HORSE = listOf(
        0.20f to 0.27f, 0.235f to 0.42f, 0.235f to 0.58f, 0.205f to 0.74f, 0.155f to 0.88f, 0.095f to 0.99f, 0.050f to 1.05f,
        0.030f to 1.155f, -0.005f to 1.08f, -0.030f to 1.045f, -0.085f to 1.005f, -0.135f to 0.94f, -0.195f to 0.865f, -0.265f to 0.80f,
        -0.325f to 0.755f, -0.335f to 0.705f, -0.305f to 0.665f, -0.255f to 0.655f, -0.215f to 0.675f, -0.165f to 0.685f,
        -0.105f to 0.675f, -0.075f to 0.63f, -0.105f to 0.55f, -0.160f to 0.45f, -0.195f to 0.36f, -0.20f to 0.27f,
    )
}

/** Сетка из разноцветных кусков: 10 чисел на вершину (место, нормаль, цвет, яркость; больше 1.5 светится). */
class TintedMesh {
    private var v = FloatArray(4096)
    private var idx = ShortArray(2048)
    private var used = 0
    private var corners = 0

    fun add(s: Shape, rgb: Int, light: Float = 1f) = apply {
        val base = used / 10; val more = s.vertices.size / 6
        check(base + more < 65536)
        if (used + more * 10 > v.size) v = v.copyOf(maxOf(v.size * 2, used + more * 10))
        if (corners + s.indices.size > idx.size) idx = idx.copyOf(maxOf(idx.size * 2, corners + s.indices.size))
        val r = (rgb shr 16 and 255) / 255f; val g = (rgb shr 8 and 255) / 255f; val b = (rgb and 255) / 255f
        for (i in 0 until more) {
            s.vertices.copyInto(v, used, i * 6, i * 6 + 6)
            v[used + 6] = r; v[used + 7] = g; v[used + 8] = b; v[used + 9] = light
            used += 10
        }
        for (i in s.indices) idx[corners++] = (base + (i.toInt() and 0xFFFF)).toShort()
    }

    /** Цвет каждой вершины решает [paint] по её месту: так рисуются полоски и пятна. */
    fun add(s: Shape, light: Float = 1f, paint: (Vec3) -> Int) = apply {
        val at = used + 6
        add(s, 0, light)
        for (i in 0 until s.vertices.size / 6) {
            val c = paint(Vec3(s.vertices[i * 6], s.vertices[i * 6 + 1], s.vertices[i * 6 + 2]))
            for (q in 0..2) v[at + i * 10 + q] = (c shr (16 - 8 * q) and 255) / 255f
        }
    }

    val vertices get() = v.copyOf(used)
    val indices get() = idx.copyOf(corners)
}
