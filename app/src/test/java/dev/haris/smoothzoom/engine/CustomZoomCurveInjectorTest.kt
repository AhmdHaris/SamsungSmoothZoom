package dev.haris.smoothzoom.engine

import C2.w
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.ZoomCurve
import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayList

class CustomZoomCurveInjectorTest {
    private fun native() = arrayListOf(w(1f, 16), w(2f, 16), w(3f, 0))

    @Test fun disabledReturnsNativeDecision() {
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000, AppConfig(), w::class.java)
        assertFalse(result.applied)
        assertEquals("disabled", result.reason)
        assertNull(result.replacement)
    }

    @Test fun zoomInUsesIndependentDurationAndBezier() {
        val config = AppConfig(customEngineEnabled = true, durationMs = 650, sampleIntervalMs = 16,
            curve = ZoomCurve.CUSTOM, x1 = 0.2f, y1 = 0f, x2 = 0.8f, y2 = 1f)
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000, config, w::class.java)
        assertTrue(result.detail, result.applied)
        val samples = result.replacement!!
        assertEquals(1f, (samples.first() as w).a, 0.00001f)
        assertEquals(3f, (samples.last() as w).a, 0.00001f)
        assertEquals(650, samples.dropLast(1).sumOf { (it as w).b })
        assertEquals(0, (samples.last() as w).b)
        assertEquals(42, samples.size)
    }

    @Test fun zoomOutUsesSeparateDurationAndCurve() {
        val config = AppConfig(customEngineEnabled = true, durationMs = 900, zoomOutDurationMs = 500,
            sampleIntervalMs = 20, zoomOutCurve = ZoomCurve.LINEAR,
            zoomOutX1 = 0f, zoomOutY1 = 0f, zoomOutX2 = 1f, zoomOutY2 = 1f)
        val result = CustomZoomCurveInjector.build(native(), 3000, 1000, config, w::class.java)
        assertTrue(result.detail, result.applied)
        assertTrue(result.detail.contains("durationMs=500"))
        assertEquals(500, result.replacement!!.dropLast(1).sumOf { (it as w).b })
        assertEquals(26, result.replacement.size)
    }

    @Test fun invalidZoomRangeFailsOpen() {
        val result = CustomZoomCurveInjector.build(native(), 1000, 1000,
            AppConfig(customEngineEnabled = true), w::class.java)
        assertFalse(result.applied)
        assertEquals("invalid_zoom_range", result.reason)
    }

    @Test fun invalidDurationFailsOpen() {
        val config = AppConfig(customEngineEnabled = true, durationMs = 50)
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000, config, w::class.java)
        assertFalse(result.applied)
        assertEquals("invalid_duration", result.reason)
    }

    @Test fun invalidSampleIntervalFailsOpen() {
        val config = AppConfig(customEngineEnabled = true, sampleIntervalMs = 2)
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000, config, w::class.java)
        assertFalse(result.applied)
        assertEquals("invalid_sample_interval", result.reason)
    }

    @Test fun invalidBezierControlPointsFailOpen() {
        val config = AppConfig(customEngineEnabled = true, x1 = Float.NaN)
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000, config, w::class.java)
        assertFalse(result.applied)
        assertEquals("invalid_bezier_control_points", result.reason)
    }

    @Test fun malformedNativeResultFailsOpen() {
        val result = CustomZoomCurveInjector.build(Any(), 1000, 3000,
            AppConfig(customEngineEnabled = true), w::class.java)
        assertFalse(result.applied)
        assertEquals("native_result_not_arraylist", result.reason)
    }

    @Test fun nativeCurveTooShortFailsOpen() {
        val result = CustomZoomCurveInjector.build(arrayListOf(w(1f, 0)), 1000, 3000,
            AppConfig(customEngineEnabled = true), w::class.java)
        assertFalse(result.applied)
        assertEquals("native_curve_too_short", result.reason)
    }

    @Test fun finalSampleSurvivesSamsungFloatToIntTruncation() {
        val config = AppConfig(customEngineEnabled = true, durationMs = 650, sampleIntervalMs = 16)
        val result = CustomZoomCurveInjector.build(native(), 1000, 1004, config, w::class.java)
        assertTrue(result.detail, result.applied)
        val last = result.replacement!!.last() as w
        assertEquals(1004, (last.a * 1000f).toInt())
        assertTrue(result.detail.contains("finalDeliveredZoomLevel=1004"))
    }

    @Test fun wrongSamsungSampleClassFailsOpen() {
        val result = CustomZoomCurveInjector.build(native(), 1000, 3000,
            AppConfig(customEngineEnabled = true), String::class.java)
        assertFalse(result.applied)
        assertEquals("unexpected_sample_class", result.reason)
    }
}
