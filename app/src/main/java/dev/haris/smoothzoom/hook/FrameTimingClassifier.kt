package dev.haris.smoothzoom.hook

/** Pure timing classification kept separate so the edge rules can be unit-tested. */
internal data class FrameTimingFlags(
    val sensorTimestampRegression: Boolean,
    val sensorTimestampGapCandidate: Boolean,
    val frameNumberDuplicate: Boolean,
    val frameNumberRegression: Boolean,
    val frameNumberGapCandidate: Boolean,
    val callbackArrivalRegression: Boolean,
    val callbackArrivalGapCandidate: Boolean
) {
    val hasAnomaly: Boolean
        get() = sensorTimestampRegression || sensorTimestampGapCandidate ||
            frameNumberDuplicate || frameNumberRegression || frameNumberGapCandidate ||
            callbackArrivalRegression || callbackArrivalGapCandidate
}

internal object FrameTimingClassifier {
    private const val DEFAULT_GAP_THRESHOLD_NS = 100_000_000L
    private const val GAP_MULTIPLIER = 1.75

    fun classify(
        sensorTimestampDeltaNs: Long?,
        frameDurationNs: Long?,
        frameNumberDelta: Long?,
        callbackArrivalDeltaNs: Long?
    ): FrameTimingFlags {
        val thresholdNs = frameDurationNs
            ?.takeIf { it > 0L }
            ?.let { (it * GAP_MULTIPLIER).toLong() }
            ?: DEFAULT_GAP_THRESHOLD_NS

        return FrameTimingFlags(
            sensorTimestampRegression = sensorTimestampDeltaNs?.let { it <= 0L } ?: false,
            sensorTimestampGapCandidate = sensorTimestampDeltaNs?.let { it > thresholdNs } ?: false,
            frameNumberDuplicate = frameNumberDelta == 0L,
            frameNumberRegression = frameNumberDelta?.let { it < 0L } ?: false,
            frameNumberGapCandidate = frameNumberDelta?.let { it > 1L } ?: false,
            callbackArrivalRegression = callbackArrivalDeltaNs?.let { it <= 0L } ?: false,
            callbackArrivalGapCandidate = callbackArrivalDeltaNs?.let { it > thresholdNs } ?: false
        )
    }
}
