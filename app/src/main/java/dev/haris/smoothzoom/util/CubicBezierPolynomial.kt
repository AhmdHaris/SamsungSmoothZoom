package dev.haris.smoothzoom.util

/** Double-precision polynomial operations shared by the inverse solver and monotonicity proof. */
internal object CubicBezierPolynomial {
    /** B(t) for the normalized cubic with endpoints P0=0 and P3=1. */
    fun value(t: Double, p1: Double, p2: Double): Double {
        val oneMinusT = 1.0 - t
        return 3.0 * oneMinusT * oneMinusT * t * p1 +
            3.0 * oneMinusT * t * t * p2 + t * t * t
    }

    /** dB/dt, evaluated in Bernstein form to avoid unnecessary coefficient expansion. */
    fun derivative(t: Double, p1: Double, p2: Double): Double {
        val oneMinusT = 1.0 - t
        return 3.0 * oneMinusT * oneMinusT * p1 +
            6.0 * oneMinusT * t * (p2 - p1) +
            3.0 * t * t * (1.0 - p2)
    }

    /**
     * Minimum of B'(t)/3 on [0,1]. The derivative divided by three is quadratic:
     * q(t) = a*t^2 + b*t + c.
     * Its minimum is at an endpoint or, when a>0, at the vertex -b/(2a).
     */
    fun minimumNormalizedDerivative(p1: Double, p2: Double): Double {
        val a = 3.0 * p1 - 3.0 * p2 + 1.0
        val b = 2.0 * p2 - 4.0 * p1
        val c = p1
        val end = a + b + c
        var minimum = minOf(c, end)
        if (a > 0.0) {
            val vertex = -b / (2.0 * a)
            if (vertex in 0.0..1.0) {
                val value = a * vertex * vertex + b * vertex + c
                minimum = minOf(minimum, value)
            }
        }
        return minimum
    }
}
