package dev.prizma.scene

import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Вещи для примерки. Размеры в сантиметрах: ширина, высота, глубина. */
enum class Piece(val title: String, val w: Int, val h: Int, val d: Int, val minW: Int, val maxW: Int, val maxH: Int, val maxD: Int, val color: Int) {
    SOFA("Диван", 220, 85, 95, 120, 360, 110, 130, 0x5E7FA8),
    ARMCHAIR("Кресло", 85, 90, 85, 60, 130, 120, 120, 0xC98B4B),
    BED("Кровать", 165, 100, 210, 80, 220, 150, 230, 0x6E8F7A),
    WARDROBE("Шкаф", 150, 220, 60, 40, 320, 280, 90, 0xE9E4DA),
    SHELF("Стеллаж", 80, 190, 32, 40, 240, 280, 60, 0xB98A5A),
    DRESSER("Комод", 100, 85, 48, 40, 220, 140, 70, 0xD8C3A5),
    TABLE("Стол", 140, 75, 80, 50, 300, 110, 140, 0xB98A5A),
    CHAIR("Стул", 45, 90, 50, 35, 70, 120, 70, 0x3F4757),
    TV("Телевизор", 122, 69, 6, 60, 240, 140, 6, 0x15171E),
    FRIDGE("Холодильник", 60, 185, 65, 45, 110, 210, 85, 0xDDE1E6),
    RUG("Ковёр", 200, 1, 140, 60, 400, 1, 400, 0xB05A5A),
    PLANT("Цветок", 60, 140, 60, 20, 120, 240, 120, 0xD9774E),
    LAMP("Торшер", 42, 165, 42, 25, 70, 220, 70, 0xF1E3C6),
    BOX("Коробка", 60, 60, 60, 5, 400, 300, 400, 0xC9A26B);

    val minH get() = when (this) { BOX -> 2; BED -> 65; FRIDGE -> 120; else -> maxOf(1, h * 2 / 5) }
    val minD get() = when (this) { BOX -> 5; BED -> 140; else -> d * 2 / 5 }
    val hangs get() = this == TV
    /** Ставится под другую мебель и ничему не мешает. */
    val flat get() = this == RUG
}

/** Одна поставленная вещь: место на полу и поворот. Перед смотрит в местную +Z. */
class Item(val piece: Piece, var w: Float = piece.w / 100f, var h: Float = piece.h / 100f, var d: Float = piece.d / 100f, var color: Int = piece.color) {
    var pos = Vec3.ZERO
    var yaw = 0f
    var version = 0
    val pose get() = Pose(Quat.axisAngle(Vec3.UP, yaw), pos)
    val front get() = Vec3(sin(yaw), 0f, cos(yaw))

    /** Четыре угла на полу по кругу. */
    fun corners(): List<Vec3> { val p = pose; return listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (x, z) -> p.transform(Vec3(x * w / 2, 0f, z * d / 2)) } }

    /** Расстояние, на котором луч входит в вещь. */
    fun cast(r: Ray): Float? {
        val i = pose.inverse(); val o = i.transform(r.origin); val v = i.rotate(r.dir)
        var near = 0f; var far = Float.MAX_VALUE
        fun slab(o: Float, v: Float, a: Float, b: Float): Boolean {
            if (abs(v) < 1e-6f) return o in a..b
            val t0 = (a - o) / v; val t1 = (b - o) / v
            near = max(near, min(t0, t1)); far = min(far, max(t0, t1))
            return near <= far
        }
        return if (slab(o.x, v.x, -w / 2, w / 2) && slab(o.y, v.y, 0f, max(h, 0.03f)) && slab(o.z, v.z, -d / 2, d / 2)) near else null
    }

    /** Диагональ экрана в дюймах. */
    val inches get() = (hypot(w, h) / 0.0254f).roundToInt()
}

