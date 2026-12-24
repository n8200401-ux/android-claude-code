package dev.prizma.mr.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.mr.R
import dev.prizma.mr.scene.StarScene
import dev.prizma.mr.scene.WeatherScene
import dev.prizma.sky.City
import dev.prizma.weather.Forecast
import dev.prizma.weather.Hour
import dev.prizma.weather.Sky
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Прогноз Норвежского метеорологического института: бесплатный, без ключа и рекламы. */
object WeatherSource {
    private var kept: Triple<String, Long, Forecast>? = null

    fun parse(json: String, zone: ZoneId): Forecast {
        val list = JSONObject(json).getJSONObject("properties").getJSONArray("timeseries")
        val out = ArrayList<Hour>()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val d = o.getJSONObject("data")
            val span = if (d.has("next_1_hours")) 1 else if (d.has("next_6_hours")) 6 else continue
            val next = d.getJSONObject("next_${span}_hours")
            val now = d.getJSONObject("instant").getJSONObject("details")
            val code = next.getJSONObject("summary").getString("symbol_code")
            val (sky, force) = Sky.of(code)
            out += Hour(Instant.parse(o.getString("time")), now.getDouble("air_temperature").toFloat(), now.optDouble("wind_speed", 0.0).toFloat(), now.optDouble("relative_humidity", 0.0).toFloat(), sky, force, code.endsWith("_night"), next.optJSONObject("details")?.optDouble("precipitation_amount", 0.0)?.toFloat() ?: 0f, span)
        }
        return Forecast(out, zone)
    }

    /** Зовёт [done] в главном потоке. Полчаса отвечает из памяти: служба просит не дёргать её зря. */
    fun load(desk: Desk, city: City, done: (Forecast?) -> Unit) {
        val key = String.format(Locale.ROOT, "%.2f,%.2f", city.lat, city.lon)
        kept?.let { (k, at, f) -> if (k == key && System.currentTimeMillis() - at < 1_800_000) { done(f); return } }
        Thread({
            val f = try {
                val c = URL(String.format(Locale.ROOT, "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.2f&lon=%.2f", city.lat, city.lon)).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 15_000
                c.setRequestProperty("User-Agent", "PrizmaMR/1.0")
                try { parse(c.inputStream.bufferedReader().use { it.readText() }, ZoneId.of(city.zone)).takeIf { it.hours.isNotEmpty() } } finally { c.disconnect() }
            } catch (e: Exception) {
                Log.w("Prizma", "погода", e)
                null
            }
            desk.stage.ui { if (f != null) kept = Triple(key, System.currentTimeMillis(), f); done(f) }
        }, "weather").start()
    }

    /** Для стенда: показать готовый прогноз без сети. */
    internal fun keep(city: City, f: Forecast) { kept = Triple(String.format(Locale.ROOT, "%.2f,%.2f", city.lat, city.lon), System.currentTimeMillis(), f) }
}

/** Рисунок погоды: солнце, облако, капли, снежинки. */
class SkyIcon(c: Context, private val sky: Sky, private val night: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onDraw(g: Canvas) {
        val s = minOf(width, height) / 100f
        g.translate((width - 100 * s) / 2, (height - 100 * s) / 2)
        g.scale(s, s)
        val alone = sky == Sky.CLEAR
        if (alone || sky == Sky.PARTLY) sun(g, if (alone) 50f else 36f, if (alone) 50f else 36f, if (alone) 21f else 16f)
        if (sky == Sky.FOG) { p.color = Skin.MUTED; p.strokeWidth = 7f; for ((i, y) in floatArrayOf(28f, 44f, 60f, 76f).withIndex()) g.drawLine(16f + 6 * (i % 2), y, 78f + 6 * (i % 2), y, p); return }
        if (alone) return
        val y = if (sky >= Sky.RAIN) -9f else 6f
        p.color = if (sky == Sky.PARTLY) 0xFFE9EDF7.toInt() else if (sky == Sky.THUNDER) 0xFF8C95B4.toInt() else 0xFFC2CADF.toInt()
        g.drawCircle(34f, 56f + y, 17f, p); g.drawCircle(53f, 45f + y, 22f, p); g.drawCircle(72f, 57f + y, 16f, p); g.drawRoundRect(20f, 54f + y, 86f, 74f + y, 10f, 10f, p)
        for (i in 0..2) {
            val x = 34f + i * 19
            val snow = sky == Sky.SNOW || sky == Sky.SLEET && i == 1
            if (sky == Sky.THUNDER && i == 1) { p.color = Skin.AMBER; p.strokeWidth = 6f; g.drawLine(56f, 70f, 47f, 82f, p); g.drawLine(47f, 82f, 57f, 82f, p); g.drawLine(57f, 82f, 49f, 95f, p) }
            else if (snow) { p.color = -1; g.drawCircle(x, 78f, 4.5f, p); g.drawCircle(x - 7, 91f, 4f, p) }
            else if (sky.wet) { p.color = Skin.BLUE; p.strokeWidth = 6f; g.drawLine(x, 76f, x - 6, 91f, p) }
        }
    }

    private fun sun(g: Canvas, x: Float, y: Float, r: Float) {
        if (night) {
            p.color = 0xFFF3EBC8.toInt()
            val m = android.graphics.Path().apply { addCircle(x, y, r * 1.2f, android.graphics.Path.Direction.CW) }
            m.op(android.graphics.Path().apply { addCircle(x + r * 0.62f, y - r * 0.42f, r * 1.05f, android.graphics.Path.Direction.CW) }, android.graphics.Path.Op.DIFFERENCE)
            g.drawPath(m, p)
            return
        }
        p.color = Skin.AMBER
        g.drawCircle(x, y, r, p)
        p.strokeWidth = r * 0.26f
        for (i in 0 until 8) { val a = i * 0.7854f; g.drawLine(x + cos(a) * r * 1.4f, y + sin(a) * r * 1.4f, x + cos(a) * r * 1.8f, y + sin(a) * r * 1.8f, p) }
    }
}

