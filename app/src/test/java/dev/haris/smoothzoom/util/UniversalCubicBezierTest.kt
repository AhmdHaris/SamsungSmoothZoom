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
    fun inverseSolverMatchesIndependentBracketedReferenceAcrossDenseTimeGrid() {
        val profiles = listOf(
            BezierPoints(0.42f, 0f, 0.20f, 1f),
            BezierPoints(0.25f, 0.10f, 0.75f, 0.90f),
            BezierPoints(0.95f, 0.05f, 0.05f, 0.95f),
            BezierPoints(0f, 0f, 1f, 1f)
        )
        profiles.forEach { points ->
            UniversalCubicBezier.validate(points)
            for (index in 0..10_000) {
                val x = index / 10_000f
                val actual = UniversalCubicBezier.transform(x, points).toDouble()
                val expected = independentReference(x.toDouble(), points)
                assertEquals("x=$x points=$points", expected, actual, 2.5e-6)
            }
        }
    }

    @Test
    fun endpointAndDirectionPropertiesHoldForZoomOutAsWellAsZoomIn() {
        val points = BezierPoints(0.33f, 0.02f, 0.67f, 0.98f)
        var lastZoomIn = 1.0
        var lastZoomOut = 12.0
        for (index in 0..4_000) {
            val progress = UniversalCubicBezier.transform(index / 4_000f, points).toDouble()
            val zoomIn = 1.0 + (12.0 - 1.0) * progress
            val zoomOut = 12.0 + (0.5 - 12.0) * progress
            assertTrue("zoom-in reversed at sample $index", zoomIn >= lastZoomIn)
            assertTrue("zoom-out reversed at sample $index", zoomOut <= lastZoomOut)
            lastZoomIn = zoomIn
            lastZoomOut = zoomOut
        }
        assertEquals(12.0, lastZoomIn, 1e-9)
        assertEquals(0.5, lastZoomOut, 1e-9)
    }

    private fun independentReference(x: Double, points: BezierPoints): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        fun cubic(t: Double, p1: Double, p2: Double): Double {
            val u = 1.0 - t
            return 3.0 * u * u * t * p1 + 3.0 * u * t * t * p2 + t * t * t
        }
        var low = 0.0
        var high = 1.0
        repeat(100) {
            val mid = (low + high) * 0.5
            if (cubic(mid, points.x1.toDouble(), points.x2.toDouble()) < x) low = mid else high = mid
        }
        return cubic((low + high) * 0.5, points.y1.toDouble(), points.y2.toDouble())
    }


    @Test
    fun safeguardedNewtonHandlesFlatEndpointSlopesAndNearlyDegenerateMonotoneCurves() {
        val profiles = listOf(
            BezierPoints(0f, 0f, 0f, 1f),
            BezierPoints(1f, 0f, 1f, 1f),
            BezierPoints(0.0001f, 0f, 0.0002f, 1f),
            BezierPoints(0.9998f, 0f, 0.9999f, 1f),
            BezierPoints(0.95f, 0.05f, 0.05f, 0.95f)
        )
        profiles.forEach { points ->
            UniversalCubicBezier.validate(points)
            for (index in 0..20_000) {
                val x = index / 20_000f
                val actual = UniversalCubicBezier.transform(x, points).toDouble()
                val expected = independentReference(x.toDouble(), points)
                assertEquals("flat-slope parity x=$x points=$points", expected, actual, 3e-6)
            }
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
