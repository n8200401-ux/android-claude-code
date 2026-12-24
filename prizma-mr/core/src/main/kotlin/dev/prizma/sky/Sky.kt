package dev.prizma.sky

import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Место наблюдения. Долгота к востоку, в градусах. */
data class City(val name: String, val lat: Double, val lon: Double, val zone: String) {
    companion object {
        val ALL = listOf(
            City("Москва", 55.75, 37.62, "Europe/Moscow"), City("Петербург", 59.94, 30.31, "Europe/Moscow"), City("Калининград", 54.71, 20.51, "Europe/Kaliningrad"),
            City("Минск", 53.90, 27.57, "Europe/Minsk"), City("Киев", 50.45, 30.52, "Europe/Kyiv"), City("Сочи", 43.59, 39.72, "Europe/Moscow"),
            City("Самара", 53.20, 50.15, "Europe/Samara"), City("Казань", 55.79, 49.12, "Europe/Moscow"), City("Тбилиси", 41.72, 44.79, "Asia/Tbilisi"), City("Ереван", 40.18, 44.51, "Asia/Yerevan"),
            City("Баку", 40.41, 49.87, "Asia/Baku"), City("Екатеринбург", 56.84, 60.61, "Asia/Yekaterinburg"), City("Ташкент", 41.31, 69.28, "Asia/Tashkent"),
            City("Алматы", 43.24, 76.89, "Asia/Almaty"), City("Бишкек", 42.87, 74.59, "Asia/Bishkek"), City("Омск", 54.99, 73.37, "Asia/Omsk"), City("Новосибирск", 55.03, 82.92, "Asia/Novosibirsk"),
            City("Красноярск", 56.01, 92.87, "Asia/Krasnoyarsk"), City("Иркутск", 52.29, 104.30, "Asia/Irkutsk"), City("Якутск", 62.03, 129.73, "Asia/Yakutsk"),
            City("Владивосток", 43.12, 131.89, "Asia/Vladivostok"), City("Магадан", 59.56, 150.80, "Asia/Magadan"), City("Петропавловск", 53.02, 158.65, "Asia/Kamchatka"),
            City("Стамбул", 41.01, 28.98, "Europe/Istanbul"), City("Берлин", 52.52, 13.40, "Europe/Berlin"), City("Лондон", 51.51, -0.13, "Europe/London"), City("Нью-Йорк", 40.71, -74.01, "America/New_York"),
        )

        /** Город по часовому поясу телефона. Для незнакомого пояса долгота берётся из сдвига часов. */
        fun guess(zone: String, offsetHours: Double): City = ALL.firstOrNull { it.zone == zone } ?: ALL.minByOrNull { kotlin.math.abs(it.lon - offsetHours * 15) }!!
    }
}

/** Координаты на небесной сфере в градусах. */
data class Place(val ra: Double, val dec: Double) {
    val dir: Vec3 get() {
        val a = ra * RAD
        val d = dec * RAD
        return Vec3((cos(d) * cos(a)).toFloat(), (cos(d) * sin(a)).toFloat(), sin(d).toFloat())
    }
}

class Star(val at: Place, val mag: Float, val tint: Float, val name: String?)
class Constellation(val name: String, val at: Place, val rank: Int)

/** Звёзды и созвездия из файла. */
class Catalog(val stars: List<Star>, val constellations: List<Constellation>, val lines: List<List<Place>>) {
    companion object {
        fun load(): Catalog {
            val stars = ArrayList<Star>()
            val names = ArrayList<Constellation>()
            val lines = ArrayList<List<Place>>()
            Catalog::class.java.getResourceAsStream("/sky.txt")!!.bufferedReader().forEachLine { l ->
                val p = l.split(';')
                when (p[0]) {
                    "s" -> stars += Star(Place(p[1].toDouble(), p[2].toDouble()), p[3].toFloat(), p[4].toFloat(), p.getOrNull(5))
                    "c" -> names += Constellation(p[1], Place(p[2].toDouble(), p[3].toDouble()), p[4].toInt())
                    "l" -> lines += (1 until p.size step 2).map { Place(p[it].toDouble(), p[it + 1].toDouble()) }
                }
            }
            return Catalog(stars, names, lines)
        }
    }
}

private const val RAD = PI / 180

/**
 * Положения Солнца, Луны и планет по упрощённым формулам Пола Шлитера. Ошибка около угловой минуты,
 * компас телефона ошибается в сотни раз сильнее.
 */
object Astro {
    enum class Body(val title: String) { SUN("Солнце"), MOON("Луна"), MERCURY("Меркурий"), VENUS("Венера"), MARS("Марс"), JUPITER("Юпитер"), SATURN("Сатурн") }

    fun julian(ms: Long) = ms / 86_400_000.0 + 2440587.5
    private fun rev(x: Double) = x - floor(x / 360) * 360
    private fun s(x: Double) = sin(x * RAD)
    private fun c(x: Double) = cos(x * RAD)

