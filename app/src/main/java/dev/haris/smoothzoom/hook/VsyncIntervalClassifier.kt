package dev.haris.smoothzoom.hook

import java.util.ArrayDeque

/**
 * Learns the active Choreographer frame cadence instead of assuming 60 Hz.
 * A long interval is reported only as a candidate; this is not a SurfaceFlinger presentation result.
 */
internal class VsyncIntervalClassifier(
    private val historySize: Int = 8,
    private val gapMultiplier: Double = 1.75
) {
    data class Sample(
        val intervalNs: Long?,
        val baselineNs: Long?,
        val gapCandidate: Boolean,
        val timestampRegression: Boolean
    )

    private val history = ArrayDeque<Long>(historySize)
    private var lastFrameTimeNs: Long? = null

    fun medianIntervalNs(): Long? = median(history)

    fun observe(frameTimeNs: Long): Sample {
        val previous = lastFrameTimeNs
        val interval = previous?.let { frameTimeNs - it }
        val baseline = median(history)
        val regression = interval != null && interval <= 0L
        val gapCandidate = interval != null && interval > 0L && baseline != null &&
            interval.toDouble() > baseline.toDouble() * gapMultiplier

        if (interval != null && interval > 0L && !gapCandidate) {
            history.addLast(interval)
            while (history.size > historySize) history.removeFirst()
        }
        if (previous == null || frameTimeNs > previous) lastFrameTimeNs = frameTimeNs

        return Sample(interval, baseline, gapCandidate, regression)
    }

    private fun median(values: ArrayDeque<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.toList().sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else (sorted[middle - 1] / 2L) + (sorted[middle] / 2L)
    }
}