/** Примерка мебели: вещи не лезут в стены, прилипают к ним спинкой и показывают, хватает ли места. */
class Fitting {
    val items = ArrayList<Item>()
    var chosen: Item? = null
    var floor = -1.4f
    var walls: List<Surface> = emptyList()

    /** Свободное место от края вещи до стены. */
    class Gap(val from: Vec3, val to: Vec3) { val length = (to - from).length }

    fun add(piece: Piece, at: Vec3, yaw: Float): Item {
        val i = Item(piece)
        i.yaw = yaw
        i.pos = Vec3(at.x, floor + if (piece.hangs) 0.95f else 0f, at.z)
        // Не поверх уже стоящего: рядом, где свободно.
        val side = Vec3(cos(yaw), 0f, -sin(yaw))
        if (!piece.flat && !piece.hangs) for (k in 0..14) {
            val s = (k + 1) / 2 * 0.3f * if (k % 2 == 0) 1 else -1
            i.pos = Vec3(at.x, floor, at.z) + side * s
            if (items.none { clash(i, it) }) break
        }
        items += i; chosen = i
        if (piece.hangs) walls.mapNotNull { w -> w.hit(Ray(at + Vec3.UP * 1.3f + i.front * 0.5f, -i.front))?.let { w to it } }.minByOrNull { (it.second - at).length }?.let { (w, p) -> hang(i, p, w) }
        else press(i)
        return i
    }

    fun remove(i: Item) { items -= i; if (chosen === i) chosen = items.lastOrNull() }

    /** Меняет размер в сантиметрах; телевизор остаётся 16:9. */
    fun resize(i: Item, dw: Int = 0, dh: Int = 0, dd: Int = 0) {
        fun f(v: Float, by: Int, lo: Int, hi: Int) = if (by == 0) v else ((v * 100).roundToInt() + by).coerceIn(lo, hi) / 100f
        val p = i.piece
        i.w = f(i.w, dw, p.minW, p.maxW)
        if (p == Piece.TV) i.h = (i.w * 100 * 9 / 16).roundToInt() / 100f
        else { i.h = f(i.h, dh, p.minH, p.maxH); i.d = f(i.d, dd, p.minD, p.maxD) }
        i.version++
        if (!p.hangs) press(i)
    }

    fun turn(i: Item, by: Float) { if (i.piece.hangs) return; i.yaw = wrap(i.yaw + by); press(i, false) }

    /** Ведёт вещь по полу. Спинка сама прилипает к близкой стене. */
    fun slide(i: Item, to: Vec3) { i.pos = Vec3(to.x, floor, to.z); press(i) }

    fun hang(i: Item, at: Vec3, wall: Surface) {
        val n = side(wall.normal)
        i.yaw = atan2(n.x, n.z)
        i.pos = at + n * (i.d / 2 + 0.005f) - Vec3.UP * (i.h / 2)
    }

    private fun side(v: Vec3) = Vec3(v.x, 0f, v.z).normalized()
    private fun upright() = walls.filter { abs(it.normal.y) < 0.35f }

    /** Стена работает, только если вещь стоит напротив неё, а не за углом. */
    private fun faces(w: Surface, i: Item): Boolean {
        val l = w.pose.inverse().transform(i.pos + Vec3.UP * min(i.h * 0.5f, 1f))
        var x0 = Float.MAX_VALUE; var x1 = -x0; var z0 = x0; var z1 = -x0
        for (k in w.polygon.indices step 2) { x0 = min(x0, w.polygon[k]); x1 = max(x1, w.polygon[k]); z0 = min(z0, w.polygon[k + 1]); z1 = max(z1, w.polygon[k + 1]) }
        // По высоте стена почти всегда найдена не вся, поэтому запас большой.
        return l.x > x0 - 0.6f && l.x < x1 + 0.6f && l.z > z0 - 0.9f && l.z < z1 + 0.9f
    }