    /** Звёздное время в градусах: какое прямое восхождение сейчас на юге. */
    fun sidereal(ms: Long, lon: Double): Double = rev(280.46061837 + 360.98564736629 * (julian(ms) - 2451545.0) + lon)

    private class Orbit(val n: Double, val i: Double, val w: Double, val a: Double, val e: Double, val m: Double) {
        /** Точка орбиты в эклиптических координатах. */
        fun at(): DoubleArray {
            var ea = m + e / RAD * s(m) * (1 + e * c(m))
            repeat(6) { ea -= (ea - e / RAD * s(ea) - m) / (1 - e * c(ea)) }
            val x = a * (c(ea) - e)
            val y = a * sqrt(1 - e * e) * s(ea)
            val r = hypot(x, y)
            val u = atan2(y, x) / RAD + w
            return doubleArrayOf(r * (c(n) * c(u) - s(n) * s(u) * c(i)), r * (s(n) * c(u) + c(n) * s(u) * c(i)), r * s(u) * s(i))
        }
    }

    private fun sun(d: Double) = Orbit(0.0, 0.0, 282.9404 + 4.70935e-5 * d, 1.0, 0.016709 - 1.151e-9 * d, rev(356.0470 + 0.9856002585 * d))

    private fun orbit(b: Body, d: Double) = when (b) {
        Body.SUN -> sun(d)
        Body.MOON -> Orbit(125.1228 - 0.0529538083 * d, 5.1454, 318.0634 + 0.1643573223 * d, 60.2666, 0.054900, rev(115.3654 + 13.0649929509 * d))
        Body.MERCURY -> Orbit(48.3313 + 3.24587e-5 * d, 7.0047 + 5.00e-8 * d, 29.1241 + 1.01444e-5 * d, 0.387098, 0.205635 + 5.59e-10 * d, rev(168.6562 + 4.0923344368 * d))
        Body.VENUS -> Orbit(76.6799 + 2.46590e-5 * d, 3.3946 + 2.75e-8 * d, 54.8910 + 1.38374e-5 * d, 0.723330, 0.006773 - 1.302e-9 * d, rev(48.0052 + 1.6021302244 * d))
        Body.MARS -> Orbit(49.5574 + 2.11081e-5 * d, 1.8497 - 1.78e-8 * d, 286.5016 + 2.92961e-5 * d, 1.523688, 0.093405 + 2.516e-9 * d, rev(18.6021 + 0.5240207766 * d))
        Body.JUPITER -> Orbit(100.4542 + 2.76854e-5 * d, 1.3030 - 1.557e-7 * d, 273.8777 + 1.64505e-5 * d, 5.20256, 0.048498 + 4.469e-9 * d, rev(19.8950 + 0.0830853001 * d))
        Body.SATURN -> Orbit(113.6634 + 2.38980e-5 * d, 2.4886 - 1.081e-7 * d, 339.3939 + 2.97661e-5 * d, 9.55475, 0.055546 - 9.499e-9 * d, rev(316.9670 + 0.0334442282 * d))
    }

    /** Где светило видно с Земли. */
    fun place(b: Body, ms: Long): Place {
        val d = julian(ms) - 2451543.5
        val ecl = 23.4393 - 3.563e-7 * d
        val sun = sun(d).at()
        val p = when (b) {
            Body.SUN -> sun
            Body.MOON -> moon(d)
            else -> orbit(b, d).at().also { q ->
                if (b == Body.JUPITER || b == Body.SATURN) giants(b, d, q)
                for (i in 0..2) q[i] += sun[i]
            }
        }
        val y = p[1] * c(ecl) - p[2] * s(ecl)
        val z = p[1] * s(ecl) + p[2] * c(ecl)
        return Place(rev(atan2(y, p[0]) / RAD), atan2(z, hypot(p[0], y)) / RAD)
    }

    private fun shift(p: DoubleArray, lon: Double, lat: Double) {
        val r = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
        val l = atan2(p[1], p[0]) / RAD + lon
        val b = asin(p[2] / r) / RAD + lat
        p[0] = r * c(l) * c(b); p[1] = r * s(l) * c(b); p[2] = r * s(b)
    }

    /** Юпитер и Сатурн заметно тянут друг друга. */
    private fun giants(b: Body, d: Double, p: DoubleArray) {
        val j = orbit(Body.JUPITER, d).m
        val t = orbit(Body.SATURN, d).m
        if (b == Body.JUPITER) shift(p, -0.332 * s(2 * j - 5 * t - 67.6) - 0.056 * s(2 * j - 2 * t + 21) + 0.042 * s(3 * j - 5 * t + 21) - 0.036 * s(j - 2 * t) + 0.022 * c(j - t) + 0.023 * s(2 * j - 3 * t + 52) - 0.016 * s(j - 5 * t - 69), 0.0)
        else shift(p, 0.812 * s(2 * j - 5 * t - 67.6) - 0.229 * c(2 * j - 4 * t - 2) + 0.119 * s(j - 2 * t - 3) + 0.046 * s(2 * j - 6 * t - 69) + 0.014 * s(j - 3 * t + 32), -0.020 * c(2 * j - 4 * t - 2) + 0.018 * s(2 * j - 6 * t - 49))
    }