class WeatherWindow(desk: Desk) : ToolWindow<WeatherScene>(desk, "Погода", 1280, 1060, 0.72f, WeatherScene::class.java, { WeatherScene(desk.stage) }) {
    private lateinit var body: FrameLayout
    private var mode = 1
    private var token = 0

    override fun build(ui: Ui): View = with(ui) {
        body = FrameLayout(context).apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }
        val names = listOf("Где я") + City.ALL.map { it.name }
        val at = if (prefs.city.startsWith("@")) 0 else names.indexOf(StarScene.home(stage).name)
        load()
        page(
            hscroll(chips(names, at) { i -> if (i == 0) desk.activity.locate { lat, lon -> prefs.city = String.format(Locale.ROOT, "@%.2f,%.2f", lat, lon); load() } else { prefs.city = names[i]; load() } }),
            body,
            row(text("Показать в комнате", 15), chips(listOf("Нет", "Облачко", "Везде"), mode) { i -> mode = i; act { it.mode = i } }, space(), text("Данные: MET Norway", 12, Skin.MUTED), gap = 14), gap = 12,
        )
    }

    private fun load() {
        val my = ++token
        val city = StarScene.home(stage)
        say("Узнаю погоду…", false)
        WeatherSource.load(desk, city) { f -> if (my == token && this in desk.windows || f != null && my == token) { if (f == null) say("Прогноз не загрузился. Проверь интернет.", true) else show(city, f) } }
    }

    private fun say(s: String, again: Boolean): Unit = with(ui) {
        body.removeAllViews()
        body.addView(col(text(s, 18, Skin.MUTED), gap = 14) { gravity = Gravity.CENTER; if (again) addView(button("Ещё раз", R.drawable.ic_reload) { load() }) }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    private fun show(city: City, f: Forecast): Unit = with(ui) {
        val at = Instant.now().let { t -> if (f.hours.last().time.isBefore(t)) f.hours.first().time else t }
        val n = f.now(at) ?: return
        act { it.set(n.sky, n.force, n.night) }
        fun pic(s: Sky, night: Boolean, size: Int) = SkyIcon(context, s, night).apply { layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)) }
        fun small(a: String, s: Sky, night: Boolean, b: String, c: String) = col(text(a, 13, Skin.MUTED, lines = 1), pic(s, night, 38), text(b, 16, bold = true, lines = 1), text(c, 12, Skin.BLUE, lines = 1), gap = 3) { gravity = Gravity.CENTER }.weight()
        fun mm(r: Float) = if (r < 0.1f) " " else String.format(Locale.ROOT, "%.1f мм", r).replace('.', ',')
        val feels = Forecast.feels(n.temp, n.wind).roundToInt()
        val head = row(
            pic(n.sky, n.night, 92),
            text(Forecast.signed(n.temp.roundToInt()), 54, bold = true, lines = 1),
            col(
                text("${city.name}, ${n.sky.title}", 19, bold = true, lines = 1),
                text("Ощущается ${Forecast.signed(feels)}, ветер ${n.wind.roundToInt()} м/с, влажность ${n.humidity.roundToInt()} %", 14, Skin.MUTED, lines = 1),
                text(f.advice(at), 15, Skin.AMBER, lines = 1), gap = 5,
            ).weight(), gap = 18,
        )
        val hours = row(*f.next(at, 8, 3).map { h -> small("${h.time.atZone(f.zone).hour}:00", h.sky, h.night, Forecast.signed(h.temp.roundToInt()), mm(h.rain)) }.toTypedArray(), gap = 4) { background = box(Skin.CARD, 18); pad(8, 8) }
        val names = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
        val days = row(*f.days(at).take(7).map { d -> small(if (d.date == at.atZone(f.zone).toLocalDate()) "сегодня" else "${names[d.date.dayOfWeek.value - 1]}, ${d.date.dayOfMonth}", d.sky, false, "${Forecast.signed(d.max)} ${Forecast.signed(d.min)}", mm(d.rain)) }.toTypedArray(), gap = 4) { background = box(Skin.CARD, 18); pad(8, 8) }
        body.removeAllViews()
        body.addView(col(head, hours, days, gap = 10) { gravity = Gravity.CENTER_VERTICAL }, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
    }
}
