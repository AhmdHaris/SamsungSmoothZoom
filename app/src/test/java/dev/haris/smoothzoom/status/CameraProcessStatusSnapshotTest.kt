package dev.haris.smoothzoom.status

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraProcessStatusSnapshotTest {
    @Test
    fun freshCompletedHeartbeatIsConnectedWithinTimeout() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = true,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertTrue(snapshot.isConnected(nowMs = 10_000L))
        assertTrue(snapshot.isConnected(nowMs = 17_999L))
        assertTrue(snapshot.isConnected(nowMs = 18_000L))
    }

    @Test
    fun staleHeartbeatIsDisconnected() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertFalse(snapshot.isConnected(nowMs = 18_001L))
    }

    @Test
    fun incompleteHookInstallationIsNotReportedAsConnected() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            hookInstallationCompleted = false
        )

        assertFalse(snapshot.isConnected(nowMs = 10_001L))
    }

    @Test
    fun monitoringUnsupportedOnOlderAndroidIsNotReportedAsDisconnectedCamera() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = false,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertFalse(snapshot.isConnected(nowMs = 10_001L))
    }

    @Test
    fun futureHeartbeatTimestampIsRejected() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_001L,
            hookInstallationCompleted = true
        )

        assertFalse(snapshot.isConnected(nowMs = 10_000L))
        assertNull(snapshot.ageMs(nowMs = 10_000L))
    }

    @Test
    fun inconsistentHookSummaryIsNotReportedAsConnected() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            hookInstallationCompleted = true,
            hooksInstalled = 78,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertFalse(snapshot.isConnected(nowMs = 10_001L))
    }

    @Test
    fun missingModuleVersionIsNotReportedAsConnected() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertFalse(snapshot.isConnected(nowMs = 10_001L))
    }

    @Test
    fun healthyStateRequiresConfigBridgeAndCompleteObserverSetup() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = true,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = true,
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            observerSetupFailures = 0,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertTrue(snapshot.isHealthy(nowMs = 10_001L))
    }

    @Test
    fun liveCameraWithMissingConfigBridgeIsNotHealthy() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = false,
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertFalse(snapshot.isHealthy(nowMs = 10_001L))
    }

    @Test
    fun observerSetupFailureIsNeverReportedAsHealthy() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = true,
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            observerSetupFailures = 1,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE
        )

        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertFalse(snapshot.isHealthy(nowMs = 10_001L))
    }


    @Test
    fun legacyCamera17ObserverHeartbeatRemainsReadable() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = true,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = false,
            hookInstallationCompleted = true,
            hooksInstalled = 6,
            hooksSkipped = 0,
            hooksTotal = 6,
            observerSetupFailures = 0,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_OBSERVER_LEGACY
        )

        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertTrue(snapshot.isHealthy(nowMs = 10_001L))
    }

    @Test
    fun unknownRuntimeModeIsNeverReportedAsHealthy() {
        val snapshot = CameraProcessStatusSnapshot(
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = true,
            hookInstallationCompleted = true,
            hooksInstalled = 79,
            hooksSkipped = 0,
            hooksTotal = 79,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
        )

        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertFalse(snapshot.isHealthy(nowMs = 10_001L))
    }

    @Test
    fun observerOnlyRuntimeCanBeConnectedButIsNeverHealthy() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = true,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.5.0-compat.3",
            configBridgeReady = false,
            hookInstallationCompleted = true,
            hooksInstalled = 3,
            hooksSkipped = 0,
            hooksTotal = 3,
            observerSetupFailures = 0,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_OBSERVER_ONLY
        )
        assertTrue(snapshot.isConnected(nowMs = 10_001L))
        assertFalse(snapshot.isHealthy(nowMs = 10_001L))
    }

    @Test
    fun heartbeatAgeIsCalculatedWithoutRounding() {
        val snapshot = CameraProcessStatusSnapshot(lastHeartbeatAtMs = 10_000L)
        assertEquals(2_500L, snapshot.ageMs(nowMs = 12_500L))
    }

    @Test
    fun camera17AdaptiveEngineRequiresRemoteConfigAndCompleteHooks() {
        val snapshot = CameraProcessStatusSnapshot(
            heartbeatSupported = true,
            lastHeartbeatAtMs = 10_000L,
            moduleVersion = "0.4.1",
            configBridgeReady = true,
            hookInstallationCompleted = true,
            hooksInstalled = 25,
            hooksSkipped = 0,
            hooksTotal = 25,
            observerSetupFailures = 0,
            runtimeMode = CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_ADAPTIVE
        )
        assertTrue(snapshot.isHealthy(nowMs = 10_001L))
        assertFalse(snapshot.copy(configBridgeReady = false).isHealthy(nowMs = 10_001L))
        assertFalse(snapshot.copy(hooksInstalled = 24, hooksSkipped = 1).isHealthy(nowMs = 10_001L))
    }
}
