package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.util.CubicBezier

/**
 * Pure Kotlin builder for Samsung-style C2.w sample schedules.
 *
 * This pure Kotlin generator creates the schedule used by CustomZoomCurveInjector.
 * Samsung-specific object construction and replacement are isolated in the hook layer.
 *
 * Samsung's inspected C2.w data shape is (zoomRatio: Float, delayToNextSampleMs: Int).
 * The first entry is the current/start ratio; each entry's delay schedules the next entry;
 * the final entry must carry delay 0.
 */
object ZoomCurveSampleGenerator {
    const val DEFAULT_INTERVAL_MS = 16
    const val MIN_INTERVAL_MS = 4
    const val MAX_INTERVAL_MS = 100
    const val MAX_SAMPLE_COUNT = 1300

    data class Sample(
        val elapsedMs: Int,
        val zoomRatio: Float,
        /** Samsung's integer ZoomController scale after float-to-int truncation; 1000 represents 1.0x. */
        val zoomLevel: Int,
        /** Delay from this sample to the next sample; last sample is always 0. */
        val delayToNextMs: Int
    )

    /**
     * Generate an N+1 point schedule over [durationMs]. Ratio interpolation is linear in
     * ratio space; the user-selected Bézier curve controls time-to-progress mapping.
     * The final point is explicitly clamped to [endRatio] to avoid accumulated float drift.
     */
    fun generate(
        startRatio: Float,
        endRatio: Float,
        durationMs: Int,
        points: BezierPoints,
        intervalMs: Int = DEFAULT_INTERVAL_MS
    ): List<Sample> {
        require(startRatio.isFinite() && startRatio > 0f) { "startRatio must be finite and > 0" }
        require(endRatio.isFinite() && endRatio > 0f) { "endRatio must be finite and > 0" }
        require(durationMs in 1..60_000) { "durationMs must be in 1..60000" }
        require(intervalMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            "intervalMs must be in $MIN_INTERVAL_MS..$MAX_INTERVAL_MS"
        }

        if (startRatio == endRatio) {
            return listOf(Sample(0, startRatio, (startRatio * 1000f).toInt(), 0))
        }

        val times = buildList {
            var elapsed = 0
            add(0)
            while (elapsed + intervalMs < durationMs) {
                elapsed += intervalMs
                add(elapsed)
                require(size < MAX_SAMPLE_COUNT) { "Generated sample schedule exceeds $MAX_SAMPLE_COUNT points" }
            }
            add(durationMs)
        }

        return times.mapIndexed { index, elapsed ->
            val progress = if (elapsed == durationMs) 1f
            else CubicBezier.transform(elapsed.toFloat() / durationMs.toFloat(), points)
            val ratio = if (index == times.lastIndex) endRatio
            else startRatio + (endRatio - startRatio) * progress
            val delay = if (index == times.lastIndex) 0 else times[index + 1] - elapsed
            Sample(
                elapsedMs = elapsed,
                zoomRatio = ratio,
                zoomLevel = (ratio * 1000f).toInt(),
                delayToNextMs = delay
            )
        }
    }

    /** A stable textual representation for diagnostics and JSON export. */
    fun summarize(samples: List<Sample>): String = buildString {
        append("samples=").append(samples.size)
        append(" durationMs=").append(samples.dropLast(1).sumOf { it.delayToNextMs })
        append(" first=").append(samples.firstOrNull()?.zoomRatio ?: "none")
        append(" last=").append(samples.lastOrNull()?.zoomRatio ?: "none")
    }
}
