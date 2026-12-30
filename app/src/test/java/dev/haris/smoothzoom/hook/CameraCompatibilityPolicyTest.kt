package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.SmoothZoomEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraCompatibilityPolicyTest {
    private fun classify(version: String?) =
        CameraCompatibilityPolicy.classify(SmoothZoomEntry.TARGET_PACKAGE, version)

    @Test
    fun everyCamera15BuildIsExplicitlyLocked() {
        listOf("15", "15.0.00.01", "15.0.00.99", "15.1.12.34", "15.9.99.99").forEach { version ->
            val decision = classify(version)
            assertEquals("$version must remain locked", CameraCompatibilityPolicy.Mode.CAMERA15_LOCKED, decision.mode)
            assertNull(decision.profile)
            assertEquals("CAMERA15_LOCKED", decision.runtimeProfile)
        }
    }

    @Test
    fun everyCamera16MinorAndBuildRevisionEntersUniversalCubicTesting() {
        listOf(
            "16", "16.0", "16.0.00.33", "16.0.00.74", "16.0.99.99",
            "16.1.00.01", "16.4.99.99", "16.5.00.55", "16.5.02.48",
            "16.5.03.2", "16.9.99.99", "16.5.00.55 (A065FXXS)"
        ).forEach { version ->
            val decision = classify(version)
            assertEquals("$version", CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING, decision.mode)
            assertEquals("UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER", decision.runtimeProfile)
            assertEquals("camera16_all_minors_universal_cubic_testing_full_observer", decision.reason)
        }
    }

    @Test
    fun camera17EveryMinorExceptFiveEntersUniversalCubicTesting() {
        listOf(
            "17", "17.0", "17.0.00.43", "17.0.00.87", "17.0.00.85",
            "17.1.00.01", "17.2.99.99", "17.3.00.10", "17.4.99.99",
            "17.6.00.01", "17.9.99.99", "17.0.00.87 (BUILD-ABC)"
        ).forEach { version ->
            val decision = classify(version)
            assertEquals("$version", CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING, decision.mode)
            assertEquals("UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER", decision.runtimeProfile)
            assertEquals("camera17_all_minors_except_17_5_universal_cubic_testing_full_observer", decision.reason)
        }
    }

    @Test
    fun everyCamera17_5RevisionIsExcludedFromCubic() {
        listOf("17.5", "17.5.00.01", "17.5.00.80", "17.5.99.99", "17.5.00.80 (BUILD-ABC)").forEach { version ->
            val decision = classify(version)
            assertEquals("$version", CameraCompatibilityPolicy.Mode.OBSERVER_ONLY, decision.mode)
            assertEquals("OBSERVER_ONLY", decision.runtimeProfile)
            assertEquals("camera17_5_explicitly_excluded_from_cubic_generic_observers_only", decision.reason)
        }
    }

    @Test
    fun newerUnverifiedMajorVersionsRemainGenericObserverOnly() {
        listOf("18.0.00.01", "19.0.00.01", "24.0.00.01").forEach { version ->
            assertEquals(version, CameraCompatibilityPolicy.Mode.OBSERVER_ONLY, classify(version).mode)
        }
    }

    @Test
    fun olderMalformedOrMissingVersionsRemainUnsupported() {
        listOf("14.0.00.99", "13.1.00.01", "unknown", "16beta", "16..5", "16.5.alpha", "", null).forEach { version ->
            assertEquals(version, CameraCompatibilityPolicy.Mode.UNSUPPORTED, classify(version).mode)
        }
    }

    @Test
    fun nonCameraPackageCannotSelectAnyAdapterOrObserverMode() {
        val decision = CameraCompatibilityPolicy.classify("com.example.camera", "17.0.00.43")
        assertEquals(CameraCompatibilityPolicy.Mode.UNSUPPORTED, decision.mode)
        assertNull(decision.profile)
    }
}
