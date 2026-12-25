package dev.prizma.scene

import dev.prizma.core.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Пазл. Координаты в метрах от середины картинки: X вправо, Y вверх. Соединённые детали образуют кусок, и у куска
 * только один сдвиг от своего места, поэтому внутри него детали не разъезжаются никогда.
 */
class Jigsaw(val aspect: Float, val cols: Int, val rows: Int, val seed: Int) {
    val h = sqrt(AREA / aspect)
    val w = h * aspect
    val cellW = w / cols
    val cellH = h / rows

    /** Насколько близко к месту деталь защёлкивается. */
    val snap = minOf(cellW, cellH) * 0.3f

    /** Деталь. [outline]: её край против часовой стрелки от середины клетки [x], [y]. */
    class Bit(val index: Int, val col: Int, val row: Int, val x: Float, val y: Float, val outline: List<Pair<Float, Float>>)

    class Chunk(val bits: MutableList<Bit>) {
        /** Сдвиг от своего места. */
        var x = 0f
        var y = 0f
        /** Встал в рамку. */
        var set = false
        /** Чем больше, тем ближе к человеку. */
        var level = 0
    }

    val bits: List<Bit>
    val chunks = ArrayList<Chunk>()
    private val owner: Array<Chunk>
    private var top = 0

    val done get() = chunks.all { it.set }
    /** Сколько деталей уже в рамке. */
    val placed get() = chunks.filter { it.set }.sumOf { it.bits.size }

    init {
        val r = Random(seed)
        // Общий край двух соседей считается один раз, поэтому замок и паз совпадают точно.
        val across = Array((rows - 1).coerceAtLeast(0)) { j -> Array(cols) { i -> edge(r).map { (t, s) -> -w / 2 + (i + t) * cellW to -h / 2 + (j + 1) * cellH + s * cellH } } }
        val up = Array((cols - 1).coerceAtLeast(0)) { i -> Array(rows) { j -> edge(r).map { (t, s) -> -w / 2 + (i + 1) * cellW + s * cellW to -h / 2 + (j + t) * cellH } } }
        bits = List(cols * rows) { n ->
            val i = n % cols; val j = n / cols
            val x = -w / 2 + (i + 0.5f) * cellW; val y = -h / 2 + (j + 0.5f) * cellH
            val l = x - cellW / 2; val rt = x + cellW / 2; val b = y - cellH / 2; val t = y + cellH / 2
            val p = ArrayList<Pair<Float, Float>>()
            p += if (j > 0) across[j - 1][i].dropLast(1) else listOf(l to b)
            p += if (i < cols - 1) up[i][j].dropLast(1) else listOf(rt to b)
            p += if (j < rows - 1) across[j][i].reversed().dropLast(1) else listOf(rt to t)
            p += if (i > 0) up[i - 1][j].reversed().dropLast(1) else listOf(l to t)
            Bit(n, i, j, x, y, p.map { it.first - x to it.second - y })
        }
        owner = Array(bits.size) { n -> Chunk(mutableListOf(bits[n])).also { chunks += it } }
    }

    /** Край с замком: точки вдоль (0..1) и поперёк, в долях клетки. Каждый немного свой. */
    private fun edge(r: Random): List<Pair<Float, Float>> {
        fun j() = (r.nextFloat() - 0.5f) * 0.08f
        val a = j(); val b = j(); val c = j(); val d = j(); val e = j(); val t = 0.1f
        val s = if (r.nextBoolean()) 1f else -1f
        val k = listOf(
            0f to 0f, 0.2f to a, 0.5f + b + d to -t + c, 0.5f - t + b to t + c,
            0.5f - 2 * t + b - d to 3 * t + c, 0.5f + 2 * t + b - d to 3 * t + c, 0.5f + t + b to t + c,
            0.5f + b + d to -t + c, 0.8f to e, 1f to 0f,
        )
        val out = arrayListOf(k[0])
        for (q in 0..2) for (i in 1..STEPS) {
            val u = i / STEPS.toFloat(); val v = 1 - u
            val f = floatArrayOf(v * v * v, 3 * v * v * u, 3 * v * u * u, u * u * u)
            out += (0..3).map { k[q * 3 + it].first * f[it] }.sum() to s * (0..3).map { k[q * 3 + it].second * f[it] }.sum()
        }
        return out
    }

