package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints
import kotlin.math.abs

/**
 * Evaluates CSS-style cubic Bézier easing in elapsed-time space for the universal zoom engine.
 *
 * Given an input time fraction x, this solves the parametric x(t) equation and evaluates y(t).
 * Using y(x) directly is incorrect for non-linear curves. A bracketed Newton/bisection solver is
 * used: Newton converges quickly for ordinary curves, while the maintained [low, high] bracket
 * guarantees convergence when the derivative is small near an endpoint.
 */
object UniversalCubicBezier {
    private const val NEWTON_ITERATIONS = 8
    private const val BISECTION_ITERATIONS = 32
    private const val X_EPSILON = 1e-9
    private const val DERIVATIVE_EPSILON = 1e-10

    fun transform(x: Float, points: BezierPoints): Float {
        if (!x.isFinite()) return 0f
        val targetX = x.toDouble().coerceIn(0.0, 1.0)
        if (targetX <= 0.0) return 0f
        if (targetX >= 1.0) return 1f

        val x1 = points.x1.toDouble()
        val x2 = points.x2.toDouble()
        val y1 = points.y1.toDouble()
        val y2 = points.y2.toDouble()
        var low = 0.0
        var high = 1.0
        var t = targetX

        repeat(NEWTON_ITERATIONS) {
            val currentX = coordinate(t, x1, x2)
            val error = currentX - targetX
            if (abs(error) <= X_EPSILON) return coordinate(t, y1, y2).toFloat().coerceIn(0f, 1f)
            if (error < 0.0) low = t else high = t

            val derivative = derivative(t, x1, x2)
            val newton = if (derivative > DERIVATIVE_EPSILON) t - error / derivative else Double.NaN
            t = if (newton.isFinite() && newton > low && newton < high) newton else (low + high) * 0.5
        }

        repeat(BISECTION_ITERATIONS) {
            t = (low + high) * 0.5
            val currentX = coordinate(t, x1, x2)
            if (currentX < targetX) low = t else high = t
        }
        return coordinate((low + high) * 0.5, y1, y2).toFloat().coerceIn(0f, 1f)
    }

    /** Exact analytical check of the quadratic derivative's minimum on [0,1]. */
    fun isMonotoneCoordinate(firstControl: Float, secondControl: Float, tolerance: Double = 1e-10): Boolean {
        if (!firstControl.isFinite() || !secondControl.isFinite()) return false
        if (firstControl !in 0f..1f || secondControl !in 0f..1f) return false

        // For P0=0, P1=p1, P2=p2, P3=1:
        // B'(t)/3 = A*t^2 + B*t + C.
        val p1 = firstControl.toDouble()
        val p2 = secondControl.toDouble()
        val a = 3.0 * p1 - 3.0 * p2 + 1.0
        val b = 2.0 * p2 - 4.0 * p1
        val c = p1
        val end = a + b + c // equals 1 - p2
        var minimum = minOf(c, end)
        if (a > 0.0) {
            val vertex = -b / (2.0 * a)
            if (vertex in 0.0..1.0) {
                val value = a * vertex * vertex + b * vertex + c
                minimum = minOf(minimum, value)
            }
        }
        return minimum >= -tolerance
    }

    fun validate(points: BezierPoints) {
        require(listOf(points.x1, points.y1, points.x2, points.y2).all { it.isFinite() && it in 0f..1f }) {
            "Bézier control points must be finite and inside [0,1]"
        }
        require(isMonotoneCoordinate(points.x1, points.x2)) {
            "Bézier x(t) must be monotone so elapsed time has a unique inverse"
        }
        require(isMonotoneCoordinate(points.y1, points.y2)) {
            "Bézier y(t) must be monotone so zoom never reverses direction"
        }
    }

    private fun coordinate(t: Double, p1: Double, p2: Double): Double {
        val oneMinusT = 1.0 - t
        return 3.0 * oneMinusT * oneMinusT * t * p1 +
            3.0 * oneMinusT * t * t * p2 + t * t * t
    }

    private fun derivative(t: Double, p1: Double, p2: Double): Double {
        val oneMinusT = 1.0 - t
        return 3.0 * oneMinusT * oneMinusT * p1 +
            6.0 * oneMinusT * t * (p2 - p1) +
            3.0 * t * t * (1.0 - p2)
    }
}
