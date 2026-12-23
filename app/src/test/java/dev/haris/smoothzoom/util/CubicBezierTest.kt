package dev.haris.smoothzoom.util

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CubicBezierTest {
    @Test
    fun linearCurveReturnsInputProgress() {
        val points = BezierPoints(0f, 0f, 1f, 1f)
        assertEquals(0f, CubicBezier.transform(0f, points), 0.0001f)
        assertEquals(0.25f, CubicBezier.transform(0.25f, points), 0.001f)
        assertEquals(0.5f, CubicBezier.transform(0.5f, points), 0.001f)
        assertEquals(0.75f, CubicBezier.transform(0.75f, points), 0.001f)
        assertEquals(1f, CubicBezier.transform(1f, points), 0.0001f)
    }

    @Test
    fun easeInOutIsSymmetricAtMidpoint() {
        val points = BezierPoints(0.42f, 0f, 0.58f, 1f)
        assertEquals(0.5f, CubicBezier.transform(0.5f, points), 0.01f)
    }

    @Test
    fun smoothReferenceCurveHasCorrectEndpoints() {
        val points = BezierPoints(0.42f, 0f, 0.20f, 1f)
        assertEquals(0f, CubicBezier.transform(0f, points), 0.0001f)
        assertEquals(1f, CubicBezier.transform(1f, points), 0.0001f)
    }

    @Test
    fun smoothReferenceCurveProducesIncreasingProgress() {
        val points = BezierPoints(0.42f, 0f, 0.20f, 1f)
        var previous = 0f
        for (step in 1..100) {
            val current = CubicBezier.transform(step / 100f, points)
            assertTrue("Curve moved backwards at step $step", current >= previous)
            previous = current
        }
    }

    @Test
    fun nonFiniteInputAndControlPointsStayFinite() {
        val points = BezierPoints(Float.NaN, Float.POSITIVE_INFINITY, -1f, 2f)
        assertEquals(0f, CubicBezier.transform(Float.NaN, points), 0.0001f)
        val result = CubicBezier.transform(0.5f, points)
        assertTrue(result.isFinite())
        assertTrue(result in 0f..1f)
    }
}
