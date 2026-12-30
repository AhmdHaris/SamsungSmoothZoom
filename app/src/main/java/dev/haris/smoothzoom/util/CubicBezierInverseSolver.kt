package dev.haris.smoothzoom.util

/**
 * Solves Bx(t)=x on the unit interval with a bracket-preserving Newton method.
 * Newton supplies rapid local convergence; bisection guarantees progress when the
 * derivative is flat or a Newton candidate leaves the current interval.
 */
internal object CubicBezierInverseSolver {
    private const val NEWTON_ITERATIONS = 12
    private const val BISECTION_ITERATIONS = 48
    private const val DERIVATIVE_EPSILON = 1e-12
    private const val PARAMETER_EPSILON = 3.552713678800501e-15 // 2^-48

    fun solveParameter(targetX: Double, x1: Double, x2: Double): Double {
        require(targetX.isFinite() && targetX in 0.0..1.0)
        if (targetX <= 0.0) return 0.0
        if (targetX >= 1.0) return 1.0

        var low = 0.0
        var high = 1.0
        var t = targetX

        repeat(NEWTON_ITERATIONS) {
            val error = CubicBezierPolynomial.value(t, x1, x2) - targetX
            if (error == 0.0) return t

            if (error < 0.0) low = t else high = t
            if (high - low <= PARAMETER_EPSILON) return (low + high) * 0.5

            val slope = CubicBezierPolynomial.derivative(t, x1, x2)
            val step = if (slope > DERIVATIVE_EPSILON) error / slope else Double.NaN
            val candidate = t - step
            t = if (candidate.isFinite() && candidate > low && candidate < high && candidate != t) {
                candidate
            } else {
                (low + high) * 0.5
            }
        }

        // Deterministic bounded tail: each iteration halves the remaining t interval.
        for (iteration in 0 until BISECTION_ITERATIONS) {
            t = (low + high) * 0.5
            val error = CubicBezierPolynomial.value(t, x1, x2) - targetX
            if (error < 0.0) low = t else high = t
            if (high - low <= PARAMETER_EPSILON) break
        }
        return (low + high) * 0.5
    }
}
