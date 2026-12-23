package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.BezierPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Camera17ZoomLevelScheduleTest {
    @Test fun quantizationMatchesSamsungFloatToIntAndPreservesDuration() {
        val duration = 650
        val source = UniversalCubicZoomEngine.generate(
            1f, 4f, duration, BezierPoints(0.42f, 0f, 0.58f, 1f), 16
        )
        val result = Camera17ZoomLevelSchedule.quantize(source, 1000, 4000)

        assertEquals(1000, result.first().zoomLevel)
        assertEquals(4000, result.last().zoomLevel)
        assertTrue(result.all { (it.zoomRatio * 1000f).toInt() == it.zoomLevel })
        assertTrue(result.zipWithNext().all { it.second.zoomLevel >= it.first.zoomLevel })
        assertEquals(duration, result.dropLast(1).sumOf { it.delayToNextMs })
        assertEquals(0, result.last().delayToNextMs)
        assertTrue(result.dropLast(1).all { it.delayToNextMs > 0 })
    }

    @Test fun zoomOutIsMonotoneAndUsesTruncationDomain() {
        val duration = 517
        val source = UniversalCubicZoomEngine.generate(
            12f, 0.5f, duration, BezierPoints(0.33f, 0f, 0.67f, 1f), 16
        )
        val result = Camera17ZoomLevelSchedule.quantize(source, 12000, 500)

        assertEquals(12000, result.first().zoomLevel)
        assertEquals(500, result.last().zoomLevel)
        assertTrue(result.zipWithNext().all { it.second.zoomLevel <= it.first.zoomLevel })
        assertEquals(duration, result.dropLast(1).sumOf { it.delayToNextMs })
    }

    @Test fun coalescesRepeatedIntegerLevelsWithoutDroppingTimeOrTerminalSentinel() {
        val source = listOf(
            UniversalCubicZoomEngine.Sample(0, 1.0000f, 10),
            UniversalCubicZoomEngine.Sample(10, 1.0001f, 20),
            UniversalCubicZoomEngine.Sample(30, 1.0002f, 30),
            UniversalCubicZoomEngine.Sample(60, 1.0010f, 40),
            UniversalCubicZoomEngine.Sample(100, 1.0010f, 0)
        )
        val result = Camera17ZoomLevelSchedule.quantize(source, 1000, 1001)

        assertEquals(100, result.dropLast(1).sumOf { it.delayToNextMs })
        assertEquals(0, result.last().delayToNextMs)
        assertEquals(1001, result.last().zoomLevel)
        assertEquals(3, result.size)
        assertEquals(60, result.first().delayToNextMs)
        assertEquals(40, result[result.lastIndex - 1].delayToNextMs)
    }

    @Test fun retainsASeparateFinalSampleWhenTargetWasQuantizedEarly() {
        val source = listOf(
            UniversalCubicZoomEngine.Sample(0, 1.0f, 10),
            UniversalCubicZoomEngine.Sample(10, 1.001f, 10),
            UniversalCubicZoomEngine.Sample(20, 1.001f, 0)
        )
        val result = Camera17ZoomLevelSchedule.quantize(source, 1000, 1001)
        assertEquals(3, result.size)
        assertEquals(result[result.lastIndex - 1].zoomLevel, result.last().zoomLevel)
        assertEquals(0, result.last().delayToNextMs)
        assertEquals(20, result.dropLast(1).sumOf { it.delayToNextMs })
    }

    @Test fun exactLevelRepresentationMatchesSamsungConversion() {
        listOf(500, 1000, 1333, 2000, 3000, 12000, 30000, 100000).forEach { level ->
            val ratio = Camera17ZoomLevelSchedule.representLevel(level)
            assertTrue("level=$level ratio=$ratio", ratio != null)
            assertEquals(level, (ratio!! * 1000f).toInt())
        }
    }
}
