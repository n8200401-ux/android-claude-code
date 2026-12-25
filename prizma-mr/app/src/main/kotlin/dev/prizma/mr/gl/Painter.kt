package dev.prizma.mr.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import dev.prizma.core.EyeFov
import dev.prizma.core.Mat4
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.mr.track.CameraFrame
import dev.prizma.scene.MeshBuilder
import dev.prizma.scene.Shape

/** Один глаз (или весь экран без очков) в текущем кадре. */
class Eye(val index: Int, val pose: Pose, val fov: EyeFov, height: Int = 1000) {
    /** Сколько точек экрана приходится на один градус в середине взгляда. */
    val pixels = height / (fov.top - fov.bottom) * 0.01745f
    val view: FloatArray = pose.inverse().toMatrix()
    val projection = Mat4.frustum(fov.left, fov.right, fov.bottom, fov.top, NEAR, FAR)
    val viewProj = Mat4.multiply(projection, view)

    companion object {
        const val NEAR = 0.04f
        const val FAR = 500f
    }
}

fun Pose.model(sx: Float = 1f, sy: Float = sx, sz: Float = sx): FloatArray {
    val m = toMatrix()
    for (i in 0..2) { m[i] *= sx; m[4 + i] *= sy; m[8 + i] *= sz }
    return m
}

fun Shape.upload() = Mesh(vertices, intArrayOf(3, 3), indices)

class Label(val texture: Int, val aspect: Float)

/** Фильтры комнаты. Номера совпадают с PASS_FS. */
object Look { val NAMES = listOf("Как есть", "Ночь", "Неон", "Комикс", "Без цвета") }

/** Стиль поверхности предмета. */
object Style {
    const val PLAIN = 0
    const val WOOD = 1
    const val PLANET = 2
    const val SUN = 3
    const val GLASS = 4
    const val BASKETBALL = 5
    const val RING = 6
    const val FISH = 7
    const val BLOCK = 8
    const val TINT = 9
    const val FUR = 10
}

/** Рисует всё виртуальное. Живёт в потоке рендера. */
class Painter {
    // Редкие шейдеры собираются при первой надобности: приложение открывается быстрее, а отказ одного не мешает остальным.
    private val pass = Program("камера", Shaders.PASS_VS, Shaders.PASS_FS)
    private val handsOnly = Program("руки", Shaders.PASS_VS, Shaders.HANDS_ONLY_FS)
    private val panel = Program("окно", Shaders.WORLD_VS, Shaders.PANEL_FS)
    private val label = Program("подпись", Shaders.WORLD_VS, Shaders.LABEL_FS)
    private val shape = Program("фигура", Shaders.WORLD_VS, Shaders.SHAPE_FS)
    private val lit = Program("предмет", Shaders.LIT_VS, Shaders.LIT_FS)
    private val board by lazy(LazyThreadSafetyMode.NONE) { Program("доска", Shaders.WORLD_VS, Shaders.BOARD_FS) }
    private val stars by lazy(LazyThreadSafetyMode.NONE) { Program("звёзды", Shaders.SKY_VS, Shaders.STARS_FS) }
    private val panorama by lazy(LazyThreadSafetyMode.NONE) { Program("панорама", Shaders.SKY_VS, Shaders.PANORAMA_FS) }
    private val copy = Program("копия", Shaders.COPY_VS, Shaders.COPY_EXT_FS)
    private val loupe by lazy(LazyThreadSafetyMode.NONE) { Program("лупа", Shaders.LOUPE_VS, Shaders.LOUPE_FS) }
    private val dome by lazy(LazyThreadSafetyMode.NONE) { Program("купол", Shaders.DOME_VS, Shaders.DOME_FS) }
    private val dots by lazy(LazyThreadSafetyMode.NONE) { Program("точки", Shaders.DOTS_VS, Shaders.DOTS_FS) }
    private val hole by lazy(LazyThreadSafetyMode.NONE) { Program("проём", Shaders.WORLD_VS, Shaders.HOLE_FS) }
    private val world by lazy(LazyThreadSafetyMode.NONE) { Program("мир", Shaders.SKY_VS, Shaders.WORLD_FS) }
    private val picture by lazy(LazyThreadSafetyMode.NONE) { Program("деталь", Shaders.LIT_VS, Shaders.PICTURE_FS) }
    private val stitch by lazy(LazyThreadSafetyMode.NONE) { Program("сшивка", Shaders.FLAT_VS, Shaders.STITCH_FS) }
    private val marks by lazy(LazyThreadSafetyMode.NONE) { Program("снятое", Shaders.FLAT_VS, Shaders.MARKS_FS) }
    private val seal by lazy(LazyThreadSafetyMode.NONE) { Program("заливка", Shaders.FLAT_VS, Shaders.SEAL_FS) }
    private val lens = Program("линза", Shaders.LENS_VS, Shaders.LENS_FS)

