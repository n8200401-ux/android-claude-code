package dev.prizma.scene

import dev.prizma.core.Ray
import dev.prizma.core.Vec3
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.floor

/** Место кубика в сетке. */
data class Cell(val x: Int, val y: Int, val z: Int) {
    operator fun plus(o: Cell) = Cell(x + o.x, y + o.y, z + o.z)
    fun axis(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }
}

/**
 * Постройка из кубиков. Сторона кубика равна единице, середина дна в начале координат, вверх смотрит Y.
 * Цвет от 1 до 15, ноль означает пустоту.
 */
class Blocks {
    private val cells = ByteArray(N * N * H)
    var count = 0; private set
    /** Растёт с каждой переменой: по нему видно, что сетку пора строить заново. */
    var version = 0; private set
    private class Change(val at: Int, val was: Byte)
    private val history = ArrayDeque<List<Change>>()
    private var stroke: ArrayList<Change>? = null

    private fun index(c: Cell) = (c.y * N + c.z) * N + c.x
    fun inside(c: Cell) = c.x in 0 until N && c.z in 0 until N && c.y in 0 until H
    operator fun get(c: Cell): Int = if (inside(c)) cells[index(c)].toInt() else 0

    operator fun set(c: Cell, color: Int) {
        if (!inside(c)) return
        val i = index(c)
        val was = cells[i]
        if (was.toInt() == color) return
        cells[i] = color.toByte()
        count += (if (color != 0) 1 else 0) - (if (was.toInt() != 0) 1 else 0)
        stroke?.add(Change(i, was))
        version++
    }

    /** Всё между [begin] и [end] отменяется одним нажатием. */
    fun begin() { if (stroke == null) stroke = ArrayList() }
    fun end() { stroke?.let { if (it.isNotEmpty()) { history.addLast(it); while (history.size > 200) history.removeFirst() } }; stroke = null }

    fun undo(): Boolean {
        end()
        val s = history.removeLastOrNull() ?: return false
        for (c in s.asReversed()) {
            count += (if (c.was.toInt() != 0) 1 else 0) - (if (cells[c.at].toInt() != 0) 1 else 0)
            cells[c.at] = c.was
        }
        version++
        return true
    }

    fun clear() { begin(); all { c, _ -> this[c] = 0 }; end() }

    fun all(block: (Cell, Int) -> Unit) { for (y in 0 until H) for (z in 0 until N) for (x in 0 until N) { val v = cells[(y * N + z) * N + x].toInt(); if (v != 0) block(Cell(x, y, z), v) } }

    /** Куда попал луч: сам кубик и сторона, в которую он попал. У пола кубик лежит ниже сетки. */
    class Hit(val cell: Cell, val side: Cell, val distance: Float) { val next get() = cell + side }

    fun cast(r: Ray): Hit? {
        val lo = Vec3(-N / 2f, 0f, -N / 2f)
        val hi = Vec3(N / 2f, H.toFloat(), N / 2f)
        val o = floatArrayOf(r.origin.x, r.origin.y, r.origin.z)
        val d = floatArrayOf(r.dir.x, r.dir.y, r.dir.z)
        val a = floatArrayOf(lo.x, lo.y, lo.z)
        val b = floatArrayOf(hi.x, hi.y, hi.z)
        // Вход луча в объём сетки.
        var near = 0f
        var far = Float.MAX_VALUE
        var side = -1
        for (i in 0..2) {
            if (abs(d[i]) < 1e-7f) { if (o[i] < a[i] || o[i] > b[i]) return null; continue }
            var t0 = (a[i] - o[i]) / d[i]
            var t1 = (b[i] - o[i]) / d[i]
            if (t0 > t1) { val t = t0; t0 = t1; t1 = t }
            if (t0 > near) { near = t0; side = i }
            far = minOf(far, t1)
        }
        if (near > far) return null
        val at = IntArray(3) { floor(o[it] + d[it] * (near + 1e-4f) - a[it]).toInt().coerceIn(0, if (it == 1) H - 1 else N - 1) }
        val step = IntArray(3) { if (d[it] > 0) 1 else -1 }
        val gap = FloatArray(3) { if (abs(d[it]) < 1e-7f) Float.MAX_VALUE else 1f / abs(d[it]) }
        val next = FloatArray(3) { if (abs(d[it]) < 1e-7f) Float.MAX_VALUE else (a[it] + at[it] + (if (d[it] > 0) 1 else 0) - o[it]) / d[it] }
        var t = near
        while (true) {
            val c = Cell(at[0], at[1], at[2])
            // Внутри кубика (в него вошли головой) попадать не во что.
            if (side >= 0 && this[c] != 0) return Hit(c, face(side, -step[side]), t)
            val i = if (next[0] < next[1]) (if (next[0] < next[2]) 0 else 2) else if (next[1] < next[2]) 1 else 2
            t = next[i]
            next[i] += gap[i]
            at[i] += step[i]
            side = i
            if (i == 1 && at[1] < 0) return Hit(Cell(at[0], -1, at[2]), Cell(0, 1, 0), t)
            if (at[i] < 0 || at[i] >= (if (i == 1) H else N)) return null
        }
    }

