package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the high-precision solver used by UniversalCubicZoomEngine, not Camera 16's legacy helper. */
class UniversalCubicBezierTest {
    @Test
    fun linearCurvePreservesTimeProgress() {
        val points = BezierPoints(0f, 0f, 1f, 1f)
        for (step in 0..100) {
            val input = step / 100f
            assertEquals(input, UniversalCubicBezier.transform(input, points), 0.00002f)
        }
    }

    @Test
    fun smoothCurveHasExactEndpointsAndMonotoneProgress() {
        val points = BezierPoints(0.42f, 0f, 0.20f, 1f)
        assertEquals(0f, UniversalCubicBezier.transform(0f, points), 0f)
        assertEquals(1f, UniversalCubicBezier.transform(1f, points), 0f)
        var previous = 0f
        for (step in 1..1000) {
            val current = UniversalCubicBezier.transform(step / 1000f, points)
            assertTrue("Curve moved backwards at step $step", current >= previous)
            previous = current
        }
    }

    @Test
    fun analyticallyAcceptsMonotoneCurveWithDescendingControlPolygon() {
        assertTrue(UniversalCubicBezier.isMonotoneCoordinate(0.95f, 0.05f))
    }

    @Test
    fun rejectsNonFiniteOrOutOfRangeControls() {
        assertFalse(UniversalCubicBezier.isMonotoneCoordinate(Float.NaN, 0.5f))
        assertFalse(UniversalCubicBezier.isMonotoneCoordinate(1.2f, -0.2f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeYControls() {
        UniversalCubicBezier.validate(BezierPoints(0.4f, 1.2f, 0.6f, -0.2f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonFiniteControlPoints() {
        UniversalCubicBezier.validate(BezierPoints(Float.NaN, 0f, 0.6f, 1f))
    }

    @Test
    fun nonFiniteInputFailsToZeroAndEndpointsAreClamped() {
        val points = BezierPoints(0.42f, 0f, 0.2f, 1f)
        assertEquals(0f, UniversalCubicBezier.transform(Float.NaN, points), 0f)
        assertEquals(0f, UniversalCubicBezier.transform(-1f, points), 0f)
        assertEquals(1f, UniversalCubicBezier.transform(2f, points), 0f)
    }
}