    private fun press(i: Item, snap: Boolean = true) {
        if (i.piece.hangs) return
        for (w in upright()) {
            if (!faces(w, i)) continue
            val n = side(w.normal)
            fun depth() = i.corners().minOf { (it - w.pose.pos) dot n }
            val a = wrap(atan2(n.x, n.z) - i.yaw)
            if (snap && !i.piece.flat && abs(a) < 0.45f && depth() < 0.16f && depth() > -0.6f) i.yaw = wrap(i.yaw + a)
            val gap = depth()
            // Глубоко за стеной значит в другой комнате: туда вещь тоже можно поставить.
            if (gap < -1.2f) continue
            if (gap < 0f || snap && !i.piece.flat && gap < 0.12f && abs(wrap(atan2(n.x, n.z) - i.yaw)) < 0.02f) i.pos += n * (0.005f - gap)
        }
    }

    /** Две вещи стоят друг в друге. Касание не считается. */
    fun clash(a: Item, b: Item): Boolean {
        if (a === b || a.piece.flat || b.piece.flat) return false
        if (a.pos.y + a.h < b.pos.y + 0.01f || b.pos.y + b.h < a.pos.y + 0.01f) return false
        val p = a.corners(); val q = b.corners()
        for (axis in listOf(p[1] - p[0], p[3] - p[0], q[1] - q[0], q[3] - q[0])) {
            val n = axis.normalized()
            if (p.maxOf { it dot n } < q.minOf { it dot n } + 0.01f || q.maxOf { it dot n } < p.minOf { it dot n } + 0.01f) return false
        }
        return true
    }

    fun clashes(i: Item) = items.any { clash(i, it) }

    /** Сколько места до стен с каждой стороны. */
    fun gaps(i: Item): List<Gap> {
        if (i.piece.hangs) return emptyList()
        val p = i.pose
        val y = min(i.h, 0.5f).coerceAtLeast(0.05f)
        return listOf(Vec3(-1f, 0f, 0f) to i.w / 2, Vec3(1f, 0f, 0f) to i.w / 2, Vec3(0f, 0f, 1f) to i.d / 2, Vec3(0f, 0f, -1f) to i.d / 2).mapNotNull { (dir, half) ->
            val from = p.transform(dir * half + Vec3.UP * y); val v = p.rotate(dir)
            var best: Vec3? = null
            for (w in upright()) {
                val n = w.normal; val k = n dot v
                if (k > -0.5f) continue
                val t = ((w.pose.pos - from) dot n) / k
                if (t < 0.02f || t > 6f) continue
                val at = from + v * t; val l = w.pose.inverse().transform(at)
                if (!near(w, l.x, l.z)) continue
                if (best == null || t < (best!! - from).length) best = at
            }
            best?.let { Gap(from, it) }
        }
    }

    private fun near(w: Surface, x: Float, z: Float) = w.contains(x, z) || (0..7).any { val a = it * PI.toFloat() / 4; w.contains(x + 0.5f * cos(a), z + 0.5f * sin(a)) }

    // ---------- Сохранение ----------

    /** Расстановка относительно человека: в другой раз комната начинается с другой точки. */
    fun save(me: Vec3, yaw: Float): String {
        val i = Pose(Quat.axisAngle(Vec3.UP, yaw), Vec3(me.x, floor, me.z)).inverse()
        return items.joinToString(";") { val p = i.transform(it.pos); listOf(it.piece.name, cm(it.w), cm(it.h), cm(it.d), it.color, cm(p.x), cm(p.y), cm(p.z), (wrap(it.yaw - yaw) * 1000).roundToInt()).joinToString(",") }
    }

    fun load(s: String, me: Vec3, yaw: Float) {
        items.clear(); chosen = null
        val from = Pose(Quat.axisAngle(Vec3.UP, yaw), Vec3(me.x, floor, me.z))
        for (l in s.split(';')) {
            val f = l.split(',')
            val piece = Piece.entries.firstOrNull { it.name == f[0] } ?: continue
            val n = f.drop(1).map { it.toIntOrNull() ?: 0 }
            if (n.size < 8) continue
            items += Item(piece, n[0] / 100f, n[1] / 100f, n[2] / 100f, n[3]).also { it.pos = from.transform(Vec3(n[4] / 100f, n[5] / 100f, n[6] / 100f)); it.yaw = wrap(n[7] / 1000f + yaw) }
        }
    }

