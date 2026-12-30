package dev.haris.smoothzoom.engine

/** Postconditions for a complete generated schedule. Fails closed before any adapter injection. */
internal object ZoomSampleScheduleValidator {
    fun validate(
        samples: List<UniversalCubicZoomEngine.Sample>,
        startRatio: Float,
        endRatio: Float,
        durationMs: Int
    ) {
        require(samples.size >= 2) { "Generated schedule must contain at least two samples" }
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
        require(samples.zipWithNext().all { (a, b) -> b.elapsedMs > a.elapsedMs }) {
            "Sample timestamps must be strictly increasing"
        }
    }
}
