package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalCubicZoomEngineTest {
    @Test fun preservesEndpointsAndDurationForZoomIn() {
        val samples = UniversalCubicZoomEngine.generate(1f, 12f, 650, BezierPoints(0.42f, 0f, 0.58f, 1f), 16)
        assertEquals(1f, samples.first().zoomRatio)
        assertEquals(12f, samples.last().zoomRatio)
        assertEquals(650, samples.dropLast(1).sumOf { it.delayToNextMs })
        assertTrue(samples.zipWithNext().all { it.second.zoomRatio >= it.first.zoomRatio })
        assertEquals(0, samples.last().delayToNextMs)
    }

    @Test fun logSpaceHasEqualMultiplicativeMidpoint() {
        val samples = UniversalCubicZoomEngine.generate(1f, 4f, 1000, BezierPoints(0f, 0f, 1f, 1f), 4)
        val midpoint = samples.first { it.elapsedMs == 500 }.zoomRatio
        assertTrue(kotlin.math.abs(midpoint - 2f) < 0.01f)
    }

    @Test fun valueAnimatorFractionMatchesLogarithmicZoomTrajectory() {
        val fraction = UniversalCubicZoomEngine.createLinearRatioMapper(
            1f, 4f, BezierPoints(0f, 0f, 1f, 1f)
        ).invoke(0.5f)
        // A linear ValueAnimator from 1x to 4x needs fraction 1/3 to land at the 2x
        // logarithmic midpoint.
        assertTrue(kotlin.math.abs(fraction - (1f / 3f)) < 0.001f)
    }


    @Test fun sampleListAndValueAnimatorFallbackFollowTheSameLogTrajectory() {
        val points = BezierPoints(0.42f, 0f, 0.20f, 1f)
        val start = 30f
        val end = 0.5f
        val duration = 1_000
        val samples = UniversalCubicZoomEngine.generate(start, end, duration, points, 4)
        val fallback = UniversalCubicZoomEngine.createLinearRatioMapper(start, end, points)
        for (sample in samples) {
            val t = sample.elapsedMs.toFloat() / duration.toFloat()
            val fraction = fallback(t)
            val reconstructedRatio = start + (end - start) * fraction
            assertTrue("fallback/sample trajectory mismatch at ${sample.elapsedMs}ms", kotlin.math.abs(reconstructedRatio - sample.zoomRatio) <= 2e-4f)
        }
    }

    @Test fun multiplicativeMidpointIsSymmetricForBothZoomDirections() {
        val points = BezierPoints(0f, 0f, 1f, 1f)
        val zoomIn = UniversalCubicZoomEngine.generate(0.5f, 32f, 1_000, points, 4)
        val zoomOut = UniversalCubicZoomEngine.generate(32f, 0.5f, 1_000, points, 4)
        val zoomInMid = zoomIn.single { it.elapsedMs == 500 }.zoomRatio
        val zoomOutMid = zoomOut.single { it.elapsedMs == 500 }.zoomRatio
        assertTrue(kotlin.math.abs(zoomInMid - 4f) < 1e-4f)
        assertTrue(kotlin.math.abs(zoomOutMid - 4f) < 1e-4f)
    }

    @Test fun preservesMonotonicZoomOut() {
        val samples = UniversalCubicZoomEngine.generate(12f, 0.5f, 500, BezierPoints(0.42f, 0f, 0.58f, 1f), 16)
        assertEquals(12f, samples.first().zoomRatio)
        assertEquals(0.5f, samples.last().zoomRatio)
        assertTrue(samples.zipWithNext().all { it.second.zoomRatio <= it.first.zoomRatio })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsReversingBezierYCurve() {
        UniversalCubicZoomEngine.generate(1f, 4f, 500, BezierPoints(0.4f, 1.1f, 0.6f, 0.1f), 16)
    }

    @Test fun evaluatesCubicBezierInTimeSpaceWithHighPrecision() {
        val progress = dev.haris.smoothzoom.util.UniversalCubicBezier.transform(
            0.5f, BezierPoints(0f, 0f, 1f, 1f)
        )
        assertTrue(kotlin.math.abs(progress - 0.5f) < 0.00001f)
    }

    @Test fun analyticallyAcceptsMonotoneCurveEvenWhenControlPointsDescend() {
        // A descending control polygon does not necessarily mean the Bézier itself reverses.
        // The derivative minimum, not control-point ordering, determines monotonicity.
        assertTrue(dev.haris.smoothzoom.util.UniversalCubicBezier.isMonotoneCoordinate(0.95f, 0.05f))
    }

    @Test fun rejectsOutOfBoundsBezierCoordinatesBeforeRuntime() {
        assertFalse(dev.haris.smoothzoom.util.UniversalCubicBezier.isMonotoneCoordinate(1.2f, -0.2f))
    }
}