    private fun cm(v: Float) = (v * 100).roundToInt()
    private fun wrap(a: Float) = Cat.wrap(a)
}

/** Сетки мебели. Размер настоящий: у длинного дивана больше подушек, а ножки той же толщины. */
object Furniture {
    private fun mix(a: Int, b: Int, k: Float) = Coat.mix(a, b, k)
    private const val WOOD = 0x9A6B42
    private const val METAL = 0xB8BEC8

    private fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float = 0.008f) =
        MeshBuilder().soft(Vec3(x0, y0, z0), Vec3(x1, y1, z1), r).build(50f)

    private fun rod(x: Float, y0: Float, z: Float, y1: Float, r: Float) = MeshBuilder().lathe(listOf(0f to y0, r * 0.75f to y0, r to y1, 0f to y1), 14, Vec3(x, 0f, z)).build(50f)

    fun mesh(i: Item): TintedMesh {
        val m = TintedMesh()
        val w = i.w; val h = i.h; val d = i.d; val c = i.color
        val x = w / 2; val z = d / 2
        val dark = mix(c, 0x000000, 0.35f); val pale = mix(c, 0xFFFFFF, 0.35f)
        fun legs(y: Float, r: Float, inset: Float, color: Int) { for (a in intArrayOf(-1, 1)) for (b in intArrayOf(-1, 1)) m.add(rod(a * (x - inset), 0f, b * (z - inset), y, r), color) }
        when (i.piece) {
            Piece.SOFA, Piece.ARMCHAIR -> {
                val arm = min(0.17f, w * 0.17f); val back = min(0.24f, d * 0.27f)
                val seat = min(0.44f, h * 0.52f)
                legs(0.09f, 0.022f, 0.09f, WOOD)
                m.add(box(-x, 0.08f, -z, x, seat - 0.13f, z - 0.02f, 0.03f), dark)
                m.add(box(-x + arm * 0.6f, 0.1f, -z, x - arm * 0.6f, h, -z + back, 0.06f), c)
                for (s in intArrayOf(-1, 1)) m.add(box(min(s * x, s * (x - arm)), 0.08f, -z + 0.01f, max(s * x, s * (x - arm)), h * 0.72f, z, 0.06f), c)
                val inner = w - 2 * arm; val n = max(1, (inner / 0.72f).roundToInt()); val step = inner / n
                for (k in 0 until n) {
                    val a = -inner / 2 + k * step + 0.004f; val b = a + step - 0.008f
                    m.add(box(a, seat - 0.15f, -z + back - 0.02f, b, seat, z + 0.005f, 0.045f), pale)
                    m.add(box(a + 0.01f, seat - 0.02f, -z + back - 0.05f, b - 0.01f, min(h + 0.02f, seat + 0.4f), -z + back + 0.13f, 0.06f), mix(c, 0xFFFFFF, 0.2f))
                }
                if (i.piece == Piece.SOFA && h > 0.7f) m.add(box(-inner / 2 + 0.03f, seat, -z + back + 0.1f, -inner / 2 + 0.41f, seat + 0.3f, -z + back + 0.24f, 0.06f), 0xE8B04B)
            }
            Piece.BED -> {
                m.add(box(-x, 0f, -z, x, h, -z + 0.09f, 0.035f), dark)
                m.add(box(-x, 0.12f, -z + 0.05f, x, 0.32f, z, 0.03f), mix(dark, WOOD, 0.3f))
                legs(0.13f, 0.03f, 0.08f, WOOD)
                m.add(box(-x + 0.025f, 0.28f, -z + 0.09f, x - 0.025f, 0.52f, z - 0.02f, 0.06f), 0xF3F1EC)
                m.add(box(-x - 0.005f, 0.30f, -z + d * 0.36f, x + 0.005f, 0.555f, z + 0.005f, 0.06f), c)
                m.add(box(-x - 0.007f, 0.42f, -z + d * 0.33f, x + 0.007f, 0.575f, -z + d * 0.45f, 0.05f), pale)
                val n = if (w > 1.25f) 2 else 1; val step = (w - 0.1f) / n
                for (k in 0 until n) m.add(box(-x + 0.05f + k * step + 0.03f, 0.5f, -z + 0.14f, -x + 0.05f + (k + 1) * step - 0.03f, 0.64f, -z + 0.54f, 0.065f), 0xFCFBF8)
            }
            Piece.WARDROBE, Piece.FRIDGE, Piece.DRESSER -> {
                val foot = if (i.piece == Piece.DRESSER) 0.1f else 0.05f
                if (i.piece == Piece.DRESSER) legs(foot, 0.018f, 0.05f, WOOD) else m.add(box(-x + 0.02f, 0f, -z + 0.02f, x - 0.02f, foot + 0.01f, z - 0.05f, 0.002f), 0x3A3D45)
                m.add(box(-x, foot, -z, x, h, z - 0.02f, 0.006f), mix(c, 0x000000, 0.18f))
                val g = 0.0025f
                fun door(x0: Float, y0: Float, x1: Float, y1: Float) = m.add(box(x0 + g, y0 + g, z - 0.021f, x1 - g, y1 - g, z, 0.005f), c)
                when (i.piece) {
                    Piece.WARDROBE -> {
                        val n = max(1, (w / 0.5f).roundToInt()); val s = w / n
                        for (k in 0 until n) {
                            door(-x + k * s, foot, -x + (k + 1) * s, h)
                            val hx = if (k % 2 == 0 && n > 1) -x + (k + 1) * s - 0.045f else -x + k * s + 0.045f
                            m.add(box(hx - 0.007f, h * 0.45f, z, hx + 0.007f, h * 0.45f + 0.24f, z + 0.025f, 0.006f), METAL)
                        }
                    }
                    Piece.FRIDGE -> {
                        val cut = foot + (h - foot) * 0.36f
                        door(-x, foot, x, cut); door(-x, cut, x, h)
                        for (y in floatArrayOf(cut - 0.36f, cut + 0.06f)) m.add(box(-x + 0.035f, y, z, -x + 0.055f, y + 0.3f, z + 0.035f, 0.008f), METAL)
                    }
                    else -> {
                        val rows = max(1, ((h - foot) / 0.22f).roundToInt()); val cols = max(1, (w / 0.85f).roundToInt())
                        val s = w / cols; val t = (h - foot) / rows
                        for (a in 0 until rows) for (b in 0 until cols) {
                            door(-x + b * s, foot + a * t, -x + (b + 1) * s, foot + (a + 1) * t)
                            val mid = -x + (b + 0.5f) * s
                            m.add(box(mid - 0.07f, foot + (a + 0.5f) * t - 0.006f, z, mid + 0.07f, foot + (a + 0.5f) * t + 0.006f, z + 0.022f, 0.005f), METAL)
                        }
                    }
                }
            }
            Piece.SHELF -> {
                val t = 0.02f
                for (s in intArrayOf(-1, 1)) m.add(box(min(s * x, s * (x - t)), 0f, -z, max(s * x, s * (x - t)), h, z, 0.003f), c)
                m.add(box(-x + t, 0.02f, -z, x - t, h, -z + 0.008f, 0.001f), dark)
                val n = max(1, ((h - 0.06f) / 0.36f).roundToInt()); val step = (h - 0.06f - t) / n
                val r = Random(7)
                for (k in 0..n) {
                    val y = 0.06f + k * step
                    m.add(box(-x + t, y, -z + 0.008f, x - t, y + t, z, 0.003f), c)
                    if (k == n) break
                    var at = -x + t + 0.02f
                    val end = -x + t + (w - 2 * t) * (0.35f + 0.6f * r.nextFloat())
                    while (at < end - 0.05f) {
                        val bw = 0.018f + 0.03f * r.nextFloat(); val bh = min(step - t - 0.03f, 0.17f + 0.11f * r.nextFloat())
                        m.add(MeshBuilder().box(Vec3(at, y + t, -z + 0.03f), Vec3(at + bw, y + t + bh, min(z - 0.03f, -z + 0.17f + 0.05f * r.nextFloat()))).build(), BOOKS[r.nextInt(BOOKS.size)])
                        at += bw + 0.002f
                    }
                }
            }
            Piece.TABLE -> {
                m.add(box(-x, h - 0.035f, -z, x, h, z, 0.008f), c)
                m.add(box(-x + 0.07f, h - 0.1f, -z + 0.07f, x - 0.07f, h - 0.03f, z - 0.07f, 0.004f), dark)
                legs(h - 0.03f, 0.03f, 0.07f, dark)
            }
            Piece.CHAIR -> {
                val seat = min(0.46f, h * 0.55f)
                m.add(box(-x, seat - 0.045f, -z, x, seat, z, 0.018f), c)
                legs(seat - 0.03f, 0.016f, 0.035f, WOOD)
                for (s in intArrayOf(-1, 1)) m.add(box(s * (x - 0.03f) - 0.014f, seat - 0.02f, -z + 0.005f, s * (x - 0.03f) + 0.014f, h, -z + 0.033f, 0.01f), WOOD)
                m.add(box(-x + 0.02f, h - 0.24f, -z, x - 0.02f, h, -z + 0.04f, 0.018f), c)
            }
            Piece.TV -> {
                m.add(box(-x, 0f, -z, x, h, z - 0.004f, 0.006f), 0x0E0F14)
                // Экран показывает закат, чтобы было видно, где он.
                val e = 0.011f; val n = 24
                for (k in 0 until n) {
                    val y0 = e + (h - 2 * e) * k / n; val y1 = e + (h - 2 * e) * (k + 1) / n; val t = k / (n - 1f)
                    val tint = if (t < 0.36f) mix(0x12304F, 0xE9925E, t / 0.36f * 0.55f) else mix(0xFFB36B, 0x2B3F78, (t - 0.36f) / 0.64f)
                    m.add(MeshBuilder().apply { quad(Vec3(-x + e, y0, z), Vec3(x - e, y0, z), Vec3(x - e, y1, z), Vec3(-x + e, y1, z)) }.build(), tint, 1.6f)
                }
                val r = h * 0.11f
                m.add(MeshBuilder().apply { for (k in 0 until 24) { val a = k * PI.toFloat() / 24; val b = (k + 1) * PI.toFloat() / 24; tri(Vec3(x * 0.3f, h * 0.36f, z + 0.001f), Vec3(x * 0.3f + r * cos(a), h * 0.36f + r * sin(a), z + 0.001f), Vec3(x * 0.3f + r * cos(b), h * 0.36f + r * sin(b), z + 0.001f)) } }.build(), 0xFFF2C4, 1.6f)
            }
            Piece.RUG -> {
                m.add(box(-x, 0f, -z, x, 0.008f, z, 0.003f), dark)
                for ((k, col) in listOf(c, pale, c).withIndex()) { val e = 0.05f + k * 0.045f; if (min(x, z) > e + 0.05f) m.add(box(-x + e, 0.004f, -z + e, x - e, 0.009f + k * 0.0006f, z - e, 0.001f), col) }
                val s = min(x, z) * 0.45f
                m.add(MeshBuilder().apply { quad(Vec3(0f, 0.0115f, s), Vec3(s * 1.3f, 0.0115f, 0f), Vec3(0f, 0.0115f, -s), Vec3(-s * 1.3f, 0.0115f, 0f)) }.build(), pale)
            }
            Piece.PLANT -> {
                val pot = min(0.17f, x * 0.62f); val top = min(0.3f, h * 0.26f)
                m.add(MeshBuilder().lathe(listOf(0f to 0f, pot * 0.72f to 0f, pot to top, pot * 0.9f to top, pot * 0.86f to top - 0.03f, 0f to top - 0.03f), 28).build(40f), c)
                val r = Random(5); val n = 17
                for (k in 0 until n) {
                    val a = k * 2.4f; val t = k / (n - 1f)
                    val lift = top + (h - top) * (0.45f + 0.55f * t); val out = x * (1f - 0.62f * t) * (0.8f + 0.2f * r.nextFloat())
                    leaf(m, a, top - 0.03f, out, lift, mix(0x2F7D4A, 0x7DBB5E, r.nextFloat()))
                }
            }
            Piece.LAMP -> {
                val base = min(0.15f, x * 0.8f); val shade = min(0.34f, h * 0.24f)
                m.add(MeshBuilder().lathe(listOf(0f to 0f, base to 0f, base to 0.018f, 0.02f to 0.03f, 0f to 0.03f), 28).build(40f), 0x33363F)
                m.add(rod(0f, 0.02f, 0f, h - shade * 0.5f, 0.011f), 0x33363F)
                m.add(MeshBuilder().lathe(listOf(x to h - shade, x * 0.72f to h), 32).lathe(listOf(x * 0.71f to h, x * 0.99f to h - shade), 32).build(40f), c, 1.6f)
            }
            Piece.BOX -> {
                val r = min(0.01f, min(w, min(h, d)) * 0.1f)
                m.add(box(-x, 0f, -z, x, h, z, r), c)
                if (min(w, d) > 0.12f && h > 0.1f) m.add(box(-0.025f, 0.001f, -z - 0.001f, 0.025f, h + 0.001f, z + 0.001f, 0.001f), mix(c, 0xFFFFFF, 0.45f))
            }
        }
        return m
    }

    /** Изогнутый лист от горшка вверх и наружу, видимый с обеих сторон. */
    private fun leaf(m: TintedMesh, a: Float, from: Float, out: Float, lift: Float, color: Int) {
        val dir = Vec3(sin(a), 0f, cos(a)); val side = Vec3(cos(a), 0f, -sin(a))
        val n = 7; val wide = 0.045f + 0.12f * out
        fun mid(t: Float) = dir * (out * t * t * 0.9f + out * 0.1f * t) + Vec3.UP * (from + (lift - from) * (1.55f * t - 0.55f * t * t * t * 1f).coerceAtMost(1.05f))
        fun half(t: Float) = wide * sin((t * 0.92f + 0.05f) * PI.toFloat()) * (0.25f + 0.75f * t)
        val f = MeshBuilder(); val b = MeshBuilder()
        for (k in 0 until n) for (s in intArrayOf(-1, 1)) {
            val t0 = k / n.toFloat(); val t1 = (k + 1) / n.toFloat()
            val p0 = mid(t0); val p1 = mid(t1); val q0 = p0 + side * (half(t0) * s) + Vec3.UP * (half(t0) * 0.35f); val q1 = p1 + side * (half(t1) * s) + Vec3.UP * (half(t1) * 0.35f)
            if (s > 0) { f.quad(p0, q0, q1, p1); b.quad(p0, p1, q1, q0) } else { f.quad(p0, p1, q1, q0); b.quad(p0, q0, q1, p1) }
        }
        m.add(f.build(60f), color); m.add(b.build(60f), Coat.mix(color, 0x000000, 0.2f))
    }

    private val BOOKS = intArrayOf(0xB5483C, 0x2F5D8A, 0xE0B04A, 0x4F7D5B, 0x7A5A8C, 0xE9E2D2, 0x33394A, 0xCC7A44)
    /** Краски для мебели. */
    val COLORS = intArrayOf(0x5E7FA8, 0xC98B4B, 0x6E8F7A, 0xE9E4DA, 0xB98A5A, 0x3F4757, 0xB05A5A, 0xE0B04A)
}
