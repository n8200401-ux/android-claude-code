package dev.prizma.mr

import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.prizma.core.Dwell
import dev.prizma.core.EyeFov
import dev.prizma.core.Hand
import dev.prizma.core.HandCut
import dev.prizma.core.HandTracker
import dev.prizma.core.Interaction
import dev.prizma.core.Layout
import dev.prizma.core.LensModel
import dev.prizma.core.Panel
import dev.prizma.core.PointerInput
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Region
import dev.prizma.core.Screen
import dev.prizma.core.UiEvent
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.core.toRad
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.HandMask
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.RoomMesh
import dev.prizma.mr.gl.Target
import dev.prizma.mr.scene.Scene
import dev.prizma.mr.scene.Tick
import dev.prizma.mr.track.CameraFrame
import dev.prizma.mr.track.HandSource
import dev.prizma.mr.track.ImuSource
import dev.prizma.mr.track.Tracker
import dev.prizma.mr.ui.AppWindow
import dev.prizma.mr.ui.Desk
import dev.prizma.scene.ScenePointer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp

/** Главный цикл: камера, руки, окна, сцены и картинка на два глаза. */
class Stage(val activity: MrActivity, val prefs: Prefs) : GLSurfaceView.Renderer {
    val main = Handler(Looper.getMainLooper())
    val sounds = Sounds(prefs)
    val ambience = Ambience(prefs)
    lateinit var desk: Desk

    @Volatile var tracker: Tracker? = null
    @Volatile var imu: ImuSource? = null
    @Volatile var hands: HandSource? = null

    /** Последнее положение головы: главный поток ставит по нему новые окна. */
    @Volatile var head = Pose(Quat.IDENTITY, Vec3.ZERO); private set
    @Volatile var fps = 0f; private set

    /** Новых кадров с камеры в секунду. */
    @Volatile var cameraFps = 0f; private set
    private var cameraAt = 0L
    private var cameraFrames = 0
    private var cameraSince = 0L

    /** Частота экрана и его длинная сторона в миллиметрах. */
    @Volatile var refresh = 60f
    val screenMm get() = if (ppmX > 0f && ppmY > 0f) maxOf(width / ppmX, height / ppmY) else 0f

    /** Телефон горячий: пора рисовать проще. */
    @Volatile var hot = false
    val governor = dev.prizma.core.Governor()
    val handCount get() = handTracker.hands.size

    /** Сколько видно от середины взгляда вбок и вниз: тангенсы углов. По ним новые окна встают целиком на экран. */
    @Volatile var viewX = 0.7f; private set
    @Volatile var viewY = 0.4f; private set
    @Volatile var handsSeen = false; private set

    /** Панорама вместо комнаты. */
    class Panorama(val source: dev.prizma.mr.ui.FrameSource, val view: (Int) -> FloatArray, val span: Float, var yaw: Float)
    @Volatile var panorama: Panorama? = null

    private val tasks = ConcurrentLinkedQueue<() -> Unit>()

    /** Выполнить в потоке рендера. */
    fun gl(block: () -> Unit) { tasks += block }
    fun ui(block: () -> Unit) { main.post(block) }

    // Всё ниже принадлежит потоку рендера.
    private lateinit var painter: Painter
    private lateinit var room: RoomMesh
    private lateinit var mask: HandMask
    private lateinit var copyLens: Mesh
    val paint get() = painter
    private val interaction = Interaction()
    internal val handTracker = HandTracker()
    val scenes = ArrayList<Scene>()
    private var width = 1
    private var height = 1
    private var rotation = 1
    private var ppmX = 16f
    private var ppmY = 16f
    private var eyes = arrayOfNulls<Target>(2)
    private var lensMeshes = arrayOfNulls<Mesh>(2)
    private var lens: LensModel? = null
    private var builtFor = ""
    private var last = 0L
    private var align: Quat? = null
    private var placed = false
    private var levelFrame = Pose.IDENTITY
    private var light = 1f
    private var dim = 0f

    private class Glide {
        var ray = Ray(Vec3.ZERO, Vec3.FORWARD)
        var palm = Vec3.ZERO
        var tip = Vec3.ZERO
        var pinch = Vec3.ZERO
        var on = false
        var menuSince = 0L
        var menuFired = false
    }
    private val glides = arrayOf(Glide(), Glide())
    private var handsAt = -10_000_000_000L
    private val dwell = Dwell()
    private var dwellPress = false
    private var lastTarget = false
    private val aims = HashMap<Int, Vec3>()

    fun <T : Scene> scene(c: Class<T>): T? = scenes.firstOrNull { c.isInstance(it) }?.let(c::cast)

    fun setGeometry(w: Int, h: Int, rot: Int, pxPerMmX: Float, pxPerMmY: Float) = gl {
        width = w; height = h; rotation = rot; ppmX = pxPerMmX; ppmY = pxPerMmY
        builtFor = ""
        tracker?.setDisplay(rot, w, h)
    }

