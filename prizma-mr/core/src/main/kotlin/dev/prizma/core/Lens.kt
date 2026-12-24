package dev.prizma.core

import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Параметры очков. Искажение линзы описано как в Cardboard: видимый тангенс угла равен
 * r * (1 + k1*r² + k2*r⁴), где r это расстояние на экране от центра линзы, делённое на расстояние до линзы.
 */
data class Viewer(
    val id: String,
    val title: String,
    val lensGapMm: Float,
    val screenToLensMm: Float,
    val k1: Float,
    val k2: Float,
    val fovDeg: Float,
) {
    companion object {
        /**
         * Заводские данные опубликованы только для Cardboard. Остальные наборы это отправные точки
         * по размеру линз и коробки: точную подгонку человек делает ползунками прямо в очках.
         */
        val PRESETS = listOf(
            Viewer("vrbox", "VR Box", 62f, 42f, 0.30f, 0.18f, 44f),
            Viewer("vrbox_soft", "VR Box, слабее", 62f, 44f, 0.18f, 0.08f, 42f),
            Viewer("vrbox_strong", "VR Box, сильнее", 62f, 40f, 0.42f, 0.28f, 46f),
            Viewer("shinecon", "Shinecon", 62f, 45f, 0.24f, 0.12f, 44f),
            Viewer("bobovr", "BoboVR Z4 / Z6", 62f, 40f, 0.26f, 0.16f, 50f),
            Viewer("destek", "Destek V5", 63f, 42f, 0.24f, 0.14f, 48f),
            Viewer("cardboard1", "Cardboard 2014", 60f, 42f, 0.441f, 0.156f, 40f),
            Viewer("cardboard2", "Cardboard 2015", 64f, 39f, 0.34f, 0.55f, 45f),
        )

        fun byId(id: String) = PRESETS.firstOrNull { it.id == id } ?: PRESETS[0]
    }
}

data class Screen(val widthPx: Int, val heightPx: Int, val pxPerMmX: Float, val pxPerMmY: Float)

/** Границы обзора одного глаза в тангенсах углов. */
data class EyeFov(val left: Float, val right: Float, val bottom: Float, val top: Float)

class LensModel(val viewer: Viewer, val screen: Screen, verticalShiftMm: Float = 0f) {
    private val d = viewer.screenToLensMm
    private val halfW = screen.widthPx / screen.pxPerMmX / 2
    private val h = screen.heightPx / screen.pxPerMmY
    private val lensY = h / 2 + verticalShiftMm
    private val maxTan = tan(viewer.fovDeg.toRad())

    fun distort(r: Float) = r * (1 + viewer.k1 * r * r + viewer.k2 * r * r * r * r)

    /** Обзор левого глаза, правый зеркален ему. */
    val leftEye: EyeFov = run {
        val inner = viewer.lensGapMm / 2
        val outer = max(halfW - inner, 5f)
        EyeFov(
            -min(distort(outer / d), maxTan), min(distort(inner / d), maxTan),
            -min(distort(lensY / d), maxTan), min(distort((h - lensY) / d), maxTan),
        )
    }
    val rightEye = EyeFov(-leftEye.right, -leftEye.left, leftEye.bottom, leftEye.top)

    fun fov(eye: Int) = if (eye == 0) leftEye else rightEye

    /** Размер картинки глаза, при котором в центре линзы один её пиксель равен одному пикселю экрана. */
    fun eyeTextureSize(scale: Float, limit: Int): Pair<Int, Int> {
        val f = leftEye
        val w = (f.right - f.left) * d * screen.pxPerMmX * scale
        val hh = (f.top - f.bottom) * d * screen.pxPerMmY * scale
        val s = min(1f, limit / max(w, hh))
        return ((w * s).toInt() and 1.inv()) to ((hh * s).toInt() and 1.inv())
    }

    /**
     * Сетка, которая заранее выгибает картинку обратно линзе. На вершину 9 чисел: место на экране x,y (-1..1),
     * координаты в картинке глаза отдельно для красного, зелёного и синего (линза преломляет их по-разному)
     * и яркость, спадающая к краю.
     */
    fun mesh(eye: Int, cols: Int = 40, rows: Int = 40, chroma: Float = 0.006f): FloatArray {
        val f = fov(eye)
        val cx = if (eye == 0) halfW - viewer.lensGapMm / 2 else viewer.lensGapMm / 2
        val out = FloatArray((cols + 1) * (rows + 1) * 9)
        var n = 0
        for (r in 0..rows) for (c in 0..cols) {
            val x = halfW * c / cols
            val y = h * r / rows
            val sx = (x - cx) / d
            val sy = (y - lensY) / d
            val rad = sqrt(sx * sx + sy * sy)
            val gain = if (rad < 1e-6f) 1f else distort(rad) / rad
            val tx = sx * gain
            val ty = sy * gain
            out[n++] = -1f + (if (eye == 0) 0f else 1f) + x / halfW
            out[n++] = -1f + 2f * y / h
            for (ch in -1..1) {
                val s = 1f + chroma * ch * min(1f, rad)
                out[n++] = (tx * s - f.left) / (f.right - f.left)
                out[n++] = (ty * s - f.bottom) / (f.top - f.bottom)
            }
            val edge = min(min(tx - f.left, f.right - tx) / (f.right - f.left), min(ty - f.bottom, f.top - ty) / (f.top - f.bottom))
            out[n++] = (edge / 0.03f).coerceIn(-4f, 1f)
        }
        return out
    }

    val horizontalFovDeg get() = (atan(-leftEye.left) + atan(leftEye.right)).toDeg()
}
