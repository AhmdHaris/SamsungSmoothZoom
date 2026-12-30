package dev.haris.smoothzoom.ui

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.ui.components.CurveEditorMath
import dev.haris.smoothzoom.util.UniversalCubicBezier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveEditorMathTest {
    @Test
    fun normalizedGraphCoordinatesRoundTrip() {
        val point = CurveEditorMath.graphPoint(225f, 75f, 300f, 150f)
        assertNotNull(point)
        assertEquals(0.75f, point!!.x, 1e-6f)
        assertEquals(0.5f, point.y, 1e-6f)
        val screen = CurveEditorMath.screenPoint(point, 300f, 150f)
        assertEquals(225f, screen.x, 1e-6f)
        assertEquals(75f, screen.y, 1e-6f)
    }

    @Test
    fun graphRejectsDegenerateViewport() {
        assertNull(CurveEditorMath.graphPoint(12f, 12f, 0f, 100f))
        assertNull(CurveEditorMath.graphPoint(12f, 12f, 100f, Float.NaN))
    }

    @Test
    fun movingControlHandlePreservesRuntimeMonotonicity() {
        val original = BezierPoints(0.42f, 0f, 0.58f, 1f)
        val accepted = CurveEditorMath.moveHandle(
            original,
            CurveEditorMath.Handle.FIRST,
            CurveEditorMath.NormalizedPoint(0.31f, 0.12f)
        )
        assertNotNull(accepted)
        UniversalCubicBezier.validate(accepted!!)
        assertEquals(0.31f, accepted.x1, 0f)
        assertEquals(0.12f, accepted.y1, 0f)
    }

    @Test
    fun movingHandleRejectsNonFiniteCandidateInsteadOfPersistingIt() {
        val original = BezierPoints(0.42f, 0f, 0.58f, 1f)
        val rejected = CurveEditorMath.moveHandle(
            original,
            CurveEditorMath.Handle.FIRST,
            CurveEditorMath.NormalizedPoint(Float.NaN, 0.2f)
        )
        assertNull(rejected)
        assertFalseValidity(BezierPoints(Float.NaN, 0f, 0.58f, 1f))
    }

    private fun assertFalseValidity(points: BezierPoints) {
        assertEquals(false, CurveEditorMath.isValid(points))
    }

    @Test
    fun allBuiltInPresetsHaveFiniteMonotoneOutput() {
        val presets = listOf(
            BezierPoints(0f, 0f, 1f, 1f),
            BezierPoints(0.42f, 0f, 1f, 1f),
            BezierPoints(0f, 0f, 0.58f, 1f),
            BezierPoints(0.42f, 0f, 0.58f, 1f),
            BezierPoints(0.42f, 0f, 0.20f, 1f)
        )
        presets.forEach { points ->
            UniversalCubicBezier.validate(points)
            var previous = 0f
            for (i in 0..1000) {
                val current = UniversalCubicBezier.transform(i / 1000f, points)
                assertTrue(current.isFinite())
                assertTrue("Curve reversed at sample $i for $points", current + 1e-6f >= previous)
                previous = current
            }
            assertEquals(0f, UniversalCubicBezier.transform(0f, points), 0f)
            assertEquals(1f, UniversalCubicBezier.transform(1f, points), 0f)
        }
    }


    @Test
    fun nearestHandleRejectsNonFiniteAndDegenerateGeometry() {
        val points = BezierPoints(0.42f, 0f, 0.58f, 1f)
        assertNull(CurveEditorMath.nearestHandle(points, Float.NaN, 20f, 300f, 150f, 32f))
        assertNull(CurveEditorMath.nearestHandle(points, 20f, 20f, 0f, 150f, 32f))
        assertNull(CurveEditorMath.nearestHandle(points, 20f, 20f, 300f, 150f, Float.NaN))
    }

    @Test
    fun editorEvaluationMatchesRuntimeSolverAtDenseTimeGrid() {
        val points = BezierPoints(0.31f, 0.12f, 0.76f, 0.91f)
        UniversalCubicBezier.validate(points)
        for (i in 0..10_000) {
            val elapsed = i / 10_000f
            assertEquals(
                UniversalCubicBezier.transform(elapsed, points),
                CurveEditorMath.evaluate(points, elapsed),
                0f
            )
        }
    }


}