    // Касания. Приходят из главного потока.
    class Touch(val id: Int, val x: Float, val y: Float)
    @Volatile private var touches: List<Touch> = emptyList()
    private val lifted = ConcurrentLinkedQueue<Touch>()
    private val seenTouches = HashSet<Int>()

    /** Кнопка: громкость, пульт, рычаг коробки. */
    @Volatile var button = false

    fun setTouches(list: List<Touch>) {
        for (t in touches) if (list.none { it.id == t.id }) lifted += t
        touches = list
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (::painter.isInitialized) {
            // Система отобрала видеопамять. Проще и надёжнее начать заново, чем чинить каждую текстуру.
            Log.w("Prizma", "контекст OpenGL потерян")
            ui { activity.recreate() }
            return
        }
        Gl.init()
        painter = Painter()
        room = RoomMesh()
        mask = HandMask()
        copyLens = Mesh(
            floatArrayOf(-1f, -1f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, -1f, 1f, 0f, 1f, 0f, 1f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, 1f, 0f, 1f, 0f, 1f, 0f, 1f, 1f),
            intArrayOf(2, 2, 2, 2, 1), shortArrayOf(0, 1, 2, 0, 2, 3),
        )
        Gl.check("подготовка")
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        builtFor = ""
        ui { activity.reportGeometry() }
    }

    override fun onDrawFrame(gl: GL10?) {
        try {
            val t0 = System.nanoTime()
            frame()
            if (BuildConfig.DEBUG && ++frames % 20 == 0) Log.i("Prizma", "кадр $frames: ${(System.nanoTime() - t0) / 1_000_000} мс, ${"%.1f".format(fps)} к/с")
        } catch (e: Exception) {
            // Один плохой кадр не повод закрывать приложение посреди игры.
            Log.e("Prizma", "кадр", e)
            if (++failures > 300) throw e
        }
    }

    private var failures = 0
    private var frames = 0

    private fun frame() {
        while (true) (tasks.poll() ?: break).invoke()
        val now = SystemClock.elapsedRealtimeNanos()
        val real = if (last == 0L) 0.016f else ((now - last) * 1e-9f).coerceAtLeast(0.001f)
        val dt = real.coerceAtMost(0.1f)
        last = now
        fps = if (fps == 0f) 1 / real else lerp(fps, 1 / real, 0.05f)
        painter.time += dt

        val t = tracker
        if (t != null && t.textureId == 0) { t.createGl(); t.setDisplay(rotation, width, height) }
        val raw = t?.update()
        if (t == null || raw == null) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glViewport(0, 0, width, height)
            glClearColor(0f, 0f, 0f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
            return
        }
        if (raw.timeNs != cameraAt) { cameraAt = raw.timeNs; cameraFrames++ }
        if (now - cameraSince > 1_000_000_000L) { cameraFps = cameraFrames * 1e9f / (now - cameraSince); cameraFrames = 0; cameraSince = now }
        if (prefs.smooth && painter.time > 6f) governor.step(fps, minOf(refresh, 60f), hot, dt)
        val f = hold(raw)
        val stereo = prefs.stereo
        val turn = (t.sensorOrientation - rotation * 90).toFloat().toRad()
        val roll = Quat.axisAngle(Vec3(0f, 0f, 1f), turn)
        painter.roll = turn
        painter.look = prefs.look
        val lamp = desk.windows.any { it is dev.prizma.mr.ui.LoupeWindow && it.torch }
        if (lamp != lampOn) { lampOn = lamp; t.torch(lamp) }
        compass(f, dt)
        val moved = if (stereo && prefs.steady) imu?.history?.delta(f.timeNs, now + PREDICT_NS) ?: Quat.IDENTITY else Quat.IDENTITY
        val now6 = Pose((f.pose.rot * moved * roll).normalized(), f.pose.pos)
        head = now6
        eyeFov(0, f, stereo).let { viewX = minOf(-it.left, it.right); viewY = minOf(-it.bottom, it.top, if (stereo) f.k.cy / f.k.fy else 9f) }
        if (!placed && f.tracking) { placed = true; levelFrame = Layout.level(now6); ui { desk.started() } }

        trackHands(t, f, now)
        val inputs = ArrayList<PointerInput>()
        val sceneInputs = pointers(inputs, now6, f, stereo, now, dt)

        val windows = desk.windows
        for (w in windows) w.docked?.let { d -> if (d.to.panel.visible) w.panel.place(d.offset(d.to.panel, w.panel)) }
        val panels = windows.map { it.panel }
        val events = interaction.step(now6, inputs, panels, now)
        dispatch(events)

        aims.clear()
        val tick = Tick(now6, sceneInputs.map { ScenePointer(it.id, it.ray, it.press, it.pinch, it.tip, interaction.cursor(it.id) != null || interaction.busy(it.id)) }, handTracker.hands, t.surfaces, dt, now, HashSet(), aims)
        view = f
        for (s in scenes.toList()) s.update(tick)
        for (s in scenes) s.guide.step(now6, s.focus, viewX, viewY, dt)
        stickScroll(dt)
        lastTarget = interaction.cursor(GAZE)?.let { it.region == Region.CONTENT || it.region == Region.CLOSE } ?: (GAZE in aims)

        light = lerp(light, t.light, 0.1f)
        painter.ambient = if (prefs.scene == "room") light else 1f
        render(t, f, now6, stereo, dt, inputs)
        failures = 0
    }

