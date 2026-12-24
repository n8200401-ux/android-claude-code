package dev.prizma.scene

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Аэрохоккей. Стол лежит в плоскости XZ, начало в центре, [W] вдоль x, [L] вдоль z. Игрок 0 стоит у z > 0.
 * Все размеры в длинах стола шириной 0.5 м.
 */
class Hockey(seed: Int = 5) {
    class Disc(var x: Float, var z: Float, val r: Float) { var vx = 0f; var vz = 0f; val speed get() = hypot(vx, vz) }
    enum class Event { WALL, HIT, GOAL, WIN }

    val puck = Disc(0f, 0f, 0.032f)
    val mallets = arrayOf(Disc(0f, L * 0.36f, 0.042f), Disc(0f, -L * 0.36f, 0.042f))
    val score = IntArray(2)
    var winner = -1; private set

    /** Сколько ещё шайба стоит после гола. */
    var pause = 1f; private set
    private val rnd = Random(seed)
    private var stuck = 0f
    private var restX = 0f
    private var restZ = 0f
    private var aim = 0f

    fun restart() { score.fill(0); winner = -1; serve(0) }

    private fun serve(to: Int) {
        puck.x = 0f; puck.z = (if (to == 0) 1 else -1) * L * 0.10f; puck.vx = 0f; puck.vz = 0f
        pause = 1f; stuck = 0f
    }

    /** Бита стремится к точке, но не быстрее руки и не дальше своей половины. */
    fun move(who: Int, x: Float, z: Float, dt: Float, top: Float = 5f) {
        val m = mallets[who]
        val s = if (who == 0) 1 else -1
        val gx = x.coerceIn(-W / 2 + m.r, W / 2 - m.r)
        val gz = s * (z * s).coerceIn(m.r + 0.005f, L / 2 - m.r)
        val dx = gx - m.x
        val dz = gz - m.z
        val d = hypot(dx, dz)
        val k = if (d < 1e-5f) 0f else minOf(1f, top * dt / d)
        m.vx = dx * k / dt; m.vz = dz * k / dt
    }

    /** Телефон играет за дальнюю сторону. [level] 0..2. */
    fun think(dt: Float, level: Int) {
        val m = mallets[1]
        val top = floatArrayOf(0.55f, 1.0f, 1.9f)[level]
        val p = puck
        val home = -L * 0.38f
        if (rnd.nextFloat() < dt * 2) aim = (rnd.nextFloat() - 0.5f) * floatArrayOf(0.10f, 0.05f, 0.03f)[level]
        if (p.z < 0 && abs(p.vz) < 1.4f + level * 0.5f && pause <= 0) {
            // Шайба на своей половине и не летит слишком быстро: заходим за неё и бьём.
            val behind = p.z - 0.05f
            if (m.z < p.z - 0.01f) move(1, p.x + aim, p.z + 0.03f, dt, top) else move(1, p.x + (if (p.x > 0) -0.08f else 0.08f), behind - 0.06f, dt, top)
        } else {
            // Защита: стоим между шайбой и воротами, учитывая отскок от борта.
            var x = p.x
            if (p.vz < -0.05f) { x = p.x + p.vx * ((home - p.z) / p.vz).coerceIn(0f, 1.2f); val w = W / 2 - p.r; while (abs(x) > w) x = if (x > w) 2 * w - x else -2 * w - x }
            move(1, (x * 0.75f + aim).coerceIn(-GOAL, GOAL), home, dt, top * 0.8f)
        }
    }