    private fun face(axis: Int, s: Int) = Cell(if (axis == 0) s else 0, if (axis == 1) s else 0, if (axis == 2) s else 0)

    enum class Tool { PUT, CUT, PAINT }

    /**
     * Ведёт одну руку или палец: первое нажатие ставит кубик, а если не отпускать, ряд продолжается
     * в той же плоскости. Иначе кубики росли бы навстречу руке.
     */
    class Hand(private val b: Blocks) {
        private var axis = -1
        private var layer = 0
        /** Плоскость той стороны, которой коснулись: ряд идёт ровно под пальцем и не роет вглубь. */
        private var plane = 0f
        private var last: Cell? = null
        val busy get() = axis >= 0

        /** Возвращает, сколько кубиков изменилось. */
        fun step(r: Ray, press: Boolean, tool: Tool, color: Int): Int {
            if (!press) { if (busy) { b.end(); axis = -1; last = null }; return 0 }
            if (!busy) {
                val h = b.cast(r) ?: return 0
                val c = if (tool == Tool.PUT) h.next else h.cell
                if (!b.inside(c)) return 0
                axis = if (h.side.x != 0) 0 else if (h.side.y != 0) 1 else 2
                layer = c.axis(axis)
                plane = layer + if ((h.side.axis(axis) > 0) == (tool == Tool.PUT)) 0f else 1f
                b.begin()
                last = c
                return apply(c, tool, color)
            }
            val c = onLayer(r) ?: return 0
            var n = 0
            // Быстрое движение не оставляет дыр.
            val from = last ?: c
            val steps = maxOf(abs(c.x - from.x), abs(c.y - from.y), abs(c.z - from.z)).coerceAtLeast(1)
            for (i in 1..steps) {
                fun mid(a: Int, z: Int) = Math.round(a + (z - a) * i / steps.toFloat())
                n += apply(Cell(mid(from.x, c.x), mid(from.y, c.y), mid(from.z, c.z)), tool, color)
            }
            last = c
            return n
        }

        private fun onLayer(r: Ray): Cell? {
            val o = floatArrayOf(r.origin.x + N / 2f, r.origin.y, r.origin.z + N / 2f)
            val d = floatArrayOf(r.dir.x, r.dir.y, r.dir.z)
            if (abs(d[axis]) < 0.02f) return null
            val t = (plane - o[axis]) / d[axis]
            if (t <= 0) return null
            val p = IntArray(3) { if (it == axis) layer else floor(o[it] + d[it] * t).toInt() }
            return Cell(p[0], p[1], p[2]).takeIf(b::inside)
        }

        private fun apply(c: Cell, tool: Tool, color: Int): Int {
            val was = b[c]
            when (tool) {
                Tool.PUT -> if (was == 0) b[c] = color
                Tool.CUT -> b[c] = 0
                Tool.PAINT -> if (was != 0) b[c] = color
            }
            return if (b[c] != was) 1 else 0
        }
    }

