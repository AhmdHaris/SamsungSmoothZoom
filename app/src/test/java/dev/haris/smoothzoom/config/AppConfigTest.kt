package dev.haris.smoothzoom.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigTest {
    @Test
    fun smoothPresetMatchesReferenceBezierCurve() {
        val config = AppConfig().withLensSwitchPreset(ZoomCurve.SMOOTH)
        assertEquals(ZoomCurve.SMOOTH, config.lensSwitchCurve)
        assertEquals(0.42f, config.lensX1, 0.0001f)
        assertEquals(0.00f, config.lensY1, 0.0001f)
        assertEquals(0.20f, config.lensX2, 0.0001f)
        assertEquals(1.00f, config.lensY2, 0.0001f)
    }

    @Test
    fun schemaFiveRoundTripPreservesIndependentCamera16AndCamera17Profiles() {
        val original = AppConfig(
            durationMs = 403,
            curve = ZoomCurve.CUSTOM,
            x1 = 0.31f,
            y1 = 0.12f,
            x2 = 0.77f,
            y2 = 0.91f,
            lensSwitchDurationMs = 275,
            lensSwitchCurve = ZoomCurve.CUSTOM,
            lensX1 = 0.42f,
            lensY1 = 0.00f,
            lensX2 = 0.20f,
            lensY2 = 1.00f,
            profileName = "Lens test",
            customEngineEnabled = true,
            sampleIntervalMs = 12,
            zoomOutDurationMs = 725,
            zoomOutCurve = ZoomCurve.CUSTOM,
            zoomOutX1 = 0.25f, zoomOutY1 = 0.1f, zoomOutX2 = 0.7f, zoomOutY2 = 0.9f,
            camera17 = Camera17ZoomSettings(
                enabled = true,
                zoomIn = Camera17ZoomProfile(850, ZoomCurve.CUSTOM, BezierPoints(0.2f, 0.1f, 0.8f, 0.95f)),
                zoomOut = Camera17ZoomProfile(420, ZoomCurve.EASE_OUT, BezierPoints(0f, 0f, 0.58f, 1f)),
                sampleIntervalMs = 12
            )
        )

        val restored = AppConfig.fromJson(original.toJson())
        assertEquals(original.durationMs, restored.durationMs)
        assertEquals(original.curve, restored.curve)
        assertEquals(original.x1, restored.x1, 0.0001f)
        assertEquals(original.y1, restored.y1, 0.0001f)
        assertEquals(original.x2, restored.x2, 0.0001f)
        assertEquals(original.y2, restored.y2, 0.0001f)
        assertEquals(original.lensSwitchDurationMs, restored.lensSwitchDurationMs)
        assertEquals(original.lensSwitchCurve, restored.lensSwitchCurve)
        assertEquals(original.lensX1, restored.lensX1, 0.0001f)
        assertEquals(original.lensY1, restored.lensY1, 0.0001f)
        assertEquals(original.lensX2, restored.lensX2, 0.0001f)
        assertEquals(original.lensY2, restored.lensY2, 0.0001f)
        assertEquals(original.profileName, restored.profileName)
        assertEquals(original.customEngineEnabled, restored.customEngineEnabled)
        assertEquals(original.sampleIntervalMs, restored.sampleIntervalMs)
        assertEquals(original.zoomOutDurationMs, restored.zoomOutDurationMs)
        assertEquals(original.zoomOutCurve, restored.zoomOutCurve)
        assertEquals(original.zoomOutX1, restored.zoomOutX1, 0.0001f)
        assertEquals(original.zoomOutY1, restored.zoomOutY1, 0.0001f)
        assertEquals(original.zoomOutX2, restored.zoomOutX2, 0.0001f)
        assertEquals(original.zoomOutY2, restored.zoomOutY2, 0.0001f)
        assertEquals(original.camera17, restored.camera17)
    }

    @Test
    fun schemaTwoConfigMigratesWithDefaultZoomOutAndLensSwitchSettings() {
        val schemaTwo = JSONObject()
            .put("schemaVersion", 2)
            .put("durationMs", 700)
            .put("curve", ZoomCurve.EASE_OUT.name)
            .put("bezier", JSONObject().put("x1", 0.1).put("y1", 0.2).put("x2", 0.8).put("y2", 1.0))
            .put("profileName", "Old profile")

        val restored = AppConfig.fromJson(schemaTwo)
        assertEquals(700, restored.durationMs)
        assertEquals(ZoomCurve.EASE_OUT, restored.curve)
        assertEquals(300, restored.lensSwitchDurationMs)
        assertEquals(ZoomCurve.EASE_IN_OUT, restored.lensSwitchCurve)
        assertEquals("Old profile", restored.profileName)
        assertTrue(restored.toJson().optInt("schemaVersion") == 5)
    }

    @Test
    fun legacyDesignSystemKeyIsIgnoredAndNoLongerSerialized() {
        val legacy = JSONObject()
            .put("schemaVersion", 4)
            .put("designSystem", "MATERIAL3")
            .put("themeMode", "DARK")
        val restored = AppConfig.fromJson(legacy)
        assertEquals(ThemeMode.DARK, restored.themeMode)
        assertTrue(!restored.toJson().has("designSystem"))
    }

    @Test
    fun importedValuesAreClampedToSupportedRanges() {
        val imported = JSONObject()
            .put("schemaVersion", 3)
            .put("durationMs", 9000)
            .put("lensSwitch", JSONObject()
                .put("durationMs", 25)
                .put("bezier", JSONObject().put("x1", -4.0).put("y1", 0.0).put("x2", 4.0).put("y2", 1.0)))

        val restored = AppConfig.fromJson(imported)
        assertEquals(AppConfig.MAX_DURATION_MS, restored.durationMs)
        assertEquals(AppConfig.MIN_LENS_DURATION_MS, restored.lensSwitchDurationMs)
        assertEquals(0f, restored.lensX1, 0f)
        assertEquals(1f, restored.lensX2, 0f)
    }

    @Test
    fun schemaThreeMigratesWithCustomEngineDisabledAndIndependentZoomOutDefaults() {
        val schemaThree = JSONObject()
            .put("schemaVersion", 3)
            .put("durationMs", 650)
            .put("curve", ZoomCurve.EASE_IN_OUT.name)
        val restored = AppConfig.fromJson(schemaThree)
        assertEquals(false, restored.customEngineEnabled)
        assertEquals(16, restored.sampleIntervalMs)
        assertEquals(500, restored.zoomOutDurationMs)
        assertEquals(ZoomCurve.EASE_IN_OUT, restored.zoomOutCurve)
        assertEquals(5, restored.toJson().optInt("schemaVersion"))
    }

    @Test
    fun customEngineDefaultsOffAndSampleIntervalIsClamped() {
        val imported = JSONObject().put("schemaVersion", 4)
            .put("customEngineEnabled", false).put("sampleIntervalMs", 1)
            .put("zoomOut", JSONObject().put("durationMs", 9000))
        val restored = AppConfig.fromJson(imported)
        assertEquals(false, restored.customEngineEnabled)
        assertEquals(AppConfig.MIN_SAMPLE_INTERVAL_MS, restored.sampleIntervalMs)
        assertEquals(AppConfig.MAX_DURATION_MS, restored.zoomOutDurationMs)
    }

    @Test
    fun camera17EngineHasSeparateOptInAndDoesNotReuseCamera16Toggle() {
        val defaults = AppConfig()
        assertFalse(defaults.camera17.enabled)
        assertFalse(defaults.camera17.lensTransitionCurveEnabled)
        val configured = defaults.copy(
            customEngineEnabled = true,
            camera17 = Camera17ZoomSettings(
                enabled = true,
                sampleIntervalMs = 8,
                lensTransitionCurveEnabled = true
            )
        )
        val restored = AppConfig.fromJson(configured.toJson())
        assertEquals(true, restored.customEngineEnabled)
        assertEquals(true, restored.camera17.enabled)
        assertEquals(8, restored.camera17.sampleIntervalMs)
        assertTrue(restored.camera17.lensTransitionCurveEnabled)
        assertEquals(true, restored.toJson().getJSONObject("camera17").getBoolean("lensTransitionCurveEnabled"))
        assertEquals(650, restored.camera17.zoomIn.durationMs)
        assertEquals(500, restored.camera17.zoomOut.durationMs)

        val camera17Only = AppConfig.fromJson(AppConfig(
            customEngineEnabled = false,
            camera17 = Camera17ZoomSettings(enabled = true)
        ).toJson())
        assertFalse(camera17Only.customEngineEnabled)
        assertEquals(true, camera17Only.camera17.enabled)
        assertFalse(camera17Only.camera17.lensTransitionCurveEnabled)

        val legacy = AppConfig.fromJson(JSONObject().put("schemaVersion", 4).put("customEngineEnabled", true))
        assertEquals(true, legacy.customEngineEnabled)
        assertFalse(legacy.camera17.enabled)
    }

    @Test
    fun camera17ImportedProfilesAreClampedIndependently() {
        val imported = JSONObject()
            .put("schemaVersion", 5)
            .put("customEngineEnabled", false)
            .put("camera17", JSONObject()
                .put("enabled", true)
                .put("sampleIntervalMs", 1)
                .put("zoomIn", JSONObject()
                    .put("durationMs", 9000)
                    .put("bezier", JSONObject().put("x1", -2.0).put("y1", 0.2).put("x2", 2.0).put("y2", 0.9))))
        val restored = AppConfig.fromJson(imported)
        assertTrue(restored.camera17.enabled)
        assertEquals(AppConfig.MAX_DURATION_MS, restored.camera17.zoomIn.durationMs)
        assertEquals(AppConfig.MIN_SAMPLE_INTERVAL_MS, restored.camera17.sampleIntervalMs)
        assertEquals(0f, restored.camera17.zoomIn.bezier.x1, 0f)
        assertEquals(1f, restored.camera17.zoomIn.bezier.x2, 0f)
        assertFalse(restored.customEngineEnabled)
    }

    @Test
    fun resetTuningRestoresDefaultsAndPreservesAppearance() {
        val custom = AppConfig(
            durationMs = 1200,
            curve = ZoomCurve.CUSTOM,
            x1 = 0.1f, y1 = 0.2f, x2 = 0.8f, y2 = 0.9f,
            lensSwitchDurationMs = 900,
            lensSwitchCurve = ZoomCurve.SMOOTH,
            lensX1 = 0.42f, lensY1 = 0f, lensX2 = 0.2f, lensY2 = 1f,
            themeMode = ThemeMode.LIGHT,
            profileName = "Experimental",
            customEngineEnabled = true,
            sampleIntervalMs = 8,
            zoomOutDurationMs = 1400,
            zoomOutCurve = ZoomCurve.LINEAR,
            zoomOutX1 = 0f, zoomOutY1 = 0f, zoomOutX2 = 1f, zoomOutY2 = 1f,
            camera17 = Camera17ZoomSettings(
                enabled = true,
                zoomIn = Camera17ZoomProfile(
                    durationMs = 1900,
                    curve = ZoomCurve.CUSTOM,
                    bezier = BezierPoints(0.2f, 0.1f, 0.7f, 0.9f)
                ),
                zoomOut = Camera17ZoomProfile(
                    durationMs = 1700,
                    curve = ZoomCurve.LINEAR,
                    bezier = BezierPoints(0f, 0f, 1f, 1f)
                ),
                sampleIntervalMs = 8,
                lensTransitionCurveEnabled = true
            )
        )

        val reset = custom.resetTuningToDefaults()
        val defaults = AppConfig()
        assertEquals(defaults.durationMs, reset.durationMs)
        assertEquals(defaults.curve, reset.curve)
        assertEquals(defaults.x1, reset.x1, 0f)
        assertEquals(defaults.y1, reset.y1, 0f)
        assertEquals(defaults.x2, reset.x2, 0f)
        assertEquals(defaults.y2, reset.y2, 0f)
        assertEquals(defaults.lensSwitchDurationMs, reset.lensSwitchDurationMs)
        assertEquals(defaults.lensSwitchCurve, reset.lensSwitchCurve)
        assertEquals(defaults.zoomOutDurationMs, reset.zoomOutDurationMs)
        assertEquals(defaults.zoomOutCurve, reset.zoomOutCurve)
        assertEquals(defaults.sampleIntervalMs, reset.sampleIntervalMs)
        assertEquals(defaults.camera17, reset.camera17)
        assertEquals(defaults.lensX1, reset.lensX1, 0f)
        assertEquals(defaults.lensY1, reset.lensY1, 0f)
        assertEquals(defaults.lensX2, reset.lensX2, 0f)
        assertEquals(defaults.lensY2, reset.lensY2, 0f)
        assertEquals(false, reset.customEngineEnabled)
        assertEquals(false, reset.camera17.enabled)
        assertEquals(ThemeMode.LIGHT, reset.themeMode)
        assertEquals("Default", reset.profileName)
    }

    @Test
    fun resetTuningDoesNotMutateOriginalConfig() {
        val original = AppConfig(durationMs = 1100, customEngineEnabled = true, themeMode = ThemeMode.DARK)
        val reset = original.resetTuningToDefaults()
        assertEquals(1100, original.durationMs)
        assertEquals(true, original.customEngineEnabled)
        assertEquals(650, reset.durationMs)
        assertEquals(false, reset.customEngineEnabled)
        assertEquals(ThemeMode.DARK, reset.themeMode)
    }
}
