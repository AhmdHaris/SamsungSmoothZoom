package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomCurveSampleGeneratorTest {
    private val easeInOut = BezierPoints(0.42f, 0f, 0.58f, 1f)

    @Test
    fun scheduleStartsAndEndsAtExactRatios() {
        val samples = ZoomCurveSampleGenerator.generate(0.5f, 3f, 400, easeInOut)
        assertEquals(0.5f, samples.first().zoomRatio, 0f)
        assertEquals(3f, samples.last().zoomRatio, 0f)
        assertEquals(500, samples.first().zoomLevel)
        assertEquals(3000, samples.last().zoomLevel)
        assertEquals(0, samples.last().delayToNextMs)
    }

    @Test
    fun sampleDelaysSumToRequestedDurationIncludingFinalPartialInterval() {
        val samples = ZoomCurveSampleGenerator.generate(1f, 10f, 403, easeInOut, intervalMs = 16)
        assertEquals(403, samples.dropLast(1).sumOf { it.delayToNextMs })
        assertEquals(403, samples.last().elapsedMs)
        assertEquals(3, samples[samples.lastIndex - 1].delayToNextMs)
    }

    @Test
    fun increasingAndDecreasingSchedulesAreMonotonic() {
        val increasing = ZoomCurveSampleGenerator.generate(0.5f, 30f, 650, easeInOut)
        val decreasing = ZoomCurveSampleGenerator.generate(30f, 0.5f, 650, easeInOut)
        assertTrue(increasing.zipWithNext().all { (a, b) -> b.zoomRatio >= a.zoomRatio })
        assertTrue(decreasing.zipWithNext().all { (a, b) -> b.zoomRatio <= a.zoomRatio })
    }

    @Test
    fun sameStartAndEndProducesSingleNoOpPoint() {
        val samples = ZoomCurveSampleGenerator.generate(1f, 1f, 400, easeInOut)
        assertEquals(1, samples.size)
        assertEquals(0, samples.single().delayToNextMs)
    }

    @Test
    fun zoomLevelUsesSamsungFloatToIntTruncation() {
        val samples = ZoomCurveSampleGenerator.generate(1f, 1.004f, 100, easeInOut, intervalMs = 100)
        assertEquals((samples.last().zoomRatio * 1000f).toInt(), samples.last().zoomLevel)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveRatio() {
        ZoomCurveSampleGenerator.generate(0f, 2f, 400, easeInOut)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidInterval() {
        ZoomCurveSampleGenerator.generate(1f, 2f, 400, easeInOut, intervalMs = 1)
    }
}
