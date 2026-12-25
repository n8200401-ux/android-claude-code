package dev.prizma.core

import kotlin.math.roundToInt

/**
 * Память о рабочем месте: какие окна были открыты и как висели вокруг человека. При следующем запуске они встают так
 * же, но уже относительно того места, где человек сейчас.
 */
object Workspace {
    /** [kind] говорит, что за окно, [arg] уточняет: адрес страницы, номер заметки. */
    class Spot(val kind: String, val arg: String, val pose: Pose, val width: Float)

    /** Больше окон слабый телефон за один раз не поднимет. */
    const val MAX = 6
    private const val NEAR = 0.45f
    private const val AWAY = 2.2f

    /**
     * Откуда смотрят на окна. Телефон в этот миг часто уже вынимают из очков, и взгляд направлен куда угодно, поэтому
     * направление берётся на сами окна. Если человек отошёл, точка обзора придвигается обратно.
     */
    private fun viewer(head: Pose, at: List<Vec3>, last: Boolean): Pose {
        var sum = Vec3.ZERO
        for (p in if (last) at.takeLast(1) else at) { val d = Vec3(p.x - head.pos.x, 0f, p.z - head.pos.z); if (d.length > 0.05f) sum += d.normalized() }
        // Окна кругом со всех сторон: общего направления нет.
        val dir = if (sum.length > 0.35f * if (last) 1 else at.size) sum.normalized() else Layout.level(head).forward
        val near = at.minOf { distance(it, head.pos) }
        val eye = if (near > AWAY) head.pos + dir * (near - 1.3f) else head.pos
        val mid = at.map { it.y }.average().toFloat()
        // Телефон положили на стол или подняли: высота окон остаётся удобной.
        val y = eye.y.coerceIn(mid - 0.4f, mid + 0.4f)
        return Pose(Quat.facing(-dir), Vec3(eye.x, y, eye.z))
    }

    /** [last]: прямо перед глазами встанет последнее окно, а не середина всех. Так удобнее на экране телефона. */
    fun save(head: Pose, spots: List<Spot>, last: Boolean = false): String {
        val list = spots.takeLast(MAX)
        if (list.isEmpty()) return ""
        val from = viewer(head, list.map { it.pose.pos }, last).inverse()
        return list.joinToString("\n") { s ->
            val p = from * s.pose
            val n = listOf(p.pos.x, p.pos.y, p.pos.z, s.width).map { (it * 1000).roundToInt() } + listOf(p.rot.x, p.rot.y, p.rot.z, p.rot.w).map { (it * 10000).roundToInt() }
            s.kind + "\t" + n.joinToString(" ") + "\t" + s.arg.replace(Regex("[\\t\\n\\r]"), " ")
        }
    }

    /** Испорченные строки пропускаются. */
    fun load(head: Pose, text: String): List<Spot> {
        val at = Layout.level(head)
        return text.split('\n').mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 3 || f[0].isEmpty()) return@mapNotNull null
            val n = f[1].split(' ').map { it.toIntOrNull() ?: return@mapNotNull null }
            if (n.size != 8) return@mapNotNull null
            val q = Quat(n[4] / 10000f, n[5] / 10000f, n[6] / 10000f, n[7] / 10000f)
            if (q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w !in 0.8f..1.2f) return@mapNotNull null
            var pos = Vec3(n[0] / 1000f, n[1] / 1000f, n[2] / 1000f)
            val far = pos.length
            if (far < 1e-3f) return@mapNotNull null
            pos *= far.coerceIn(NEAR, 5f) / far
            Spot(f[0], f[2], at * Pose(q.normalized(), pos), (n[3] / 1000f).coerceIn(0.2f, 4f))
        }.take(MAX)
    }
}
