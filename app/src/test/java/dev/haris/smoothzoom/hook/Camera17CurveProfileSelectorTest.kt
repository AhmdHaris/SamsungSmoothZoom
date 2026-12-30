package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.Camera17ZoomProfile
import dev.haris.smoothzoom.config.Camera17ZoomSettings
import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.config.ZoomCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Camera17CurveProfileSelectorTest {
    @Test
    fun lensSwitchProfileIsSelectedOnlyForCorrelatedLensCommandAndExplicitOptIn() {
        val config = AppConfig(
            lensSwitchDurationMs = 420,
            lensSwitchCurve = ZoomCurve.SMOOTH,
            lensX1 = 0.42f, lensY1 = 0f, lensX2 = 0.20f, lensY2 = 1f,
            camera17 = Camera17ZoomSettings(
                enabled = true,
                lensTransitionCurveEnabled = true,
                zoomIn = Camera17ZoomProfile(durationMs = 700, curve = ZoomCurve.LINEAR, bezier = BezierPoints(0f, 0f, 1f, 1f))
            )
        )
        val selected = Camera17CurveProfileSelector.select(1000, 500, "BACK_CAMERA_WIDE", config)
        assertEquals(Camera17CurveProfileSelector.KIND_LENS_SWITCH, selected.kind)
        assertEquals(420, selected.profile.durationMs)
        assertEquals(ZoomCurve.SMOOTH, selected.profile.curve)
        assertEquals(0.20f, selected.profile.bezier.x2, 0f)
    }

    @Test
    fun ordinaryZoomOutDoesNotUseLensSwitchProfile() {
        val config = AppConfig(
            lensSwitchDurationMs = 420,
            camera17 = Camera17ZoomSettings(enabled = true, lensTransitionCurveEnabled = true)
        )
        val selected = Camera17CurveProfileSelector.select(12000, 500, null, config)
        assertEquals(Camera17CurveProfileSelector.KIND_ZOOM_OUT, selected.kind)
        assertEquals(config.camera17.zoomOut, selected.profile)
    }

    @Test
    fun lensCommandDoesNotOverrideWhenLensSwitchToggleIsOff() {
        val config = AppConfig(camera17 = Camera17ZoomSettings(enabled = true, lensTransitionCurveEnabled = false))
        val selected = Camera17CurveProfileSelector.select(500, 1000, "BACK_CAMERA_MAIN", config)
        assertEquals(Camera17CurveProfileSelector.KIND_ZOOM_IN, selected.kind)
        assertEquals(config.camera17.zoomIn, selected.profile)
    }

    @Test
    fun defaultLensSwitchOptionRemainsOff() {
        assertFalse(AppConfig().camera17.lensTransitionCurveEnabled)
        assertTrue(AppConfig().camera17.enabled.not())
    }
}