    /** Пока ARCore теряет комнату, поворот головы продолжает держать гироскоп, и окна не улетают. */
    private fun hold(f: CameraFrame): CameraFrame {
        val history = imu?.history ?: return f
        val q = history.at(f.timeNs) ?: return f
        if (f.tracking) { align = (f.pose.rot * q.inverse()).normalized(); return f }
        val a = align ?: return if (tracker?.sixDof == true) CameraFrame(Pose(q, f.pose.pos), f.timeNs, f.k, f.texU, f.texV, false) else f
        return CameraFrame(Pose((a * q).normalized(), f.pose.pos), f.timeNs, f.k, f.texU, f.texV, false)
    }

    private fun trackHands(t: Tracker, f: CameraFrame, now: Long) {
        val e = hands
        handTracker.rayPitch = prefs.rayPitch.toRad()
        handTracker.pinchEase = prefs.pinchEase
        if (e != null && prefs.hands && !e.failed) {
            if (e.idle) t.grabImage()?.let { (img, fr) -> e.submit(img, fr); scan(img, fr, now) }
            e.poll()?.let { r ->
                handTracker.update(r.hands, r.frame.pose, r.frame.k, r.frame.timeNs)
                if (r.hands.isNotEmpty()) handsAt = now
            }
        }
        // Рук никто не ищет: кадр берётся только для сканера.
        else if (now - scanned > SCAN_NS && scenes.any { it is dev.prizma.mr.scene.FrameTaker && it.idle }) t.grabImage()?.let { (img, fr) -> scan(img, fr, now) }
        handTracker.expire(f.timeNs)
        handsSeen = now - handsAt < 1_000_000_000L
        for (h in handTracker.hands) {
            val c = cuts[h.side.ordinal]
            if (!h.active) { cuts[h.side.ordinal] = null; painter.handZ[h.side.ordinal] = 0f; continue }
            // Рука распознана на прошлом кадре, а рисуется новый: подвигаем точки по их скорости.
            val ahead = ((f.timeNs - h.seenAt) * 1e-9f).coerceIn(0f, 0.08f)
            val px = FloatArray(h.px.size) { h.px[it] + h.pxSpeed[it] * ahead }
            val z = if (c == null) h.depth else lerp(c.depth, h.depth, 0.35f)
            cuts[h.side.ordinal] = HandCut(px, z)
            painter.handZ[h.side.ordinal] = z
        }
    }

    private var scanned = 0L

    private fun scan(img: dev.prizma.core.YuvFrame, f: CameraFrame, now: Long) {
        if (now - scanned < SCAN_NS) return
        for (s in scenes) if (s is dev.prizma.mr.scene.FrameTaker && s.idle) { s.take(img, f); scanned = now }
    }

    private val cuts = arrayOfNulls<HandCut>(2)
    private var lampOn = false

    /** Где север. Считается, только пока он кому-то нужен. */
    val north = dev.prizma.sky.North()
    private fun compass(f: CameraFrame, dt: Float) {
        val i = imu ?: return
        i.wantCompass = scenes.any { it.wantsNorth }
        i.compass?.let { north.add(it, f.pose.rot, dt) }
    }

    private class Raw(val id: Int, val ray: Ray, val press: Boolean, val pinch: Vec3? = null, val tip: Vec3? = null)

