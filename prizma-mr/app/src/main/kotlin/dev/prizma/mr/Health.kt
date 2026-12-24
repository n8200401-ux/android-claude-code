package dev.prizma.mr

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Здоровье приложения: запоминает сбои и собирает отчёт. Никуда сам не отправляется, человек решает, кому его дать. */
object Health {
    private var installed = false
    private fun file(c: Context) = File(c.filesDir, "crash.txt")
    private fun time(t: Long) = SimpleDateFormat("d MMMM, HH:mm", Locale("ru")).format(Date(t))

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { file(app).writeText("${time(System.currentTimeMillis())}, поток ${t.name}\n${Log.getStackTraceString(e).take(6000)}") } catch (_: Throwable) {}
            next?.uncaughtException(t, e)
        }
    }

    /** Что случилось в прошлый раз, если приложение закрылось не само собой. */
    fun lastCrash(c: Context): String? {
        val own = try { file(c).takeIf { it.exists() }?.readText() } catch (_: Exception) { null }
        return own ?: if (Build.VERSION.SDK_INT >= 30) killed(c) else null
    }

    /** Сбой в машинном коде и зависание само приложение записать не успевает, их помнит система. */
    @androidx.annotation.RequiresApi(30)
    private fun killed(c: Context): String? {
        val seen = Prefs(c).crashSeen.toLongOrNull() ?: 0L
        val i = try { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getHistoricalProcessExitReasons(c.packageName, 0, 4) } catch (_: Exception) { return null }
            .firstOrNull { it.timestamp > seen && it.reason in setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR) } ?: return null
        val what = if (i.reason == ApplicationExitInfo.REASON_ANR) "Зависание" else "Сбой в машинном коде"
        val trace = try { if (i.reason == ApplicationExitInfo.REASON_ANR) i.traceInputStream?.bufferedReader()?.use { r -> val b = CharArray(6000); String(b, 0, r.read(b).coerceAtLeast(0)) } else null } catch (_: Exception) { null }
        return "${time(i.timestamp)}, $what\n${i.description.orEmpty()}\n${trace.orEmpty()}"
    }

    fun forget(c: Context) { file(c).delete(); Prefs(c).crashSeen = System.currentTimeMillis().toString() }

    /** 0 прохладно, 1 тепло, 2 горячо, 3 очень горячо, или -1, если телефон не говорит. */
    fun heat(c: Context): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        val s = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
        return when { s <= PowerManager.THERMAL_STATUS_NONE -> 0; s == PowerManager.THERMAL_STATUS_LIGHT -> 1; s == PowerManager.THERMAL_STATUS_MODERATE -> 2; else -> 3 }
    }

    /** Свои же записи из журнала: чужих приложений там не видно. */
    private fun log(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-t", "120", "-v", "time", "Prizma:W", "AndroidRuntime:E", "*:S").redirectErrorStream(true).start()
        p.inputStream.bufferedReader().use { it.readText() }.takeLast(8000)
    } catch (_: Exception) { "" }

    fun report(c: Context, now: String): String = buildString {
        appendLine("Призма MR ${BuildConfig.VERSION_NAME}, ${time(System.currentTimeMillis())}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.joinToString()}")
        val arcore = try { c.packageManager.getPackageInfo("com.google.ar.core", 0).versionName } catch (_: PackageManager.NameNotFoundException) { "нет" }
        appendLine("ARCore: $arcore")
        if (now.isNotEmpty()) { appendLine(); appendLine(now) }
        lastCrash(c)?.let { appendLine(); appendLine("Последний сбой:"); appendLine(it.trim()) }
        val l = log()
        if (l.isNotBlank()) { appendLine(); appendLine("Журнал:"); append(l.trim()) }
    }

    /** Системное «Поделиться»: в почту, в мессенджер или в заметки. */
    fun share(c: Context, text: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Призма MR: отчёт").putExtra(Intent.EXTRA_TEXT, text)
        c.startActivity(Intent.createChooser(i, "Отчёт о работе"))
    }
}