    fun step(dt: Float): List<Event> {
        val out = ArrayList<Event>()
        val n = 6
        val h = dt / n
        for (m in mallets) { m.vx = m.vx.coerceIn(-6f, 6f); m.vz = m.vz.coerceIn(-6f, 6f) }
        if (pause > 0) pause -= dt
        repeat(n) {
            for ((i, m) in mallets.withIndex()) {
                val s = if (i == 0) 1 else -1
                m.x = (m.x + m.vx * h).coerceIn(-W / 2 + m.r, W / 2 - m.r)
                m.z = s * ((m.z + m.vz * h) * s).coerceIn(m.r, L / 2 - m.r)
            }
            if (winner >= 0) return@repeat
            if (pause <= 0) { puck.x += puck.vx * h; puck.z += puck.vz * h }
            val k = 1 - 0.22f * h
            puck.vx *= k; puck.vz *= k
            for (m in mallets) {
                val dx = puck.x - m.x
                val dz = puck.z - m.z
                val d = hypot(dx, dz)
                val r = puck.r + m.r
                if (d >= r) continue
                val nx = if (d < 1e-5f) 0f else dx / d
                val nz = if (d < 1e-5f) -kotlin.math.sign(m.z) else dz / d
                puck.x = m.x + nx * r; puck.z = m.z + nz * r
                val rel = (puck.vx - m.vx) * nx + (puck.vz - m.vz) * nz
                if (rel < 0) {
                    puck.vx -= 1.85f * rel * nx; puck.vz -= 1.85f * rel * nz
                    pause = 0f
                    if (-rel > 0.06f && Event.HIT !in out) out += Event.HIT
                }
            }
            val sp = puck.speed
            if (sp > TOP) { puck.vx *= TOP / sp; puck.vz *= TOP / sp }
            val wx = W / 2 - puck.r
            if (abs(puck.x) > wx) { puck.x = puck.x.coerceIn(-wx, wx); if (abs(puck.vx) > 0.1f && Event.WALL !in out) out += Event.WALL; puck.vx = -puck.vx * 0.92f }
            val wz = L / 2 - puck.r
            if (abs(puck.z) > wz) {
                if (abs(puck.x) < GOAL - puck.r * 0.5f) {
                    if (abs(puck.z) > L / 2 + puck.r) {
                        val who = if (puck.z > 0) 1 else 0
                        score[who]++
                        out += Event.GOAL
                        if (score[who] >= GOALS) { winner = who; out += Event.WIN } else serve(1 - who)
                    }
                } else { puck.z = puck.z.coerceIn(-wz, wz); if (abs(puck.vz) > 0.1f && Event.WALL !in out) out += Event.WALL; puck.vz = -puck.vz * 0.92f }
            }
            corner(puck)?.let { (nx, nz) ->
                val v = puck.vx * nx + puck.vz * nz
                if (v > 0) { puck.vx -= 1.92f * v * nx; puck.vz -= 1.92f * v * nz; if (v > 0.1f && Event.WALL !in out) out += Event.WALL }
            }
            // Шайба прижата к борту: отступает уже бита.
            for ((i, m) in mallets.withIndex()) {
                val dx = m.x - puck.x
                val dz = m.z - puck.z
                val d = hypot(dx, dz)
                val r = puck.r + m.r
                if (d >= r - 1e-4f || d < 1e-5f) continue
                val s = if (i == 0) 1 else -1
                m.x = (puck.x + dx / d * r).coerceIn(-W / 2 + m.r, W / 2 - m.r)
                m.z = s * ((puck.z + dz / d * r) * s).coerceIn(m.r, L / 2 - m.r)
            }
        }
        // Зажатая в углу или замершая посередине шайба никому не интересна: через пару секунд новая подача.
        if (hypot(puck.x - restX, puck.z - restZ) > 0.05f || pause > 0) { restX = puck.x; restZ = puck.z; stuck = 0f } else stuck += dt
        if (stuck > 2.2f && winner < 0) serve(if (puck.z >= 0) 0 else 1)
        return out
    }

    /** Углы стола круглые. Возвращает направление наружу, если диск упёрся в скругление, и возвращает его на стол. */
    private fun corner(d: Disc): Pair<Float, Float>? {
        val cx = W / 2 - CORNER
        val cz = L / 2 - CORNER
        val x = abs(d.x) - cx
        val z = abs(d.z) - cz
        if (x <= 0 || z <= 0) return null
        val r = hypot(x, z)
        val room = CORNER - d.r
        if (r <= room) return null
        val nx = x / r * kotlin.math.sign(d.x)
        val nz = z / r * kotlin.math.sign(d.z)
        d.x = kotlin.math.sign(d.x) * cx + nx * room; d.z = kotlin.math.sign(d.z) * cz + nz * room
        return nx to nz
    }

    companion object {
        /** Радиус скругления углов. */
        const val CORNER = 0.10f
        const val W = 0.5f
        const val L = 0.86f
        /** Половина ширины ворот. */
        const val GOAL = 0.095f
        const val GOALS = 7
        private const val TOP = 3.2f
    }
}