    private fun pointers(inputs: MutableList<PointerInput>, head: Pose, f: CameraFrame, stereo: Boolean, now: Long, dt: Float): List<Raw> {
        val out = ArrayList<Raw>()
        val a = 1 - exp(-dt * 32f)
        for (h in handTracker.hands) {
            val g = glides[h.side.ordinal]
            if (!h.active) { g.on = false; g.menuSince = 0; continue }
            if (!g.on) { g.on = true; g.ray = h.ray; g.palm = h.palm; g.tip = h.indexTip; g.pinch = h.pinchPoint }
            // Руки распознаются 15–30 раз в секунду, экран обновляется 60–120: движение между ними сглаживается.
            g.ray = Ray(lerp(g.ray.origin, h.ray.origin, a), lerp(g.ray.dir, h.ray.dir, a).normalized())
            g.palm = lerp(g.palm, h.palm, a); g.tip = lerp(g.tip, h.indexTip, a); g.pinch = lerp(g.pinch, h.pinchPoint, a)
            if (menuGesture(h, g, now)) continue
            val id = h.side.ordinal
            inputs += PointerInput(id, g.ray, h.pinching, h.pinchStrength, h.fist, g.palm, g.tip)
            out += Raw(id, g.ray, h.pinching, g.pinch, g.tip)
        }
        if (stereo) {
            if (!handsSeen || button) {
                val ray = Ray(head.pos, head.forward)
                dwellPress = prefs.dwell && dwell.step(ray, lastTarget, now)
                val press = button || dwellPress
                inputs += PointerInput(GAZE, ray, press)
                out += Raw(GAZE, ray, press)
            }
        } else {
            val list = touches
            val fov = eyeFov(0, f, false)
            fun ray(t: Touch): Ray {
                val x = lerp(fov.left, fov.right, t.x / width)
                val y = lerp(fov.top, fov.bottom, t.y / height)
                return Ray(head.pos, head.rotate(Vec3(x, y, -1f)).normalized())
            }
            // Два пальца на одном окне: сдвиг и масштаб, как на картинке в галерее.
            val two = list.size >= 2 && scenes.none { it.twoTouches }
            for (t in list) {
                val r = ray(t)
                if (two) inputs += PointerInput(TOUCH2 + t.id, r, false, 0f, true, r.at(1f)) else {
                    inputs += PointerInput(TOUCH + t.id, r, true)
                    out += Raw(TOUCH + t.id, r, true)
                }
                seenTouches += t.id
            }
            while (true) {
                val t = lifted.poll() ?: break
                if (t.id !in seenTouches) { inputs += PointerInput(TOUCH + t.id, ray(t), true); out += Raw(TOUCH + t.id, ray(t), true); lifted += t; seenTouches += t.id; break }
                seenTouches -= t.id
                if (!two) { inputs += PointerInput(TOUCH + t.id, ray(t), false); out += Raw(TOUCH + t.id, ray(t), false) }
            }
        }
        return out
    }

    /** Ладонь к лицу и щипок: главное меню. Такая рука ничего другого не нажимает. */
    private fun menuGesture(h: Hand, g: Glide, now: Long): Boolean {
        if (!h.palmToFace || interaction.busy(h.side.ordinal)) { g.menuSince = 0; g.menuFired = false; return false }
        if (!h.pinching) { g.menuSince = 0; g.menuFired = false; return true }
        if (g.menuSince == 0L) g.menuSince = now
        if (!g.menuFired && now - g.menuSince > 450_000_000L) { g.menuFired = true; ui { desk.toggleHome() } }
        return true
    }

    private fun dispatch(events: List<UiEvent>) {
        if (events.isEmpty()) return
        for (e in events) if (e is UiEvent.Down) sounds.play(Sounds.Id.TICK, 0.5f)
        ui { desk.handle(events) }
    }

    /** Уже нельзя трогать окно: рендер забывает о нём и освобождает картинку. */
    fun forget(w: AppWindow, source: dev.prizma.mr.ui.FrameSource?) = gl {
        interaction.forget(w.panel)
        if (panorama?.source === source) panorama = null
        source?.release()
    }

    fun recenter() = gl {
        val p = desk.windows.filter { it.docked == null }.map { it.panel }
        levelFrame = Layout.recenter(levelFrame, head, p)
        val t = tilt
        if (!prefs.stereo || t != 0f || lying) Layout.center(head, p, t)
        lying = prefs.stereo && t != 0f
        panorama?.let { it.yaw = 0f; it.yaw = -yawOf(head) }
        for (s in scenes) { s.recenter(head); s.guide.reset() }
    }

    /**
     * Наклон телефона в руке. В очках ноль: там окна висят на уровне глаз. Но если человек лежит и смотрит
     * в потолок, окна уходят туда же: кино можно смотреть лёжа.
     */
    val tilt get() = Layout.tilt(head).let { if (prefs.stereo && kotlin.math.abs(it) < LYING) 0f else it }
    private var lying = false

    fun yawOf(p: Pose): Float { val d = Layout.level(p).forward; return kotlin.math.atan2(d.x, -d.z) }

    // ---------- Картинка ----------

