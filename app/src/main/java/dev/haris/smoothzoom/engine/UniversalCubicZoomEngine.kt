package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.util.UniversalCubicBezier

/**
 * Device-independent schedule façade. Responsibilities are split by mathematical domain:
 * - UniversalCubicBezier: invert the parametric easing curve;
 * - LogZoomTrajectory: map eased progress to positive multiplicative zoom ratios;
 * - ZoomSampleTimeline: construct the deterministic time grid;
 * - ZoomSampleScheduleValidator: enforce endpoint, direction and duration invariants.
 *
 * Camera classes, physical lens IDs and Android framework types are intentionally absent here.
 */
object UniversalCubicZoomEngine {
    const val DEFAULT_INTERVAL_MS = 16
    const val MIN_INTERVAL_MS = 4
    const val MAX_INTERVAL_MS = 100
    const val MAX_SAMPLE_COUNT = 1300

    data class Sample(
        val elapsedMs: Int,
        val zoomRatio: Float,
        val delayToNextMs: Int
    )

    fun generate(
        startRatio: Float,
        endRatio: Float,
        durationMs: Int,
        points: BezierPoints,
        intervalMs: Int = DEFAULT_INTERVAL_MS
    ): List<Sample> {
        validateInputs(startRatio, endRatio, durationMs, points, intervalMs)
        val trajectory = LogZoomTrajectory(startRatio, endRatio, points)
        val times = ZoomSampleTimeline.create(durationMs, intervalMs, MAX_SAMPLE_COUNT)

        return times.mapIndexed { index, elapsed ->
            val ratio = when (index) {
                0 -> startRatio
                times.lastIndex -> endRatio
                else -> trajectory.ratioAt(elapsed.toFloat() / durationMs.toFloat())
            }
            val delay = if (index == times.lastIndex) 0 else times[index + 1] - elapsed
            Sample(elapsed, ratio, delay)
        }.also { samples ->
            ZoomSampleScheduleValidator.validate(samples, startRatio, endRatio, durationMs)
        }
    }

    /**
     * Converts the Bézier-eased logarithmic trajectory into the linear fraction expected by
     * ValueAnimator.ofInt(startLevel, endLevel). The mapper is prevalidated at transition start.
     */
    fun toLinearRatioFraction(
        timeProgress: Float,
        startRatio: Float,
        endRatio: Float,
        points: BezierPoints
    ): Float = createLinearRatioMapper(startRatio, endRatio, points).invoke(timeProgress)

    fun createLinearRatioMapper(
        startRatio: Float,
        endRatio: Float,
        points: BezierPoints
    ): (Float) -> Float {
        require(startRatio.isFinite() && startRatio > 0f) { "startRatio must be finite and > 0" }
        require(endRatio.isFinite() && endRatio > 0f && startRatio != endRatio) {
            "endRatio must be finite, > 0 and different from startRatio"
        }
        validateControlPoints(points)
        val trajectory = LogZoomTrajectory(startRatio, endRatio, points)
        return trajectory::linearRatioFractionAt
    }

    fun validateControlPoints(points: BezierPoints) = UniversalCubicBezier.validate(points)

    private fun validateInputs(
        startRatio: Float,
        endRatio: Float,
        durationMs: Int,
        points: BezierPoints,
        intervalMs: Int
    ) {
        require(startRatio.isFinite() && startRatio > 0f) { "startRatio must be finite and > 0" }
        require(endRatio.isFinite() && endRatio > 0f) { "endRatio must be finite and > 0" }
        require(startRatio != endRatio) { "startRatio and endRatio must differ" }
        require(durationMs in 1..5_000) { "durationMs must be in 1..5000" }
        require(intervalMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            "intervalMs must be in $MIN_INTERVAL_MS..$MAX_INTERVAL_MS"
        }
        validateControlPoints(points)
    }
}