    /**
     * Треугольники видимых сторон: место, нормаль, цвет и затенение углов (10 чисел на вершину).
     * У светящихся кубиков вместо затенения стоит 2.
     */
    fun mesh(): FloatArray {
        var out = FloatArray(4096)
        var n = 0
        val e = FloatArray(12)
        val ao = FloatArray(4)
        all { c, v ->
            val argb = COLORS[v]
            val lamp = v == LAMP
            for (f in FACES) {
                if (this[c + f.n] != 0) continue
                for (k in 0..3) {
                    val q = f.corners[k]
                    e[k * 3] = c.x + q.x - N / 2f; e[k * 3 + 1] = (c.y + q.y).toFloat(); e[k * 3 + 2] = c.z + q.z - N / 2f
                    val s1 = this[c + f.n + f.sides[k].first] != 0
                    val s2 = this[c + f.n + f.sides[k].second] != 0
                    val corner = this[c + f.n + f.sides[k].first + f.sides[k].second] != 0
                    ao[k] = if (lamp) 2f else if (s1 && s2) 0.45f else 1f - 0.18f * ((if (s1) 1 else 0) + (if (s2) 1 else 0) + if (corner) 1 else 0)
                }
                // Диагональ проходит между светлыми углами, иначе тень ложится полосой.
                val order = if (ao[0] + ao[2] >= ao[1] + ao[3]) intArrayOf(0, 1, 2, 0, 2, 3) else intArrayOf(1, 2, 3, 1, 3, 0)
                if (n + 60 > out.size) out = out.copyOf(out.size * 2)
                for (k in order) {
                    out[n++] = e[k * 3]; out[n++] = e[k * 3 + 1]; out[n++] = e[k * 3 + 2]
                    out[n++] = f.n.x.toFloat(); out[n++] = f.n.y.toFloat(); out[n++] = f.n.z.toFloat()
                    out[n++] = (argb shr 16 and 255) / 255f; out[n++] = (argb shr 8 and 255) / 255f; out[n++] = (argb and 255) / 255f
                    out[n++] = ao[k]
                }
            }
        }
        return out.copyOf(n)
    }

    fun save(): String {
        if (count == 0) return ""
        val o = ByteArrayOutputStream()
        DeflaterOutputStream(o, Deflater(9)).use { it.write(cells) }
        return "1:" + Base64.getEncoder().encodeToString(o.toByteArray())
    }

    fun load(s: String) {
        val d = try { if (s.startsWith("1:")) InflaterInputStream(Base64.getDecoder().decode(s.substring(2)).inputStream()).readBytes() else null } catch (_: Exception) { null }
        for (i in cells.indices) cells[i] = d?.getOrNull(i)?.takeIf { d.size == cells.size && it in 0 until COLORS.size } ?: 0
        count = cells.count { it.toInt() != 0 }
        history.clear(); stroke = null
        version++
    }

    private class Face(val n: Cell, val corners: List<Cell>, val sides: List<Pair<Cell, Cell>>)

    companion object {
        const val N = 24
        const val H = 24
        const val LAMP = 12

        /** Ноль пустой. Двенадцатый светится. */
        val COLORS = intArrayOf(0, 0xF4F1EA, 0xE5484D, 0xF5803E, 0xF7C948, 0x4CB963, 0x2BB3A3, 0x3E8BFF, 0x7C5CFF, 0xF27BB8, 0x8A5A3B, 0x3A3F55, 0xFFE9A8)

        private val FACES = List(6) { i ->
            val axis = i / 2
            val s = if (i % 2 == 0) 1 else -1
            fun unit(a: Int, v: Int) = Cell(if (a == 0) v else 0, if (a == 1) v else 0, if (a == 2) v else 0)
            val u = (axis + 1) % 3
            val w = (axis + 2) % 3
            // Обход против часовой стрелки, если смотреть снаружи.
            val ring = if (s > 0) listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1) else listOf(-1 to -1, -1 to 1, 1 to 1, 1 to -1)
            Face(
                unit(axis, s),
                ring.map { (a, b) -> unit(axis, if (s > 0) 1 else 0) + unit(u, if (a > 0) 1 else 0) + unit(w, if (b > 0) 1 else 0) },
                ring.map { (a, b) -> unit(u, a) to unit(w, b) },
            )
        }

        /** Готовые постройки, с которых легко начать. */
        val SAMPLES = listOf("Домик", "Замок", "Ракета", "Кот", "Ёлка")

