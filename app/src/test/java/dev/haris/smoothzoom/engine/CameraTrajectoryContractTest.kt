package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the intentionally different Camera 16 and Camera 17 zoom-ratio trajectory laws. */
class CameraTrajectoryContractTest {
    private val linearTime = BezierPoints(0f, 0f, 1f, 1f)

    @Test
    fun camera16KeepsLinearRatioMidpointWhileCamera17UsesGeometricMidpoint() {
        val camera16 = ZoomCurveSampleGenerator.generate(
            startRatio = 1f,
            endRatio = 4f,
            durationMs = 100,
            points = linearTime,
            intervalMs = 50
        )
        val camera17 = UniversalCubicZoomEngine.generate(
            startRatio = 1f,
            endRatio = 4f,
            durationMs = 100,
            points = linearTime,
            intervalMs = 50
        )

        assertEquals(2.5f, camera16.single { it.elapsedMs == 50 }.zoomRatio, 1e-6f)
        assertEquals(2.0f, camera17.single { it.elapsedMs == 50 }.zoomRatio, 1e-5f)
        assertEquals(2.0, kotlin.math.sqrt(1.0 * 4.0), 0.0)
    }

    @Test
    fun bothTrajectoryLawsPreserveExactEndpointsAndTheirOwnDirection() {
        val camera16In = ZoomCurveSampleGenerator.generate(1f, 12f, 517, linearTime, 16)
        val camera16Out = ZoomCurveSampleGenerator.generate(12f, 0.5f, 517, linearTime, 16)
        val camera17In = UniversalCubicZoomEngine.generate(1f, 12f, 517, linearTime, 16)
        val camera17Out = UniversalCubicZoomEngine.generate(12f, 0.5f, 517, linearTime, 16)

        listOf(camera16In.first().zoomRatio, camera17In.first().zoomRatio).forEach { assertEquals(1f, it, 0f) }
        listOf(camera16In.last().zoomRatio, camera17In.last().zoomRatio).forEach { assertEquals(12f, it, 0f) }
        listOf(camera16Out.first().zoomRatio, camera17Out.first().zoomRatio).forEach { assertEquals(12f, it, 0f) }
        listOf(camera16Out.last().zoomRatio, camera17Out.last().zoomRatio).forEach { assertEquals(0.5f, it, 0f) }
        assertTrue(camera16In.zipWithNext().all { it.second.zoomRatio >= it.first.zoomRatio })
        assertTrue(camera16Out.zipWithNext().all { it.second.zoomRatio <= it.first.zoomRatio })
        assertTrue(camera17In.zipWithNext().all { it.second.zoomRatio >= it.first.zoomRatio })
        assertTrue(camera17Out.zipWithNext().all { it.second.zoomRatio <= it.first.zoomRatio })
    }
}
