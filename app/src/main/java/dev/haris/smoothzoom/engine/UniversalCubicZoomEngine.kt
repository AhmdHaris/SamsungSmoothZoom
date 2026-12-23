package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.util.UniversalCubicBezier
import kotlin.math.exp
import kotlin.math.ln

/**
 * Device-independent zoom schedule generator.
 *
 * The engine knows only positive zoom ratios, timing and Bézier control points. It has no
 * dependency on Camera ID, Build.MODEL, sensor count, focal length, Camera2, or Samsung classes.
 * Zoom is interpolated in log space so equal easing progress represents equal multiplicative
 * zoom progress (for example 1x->2x is treated consistently with 2x->4x).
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
        require(startRatio.isFinite() && startRatio > 0f) { "startRatio must be finite and > 0" }
        require(endRatio.isFinite() && endRatio > 0f) { "endRatio must be finite and > 0" }
        require(startRatio != endRatio) { "startRatio and endRatio must differ" }
        require(durationMs in 1..5_000) { "durationMs must be in 1..5000" }
        require(intervalMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            "intervalMs must be in $MIN_INTERVAL_MS..$MAX_INTERVAL_MS"
        }
        validateControlPoints(points)

        val times = buildList {
            var elapsed = 0
            add(0)
            while (elapsed + intervalMs < durationMs) {
                elapsed += intervalMs
                add(elapsed)
                require(size < MAX_SAMPLE_COUNT) { "Generated schedule exceeds $MAX_SAMPLE_COUNT samples" }
            }
            add(durationMs)
        }

        val startLog = ln(startRatio.toDouble())
        val endLog = ln(endRatio.toDouble())
        return times.mapIndexed { index, elapsed ->
            val progress = if (index == times.lastIndex) 1f
                else UniversalCubicBezier.transform(elapsed.toFloat() / durationMs.toFloat(), points)
            val ratio = when (index) {
                0 -> startRatio
                times.lastIndex -> endRatio
                else -> exp(startLog + (endLog - startLog) * progress.toDouble()).toFloat()
            }
            val delay = if (index == times.lastIndex) 0 else times[index + 1] - elapsed
            Sample(elapsed, ratio, delay)
        }.also { samples ->
            val zoomIn = endRatio > startRatio
            require(samples.zipWithNext().all { (a, b) ->
                if (zoomIn) b.zoomRatio + 1e-6f >= a.zoomRatio else b.zoomRatio - 1e-6f <= a.zoomRatio
            }) { "Generated zoom schedule is not monotone" }
            require(samples.first().zoomRatio == startRatio && samples.last().zoomRatio == endRatio) {
                "Generated schedule endpoint mismatch"
            }
            require(samples.last().delayToNextMs == 0 && samples.dropLast(1).all { it.delayToNextMs > 0 }) {
                "Invalid sample delay sequence"
            }
            require(samples.dropLast(1).sumOf { it.delayToNextMs } == durationMs) {
                "Scheduled duration mismatch"
            }
        }
    }

    /**
     * Convert Bézier-eased logarithmic zoom into the linear fraction expected by
     * ValueAnimator.ofInt(startLevel, endLevel). This keeps the fallback animator on the same
     * multiplicative zoom trajectory as the sample-list path.
     */
    fun toLinearRatioFraction(
        timeProgress: Float,
        startRatio: Float,
        endRatio: Float,
        points: BezierPoints
    ): Float = createLinearRatioMapper(startRatio, endRatio, points).invoke(timeProgress)

    /**
     * Build a prevalidated, precomputed mapper for a ValueAnimator. Validation and logarithms
     * happen once at transition start, not on every animation frame.
     */
    fun createLinearRatioMapper(
        startRatio: Float,
        endRatio: Float,
        points: BezierPoints
    ): (Float) -> Float {
        require(startRatio.isFinite() && startRatio > 0f)
        require(endRatio.isFinite() && endRatio > 0f && startRatio != endRatio)
        validateControlPoints(points)
        val start = startRatio.toDouble()
        val end = endRatio.toDouble()
        val startLog = ln(start)
        val logDelta = ln(end) - startLog
        val ratioDelta = end - start
        return { timeProgress ->
            val eased = UniversalCubicBezier.transform(timeProgress, points).toDouble()
            val desiredRatio = exp(startLog + logDelta * eased)
            ((desiredRatio - start) / ratioDelta).toFloat().coerceIn(0f, 1f)
        }
    }

    fun validateControlPoints(points: BezierPoints) {
        UniversalCubicBezier.validate(points)
    }
}
