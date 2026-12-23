package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints
import kotlin.math.abs

/**
 * Evaluates CSS-style cubic-bezier easing. The input is elapsed-time progress (x),
 * so we solve x(t) first and then evaluate y(t). Using y(t) with t=x directly is wrong
 * for most non-linear curves.
 */
object CubicBezier {
    fun transform(x: Float, points: BezierPoints): Float {
        if (!x.isFinite()) return 0f
        val targetX = x.coerceIn(0f, 1f)
        if (targetX <= 0f) return 0f
        if (targetX >= 1f) return 1f

        val x1 = safePoint(points.x1, 0f)
        val x2 = safePoint(points.x2, 1f)
        val y1 = safePoint(points.y1, 0f)
        val y2 = safePoint(points.y2, 1f)
        var low = 0f
        var high = 1f
        var t = targetX
        for (iteration in 0 until 24) {
            t = (low + high) * 0.5f
            val currentX = cubic(t, x1, x2)
            if (currentX < targetX) low = t else high = t
            if (abs(currentX - targetX) < 0.00001f) break
        }
        return cubic(t, y1, y2).coerceIn(0f, 1f)
    }

    private fun safePoint(value: Float, fallback: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else fallback

    private fun cubic(t: Float, p1: Float, p2: Float): Float {
        val oneMinusT = 1f - t
        return 3f * oneMinusT * oneMinusT * t * p1 +
            3f * oneMinusT * t * t * p2 + t * t * t
    }
}
