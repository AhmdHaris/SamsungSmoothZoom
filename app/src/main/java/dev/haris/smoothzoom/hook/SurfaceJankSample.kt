package dev.haris.smoothzoom.hook

/**
 * Reflection-normalized android.view.SurfaceControl.JankData fields. Missing API fields remain
 * null; zero/unset timestamps are not treated as measurements.
 */
internal data class SurfaceJankSample(
    val vsyncId: Long?,
    val jankType: Long?,
    val actualAppFrameTimeNs: Long?,
    val scheduledAppFrameTimeNs: Long?,
    val desiredPresentTimeNs: Long?,
    val presentTimeNs: Long?
) {
    val presentationDeltaNs: Long?
        get() {
            val desired = desiredPresentTimeNs ?: return null
            val present = presentTimeNs ?: return null
            if (desired <= 0L || present <= 0L || present == PRESENTATION_TIME_UNKNOWN) return null
            return present - desired
        }

    val presentationStatus: String
        get() = when {
            desiredPresentTimeNs == null || presentTimeNs == null -> "not_exposed"
            desiredPresentTimeNs == 0L || presentTimeNs == 0L -> "unset"
            presentTimeNs == PRESENTATION_TIME_UNKNOWN -> "unknown"
            desiredPresentTimeNs < 0L || presentTimeNs < 0L -> "invalid"
            else -> "measured"
        }

    companion object {
        const val PRESENTATION_TIME_UNKNOWN = -1L
    }
}
