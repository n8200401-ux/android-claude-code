package dev.prizma.mr

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.ar.core.ArCoreApk
import dev.prizma.core.Viewer
import dev.prizma.mr.ui.Skin
import dev.prizma.mr.ui.Ui

/** Первый экран: выбрать, с очками или без, и дать доступ к камере. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private lateinit var body: LinearLayout
    private lateinit var arCard: FrameLayout
    private var wantStereo = false
    private val main = Handler(Looper.getMainLooper())
    private var installAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Health.install(this)
        prefs = Prefs(this)
        ui = Ui(this)
        fill()
    }

    override fun onResume() { super.onResume(); checkAr() }

    private fun fill(): Unit = with(ui) {
        body = col(gap = 14) { pad(22, 26) }
        val logo = icon(R.drawable.ic_front, 96).apply { imageTintList = null; layoutParams = LinearLayout.LayoutParams(dp(110), dp(110)).apply { gravity = Gravity.START; marginStart = -dp(22) } }
        body.addView(logo)
        body.addView(col(text("Призма MR", 34, bold = true), text("Твоя комната, а в ней окна, игры и шахматы на столе.", 16, Skin.MUTED), gap = 8))
        body.addView(space(6))
        body.addView(choice(R.drawable.ic_headset, "В очках", "Телефон внутри VR-коробки. Управление руками, взглядом или кнопкой", true) { go(true) })
        body.addView(choice(R.drawable.ic_phone, "Без очков", "Телефон в руке, как окно в комнату. Управление касаниями", false) { go(false) })
        crashCard()?.let(body::addView)
        arCard = FrameLayout(context).apply { visibility = View.GONE }
        body.addView(arCard)
        body.addView(col(
            text("Твоя коробка", 15, Skin.MUTED),
            hscroll(chips(Viewer.PRESETS.map { it.title }, Viewer.PRESETS.indexOfFirst { it.id == prefs.viewerId }) { prefs.viewerId = Viewer.PRESETS[it].id; prefs.lensGap = 0f; prefs.lensDist = 0f; prefs.warpAmount = 1f }), gap = 8,
        ))
        body.addView(col(
            tip("Открой заднюю крышку или прорезь: камера телефона должна смотреть наружу."),
            tip("Включи свет. В темноте камера не видит ни руки, ни комнату."),
            tip("Начинай сидя, по 10–15 минут. Закружилась голова: сними очки и отдохни."), gap = 8,
        ))
        val s = scroll(body)
        s.setBackgroundColor(Skin.INK)
        s.fitsSystemWindows = true
        setContentView(s, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    /** Если в прошлый раз приложение упало, предлагает отчёт. Сам он никуда не уходит. */
    private fun Ui.crashCard(): View? {
        Health.lastCrash(this@MainActivity) ?: return null
        lateinit var card: View
        fun hide() { Health.forget(this@MainActivity); card.visibility = View.GONE }
        fun send() = Thread {
            val t = Health.report(this@MainActivity, "")
            main.post { try { Health.share(this@MainActivity, t) } catch (_: android.content.ActivityNotFoundException) { }; hide() }
        }.start()
        card = col(
            words("В прошлый раз приложение закрылось само", "Отчёт поможет найти причину. Кому его отправить, решаешь ты"),
            row(button("Отправить отчёт", primary = true) { send() }, button("Скрыть") { hide() }), gap = 14,
        ) { background = box(Skin.CARD, 18); pad(18, 16) }
        return card
    }

    private fun Ui.space(h: Int) = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
    private fun Ui.tip(s: String) = row(View(context).apply { background = box(Skin.AMBER, 9); layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)) }, text(s, 14, Skin.MUTED).weight(), gap = 12)

    private fun Ui.choice(icon: Int, a: String, b: String, primary: Boolean, block: () -> Unit) = row(
        icon(icon, 40, if (primary) Skin.INK else Skin.AMBER),
        col(text(a, 21, if (primary) Skin.INK else Skin.TEXT, bold = true), text(b, 14, if (primary) 0xFF4A3414.toInt() else Skin.MUTED), gap = 5).weight(), gap = 18,
    ) { background = if (primary) states(Skin.AMBER, Skin.AMBER_HOT, 22) else states(Skin.CARD, Skin.CARD_HOT, 22); pad(22, 20) }.tap(block)

    /** ARCore отвечает не сразу. Меняется только его карточка: остальной экран не моргает и не теряет прокрутку. */
    private fun checkAr() {
        val v = ar()
        arCard.removeAllViews()
        if (v != null) arCard.addView(v)
        arCard.visibility = if (v != null) View.VISIBLE else View.GONE
    }

    /** Состояние ARCore. Без него приложение работает, но не чувствует шагов. */
    private fun ar(): View? {
        val a = try { ArCoreApk.getInstance().checkAvailability(this) } catch (_: Exception) { return null }
        if (a.isTransient) { main.postDelayed({ if (!isDestroyed) checkAr() }, 400); return null }
        return with(ui) {
            when (a) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> null
                ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED, ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> row(
                    words("Поставь «Сервисы Google Play для AR»", "С ними можно ходить по комнате и ставить вещи на настоящий стол").weight(),
                    button("Поставить", primary = true) { install() }, gap = 12,
                ) { background = box(Skin.CARD, 18); pad(18, 14) }
                else -> row(words("Этот телефон без ARCore", "Окна держатся при поворотах головы, но не при ходьбе").weight()) { background = box(Skin.CARD, 18); pad(18, 14) }
            }
        }
    }

    private fun install() {
        try {
            ArCoreApk.getInstance().requestInstall(this, !installAsked)
            installAsked = true
        } catch (_: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.ar.core")))
        }
    }

    private fun go(stereo: Boolean) {
        wantStereo = stereo
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start() else requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    private fun start() = startActivity(Intent(this, MrActivity::class.java).putExtra(MrActivity.STEREO, wantStereo))

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) { start(); return }
        if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            android.app.AlertDialog.Builder(this).setTitle("Нужна камера").setMessage("Без камеры не увидеть комнату. Разреши её в настройках приложения.")
                .setPositiveButton("Открыть настройки") { _, _ -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                .setNegativeButton("Не сейчас", null).show()
        }
    }
}
