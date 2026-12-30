package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints

/**
 * Public, stable façade for the Universal Cubic Bézier contract.
 *
 * A CSS-style cubic is parametric, not y=f(x) directly. Given elapsed-time x:
 *   1. solve Bx(t)=x for t;
 *   2. evaluate easing progress E(x)=By(t).
 *
 * Keep this façade stable: the schedule engine, Camera adapters and UI preview all call it.
 * The polynomial, inverse solver and monotonicity proof are separate pure components so their
 * numerical contracts can be tested independently.
 */
object UniversalCubicBezier {
    fun transform(x: Float, points: BezierPoints): Float {
        if (!x.isFinite()) return 0f
        val targetX = x.toDouble().coerceIn(0.0, 1.0)
        if (targetX <= 0.0) return 0f
        if (targetX >= 1.0) return 1f

        val x1 = points.x1.toDouble()
        val x2 = points.x2.toDouble()
        val y1 = points.y1.toDouble()
        val y2 = points.y2.toDouble()
        val parameter = CubicBezierInverseSolver.solveParameter(targetX, x1, x2)
        return CubicBezierPolynomial.value(parameter, y1, y2).toFloat().coerceIn(0f, 1f)
    }

    /** Analytically tests the minimum derivative, not merely control-polygon ordering. */
    fun isMonotoneCoordinate(
        firstControl: Float,
        secondControl: Float,
        tolerance: Double = 1e-12
    ): Boolean = CubicBezierMonotonicity.isMonotoneCoordinate(firstControl, secondControl, tolerance)

    /** Validates finite normalized coordinates and unique/forward progress for time and output. */
    fun validate(points: BezierPoints) = CubicBezierMonotonicity.validate(points)
}
