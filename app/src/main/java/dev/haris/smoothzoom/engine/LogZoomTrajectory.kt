package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.util.UniversalCubicBezier
import kotlin.math.exp
import kotlin.math.ln

/**
 * Immutable mapping between normalized time, Bézier progress and positive zoom ratios.
 * The curve is evaluated once per requested progress; the logarithmic ratio domain keeps
 * multiplicative zoom changes symmetric (1x→2x and 2x→4x have equal distance).
 */
internal class LogZoomTrajectory(
    private val startRatio: Float,
    private val endRatio: Float,
    private val points: BezierPoints
) {
    private val start = startRatio.toDouble()
    private val end = endRatio.toDouble()
    private val startLog = ln(start)
    private val logDelta = ln(end) - startLog
    private val ratioDelta = end - start

    private fun ratioAtDouble(timeProgress: Float): Double {
        val eased = UniversalCubicBezier.transform(timeProgress, points).toDouble()
        return exp(startLog + logDelta * eased)
    }

    fun ratioAt(timeProgress: Float): Float = ratioAtDouble(timeProgress).toFloat()

    /** Fraction expected by a linear ValueAnimator operating in ratio rather than log space. */
    fun linearRatioFractionAt(timeProgress: Float): Float =
        ((ratioAtDouble(timeProgress) - start) / ratioDelta).toFloat().coerceIn(0f, 1f)
}