    fun chunk(b: Bit) = owner[b.index]

    /** Раскладывает детали вокруг рамки: по бокам или, на узком экране, сверху и снизу. */
    fun scatter(sides: Boolean) {
        val r = Random(seed * 31 + 7)
        chunks.clear()
        for (b in bits) { val c = Chunk(mutableListOf(b)); owner[b.index] = c; chunks += c }
        val sx = cellW * 1.42f; val sy = cellH * 1.42f
        val half = ceil(bits.size / 2f).toInt()
        val spots = ArrayList<Pair<Float, Float>>()
        // Короткая сторона грядки: сколько рядов нужно, чтобы вдоль рамки поместилась половина деталей.
        val fit = if (sides) maxOf(1, (h * 1.85f / sy).toInt()) else maxOf(1, (w * 1.2f / sx).toInt())
        // Ряды одинаковой длины: в последнем не остаётся одинокой детали.
        val lines = ceil(half / fit.toFloat()).toInt()
        val along = ceil(half / lines.toFloat()).toInt()
        for (side in intArrayOf(-1, 1)) for (n in 0 until half) {
            val line = n / along
            val inLine = minOf(along, half - line * along)
            val k = n % along - (inLine - 1) / 2f
            spots += if (sides) side * (w / 2 + sx * (line + 0.75f)) to k * sy else k * sx to side * (h / 2 + sy * (line + 0.75f))
        }
        spots.shuffle(r)
        for ((i, c) in chunks.withIndex()) {
            val b = c.bits[0]
            c.x = spots[i].first + (r.nextFloat() - 0.5f) * cellW * 0.22f - b.x
            c.y = spots[i].second + (r.nextFloat() - 0.5f) * cellH * 0.22f - b.y
            c.level = i + 1
        }
        top = chunks.size
    }

    /** Верхний кусок под точкой. Если попали рядом с деталью, берётся ближайшая. */
    fun hit(x: Float, y: Float): Chunk? {
        val free = chunks.filter { !it.set }.sortedByDescending { it.level }
        for (c in free) if (c.bits.any { inside(it.outline, x - c.x - it.x, y - c.y - it.y) }) return c
        return free.map { c -> c to c.bits.minOf { hypot(x - c.x - it.x, y - c.y - it.y) } }.minByOrNull { it.second }?.takeIf { it.second < maxOf(cellW, cellH) * 0.62f }?.first
    }

    fun lift(c: Chunk) { c.level = ++top }

    /** Куда кусок защёлкнется, если отпустить его сейчас. */
    private fun match(c: Chunk): Pair<Float, Float>? {
        if (abs(c.x) < snap && abs(c.y) < snap) return 0f to 0f
        for (b in c.bits) for (n in near(b)) {
            val o = owner[n.index]
            if (o !== c && !o.set && abs(o.x - c.x) < snap && abs(o.y - c.y) < snap) return o.x to o.y
        }
        return null
    }

    fun fits(c: Chunk) = match(c) != null

    private fun near(b: Bit) = buildList {
        if (b.col > 0) add(bits[b.index - 1])
        if (b.col < cols - 1) add(bits[b.index + 1])
        if (b.row > 0) add(bits[b.index - cols])
        if (b.row < rows - 1) add(bits[b.index + cols])
    }

    /** Кусок отпустили. True, если он к чему-то подошёл. */
    fun drop(c: Chunk): Boolean {
        val (x, y) = match(c) ?: return false
        c.x = x; c.y = y
        if (x == 0f && y == 0f) { c.set = true; c.level = 0; return true }
        // Подошедшие соседи становятся одним куском. Их соседи тоже могли совпасть.
        while (true) {
            val o = c.bits.asSequence().flatMap { near(it) }.map { owner[it.index] }.firstOrNull { it !== c && !it.set && abs(it.x - x) < 1e-4f && abs(it.y - y) < 1e-4f } ?: break
            for (b in o.bits) owner[b.index] = c
            c.bits += o.bits; chunks -= o
        }
        return true
    }

    /** Кусок не теряется, даже если его унесли далеко. */
    fun keep(c: Chunk) {
        val b = c.bits[0]
        c.x = (c.x + b.x).coerceIn(-w * 1.6f, w * 1.6f) - b.x
        c.y = (c.y + b.y).coerceIn(-h * 1.6f, h * 1.6f) - b.y
    }

