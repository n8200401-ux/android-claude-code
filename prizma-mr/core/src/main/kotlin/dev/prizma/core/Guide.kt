package dev.prizma.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Показывает, куда повернуться, чтобы увидеть вещь, которая встала за кадром: доску на столе, дверь за спиной.
 * Замолкает, как только её увидели, и больше не мешает.
 */
class Guide {
    enum class Way { DOWN, UP, LEFT, RIGHT, BACK }

    /** Куда звать сейчас, или null. */
    @Volatile var way: Way? = null; private set

    /** Направление стрелки на экране: 0 вправо, π/2 вверх. */
    var angle = 0f; private set
    var age = 0f; private set
    private var lost = 0f
    private var seen = 0f
    private var done = false

    fun reset() { done = false; lost = 0f; seen = 0f; way = null; age = 0f }

    /** [viewX] и [viewY]: сколько видно от середины вбок и вверх, тангенсы углов. */
    fun step(head: Pose, focus: Vec3?, viewX: Float, viewY: Float, dt: Float) {
        if (done || focus == null) { way = null; return }
        val l = head.inverse().transform(focus)
        val front = l.z < -0.05f
        val x = if (front) l.x / -l.z / viewX else l.x * 100
        val y = if (front) l.y / -l.z / viewY else l.y * 20
        if (front && abs(x) < 0.85f && abs(y) < 0.85f) {
            seen += dt; lost = 0f; way = null
            if (seen > 0.4f) done = true
            return
        }
        seen = 0f
        lost += dt
        if (lost < 0.5f) return
        if (way == null) age = 0f
        age += dt
        way = when {
            l.z > hypot(l.x, l.y) -> Way.BACK
            abs(x) > abs(y) -> if (x > 0) Way.RIGHT else Way.LEFT
            else -> if (y > 0) Way.UP else Way.DOWN
        }
        angle = when (way) { Way.BACK, Way.LEFT, Way.RIGHT -> atan2(0f, if (x >= 0) 1f else -1f); else -> atan2(y * viewY, x * viewX) }
    }
}