    private val quad = Mesh(floatArrayOf(-.5f, -.5f, 0f, 0f, 1f, .5f, -.5f, 0f, 1f, 1f, .5f, .5f, 0f, 1f, 0f, -.5f, .5f, 0f, 0f, 0f), intArrayOf(3, 2), shortArrayOf(0, 1, 2, 0, 2, 3))
    private val full = Mesh(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f), intArrayOf(2), null, GL_TRIANGLE_STRIP)
    val sphere = MeshBuilder().ball(Vec3.ZERO, 1f, 40, 24).build().upload()
    val box = MeshBuilder().box(Vec3(-.5f, -.5f, -.5f), Vec3(.5f, .5f, .5f)).build().upload()
    val disc = MeshBuilder().apply { quad(Vec3(-2.4f, 0f, 2.4f), Vec3(2.4f, 0f, 2.4f), Vec3(2.4f, 0f, -2.4f), Vec3(-2.4f, 0f, -2.4f)) }.build().upload()

    val light = Vec3(0.38f, 0.88f, 0.28f).normalized()
    var ambient = 1f
    /** Дымка вдали: цвет и густота на метр. */
    var haze = CLEAR
    var thick = 0f
    var time = 0f

    /** Фильтр комнаты, номер из [Look]. */
    var look = 0

    /** На сколько картинка камеры повёрнута относительно взгляда. */
    var roll = 0f
    private lateinit var eye: Eye

    private val k4 = FloatArray(4)
    private var camFromWorld = FloatArray(16)
    private var worldFromCam = FloatArray(16)
    private var camInverse = Pose.IDENTITY
    private var frame: CameraFrame? = null
    var mask = 0
    val handZ = FloatArray(2)

    /** В нарисованной сцене руку показывает отдельный проход поверх всего. */
    var handsCut = true

    fun camera(f: CameraFrame) {
        frame = f
        camInverse = f.pose.inverse()
        camFromWorld = camInverse.toMatrix()
        worldFromCam = f.pose.toMatrix()
        k4[0] = f.k.fx / f.k.width; k4[1] = f.k.fy / f.k.height; k4[2] = f.k.cx / f.k.width; k4[3] = f.k.cy / f.k.height
    }

    fun begin(e: Eye) { eye = e }

    private fun common(p: Program, bias: Float = 0f) {
        p.use().matrix("uViewProj", eye.viewProj)
        p.matrix("uCamFromWorld", camFromWorld)
        p.set("uEyeCam", camInverse.transform(eye.pose.pos))
        p.set("uK", k4[0], k4[1], k4[2], k4[3])
        if (handsCut) p.set("uHandZ", handZ[0], handZ[1]) else p.set("uHandZ", 0f, 0f)
        p.set("uHandBias", bias)
        p.texture("uMask", 1, mask)
    }

    private fun cameraUniforms(p: Program, texture: Int) {
        val f = frame!!
        p.use().matrix("uViewProj", eye.viewProj)
        p.matrix("uCam", worldFromCam)
        p.set("uK", k4[0], k4[1], k4[2], k4[3])
        p.set("uTexU", f.texU[0], f.texU[1], f.texU[2])
        p.set("uTexV", f.texV[0], f.texV[1], f.texV[2])
        p.texture("uTex", 0, texture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        p.texture("uMask", 1, mask)
    }

    fun room(mesh: Mesh, texture: Int, dim: Float, fade: Float) {
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        cameraUniforms(pass, texture)
        pass.set("uDim", dim)
        pass.set("uEdge", fade)
        pass.set("uLook", look)
        pass.set("uTexel", 1f / 1280f, 1f / 720f)
        pass.set("uMaskOn", if (handZ[0] > 0 || handZ[1] > 0) 1f else 0f)
        mesh.draw()
        glEnable(GL_DEPTH_TEST)
    }

    fun handsOnTop(mesh: Mesh, texture: Int) {
        if (handZ[0] <= 0 && handZ[1] <= 0) return
        glDisable(GL_DEPTH_TEST)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        cameraUniforms(handsOnly, texture)
        mesh.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Увеличенная середина кадра в отдельную картинку. */
    fun loupe(to: Target, texture: Int, zoom: Float, mode: Int, gain: Float) {
        val f = frame ?: return
        to.bind()
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        loupe.use().set("uK", k4[0], k4[1], k4[2], k4[3])
        loupe.set("uTexU", f.texU[0], f.texU[1], f.texU[2])
        loupe.set("uTexV", f.texV[0], f.texV[1], f.texV[2])
        loupe.set("uRoll", kotlin.math.cos(roll), kotlin.math.sin(roll))
        val h = 0.34f / zoom
        loupe.set("uHalf", h * to.width / to.height, h)
        loupe.set("uMode", mode)
        loupe.set("uGain", gain)
        loupe.texture("uTex", 0, texture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        full.draw()
        to.refreshMips()
        glEnable(GL_DEPTH_TEST)
    }

    /** Точки и линии небесной сферы. [turn]: девять чисел по столбцам. */
    fun dome(mesh: Mesh, turn: FloatArray, points: Boolean, alpha: Float) {
        glDisable(GL_DEPTH_TEST)
        common(dome, 0.1f)
        dome.matrix3("uTurn", turn)
        dome.set("uEyePos", eye.pose.pos)
        dome.set("uPixel", eye.pixels)
        dome.set("uTime", time)
        dome.set("uRound", if (points) 1f else 0f)
        dome.set("uAlpha", alpha)
        mesh.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Пачка точек [mesh]: место, цвет с прозрачностью, размер в метрах. [glow]: светятся, а не закрывают. */
    fun dots(mesh: Mesh, glow: Boolean) {
        common(dots, 0.05f)
        dots.set("uPixel", eye.pixels / 0.01745f)
        dots.set("uGlow", if (glow) 1f else 0f)
        mesh.draw()
    }

    private fun sky(p: Program) {
        val f = eye.fov
        p.use().set("uFov", f.left, f.right, f.bottom, f.top)
        p.matrix("uRot", Pose(eye.pose.rot, Vec3.ZERO).toMatrix())
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
    }

    /** [real]: звёзды нарисует карта неба, выдуманные не нужны. */
    fun space(real: Boolean = false) {
        sky(stars)
        stars.set("uLayers", if (real) 0 else 2)
        stars.set("uTime", time)
        full.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Нарисованный мир во весь экран или внутри [through]. [from]: глаз относительно земли этого мира. */
    fun world(kind: Int, from: Vec3, turn: Quat) {
        sky(world)
        world.matrix("uRot", Pose((turn * eye.pose.rot).normalized(), Vec3.ZERO).toMatrix())
        world.set("uKind", kind)
        world.set("uTime", time)
        world.set("uFrom", from)
        full.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Всё, что рисует [block], видно только сквозь проём [mesh]. */
    fun through(mesh: Mesh, model: FloatArray, block: () -> Unit) {
        glEnable(GL_STENCIL_TEST)
        glStencilFunc(GL_ALWAYS, 1, 255)
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE)
        glColorMask(false, false, false, false)
        glDepthMask(false)
        glDisable(GL_DEPTH_TEST)
        common(hole, 0f)
        hole.matrix("uModel", model)
        mesh.draw()
        glColorMask(true, true, true, true)
        glStencilFunc(GL_EQUAL, 1, 255)
        glStencilOp(GL_KEEP, GL_KEEP, GL_KEEP)
        block()
        glDisable(GL_STENCIL_TEST)
        glClear(GL_STENCIL_BUFFER_BIT)
        glEnable(GL_DEPTH_TEST)
    }

    /** [view] это часть картинки для этого глаза, [span] охват по горизонтали в радианах. */
    fun panorama(texture: Int, view: FloatArray, span: Float, yaw: Float) {
        sky(panorama)
        panorama.set("uView", view[0], view[1], view[2], view[3])
        panorama.set("uSpan", span)
        panorama.set("uYaw", yaw)
        panorama.texture("uTex", 0, texture)
        full.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Полупрозрачное рисуется с умноженным на прозрачность цветом. */
    /** Прозрачность включена всегда: иначе рука перед предметом была бы чёрной. Для сплошных предметов пишется глубина. */
    fun blend(on: Boolean, writeDepth: Boolean = !on) {
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(writeDepth)
    }

    /** Сплошной предмет посреди прозрачных. */
    inline fun solid(block: () -> Unit) { blend(false); block(); blend(true) }

    fun panel(pose: Pose, w: Float, h: Float, texture: Int, radius: Float, alpha: Float, view: FloatArray, glow: Float) {
        common(panel, 0.05f)
        panel.matrix("uModel", pose.model(w, h, 1f))
        panel.set("uSize", w, h)
        panel.set("uRadius", radius)
        panel.set("uAlpha", alpha)
        panel.set("uView", view[0], view[1], view[2], view[3])
        panel.set("uGlow", glow)
        panel.texture("uTex", 0, texture)
        quad.draw()
    }

    fun shape(kind: Int, pose: Pose, w: Float, h: Float, argb: Int, value: Float = 0f, alpha: Float = (argb ushr 24) / 255f) {
        common(shape, 0.05f)
        shape.matrix("uModel", pose.model(w, h, 1f))
        shape.set("uKind", kind)
        shape.set("uSize", w, h)
        shape.color("uColor", argb, alpha)
        shape.set("uValue", value)
        quad.draw()
    }

    /** Полоса луча, повёрнутая ребром от глаза. */
    fun beam(from: Vec3, to: Vec3, width: Float, argb: Int, alpha: Float) {
        val dir = to - from
        val len = dir.length
        if (len < 0.02f) return
        val y = dir * (1 / len)
        val toEye = eye.pose.pos - lerpMid(from, to)
        val x = (y cross toEye).normalized()
        val rot = Quat.fromBasis(x, y, x cross y)
        shape(BEAM, Pose(rot, lerpMid(from, to)), width, len, argb, 0f, alpha)
    }

    private fun lerpMid(a: Vec3, b: Vec3) = (a + b) * 0.5f

    fun label(l: Label, pose: Pose, height: Float, alpha: Float = 1f) {
        common(label, 0.05f)
        label.matrix("uModel", pose.model(height * l.aspect, height, 1f))
        label.set("uAlpha", alpha)
        label.texture("uTex", 0, l.texture)
        quad.draw()
    }

    fun lit(mesh: Mesh, model: FloatArray, color: Int, color2: Int = color, style: Int = Style.PLAIN, gloss: Float = 0.35f, param: Float = 0f, emit: Float = 0f, alpha: Float = 1f, lightDir: Vec3 = light, bias: Float = -0.03f) {
        common(lit, bias)
        lit.matrix("uModel", model)
        lit.set("uLight", lightDir)
        lit.set("uEye", eye.pose.pos)
        lit.color("uColor", color, alpha)
        lit.color("uColor2", color2, 1f)
        lit.set("uGloss", gloss)
        lit.set("uAmbient", ambient)
        lit.set("uShadow", 0f)
        lit.set("uStyle", style)
        lit.set("uParam", param)
        lit.set("uEmit", emit)
        lit.set("uHaze", haze.x, haze.y, haze.z, thick)
        // У прозрачного видна только ближняя стенка, иначе дальняя просвечивает полосами.
        val clear = style == Style.GLASS || (alpha < 0.99f && style != Style.RING)
        if (clear) glEnable(GL_CULL_FACE)
        mesh.draw()
        if (clear) glDisable(GL_CULL_FACE)
    }

    /** Кусок картинки [w]×[h] с серединой в [x], [y]. Всё, что выше [face], это лицо. */
    fun picture(mesh: Mesh, pose: Pose, texture: Int, x: Float, y: Float, w: Float, h: Float, face: Float, glow: Float) {
        common(picture)
        picture.matrix("uModel", pose.toMatrix())
        picture.set("uShadow", 0f)
        picture.set("uPlace", x, y, w, h)
        // Свет идёт слева сверху относительно самой картинки, поэтому швы видны, как её ни поверни.
        val l = pose.rot.rotate(SIDE_LIGHT)
        picture.set("uLit", l.x, l.y, l.z, SIDE_LIGHT.z)
        picture.set("uFace", face)
        picture.set("uGlow", glow)
        picture.texture("uTex", 0, texture)
        mesh.draw()
    }

    /** Тень предмета на плоскости. Между [shadowsBegin] и [shadowsEnd] каждая точка темнеет только один раз. */
    fun shadow(mesh: Mesh, model: FloatArray, normal: Vec3, d: Float, alpha: Float, from: Vec3 = light) {
        // Тень лежит на столе, а рука над ним.
        common(lit, 0.25f)
        lit.matrix("uModel", model)
        lit.set("uLight", from)
        lit.set("uShadowPlane", normal.x, normal.y, normal.z, d)
        lit.set("uShadow", 1f)
        lit.color("uColor", 0, alpha)
        mesh.draw()
    }

    fun shadowsBegin() {
        blend(on = true)
        glEnable(GL_STENCIL_TEST)
        glStencilFunc(GL_EQUAL, 0, 255)
        glStencilOp(GL_KEEP, GL_KEEP, GL_INCR)
        glEnable(GL_POLYGON_OFFSET_FILL)
        glPolygonOffset(-1f, -2f)
    }

    fun shadowsEnd() {
        glDisable(GL_STENCIL_TEST)
        glDisable(GL_POLYGON_OFFSET_FILL)
        blend(on = false)
    }

    class Squares(var targets: Long = 0, var last: Long = 0, var selected: Long = 0, var check: Long = 0, var hover: Long = 0, var taken: Long = 0)

    fun board(pose: Pose, size: Float, texture: Int, s: Squares, frameGlow: Float) {
        common(board, 0.25f)
        board.matrix("uModel", (pose * Pose(FLAT, Vec3.ZERO)).model(size, size, 1f))
        board.texture("uTex", 0, texture)
        fun bits(n: String, v: Long) = board.uvec2(n, v.toInt(), (v ushr 32).toInt())
        bits("uTargets", s.targets); bits("uLast", s.last); bits("uSelected", s.selected); bits("uCheck", s.check); bits("uHover", s.hover); bits("uTaken", s.taken)
        board.set("uFrame", frameGlow)
        board.set("uTime", time)
        board.set("uAmbient", ambient)
        quad.draw()
    }

    /** Картинка окна или видео переносится в обычную текстуру с уменьшенными копиями: вдали не рябит. */
    fun copyExternal(texture: Int, matrix: FloatArray, to: Target) {
        to.bind()
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        copy.use().matrix("uTexMatrix", matrix)
        copy.texture("uTex", 0, texture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        full.draw()
        to.refreshMips()
        glEnable(GL_DEPTH_TEST)
    }

    /** Добавляет кадр камеры в круговой снимок: из [old] и кадра получается [to]. */
    fun stitch(old: Int, to: Target, f: CameraFrame, camera: Int, yaw: Float) {
        to.bind()
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        stitch.use().matrix("uCam", Pose(f.pose.rot.inverse(), Vec3.ZERO).toMatrix())
        stitch.set("uYaw", yaw)
        stitch.set("uK", f.k.fx / f.k.width, f.k.fy / f.k.height, f.k.cx / f.k.width, f.k.cy / f.k.height)
        stitch.set("uTexU", f.texU[0], f.texU[1], f.texU[2])
        stitch.set("uTexV", f.texV[0], f.texV[1], f.texV[2])
        stitch.texture("uTex", 0, camera, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        stitch.texture("uMask", 1, mask)
        stitch.texture("uOld", 2, old)
        full.draw()
        glEnable(GL_DEPTH_TEST)
    }

    fun marks(from: Int, to: Target) {
        to.bind()
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        marks.use().texture("uTex", 0, from)
        full.draw()
        to.refreshMips()
        glEnable(GL_DEPTH_TEST)
    }

    /** Рисует готовый круговой снимок туда, куда сейчас идёт рисование. */
    fun seal(marks: Int) {
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        seal.use().texture("uTex", 0, marks)
        full.draw()
        glEnable(GL_DEPTH_TEST)
    }

    fun lens(texture: Int, mesh: Mesh) {
        lens.use().texture("uTex", 0, texture)
        mesh.draw()
    }

    // Подписи. Каждая строка рисуется один раз и хранится, пока ею пользуются.
    private val labels = object : LinkedHashMap<String, Label>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Label>): Boolean {
            if (size <= 80) return false
            Gl.deleteTexture(e.value.texture)
            return true
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    fun text(s: String, argb: Int = -1, pill: Int = 0, size: Float = 54f, plain: Boolean = false): Label = labels.getOrPut("$argb/$pill/$size/$plain/$s") {
        paint.textSize = size
        val lines = s.split('\n')
        val pad = if (pill != 0) size * 0.55f else size * 0.15f
        val w = lines.maxOf { paint.measureText(it) } + pad * 2
        val lh = size * 1.25f
        val h = lh * lines.size + pad * 0.8f
        val b = Bitmap.createBitmap(w.toInt().coerceIn(2, 2048), h.toInt().coerceIn(2, 1024), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        if (pill != 0) {
            paint.color = pill
            c.drawRoundRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), size * 0.6f, size * 0.6f, paint)
        } else if (!plain) paint.setShadowLayer(size * 0.12f, 0f, 0f, 0xC0000000.toInt())
        paint.color = argb
        for ((i, l) in lines.withIndex()) c.drawText(l, (b.width - paint.measureText(l)) / 2, pad * 0.4f + lh * i + size * 0.98f, paint)
        paint.clearShadowLayer()
        Label(Gl.bitmapTexture(b), b.width.toFloat() / b.height).also { b.recycle() }
    }

    companion object {
        private val SIDE_LIGHT = Vec3(-0.40f, 0.55f, 0.73f).normalized()
        const val BAR = 0
        const val CURSOR = 1
        const val CORNER = 2
        const val CLOSE = 3
        const val SOFT = 4
        const val BEAM = 5
        val FULL = floatArrayOf(0f, 0f, 1f, 1f)
        val CLEAR = Vec3.ZERO
        /** Кладёт прямоугольник лицом вверх. */
        val FLAT = Quat.axisAngle(Vec3.RIGHT, (-Math.PI / 2).toFloat())
    }
}