    /** Обзор глаза. Без очков экран это окно в комнату: кадр камеры заполняет его целиком. */
    private fun eyeFov(eye: Int, f: CameraFrame, stereo: Boolean): EyeFov {
        if (stereo) {
            val v = lens?.fov(eye) ?: return EyeFov(-1f, 1f, -1f, 1f)
            val z = 1f / prefs.zoom.coerceIn(0.7f, 2f)
            return EyeFov(v.left * z, v.right * z, v.bottom * z, v.top * z)
        }
        // Видимая часть кадра распознавания: видео на экране бывает обрезано сверху и снизу.
        fun range(a: Float, b: Float): Pair<Float, Float> { val p = (0f - b) / a; val q = (1f - b) / a; return maxOf(0f, minOf(p, q)) to minOf(1f, maxOf(p, q)) }
        val (u0, u1) = if (kotlin.math.abs(f.texU[0]) > 0.1f) range(f.texU[0], f.texU[2]) else 0f to 1f
        val (v0, v1) = if (kotlin.math.abs(f.texV[1]) > 0.1f) range(f.texV[1], f.texV[2]) else 0f to 1f
        val hx = minOf(f.k.cx - u0 * f.k.width, u1 * f.k.width - f.k.cx) / f.k.fx
        val hy = minOf(f.k.cy - v0 * f.k.height, v1 * f.k.height - f.k.cy) / f.k.fy
        val side = ((tracker?.sensorOrientation ?: 90) - rotation * 90) % 180 != 0
        val ax = if (side) hy else hx
        val ay = if (side) hx else hy
        val aspect = width.toFloat() / height
        val ty = minOf(ay, ax / aspect)
        return EyeFov(-ty * aspect, ty * aspect, -ty, ty)
    }

    private fun build(stereo: Boolean) {
        val ease = if (prefs.smooth) governor.scale else 1f
        val key = "$stereo/$width/$height/${prefs.revision}/$ease"
        if (key == builtFor) return
        builtFor = key
        val q = (prefs.quality * ease).coerceIn(0.4f, 1.4f)
        val size = if (stereo) {
            val m = LensModel(prefs.viewer, Screen(width, height, ppmX, ppmY), prefs.vertical)
            lens = m
            for (e in 0..1) {
                val v = m.mesh(e)
                val idx = grid(40, 40)
                val old = lensMeshes[e]
                if (old == null) lensMeshes[e] = Mesh(v, intArrayOf(2, 2, 2, 2, 1), idx) else old.update(v, idx)
            }
            m.eyeTextureSize(q, 1800)
        } else {
            val k = minOf(1f, 1920f * q / maxOf(width, height))
            (width * k).toInt().coerceAtLeast(2) to (height * k).toInt().coerceAtLeast(2)
        }
        for (e in 0..1) {
            val old = eyes[e]
            if (e == 1 && !stereo) { old?.delete(); eyes[1] = null; continue }
            if (old != null && old.width == size.first && old.height == size.second) continue
            old?.delete()
            eyes[e] = Target(size.first, size.second, depth = true, samples = if (q >= 0.8f) 4 else if (q >= 0.6f) 2 else 0)
        }
        Gl.check("буферы")
    }

