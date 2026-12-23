package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomZoomEligibilityTest {
    private fun context(category: String = "STANDARD", smooth: Boolean = true) =
        CustomZoomEngineContext.Context(1000, 3000, category, smooth)

    @Test fun missingContextFailsClosed() {
        assertEquals("no_transition_context", CustomZoomEligibility.skipReason(null, AppConfig(customEngineEnabled = true)))
    }

    @Test fun fovCategoryUsesNativeCurve() {
        assertEquals("fov_category", CustomZoomEligibility.skipReason(context("FOV"), AppConfig(customEngineEnabled = true)))
    }

    @Test fun unknownCategoryUsesNativeCurve() {
        assertEquals("category_unavailable", CustomZoomEligibility.skipReason(context("unknown"), AppConfig(customEngineEnabled = true)))
    }

    @Test fun unsupportedSmoothZoomUsesNativeCurve() {
        assertEquals("smooth_zoom_unsupported", CustomZoomEligibility.skipReason(context(smooth = false), AppConfig(customEngineEnabled = true)))
    }

    @Test fun missingRemoteConfigUsesNativeCurve() {
        assertEquals("config_unavailable", CustomZoomEligibility.skipReason(context(), null))
    }

    @Test fun optInMustBeEnabled() {
        assertEquals("engine_disabled", CustomZoomEligibility.skipReason(context(), AppConfig(customEngineEnabled = false)))
    }

    @Test fun eligibleTransitionHasNoSkipReason() {
        assertNull(CustomZoomEligibility.skipReason(context(), AppConfig(customEngineEnabled = true)))
    }
}