    private fun moon(d: Double): DoubleArray {
        val o = orbit(Body.MOON, d)
        val p = o.at()
        val su = sun(d)
        val ms = su.m
        val mm = o.m
        val lm = mm + o.w + o.n
        val e = lm - (ms + su.w)
        val f = lm - o.n
        shift(
            p,
            -1.274 * s(mm - 2 * e) + 0.658 * s(2 * e) - 0.186 * s(ms) - 0.059 * s(2 * mm - 2 * e) - 0.057 * s(mm - 2 * e + ms) + 0.053 * s(mm + 2 * e) + 0.046 * s(2 * e - ms) +
                0.041 * s(mm - ms) - 0.035 * s(e) - 0.031 * s(mm + ms) - 0.015 * s(2 * f - 2 * e) + 0.011 * s(mm - 4 * e),
            -0.173 * s(f - 2 * e) - 0.055 * s(mm - f - 2 * e) - 0.046 * s(mm + f - 2 * e) + 0.033 * s(f + 2 * e) + 0.017 * s(2 * mm + f),
        )
        return p
    }

    /**
     * Поворот небесной сферы в местную систему: X на восток, Y в зенит, -Z на север.
     * Девять чисел по столбцам.
     */
    fun toLocal(ms: Long, lat: Double, lon: Double): FloatArray {
        val t = sidereal(ms, lon)
        // Столбцы: куда смотрят оси x, y, z небесной сферы.
        val east = doubleArrayOf(-s(t), c(t), 0.0)
        val north = doubleArrayOf(-c(t) * s(lat), -s(t) * s(lat), c(lat))
        val up = doubleArrayOf(c(t) * c(lat), s(t) * c(lat), s(lat))
        return FloatArray(9) { val i = it / 3; when (it % 3) { 0 -> east[i]; 1 -> up[i]; else -> -north[i] }.toFloat() }
    }

    fun apply(m: FloatArray, v: Vec3) = Vec3(m[0] * v.x + m[3] * v.y + m[6] * v.z, m[1] * v.x + m[4] * v.y + m[7] * v.z, m[2] * v.x + m[5] * v.y + m[8] * v.z)

    /** Высота над горизонтом и азимут от севера через восток, в градусах. */
    fun horizon(v: Vec3): Pair<Float, Float> = (asin(v.y.coerceIn(-1f, 1f)) / RAD).toFloat() to rev(atan2(v.x.toDouble(), -v.z.toDouble()) / RAD).toFloat()

    /** Какая часть лунного диска освещена, 0..1, и растёт ли она. */
    fun moonPhase(ms: Long): Pair<Float, Boolean> {
        val a = place(Body.MOON, ms).dir dot place(Body.SUN, ms).dir
        val b = place(Body.MOON, ms + 3_600_000).dir dot place(Body.SUN, ms + 3_600_000).dir
        return ((1 - a) / 2) to (b < a)
    }

    fun moonName(ms: Long): String {
        val (k, grows) = moonPhase(ms)
        return when {
            k < 0.03f -> "новолуние"
            k > 0.97f -> "полнолуние"
            k in 0.45f..0.55f -> if (grows) "первая четверть" else "последняя четверть"
            else -> if (grows) "растёт" else "убывает"
        }
    }

    private val SIDES = listOf("север", "северо-восток", "восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад")
    fun side(azimuth: Float) = SIDES[((azimuth + 22.5f) / 45f).toInt() % 8]
}

/** Находит, где в мире приложения север: сравнивает поворот камеры по компасу и по слежению за комнатой. */
class North {
    private var sx = 0.0
    private var sz = 0.0
    var known = false; private set

    /** Поворот вокруг вертикали из «север впереди» в мир приложения, радианы. */
    val yaw get() = atan2(sx, sz).toFloat()

    /** [compass]: камера в осях «X восток, -Z магнитный север», [world]: та же камера в мире приложения. */
    fun add(compass: Quat, world: Quat, dt: Float) {
        val q = world * compass.inverse()
        // От общего поворота нужна только часть вокруг вертикали.
        val a = 2 * atan2(q.y.toDouble(), q.w.toDouble())
        val k = if (known) (dt * 0.5).coerceIn(0.0, 1.0) else 1.0
        sx += (sin(a) - sx) * k
        sz += (cos(a) - sz) * k
        known = true
    }
}
