package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints

/** Exact analytical validation for a normalized cubic's derivative on [0,1]. */
internal object CubicBezierMonotonicity {
    fun isMonotoneCoordinate(
        firstControl: Float,
        secondControl: Float,
        tolerance: Double = 1e-12
    ): Boolean {
        if (!firstControl.isFinite() || !secondControl.isFinite()) return false
        if (firstControl !in 0f..1f || secondControl !in 0f..1f) return false

        val minimum = CubicBezierPolynomial.minimumNormalizedDerivative(
            firstControl.toDouble(),
            secondControl.toDouble()
        )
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
}
