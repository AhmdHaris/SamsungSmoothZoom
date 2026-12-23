package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraVersionProfileTest {
    @Test
    fun camera16MatchesOnlyThePinnedBuild() {
        assertEquals(CameraVersionProfile.CAMERA_16, CameraVersionProfile.fromVersionName("16.0.00.74"))
        assertEquals("CAMERA16_ENGINE", CameraVersionProfile.CAMERA_16.runtimeMode)
        assertNull(CameraVersionProfile.fromVersionName("16.0.00.73"))
        assertNull(CameraVersionProfile.fromVersionName("16.1.00.00"))
    }

    @Test
    fun camera17MatchesOnlyTheInspectedBuild() {
        assertEquals(CameraVersionProfile.CAMERA_17, CameraVersionProfile.fromVersionName("17.0.00.43"))
        assertEquals("CAMERA17_ADAPTIVE_CUBIC", CameraVersionProfile.CAMERA_17.runtimeMode)
        assertNull(CameraVersionProfile.fromVersionName("17.0.00.42"))
        assertNull(CameraVersionProfile.fromVersionName("17.1.00.00"))
    }

    @Test
    fun unknownAndMissingVersionsFailClosed() {
        assertNull(CameraVersionProfile.fromVersionName(null))
        assertNull(CameraVersionProfile.fromVersionName(""))
        assertNull(CameraVersionProfile.fromVersionName("18.0.00.01"))
    }
}