    fun save(seconds: Int) = "${(aspect * 1000).roundToInt()} $cols $rows $seed $seconds;" + chunks.sortedBy { it.level }.joinToString(";") { c ->
        "${(c.x * 10000).roundToInt()} ${(c.y * 10000).roundToInt()} ${if (c.set) 1 else 0} " + c.bits.joinToString(" ") { "${it.index}" }
    }

    private fun restore(lines: List<List<Int>>): Boolean {
        if (lines.any { it.size < 4 } || lines.flatMap { it.drop(3) }.sorted() != bits.indices.toList()) return false
        chunks.clear()
        for ((i, l) in lines.withIndex()) {
            val c = Chunk(l.drop(3).map { bits[it] }.toMutableList())
            c.set = l[2] == 1
            if (!c.set) { c.x = l[0] / 10000f; c.y = l[1] / 10000f; c.level = i + 1; keep(c) }
            for (b in c.bits) owner[b.index] = c
            chunks += c
        }
        top = chunks.size
        return true
    }

    /** Объёмная деталь толщиной [t]: лицо смотрит на +Z, край скошен, чтобы стык был виден. */
    fun shape(b: Bit, t: Float = THICK): Shape {
        val o = b.outline; val n = o.size; val bevel = minOf(cellW, cellH) * 0.016f
        val inner = List(n) { i ->
            val p = o[(i + n - 1) % n]; val q = o[(i + 1) % n]
            val dx = q.first - p.first; val dy = q.second - p.second; val l = hypot(dx, dy).coerceAtLeast(1e-6f)
            o[i].first - dy / l * bevel to o[i].second + dx / l * bevel
        }
        val m = MeshBuilder()
        fun v(p: Pair<Float, Float>, z: Float) = Vec3(p.first, p.second, z)
        for ((i, j, k) in MeshBuilder.triangulate(inner)) m.tri(v(inner[i], t / 2), v(inner[j], t / 2), v(inner[k], t / 2))
        for (i in 0 until n) {
            val j = (i + 1) % n
            m.quad(v(inner[i], t / 2), v(o[i], t / 2 - bevel), v(o[j], t / 2 - bevel), v(inner[j], t / 2))
            m.quad(v(o[i], t / 2 - bevel), v(o[i], -t / 2), v(o[j], -t / 2), v(o[j], t / 2 - bevel))
        }
        for ((i, j, k) in MeshBuilder.triangulate(o)) m.tri(v(o[k], -t / 2), v(o[j], -t / 2), v(o[i], -t / 2))
        return m.build()
    }

    companion object {
        /** Площадь картинки одна и та же, какой бы вытянутой она ни была. */
        const val AREA = 0.30f
        const val THICK = 0.007f
        private const val STEPS = 6
        val SIZES = intArrayOf(12, 24, 48, 80)

        /** Клетки почти квадратные, деталей примерно [count]. */
        fun make(aspect: Float, count: Int, seed: Int): Jigsaw {
            val a = aspect.coerceIn(0.4f, 2.5f)
            val (c, r) = (2..16).flatMap { c -> (2..16).map { r -> c to r } }.minByOrNull { (c, r) ->
                val square = kotlin.math.ln(a * r / c); val near = kotlin.math.ln(c * r / count.toFloat())
                square * square + near * near
            }!!
            return Jigsaw(a, c, r, seed)
        }

        /** Начатый пазл и сколько секунд над ним сидели. Null, если запись испорчена. */
        fun load(text: String): Pair<Jigsaw, Int>? {
            val all = text.split(';').map { l -> l.split(' ').map { it.toIntOrNull() ?: return null } }
            val f = all[0]
            if (f.size != 5 || f[0] !in 400..2500 || f[1] !in 2..16 || f[2] !in 2..16) return null
            val j = Jigsaw(f[0] / 1000f, f[1], f[2], f[3])
            return if (j.restore(all.drop(1))) j to f[4].coerceAtLeast(0) else null
        }

        fun inside(p: List<Pair<Float, Float>>, x: Float, y: Float): Boolean {
            var odd = false
            var j = p.size - 1
            for (i in p.indices) {
                val (ax, ay) = p[i]; val (bx, by) = p[j]
                if (ay > y != by > y && x < (bx - ax) * (y - ay) / (by - ay) + ax) odd = !odd
                j = i
            }
            return odd
        }
    }
}