    private fun grid(cols: Int, rows: Int): ShortArray {
        val out = ShortArray(cols * rows * 6)
        var n = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c
            for (i in intArrayOf(a, a + 1, a + cols + 1, a + 1, a + cols + 2, a + cols + 1)) out[n++] = i.toShort()
        }
        return out
    }

    private fun render(t: Tracker, f: CameraFrame, head: Pose, stereo: Boolean, dt: Float, inputs: List<PointerInput>) {
        build(stereo)
        val windows = desk.windows.filter { it.panel.visible }
        val textures = windows.associateWith { it.source?.latch(painter) ?: 0 }
        val sky = panorama?.takeIf { it.source.latch(painter) != 0 }

        mask.draw(cuts, f.k)
        painter.mask = mask.texture
        painter.camera(f)
        val mesh = if (stereo) room.shaped(f.pose, f.k, t.surfaces, t.depth, cuts.filterNotNull(), dt) else room.flat(f.k)
        val virtual = sky != null || prefs.scene == "space" || scenes.any { it.away }
        val shade = scenes.minOfOrNull { it.dim } ?: 1f
        dim = lerp(dim, minOf(shade, when (prefs.scene) { "dim" -> 0.35f; "cinema" -> 0.06f; else -> 1f }), (dt * 4).coerceAtMost(1f))
        painter.handsCut = !virtual

        shot?.let { shot = null; roomShot(t, f, mesh, head, it) }
        for (i in 0..(if (stereo) 1 else 0)) {
            val shift = if (stereo) prefs.ipd / 1000f * (i - 0.5f) else 0f
            val eye = Eye(i, Pose(head.rot, head.pos + head.right * shift), eyeFov(i, f, stereo), eyes[i]!!.height)
            val target = eyes[i]!!
            target.bind()
            glClearColor(0f, 0f, 0f, 1f)
            glDepthMask(true)
            glStencilMask(255)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_STENCIL_BUFFER_BIT)
            glEnable(GL_DEPTH_TEST)
            glDepthFunc(GL_LEQUAL)
            painter.begin(eye)
            when {
                sky != null -> painter.panorama(sky.source.latch(painter), sky.view(i), sky.span, sky.yaw)
                prefs.scene == "space" -> painter.space(scenes.any { it is dev.prizma.mr.scene.StarScene })
                else -> painter.room(mesh, t.textureId, dim, 1f)
            }
            if (sky == null) for (s in scenes) s.backdrop(painter, eye) { painter.room(mesh, t.textureId, dim, 1f) }
            painter.blend(false)
            for (s in scenes) s.draw(painter, eye)
            painter.blend(true)
            drawWindows(windows, textures, eye)
            drawPointers(inputs, eye, stereo)
            drawGuide(eye)
            drawToast(eye, dt)
            if (virtual) painter.handsOnTop(mesh, t.textureId)
            painter.blend(false)
            target.finish()
            if (i == 0) snapshot(target)
        }

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        glClearColor(0f, 0f, 0f, 1f)
        glClear(GL_COLOR_BUFFER_BIT)
        if (stereo) for (i in 0..1) painter.lens(eyes[i]!!.texture, lensMeshes[i]!!) else painter.lens(eyes[0]!!.texture, copyLens)
        if (BuildConfig.DEBUG) Gl.check("кадр")
    }

    private fun drawWindows(windows: List<AppWindow>, textures: Map<AppWindow, Int>, eye: Eye) {
        val looked = (0..2).mapNotNull { interaction.cursor(it)?.panel }
        for (w in windows.sortedWith(compareBy<AppWindow> { it.panel.top }.thenByDescending { distance(it.panel.pose.pos, eye.pose.pos) })) {
            val p = w.panel
            // Меню видно всегда: ни ёлка, ни портал его не загородят.
            if (p.top) glDisable(GL_DEPTH_TEST) else glEnable(GL_DEPTH_TEST)
            val tex = textures[w] ?: 0
            if (tex == 0) continue
            val soft = 0.10f * p.width.coerceAtMost(1.4f)
            painter.shape(Painter.SOFT, Pose(p.pose.rot, p.pose.transform(Vec3(0f, -0.012f, -0.02f))), p.width + soft * 1.6f, p.height + soft * 1.6f, 0x60000000, soft)
            painter.panel(p.pose, p.width, p.height, tex, w.radius * p.width, 1f, w.view(eye), if (p.held) 1f else 0f)
            handles(p, p in looked || p.held)
        }
        glEnable(GL_DEPTH_TEST)
    }

    private fun handles(p: Panel, near: Boolean) {
        val s = p.handleScale
        fun at(x: Float, y: Float, turn: Float = 0f) = Pose(if (turn == 0f) p.pose.rot else p.pose.rot * Quat.axisAngle(Vec3(0f, 0f, 1f), turn), p.pose.transform(Vec3(x, y, 0.002f)))
        val glow = { r: Region -> if (p.hover == r) 1f else if (near) 0.75f else 0.4f }
        if (p.movable) painter.shape(Painter.BAR, at(0f, p.barY), p.barHalfWidth * 2, 0.014f * s, if (p.hover == Region.BAR) AMBER else WHITE, 0f, glow(Region.BAR))
        if (p.closable) painter.shape(Painter.CLOSE, at(p.closeX, p.barY), 0.045f * s, 0.045f * s, if (p.hover == Region.CLOSE) RED else 0xFF3A4266.toInt(), 0f, glow(Region.CLOSE))
        if (p.resizable) for ((r, turn) in CORNERS) {
            val hot = p.hover == r
            if (!hot && !near) continue
            val size = 0.07f * s
            painter.shape(Painter.CORNER, at(r.sx * (p.width / 2 - size * 0.32f + 0.014f * s), r.sy * (p.height / 2 - size * 0.32f + 0.014f * s), turn), size, size, if (hot) AMBER else WHITE, 0f, if (hot) 1f else 0.45f)
        }
    }

    private fun drawPointers(inputs: List<PointerInput>, eye: Eye, stereo: Boolean) {
        glDisable(GL_DEPTH_TEST)
        for (i in inputs) {
            if (i.id > GAZE) continue
            val c = interaction.cursor(i.id)
            val at = c?.world ?: aims[i.id]
            val hand = i.id < GAZE
            if (hand && c?.near != true) {
                val from = i.ray.at(0.04f)
                val to = at ?: i.ray.at(0.7f)
                painter.beam(from, to, 0.006f, if (i.press) AMBER else WHITE, if (at != null) 0.75f else 0.28f)
            }
            if (at == null && !(i.id == GAZE && stereo)) continue
            if (interaction.busy(i.id) && c == null) continue
            val p = at ?: i.ray.at(1.6f)
            val d = distance(p, eye.pose.pos)
            val rot = if (c != null && c.region == Region.CONTENT) c.panel.pose.rot else Quat.facing(eye.pose.pos - p)
            val size = 0.024f * d * (1f - 0.35f * maxOf(i.strength, if (i.press) 1f else 0f))
            painter.shape(Painter.CURSOR, Pose(rot, p), size, size, if (i.press) AMBER else WHITE, if (i.id == GAZE) dwell.progress else 0f, if (at == null) 0.35f else 1f)
        }
        glEnable(GL_DEPTH_TEST)
    }

    // ---------- Подсказки ----------

    private class Toast(val text: String, var left: Float) { var age = 0f }
    private var toast: Toast? = null
    private var toastPose: Pose? = null
    private var hintAge = 0f

    fun toast(text: String, seconds: Float = 3.5f) = gl { toast = Toast(text, seconds); toastPose = null }

    /** Стрелки у края экрана: вещь стоит за кадром, и пустая комната без подсказки сбивает с толку. */
    private fun drawGuide(eye: Eye) {
        val g = scenes.firstOrNull { it.guide.way != null }?.guide ?: return
        val stereo = prefs.stereo
        val a = minOf(1f, g.age * 3)
        val c = kotlin.math.cos(g.angle); val s = kotlin.math.sin(g.angle)
        // Точка на краю видимого прямоугольника в сторону вещи.
        val edge = if (stereo) 0.42f else 0.74f
        val k = minOf(viewX * edge / maxOf(kotlin.math.abs(c), 1e-3f), viewY * edge / maxOf(kotlin.math.abs(s), 1e-3f))
        val unit = minOf(viewX, viewY) * 0.15f
        glDisable(GL_DEPTH_TEST)
        for (n in 0..2) {
            val wave = 0.5f + 0.5f * (0.5f + 0.5f * kotlin.math.sin(painter.time * 5 - n * 1.1f))
            val tip = Vec3(c * (k + unit * 0.75f * (n - 1)), s * (k + unit * 0.75f * (n - 1)), -1f)
            for (side in intArrayOf(-1, 1)) {
                val t = g.angle + kotlin.math.PI.toFloat() + side * 0.75f
                val at = tip + Vec3(kotlin.math.cos(t), kotlin.math.sin(t), 0f) * (unit * 0.5f)
                painter.shape(Painter.BAR, Pose(head.rot * Quat.axisAngle(Vec3(0f, 0f, 1f), t), eye.pose.pos + head.rotate(at)), unit, unit * 0.27f, AMBER, 0f, a * wave)
            }
        }
        val say = when (g.way) {
            dev.prizma.core.Guide.Way.DOWN -> if (stereo) "Посмотри вниз" else "Наклони телефон ниже"
            dev.prizma.core.Guide.Way.UP -> if (stereo) "Посмотри выше" else "Подними телефон выше"
            dev.prizma.core.Guide.Way.LEFT -> if (stereo) "Посмотри левее" else "Поверни телефон левее"
            dev.prizma.core.Guide.Way.RIGHT -> if (stereo) "Посмотри правее" else "Поверни телефон правее"
            else -> "Обернись"
        }
        val l = painter.text(say, WHITE, 0xE0141A2E.toInt())
        val h = minOf(viewX, viewY) * 0.15f
        val w = h * l.aspect / 2
        val back = k - unit * 1.9f - (if (kotlin.math.abs(c) > 0.7f) w else h)
        painter.label(l, Pose(head.rot, eye.pose.pos + head.rotate(Vec3((c * back).coerceIn(-viewX * 0.95f + w, maxOf(viewX * 0.95f - w, -viewX * 0.95f + w)), s * back, -1f))), h, a)
        glEnable(GL_DEPTH_TEST)
    }

    private fun drawToast(eye: Eye, dt: Float) {
        val hint = tracker?.hint
        if (eye.index == 0) {
            hintAge = if (hint != null) hintAge + dt else 0f
            toast?.let { it.left -= dt; it.age += dt; if (it.left <= 0) toast = null }
        }
        val t = toast
        val text = t?.text ?: hint?.takeIf { hintAge > 1.5f } ?: run { toastPose = null; null }
        if (text != null) {
            val stereo = prefs.stereo
            val low = if (stereo) -0.24f else eye.fov.bottom * 0.62f
            val want = Pose(head.rot, head.transform(Vec3(0f, low, -1f)))
            val cur = toastPose
            val p = if (cur == null || !stereo) want else if (eye.index == 0) Pose(Quat.slerp(cur.rot, want.rot, 0.12f), lerp(cur.pos, want.pos, 0.12f)) else cur
            toastPose = p
            val a = if (t == null) 1f else minOf(1f, t.age * 6, t.left * 4)
            val lines = text.count { it == '\n' } + 1
            glDisable(GL_DEPTH_TEST)
            val l = painter.text(text, WHITE, 0xE0141A2E.toInt())
            val room = (eye.fov.right - eye.fov.left) * 0.9f
            val h = minOf(0.062f * lines * 1.05f + 0.02f, room / l.aspect)
            painter.label(l, p, h, a)
            glEnable(GL_DEPTH_TEST)
        }
        if (prefs.showFps) {
            glDisable(GL_DEPTH_TEST)
            val e = hands
            val s = "${fps.toInt()} кадр/с, руки ${e?.costMs?.toInt() ?: 0} мс"
            painter.label(painter.text(s, 0xFFBFE8D6.toInt(), 0, 30f), Pose(head.rot, head.transform(Vec3(0f, eye.fov.top * 0.55f, -1f))), 0.035f)
            glEnable(GL_DEPTH_TEST)
        }
    }

    // ---------- Снимок ----------

    @Volatile var snap: ((Bitmap) -> Unit)? = null

    private fun snapshot(t: Target) {
        val done = snap ?: return
        snap = null
        read(t, done)
    }

    /** Последний кадр камеры. Только в потоке рендера. */
    var view: CameraFrame? = null; private set

    /** Снимок одной комнаты, без окон и сцен. */
    @Volatile var shot: ((Bitmap) -> Unit)? = null

    private fun roomShot(t: Tracker, f: CameraFrame, mesh: Mesh, head: Pose, done: (Bitmap) -> Unit) {
        val v = eyeFov(0, f, false)
        // Экран телефона длинный, а картинке идёт обычная фотография четыре к трём.
        val x = minOf(v.right, v.top * 1.34f); val y = minOf(v.top, v.right * 1.34f)
        val k = 1280f / maxOf(x, y)
        picture((x * k).toInt(), (y * k).toInt(), Eye(0, head, EyeFov(-x, x, -y, y)), { it.room(mesh, t.textureId, 1f, 1f) }, done)
    }

    /** Рисует [draw] в отдельную картинку. Только в потоке рендера. */
    fun picture(w: Int, h: Int, eye: Eye, draw: (Painter) -> Unit, done: (Bitmap) -> Unit) {
        val t = Target(w, h, depth = true)
        t.bind()
        glClearColor(0f, 0f, 0f, 1f); glDepthMask(true); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_STENCIL_BUFFER_BIT)
        painter.begin(eye)
        draw(painter)
        t.finish()
        read(t, done)
        t.delete()
    }

    private fun read(t: Target, done: (Bitmap) -> Unit) {
        val w = t.width; val h = t.height
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN)
        t.read(b)
        Thread {
            // Заодно картинка переворачивается: в видеопамяти первая строка нижняя.
            val src = b.asIntBuffer(); val line = IntArray(w); val out = IntArray(w * h)
            for (y in 0 until h) {
                src.position((h - 1 - y) * w); src.get(line)
                for (x in 0 until w) { val v = line[x]; out[y * w + x] = (255 shl 24) or (v and 0xFF00) or (v and 0xFF shl 16) or (v ushr 16 and 0xFF) }
            }
            done(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888))
        }.start()
    }

    // ---------- Джойстик ----------

    /** Отклонение джойстика: вправо и вперёд, от -1 до 1. */
    @Volatile var stick = 0f to 0f; private set

    /** Пульт прислал новое положение. Если им не водят сцену, он прокручивает окно, на которое смотрят. */
    fun tilt(x: Float, y: Float) { stick = x to y }

    private fun stickScroll(dt: Float) {
        val (x, y) = stick
        if (kotlin.math.abs(y) < 0.2f && kotlin.math.abs(x) < 0.2f || scenes.any { it.wantsStick }) return
        val c = interaction.cursor(GAZE) ?: interaction.cursor(1) ?: interaction.cursor(0) ?: return
        if (c.region != Region.CONTENT) return
        val w = desk.windows.firstOrNull { it.panel === c.panel } ?: return
        val px = (c.x / c.panel.width + 0.5f) * c.panel.pxW; val py = (0.5f - c.y / c.panel.height) * c.panel.pxH
        ui { w.surface?.scroll(px, py, x * dt * 14, y * dt * 14) }
    }

    companion object {
        const val GAZE = 2
        private const val LYING = 0.75f
        private const val SCAN_NS = 150_000_000L
        const val TOUCH = 10
        const val TOUCH2 = 40
        const val WHITE = -1
        val AMBER = 0xFFFFB454.toInt()
        val RED = 0xFFFF5D5D.toInt()

        /** Сколько пройдёт от расчёта до свечения экрана. */
        private const val PREDICT_NS = 24_000_000L
        private val CORNERS = listOf(Region.CORNER_TL to 0f, Region.CORNER_BL to 1.5707964f, Region.CORNER_BR to 3.1415927f, Region.CORNER_TR to -1.5707964f)
    }
}