        fun sample(name: String): Blocks {
            val b = Blocks()
            val m = N / 2
            fun box(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, c: Int) { for (y in y0..y1) for (z in z0..z1) for (x in x0..x1) b[Cell(x, y, z)] = c }
            fun disc(y: Int, r: Float, c: Int) { for (z in 0 until N) for (x in 0 until N) { val dx = x - m + 0.5f; val dz = z - m + 0.5f; if (dx * dx + dz * dz <= r * r) b[Cell(x, y, z)] = c } }
            when (name) {
                "Домик" -> {
                    box(m - 6, 0, m - 6, m + 5, 0, m + 5, 5)
                    box(m - 4, 1, m - 3, m + 3, 5, m + 2, 1); box(m - 3, 1, m - 2, m + 2, 5, m + 1, 0)
                    for (i in 0..4) box(m - 5, 6 + i, m - 4 + i, m + 4, 6 + i, m + 3 - i, 2)
                    box(m - 1, 1, m + 2, m, 3, m + 2, 10)
                    for (x in listOf(m - 3, m + 2)) box(x, 3, m + 2, x, 4, m + 2, LAMP)
                    box(m + 2, 8, m - 2, m + 2, 12, m - 2, 11)
                    box(m - 6, 1, m + 4, m - 6, 3, m + 4, 10); box(m - 7, 4, m + 3, m - 5, 6, m + 5, 5)
                }
                "Замок" -> {
                    box(m - 8, 0, m - 8, m + 7, 5, m + 7, 11); box(m - 7, 0, m - 7, m + 6, 5, m + 6, 0)
                    for (i in m - 8..m + 7 step 2) for (e in listOf(m - 8, m + 7)) { b[Cell(i, 6, e)] = 11; b[Cell(e, 6, i)] = 11 }
                    for (x in listOf(m - 9, m + 5)) for (z in listOf(m - 9, m + 5)) { box(x, 0, z, x + 3, 9, z + 3, 11); for (k in 0..1) box(x + k, 10 + k * 2, z + k, x + 3 - k, 11 + k * 2, z + 3 - k, 2) ; b[Cell(x + 1, 7, z + 3)] = LAMP; b[Cell(x + 2, 7, z + 3)] = LAMP }
                    box(m - 2, 0, m + 7, m + 1, 3, m + 7, 10)
                    box(m - 3, 0, m - 4, m + 2, 12, m + 1, 1); for (i in 0..3) box(m - 4 + i, 13 + i, m - 5 + i, m + 3 - i, 13 + i, m + 2 - i, 7)
                    for (y in listOf(5, 9)) for (x in listOf(m - 2, m + 1)) b[Cell(x, y, m + 1)] = LAMP
                }
                "Ракета" -> {
                    disc(0, 2.6f, LAMP); disc(1, 2.2f, 3)
                    for (y in 2..14) disc(y, 3.2f, if (y == 6 || y == 12) 2 else 1)
                    for ((i, r) in listOf(2.9f, 2.6f, 2.2f, 1.6f, 1f).withIndex()) disc(15 + i, r, 2)
                    for (i in 0..3) for (s in listOf(m - 4 - i to m - 1, m + 3 + i to m - 1)) { box(s.first, 1, s.second, s.first, 5 - i, s.second + 1, 7); box(s.second, 1, s.first, s.second + 1, 5 - i, s.first, 7) }
                    box(m - 1, 9, m + 2, m, 10, m + 2, 7)
                }
                "Кот" -> {
                    box(m - 3, 0, m - 5, m + 2, 5, m + 1, 3)
                    for (x in listOf(m - 3, m + 1)) box(x, 0, m + 1, x + 1, 1, m + 3, 1)
                    box(m - 4, 5, m - 1, m + 3, 11, m + 4, 3)
                    for (x in listOf(m - 4, m + 2)) { box(x, 12, m + 1, x + 1, 13, m + 2, 3); b[Cell(if (x < m) x + 1 else x, 12, m + 2)] = 9 }
                    for (x in listOf(m - 3, m + 1)) { box(x, 8, m + 4, x + 1, 9, m + 4, 5); b[Cell(if (x < m) x + 1 else x, 8, m + 4)] = 11 }
                    box(m - 1, 7, m + 4, m, 7, m + 4, 9); box(m - 2, 5, m + 4, m + 1, 6, m + 4, 1)
                    for (i in 0..5) b[Cell(m + 3 + minOf(i, 2), 1 + i, m - 5)] = if (i > 3) 1 else 3
                }
                else -> {
                    disc(0, 1.5f, 10); disc(1, 1.5f, 10)
                    var y = 2
                    for (t in 0..3) for (i in 0..3) { disc(y, (7.4f - t * 1.55f - i * 1.25f).coerceAtLeast(1.2f), 5); y++ }
                    all(b) { c -> if (b[c] == 5 && (c.x * 7 + c.y * 13 + c.z * 5) % 11 == 0) b[c] = listOf(2, 4, 7, LAMP, 9)[(c.x + c.y + c.z) % 5] }
                    box(m - 1, y - 1, m - 1, m, y, m, LAMP)
                }
            }
            b.history.clear()
            return b
        }

        private fun all(b: Blocks, f: (Cell) -> Unit) { val l = ArrayList<Cell>(); b.all { c, _ -> l += c }; l.forEach(f) }
    }
}
