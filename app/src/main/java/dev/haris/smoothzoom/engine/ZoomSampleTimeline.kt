package dev.haris.smoothzoom.engine

/** Creates the deterministic time grid consumed by both sample-list and animator paths. */
internal object ZoomSampleTimeline {
    fun create(durationMs: Int, intervalMs: Int, maxSamples: Int): List<Int> {
        require(durationMs > 0)
        require(intervalMs > 0)
        val times = buildList {
            var elapsed = 0
            add(0)
            while (elapsed + intervalMs < durationMs) {
                elapsed += intervalMs
                add(elapsed)
                require(size < maxSamples) { "Generated schedule exceeds $maxSamples samples" }
            }
            add(durationMs)
        }
        require(times.size in 2..maxSamples) { "Generated schedule has an invalid sample count" }
        return times
    }
}
