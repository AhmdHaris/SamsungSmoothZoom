package dev.haris.smoothzoom.engine

/**
 * Converts continuous zoom-ratio samples into the integer zoom-level domain consumed by
 * Camera 17's `l8.w` runner (`(ratio * 1000f).toInt()`).
 *
 * The conversion intentionally mirrors Samsung's float-to-int truncation. Consecutive samples
 * that quantize to the same integer level are coalesced by adding their delays to the previous
 * sample. The final endpoint is always retained as a separate zero-delay sentinel because the
 * Camera 17 runner uses that sentinel to terminate the Handler sequence.
 */
object Camera17ZoomLevelSchedule {
    data class QuantizedSample(
        val zoomLevel: Int,
        val zoomRatio: Float,
        val delayToNextMs: Int
    )

    private data class MutableSample(
        val zoomLevel: Int,
        val zoomRatio: Float,
        var delayToNextMs: Int
    )

    fun quantize(
        samples: List<UniversalCubicZoomEngine.Sample>,
        startLevel: Int,
        endLevel: Int
    ): List<QuantizedSample> {
        require(startLevel > 0 && endLevel > 0 && startLevel != endLevel) {
            "Camera 17 zoom levels must be positive and different"
        }
        require(samples.size >= 2) { "At least two source samples are required" }
        require(samples.first().delayToNextMs > 0) { "The initial sample must have a positive delay" }
        require(samples.last().delayToNextMs == 0) { "The final sample must be the zero-delay sentinel" }

        val expectedDuration = samples.dropLast(1).fold(0L) { total, sample ->
            require(sample.delayToNextMs > 0) { "Non-final sample delay must be positive" }
            total + sample.delayToNextMs
        }
        val zoomIn = endLevel > startLevel
        val minimumLevel = minOf(startLevel, endLevel)
        val maximumLevel = maxOf(startLevel, endLevel)
        val compacted = ArrayList<MutableSample>(samples.size)
        var previousLevel = startLevel

        samples.dropLast(1).forEachIndexed { index, source ->
            require(source.zoomRatio.isFinite() && source.zoomRatio > 0f)
            require(source.delayToNextMs > 0) { "Non-final sample delay must be positive" }
            var level = if (index == 0) startLevel else (source.zoomRatio * 1000f).toInt()
            level = level.coerceIn(minimumLevel, maximumLevel)
            level = if (zoomIn) maxOf(previousLevel, level) else minOf(previousLevel, level)
            val ratio = representLevel(level)
                ?: error("Zoom level $level cannot be represented by Camera 17 float samples")

            val previous = compacted.lastOrNull()
            if (previous != null && previous.zoomLevel == level) {
                previous.delayToNextMs = Math.addExact(previous.delayToNextMs, source.delayToNextMs)
            } else {
                compacted += MutableSample(level, ratio, source.delayToNextMs)
            }
            previousLevel = level
        }

        // Preserve a distinct terminal callback even when quantization has already reached the
        // target one or more samples earlier. Its zero delay is Camera 17's sequence terminator.
        val finalRatio = representLevel(endLevel)
            ?: error("Target zoom level $endLevel cannot be represented by Camera 17 float samples")
        compacted += MutableSample(endLevel, finalRatio, 0)

        val result = compacted.map { QuantizedSample(it.zoomLevel, it.zoomRatio, it.delayToNextMs) }
        validate(result, startLevel, endLevel, expectedDuration)
        return result
    }

    /**
     * Finds a Float whose exact Samsung conversion `(ratio * 1000f).toInt()` equals `level`.
     * One-ULP correction handles Float representations sitting just below an integer boundary.
     */
    fun representLevel(level: Int): Float? {
        if (level <= 0) return null
        var ratio = level.toFloat() / 1000f
        repeat(32) {
            val delivered = (ratio * 1000f).toInt()
            if (delivered == level) return ratio
            ratio = if (delivered < level) Math.nextUp(ratio) else Math.nextDown(ratio)
            if (!ratio.isFinite() || ratio <= 0f) return null
        }
        return ratio.takeIf { (it * 1000f).toInt() == level }
    }

    private fun validate(samples: List<QuantizedSample>, startLevel: Int, endLevel: Int, expectedDuration: Long) {
        require(samples.size >= 2)
        require(samples.first().zoomLevel == startLevel)
        require(samples.last().zoomLevel == endLevel)
        require(samples.all { (it.zoomRatio * 1000f).toInt() == it.zoomLevel }) {
            "Sample ratio does not map to its declared Samsung zoom level"
        }
        val zoomIn = endLevel > startLevel
        require(samples.zipWithNext().all { (first, second) ->
            if (zoomIn) second.zoomLevel >= first.zoomLevel else second.zoomLevel <= first.zoomLevel
        }) { "Quantized zoom schedule reverses direction" }
        require(samples.dropLast(1).all { it.delayToNextMs > 0 })
        require(samples.last().delayToNextMs == 0)
        val totalDelay = samples.dropLast(1).fold(0L) { total, sample -> total + sample.delayToNextMs }
        require(totalDelay == expectedDuration) { "Quantization changed total animation duration" }
    }
}
