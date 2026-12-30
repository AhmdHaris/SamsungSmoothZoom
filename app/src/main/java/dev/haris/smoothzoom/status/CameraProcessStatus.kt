package dev.haris.smoothzoom.status

import android.content.Context
import android.os.Build
import android.os.SystemClock

/** Shared contract for the camera-process heartbeat and the control-app status UI. */
object CameraProcessStatusContract {
    const val ACTION_HEARTBEAT = "dev.haris.smoothzoom.action.CAMERA_HEARTBEAT"
    const val PREFS_NAME = "smooth_zoom_camera_process_status"

    const val EXTRA_MODULE_VERSION = "module_version"
    const val EXTRA_CONFIG_BRIDGE_READY = "config_bridge_ready"
    const val EXTRA_HOOK_INSTALLATION_COMPLETED = "hook_installation_completed"
    const val EXTRA_HOOKS_INSTALLED = "hooks_installed"
    const val EXTRA_HOOKS_SKIPPED = "hooks_skipped"
    const val EXTRA_HOOKS_TOTAL = "hooks_total"
    const val EXTRA_OBSERVER_SETUP_FAILURES = "observer_setup_failures"
    const val EXTRA_RUNTIME_MODE = "runtime_mode"

    const val RUNTIME_MODE_CAMERA16_ENGINE = "CAMERA16_ENGINE"
    const val RUNTIME_MODE_CAMERA17_ADAPTIVE = "CAMERA17_ADAPTIVE_CUBIC"
    // Keep the old symbol for CameraProcessHeartbeat source compatibility; its value now
    // identifies the Camera17 adaptive engine. Legacy persisted observer-only values remain read-only.
    const val RUNTIME_MODE_CAMERA17_OBSERVER = RUNTIME_MODE_CAMERA17_ADAPTIVE
    const val RUNTIME_MODE_CAMERA17_OBSERVER_LEGACY = "CAMERA17_OBSERVER"
    const val RUNTIME_MODE_UNIVERSAL_CUBIC_TESTING = "UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER"
    const val RUNTIME_MODE_OBSERVER_ONLY = "OBSERVER_ONLY"
    const val RUNTIME_MODE_UNKNOWN = "UNKNOWN"

    const val KEY_LAST_HEARTBEAT_MS = "last_heartbeat_ms"
    const val KEY_MODULE_VERSION = "module_version"
    const val KEY_CONFIG_BRIDGE_READY = "config_bridge_ready"
    const val KEY_HOOK_INSTALLATION_COMPLETED = "hook_installation_completed"
    const val KEY_HOOKS_INSTALLED = "hooks_installed"
    const val KEY_HOOKS_SKIPPED = "hooks_skipped"
    const val KEY_HOOKS_TOTAL = "hooks_total"
    const val KEY_OBSERVER_SETUP_FAILURES = "observer_setup_failures"
    const val KEY_RUNTIME_MODE = "runtime_mode"

    const val HEARTBEAT_TIMEOUT_MS = 8_000L
}

data class CameraProcessStatusSnapshot(
    val heartbeatSupported: Boolean = true,
    val lastHeartbeatAtMs: Long = 0L,
    val moduleVersion: String = "",
    val configBridgeReady: Boolean = false,
    val hookInstallationCompleted: Boolean = false,
    val hooksInstalled: Int = 0,
    val hooksSkipped: Int = 0,
    val hooksTotal: Int = 0,
    val observerSetupFailures: Int = 0,
    val runtimeMode: String = CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
) {
    fun isConnected(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val age = nowMs - lastHeartbeatAtMs
        val hookSummaryIsConsistent = hooksTotal in 1..256 &&
            hooksInstalled in 0..hooksTotal && hooksSkipped in 0..hooksTotal &&
            hooksInstalled + hooksSkipped == hooksTotal
        return heartbeatSupported && lastHeartbeatAtMs > 0L &&
            age in 0L..CameraProcessStatusContract.HEARTBEAT_TIMEOUT_MS &&
            hookInstallationCompleted && moduleVersion.isNotBlank() && hookSummaryIsConsistent
    }

    /**
     * Readiness is backend-specific. Camera 16 needs its remote configuration bridge;
     * Camera 17 adaptive mode also requires its remote config bridge and complete hook set.
     * Legacy observer-only status records remain readable for diagnostics.
     * Unknown modes are never promoted to healthy.
     */
    fun isHealthy(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (!isConnected(nowMs) || hooksSkipped != 0 || observerSetupFailures != 0) return false
        return when (runtimeMode) {
            CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE -> configBridgeReady
            CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_ADAPTIVE -> configBridgeReady && hooksInstalled == hooksTotal
            CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_OBSERVER_LEGACY -> hooksInstalled == hooksTotal
            else -> false
        }
    }

    fun ageMs(nowMs: Long = SystemClock.elapsedRealtime()): Long? {
        if (lastHeartbeatAtMs <= 0L) return null
        val age = nowMs - lastHeartbeatAtMs
        return age.takeIf { it >= 0L }
    }
}

class CameraProcessStatusReader(context: Context) {
    val isHeartbeatSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    private val preferences = context.applicationContext.getSharedPreferences(
        CameraProcessStatusContract.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun read(): CameraProcessStatusSnapshot = CameraProcessStatusSnapshot(
        heartbeatSupported = isHeartbeatSupported,
        lastHeartbeatAtMs = preferences.getLong(CameraProcessStatusContract.KEY_LAST_HEARTBEAT_MS, 0L),
        moduleVersion = preferences.getString(CameraProcessStatusContract.KEY_MODULE_VERSION, "").orEmpty(),
        configBridgeReady = preferences.getBoolean(CameraProcessStatusContract.KEY_CONFIG_BRIDGE_READY, false),
        hookInstallationCompleted = preferences.getBoolean(
            CameraProcessStatusContract.KEY_HOOK_INSTALLATION_COMPLETED, false
        ),
        hooksInstalled = preferences.getInt(CameraProcessStatusContract.KEY_HOOKS_INSTALLED, 0).coerceAtLeast(0),
        hooksSkipped = preferences.getInt(CameraProcessStatusContract.KEY_HOOKS_SKIPPED, 0).coerceAtLeast(0),
        hooksTotal = preferences.getInt(CameraProcessStatusContract.KEY_HOOKS_TOTAL, 0).coerceAtLeast(0),
        observerSetupFailures = preferences.getInt(
            CameraProcessStatusContract.KEY_OBSERVER_SETUP_FAILURES, 0
        ).coerceAtLeast(0),
        runtimeMode = preferences.getString(
            CameraProcessStatusContract.KEY_RUNTIME_MODE,
            CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
        ).orEmpty().takeIf {
            it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE ||
                it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_ADAPTIVE ||
                it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_OBSERVER_LEGACY ||
                it == CameraProcessStatusContract.RUNTIME_MODE_UNIVERSAL_CUBIC_TESTING ||
                it == CameraProcessStatusContract.RUNTIME_MODE_OBSERVER_ONLY
        } ?: CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
    )
}
