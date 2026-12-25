package dev.prizma.mr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.ar.core.ArCoreApk
import dev.prizma.mr.scene.ChessScene
import dev.prizma.mr.track.ArTracker
import dev.prizma.mr.track.CameraTracker
import dev.prizma.mr.track.HandEngine
import dev.prizma.mr.track.ImuSource
import dev.prizma.mr.track.Tracker
import dev.prizma.mr.ui.ClockWindow
import dev.prizma.mr.ui.Desk
import dev.prizma.mr.ui.HelpWindow
import dev.prizma.mr.ui.Ui

/** Экран смешанной реальности: в очках два глаза, без очков весь экран это окно в комнату. */
class MrActivity : Activity() {
    lateinit var prefs: Prefs; private set
    internal lateinit var stage: Stage; private set
    internal lateinit var desk: Desk; private set
    private lateinit var view: GLSurfaceView
    private lateinit var overlay: LinearLayout
    private var tracker: Tracker? = null
    private var imu: ImuSource? = null
    private var downSince = 0L
    private var downHandled = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Health.install(this)
        prefs = Prefs(this)
        if (intent.hasExtra(STEREO)) prefs.stereo = intent.getBooleanExtra(STEREO, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stage = Stage(this, prefs)
        desk = Desk(this, stage)
        stage.desk = desk

        view = GLSurfaceView(this)
        view.setEGLContextClientVersion(3)
        view.setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        view.preserveEGLContextOnPause = true
        view.setRenderer(stage)
        view.setOnTouchListener { _, e -> touch(e); true }
        val root = FrameLayout(this)
        root.addView(view)
        overlay = buildOverlay()
        root.addView(overlay, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        setContentView(root)
        applyMode()
        fastDisplay()
        if (!prefs.tutorialDone) desk.whenReady { desk.open(HelpWindow(desk)) }
        debugOpen()
        second()
    }

    /** Кнопки поверх картинки есть только без очков: в очках палец до экрана не достанет. */
    private fun buildOverlay(): LinearLayout = with(Ui(this)) {
        row(
            round(R.drawable.ic_home, 56, active = true) { desk.toggleHome() },
            round(R.drawable.ic_center, 56) { desk.recenter() },
            round(R.drawable.ic_image, 56) { photo() }, gap = 14,
        )
    }

    fun setStereo(on: Boolean) {
        prefs.stereo = on
        applyMode()
        if (on) stage.toast("Вставляй телефон в очки.\nГромкость вниз: меню", 5f)
    }

    private fun applyMode() {
        overlay.visibility = if (prefs.stereo) View.GONE else View.VISIBLE
        moveOverlay()
        requestedOrientation = if (prefs.stereo) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        window.attributes = window.attributes.apply { screenBrightness = if (prefs.stereo) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        immersive()
    }

    /** Телефон боком: кнопки у правого края, под большим пальцем. Стоя: внизу. */
    private fun moveOverlay() {
        val wide = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val gap = Ui(this).dp(18)
        overlay.dividerDrawable = android.graphics.drawable.GradientDrawable().apply { setSize(gap, gap); setColor(0) }
        overlay.orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        overlay.layoutParams = (overlay.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = if (wide) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(gap, gap, gap, gap)
        }
    }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    /** 90 или 120 Гц, если экран умеет: каждый лишний кадр уменьшает дрожь при повороте головы. */
    @Suppress("DEPRECATION")
    private fun fastDisplay() {
        val d = windowManager.defaultDisplay
        val now = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
        stage.refresh = best.refreshRate
    }

    @Suppress("DEPRECATION")
    fun reportGeometry() {
        val m = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(m)
        // Некоторые телефоны сообщают выдуманную плотность. Тогда берём обычную: ошибка в пару процентов лучше, чем в разы.
        fun sane(v: Float) = if (v in m.densityDpi * 0.6f..m.densityDpi * 1.6f) v / 25.4f else m.densityDpi / 25.4f
        stage.setGeometry(view.width, view.height, windowManager.defaultDisplay.rotation, sane(m.xdpi), sane(m.ydpi))
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); moveOverlay(); view.post(::reportGeometry) }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) { finish(); return }
        if (tracker == null) createTracker()
        try {
            tracker?.resume()
        } catch (e: Exception) {
            Log.w("Prizma", "камера ARCore", e)
            stage.toast("Камера занята другим приложением")
        }
        imu?.start()
        useHands(prefs.hands)
        view.onResume()
        stage.ambience.resume()
        desk.resume()
    }

    /** Распознавание рук занимает много памяти, поэтому выключенное не загружается вовсе. */
    fun useHands(on: Boolean) {
        if (on) { if (stage.hands == null) stage.hands = HandEngine(this) } else { stage.hands?.close(); stage.hands = null }
    }

    override fun onPause() {
        super.onPause()
        inGlasses = 0
        arrows.clear(); stage.tilt(0f, 0f)
        view.onPause()
        tracker?.pause()
        imu?.stop()
        desk.voice.stop()
        stage.ambience.pause()
        desk.pause()
    }

    private fun createTracker() {
        val ar = prefs.arcore && try { ArCoreApk.getInstance().checkAvailability(this) == ArCoreApk.Availability.SUPPORTED_INSTALLED } catch (_: Exception) { false }
        val t = (if (ar) try { ArTracker(this) } catch (e: Exception) { Log.w("Prizma", "ARCore не запустился", e); null } else null) ?: try {
            CameraTracker(this) { imu!! }
        } catch (e: Exception) {
            Log.e("Prizma", "камера", e)
            finish()
            return
        }
        imu = ImuSource(this, t.sensorOrientation)
        stage.imu = imu
        tracker = t
        stage.tracker = t
    }

    override fun onDestroy() {
        super.onDestroy()
        stage.main.removeCallbacksAndMessages(null)
        desk.chess?.close()
        desk.chess = null
        desk.lobby.close()
        desk.pc?.close()
        for (w in desk.windows.toList()) desk.close(w)
        tracker?.close()
        stage.hands?.close()
        stage.sounds.close()
        stage.ambience.stop()
    }

    private fun second() {
        desk.second()
        ClockWindow.check(desk)
        dev.prizma.mr.ui.NatureWindow.check(desk)
        rest()
        cool()
        stage.main.postDelayed(::second, 1000)
    }

    private var heat = 0

    /** Телефон в коробке греется. Об этом лучше сказать до того, как он сам начнёт тормозить. */
    private fun cool() {
        val h = Health.heat(this)
        stage.hot = h >= 2
        if (h > heat && h == 3) stage.toast("Телефон очень горячий.\nДай ему остыть минут пять", 6f)
        heat = h
    }

    private var inGlasses = 0

    /** Двадцать минут в очках: пора посмотреть вдаль. Потом напоминает каждые десять. */
    private fun rest() {
        inGlasses = if (prefs.stereo && prefs.breaks) inGlasses + 1 else 0
        if (inGlasses >= 1200 && (inGlasses - 1200) % 600 == 0) { stage.sounds.play(Sounds.Id.CHIME, 0.6f); stage.toast("${inGlasses / 60} минут в очках.\nСними их и посмотри вдаль", 7f) }
    }

    private fun touch(e: MotionEvent) {
        if (prefs.stereo) {
            // Рычаг картонных очков касается экрана.
            stage.button = e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL
            return
        }
        val up = when (e.actionMasked) { MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> e.actionIndex; else -> -1 }
        stage.setTouches(if (e.actionMasked == MotionEvent.ACTION_CANCEL) emptyList() else (0 until e.pointerCount).filter { it != up }.map { Stage.Touch(e.getPointerId(it), e.getX(it), e.getY(it)) })
    }

    private val arrows = HashSet<Int>()

    /** Джойстик пульта или геймпада. */
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (!e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) || e.action != MotionEvent.ACTION_MOVE) return super.dispatchGenericMotionEvent(e)
        fun axis(vararg a: Int) = a.map(e::getAxisValue).maxByOrNull { kotlin.math.abs(it) }!!.let { if (kotlin.math.abs(it) < 0.12f) 0f else it.coerceIn(-1f, 1f) }
        stage.tilt(axis(MotionEvent.AXIS_X, MotionEvent.AXIS_HAT_X), -axis(MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_Y))
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> if (prefs.stereo) { stage.button = down; return true }
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (prefs.stereo) {
                if (down && e.repeatCount == 0) { downSince = e.eventTime; downHandled = false }
                if (down && !downHandled && e.eventTime - downSince > 700) { downHandled = true; desk.recenter() }
                if (!down && !downHandled) desk.toggleHome()
                return true
            }
            KeyEvent.KEYCODE_BACK -> { if (!down) { if (desk.keyboard.visible) desk.keyboard.hide() else desk.toggleHome() }; return true }
        }
        if (desk.keyboard.hardware(e)) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { stage.button = down; return true }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_START -> { if (!down) desk.toggleHome(); return true }
            KeyEvent.KEYCODE_BUTTON_Y -> { if (!down) desk.recenter(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) arrows += e.keyCode else arrows -= e.keyCode
                fun on(k: Int) = if (k in arrows) 1f else 0f
                stage.tilt(on(KeyEvent.KEYCODE_DPAD_RIGHT) - on(KeyEvent.KEYCODE_DPAD_LEFT), on(KeyEvent.KEYCODE_DPAD_UP) - on(KeyEvent.KEYCODE_DPAD_DOWN))
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    fun askMedia(done: () -> Unit) = ask(MediaAccess.permissions()) { done() }

    private var asked: ((Boolean) -> Unit)? = null

    /** Спрашивает разрешение. Системное окно появится на экране телефона, поверх картинки. */
    fun ask(what: Array<String>, done: (Boolean) -> Unit) {
        asked = done
        requestPermissions(what, 7)
    }

    private var picked: ((android.net.Uri?) -> Unit)? = null

    /** Системный выбор файла. Приложение видит только тот файл, который выбрали. */
    fun pickFile(done: (android.net.Uri?) -> Unit) {
        picked = done
        val i = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
        try { @Suppress("DEPRECATION") startActivityForResult(i, 8) } catch (_: android.content.ActivityNotFoundException) { picked = null; stage.toast("В телефоне нет приложения «Файлы»") }
    }

    @Deprecated("старый вызов")
    override fun onActivityResult(code: Int, result: Int, data: android.content.Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        if (code != 8) return
        val u = data?.data?.takeIf { result == RESULT_OK }
        // Чтобы книга открылась с полки и после перезапуска.
        if (u != null) try { contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: SecurityException) { Log.w("Prizma", "доступ к файлу", e) }
        val p = picked; picked = null; p?.invoke(u)
    }

    /** Примерное место: город, а не дом. Точнее небу и погоде не нужно. */
    @SuppressLint("MissingPermission")
    fun locate(done: (Double, Double) -> Unit) {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            stage.toast("Разреши место на экране телефона")
            ask(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)) { if (it) locate(done) else stage.toast("Тогда выбери город из списка") }
            return
        }
        val m = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
        val known = m.getProviders(true).mapNotNull { try { m.getLastKnownLocation(it) } catch (_: SecurityException) { null } }.maxByOrNull { it.time }
        if (known != null) { done(known.latitude, known.longitude); return }
        val p = m.getProviders(true).firstOrNull { it == android.location.LocationManager.NETWORK_PROVIDER } ?: run { stage.toast("Место неизвестно, выбери город"); return }
        stage.toast("Ищу место")
        @Suppress("DEPRECATION")
        m.requestSingleUpdate(p, { done(it.latitude, it.longitude) }, mainLooper)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code == 7) { val a = asked; asked = null; a?.invoke(r.isNotEmpty() && r.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) }
    }

    /** Снимок комнаты вместе с окнами и сценами в галерею. */
    fun photo() {
        stage.main.postDelayed({
            stage.snap = { b ->
                val ok = save(b)
                stage.sounds.play(Sounds.Id.TICK)
                stage.toast(if (ok) "Снимок в галерее" else "Не получилось сохранить снимок", 2f)
            }
        }, 500)
    }

    private fun save(b: Bitmap) = export("Prizma_${System.currentTimeMillis()}.jpg") { b.compress(Bitmap.CompressFormat.JPEG, 93, it) }

    /** Кладёт снимок в галерею телефона. */
    fun export(name: String, write: (java.io.OutputStream) -> Unit): Boolean = try {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Prizma")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        contentResolver.openOutputStream(uri)!!.use(write)
        true
    } catch (e: Exception) {
        Log.w("Prizma", "снимок", e)
        false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(STEREO)) setStereo(intent.getBooleanExtra(STEREO, false))
        debugOpen()
    }

    /** Только в отладочной сборке: проверки открывают нужное окно сами, без щипков. */
    private fun debugOpen() {
        if (!BuildConfig.DEBUG) return
        intent.getStringExtra("do")?.let { cmd -> desk.whenReady { Debug.run(desk, cmd) } }
    }

    companion object { const val STEREO = "stereo" }
}

object MediaAccess {
    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}
