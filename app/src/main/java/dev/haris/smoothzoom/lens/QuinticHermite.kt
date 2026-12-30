package dev.haris.smoothzoom.lens

/**
 * Quintic Hermite polynomial with position, velocity, and acceleration constraints at both ends.
 * Boundary velocities use units/second; accelerations use units/second^2. Internally, constraints
 * are converted to derivatives over normalized u in [0,1].
 */
class QuinticHermite private constructor(
    val durationMs: Int,
    private val c0: Double,
    private val c1: Double,
    private val c2: Double,
    private val c3: Double,
    private val c4: Double,
    private val c5: Double
) {
    data class State(val value: Double, val velocityPerSecond: Double, val accelerationPerSecond2: Double)

    fun evaluate(progress: Double): State {
        require(progress.isFinite()) { "progress must be finite" }
        val u = progress.coerceIn(0.0, 1.0)
        val u2 = u * u
        val u3 = u2 * u
        val u4 = u3 * u
        val u5 = u4 * u
        val value = c0 + c1 * u + c2 * u2 + c3 * u3 + c4 * u4 + c5 * u5
        val du = c1 + 2.0 * c2 * u + 3.0 * c3 * u2 + 4.0 * c4 * u3 + 5.0 * c5 * u4
        val ddu = 2.0 * c2 + 6.0 * c3 * u + 12.0 * c4 * u2 + 20.0 * c5 * u3
        val seconds = durationMs / 1000.0
        return State(value, du / seconds, ddu / (seconds * seconds))
    }

    fun evaluateAtTimeMs(timeMs: Double): State = evaluate(timeMs / durationMs.toDouble())

    fun samples(intervalMs: Int): List<Pair<Int, State>> {
        require(intervalMs in 1..durationMs)
        val times = buildList {
            var t = 0
            add(0)
            while (t + intervalMs < durationMs) {
                t += intervalMs
                add(t)
            }
            add(durationMs)
        }
        return times.map { it to evaluateAtTimeMs(it.toDouble()) }
    }

    companion object {
        fun create(
            start: Double,
            end: Double,
            durationMs: Int,
            startVelocityPerSecond: Double = 0.0,
            endVelocityPerSecond: Double = 0.0,
            startAccelerationPerSecond2: Double = 0.0,
            endAccelerationPerSecond2: Double = 0.0,
            requireMonotone: Boolean = true
        ): QuinticHermite {
            require(start.isFinite() && end.isFinite())
            require(durationMs in 1..10_000)
            require(startVelocityPerSecond.isFinite() && endVelocityPerSecond.isFinite())
            require(startAccelerationPerSecond2.isFinite() && endAccelerationPerSecond2.isFinite())

            val durationSeconds = durationMs / 1000.0
            val m0 = startVelocityPerSecond * durationSeconds
            val m1 = endVelocityPerSecond * durationSeconds
            val a0 = startAccelerationPerSecond2 * durationSeconds * durationSeconds
            val a1 = endAccelerationPerSecond2 * durationSeconds * durationSeconds

            val c0 = start
            val c1 = m0
            val c2 = a0 / 2.0
            val deltaPosition = end - c0 - c1 - c2
            val deltaVelocity = m1 - c1 - 2.0 * c2
            val deltaAcceleration = a1 - 2.0 * c2

            val c3 = 10.0 * deltaPosition - 4.0 * deltaVelocity + 0.5 * deltaAcceleration
            val c4 = -15.0 * deltaPosition + 7.0 * deltaVelocity - deltaAcceleration
            val c5 = 6.0 * deltaPosition - 3.0 * deltaVelocity + 0.5 * deltaAcceleration
            val curve = QuinticHermite(durationMs, c0, c1, c2, c3, c4, c5)

            if (requireMonotone && start != end) {
                val direction = kotlin.math.sign(end - start)
                // Sampling validates the derivative between endpoints. It is a guard, not a proof
                // against every possible polynomial extremum; callers can use zero boundary rates.
                for (i in 0..512) {
                    val derivative = curve.evaluate(i / 512.0).velocityPerSecond
                    require(derivative * direction >= -1e-8) {
                        "Boundary derivatives create a non-monotone quintic; use gentler constraints"
                    }
                }
            }
            return curve
        }

        /** C² zero-velocity/zero-acceleration smoothstep: 6u^5 - 15u^4 + 10u^3. */
        fun smoothStep(start: Double, end: Double, durationMs: Int): QuinticHermite =
            create(start, end, durationMs)
    }
}
