package dev.haris.smoothzoom.status

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Receives a package-scoped heartbeat from the scoped Samsung Camera process.
 * The sender identity is required and checked before any local state is updated.
 */
class CameraStatusReceiver(private val onHeartbeatAccepted: (() -> Unit)? = null) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != CameraProcessStatusContract.ACTION_HEARTBEAT) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Log.w(TAG, "Ignored heartbeat: trusted sender identity requires Android 14 or newer")
            return
        }

        val senderPackage = getSentFromPackage()
        val senderUid = getSentFromUid()
        val packageManager = context.packageManager
        val expectedUid = runCatching {
            packageManager.getApplicationInfo(TARGET_CAMERA_PACKAGE, 0).uid
        }.getOrNull()

        if (senderPackage != TARGET_CAMERA_PACKAGE || expectedUid == null || senderUid != expectedUid) {
            Log.w(TAG, "Rejected camera heartbeat from package=$senderPackage uid=$senderUid")
            return
        }

        val extras = intent.extras
        val moduleVersion = extras?.getString(CameraProcessStatusContract.EXTRA_MODULE_VERSION)
            ?.take(40).orEmpty()
        val hooksInstalled = extras?.getInt(CameraProcessStatusContract.EXTRA_HOOKS_INSTALLED, 0)
            ?.coerceIn(0, MAX_HOOK_COUNT) ?: 0
        val hooksSkipped = extras?.getInt(CameraProcessStatusContract.EXTRA_HOOKS_SKIPPED, 0)
            ?.coerceIn(0, MAX_HOOK_COUNT) ?: 0
        val hooksTotal = extras?.getInt(CameraProcessStatusContract.EXTRA_HOOKS_TOTAL, 0)
            ?.coerceIn(0, MAX_HOOK_COUNT) ?: 0
        val observerSetupFailures = extras?.getInt(CameraProcessStatusContract.EXTRA_OBSERVER_SETUP_FAILURES, 0)
            ?.coerceIn(0, MAX_OBSERVER_FAILURES) ?: 0
        val runtimeMode = extras?.getString(CameraProcessStatusContract.EXTRA_RUNTIME_MODE)
            ?.takeIf {
                it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE ||
                    it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_ADAPTIVE ||
                    it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_OBSERVER_LEGACY ||
                    it == CameraProcessStatusContract.RUNTIME_MODE_UNIVERSAL_CUBIC_TESTING
            } ?: CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN

        context.getSharedPreferences(CameraProcessStatusContract.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(CameraProcessStatusContract.KEY_LAST_HEARTBEAT_MS, SystemClock.elapsedRealtime())
            .putString(CameraProcessStatusContract.KEY_MODULE_VERSION, moduleVersion)
            .putBoolean(
                CameraProcessStatusContract.KEY_CONFIG_BRIDGE_READY,
                extras?.getBoolean(CameraProcessStatusContract.EXTRA_CONFIG_BRIDGE_READY, false) == true
            )
            .putBoolean(
                CameraProcessStatusContract.KEY_HOOK_INSTALLATION_COMPLETED,
                extras?.getBoolean(CameraProcessStatusContract.EXTRA_HOOK_INSTALLATION_COMPLETED, false) == true
            )
            .putInt(CameraProcessStatusContract.KEY_HOOKS_INSTALLED, hooksInstalled)
            .putInt(CameraProcessStatusContract.KEY_HOOKS_SKIPPED, hooksSkipped)
            .putInt(CameraProcessStatusContract.KEY_HOOKS_TOTAL, hooksTotal)
            .putInt(CameraProcessStatusContract.KEY_OBSERVER_SETUP_FAILURES, observerSetupFailures)
            .putString(CameraProcessStatusContract.KEY_RUNTIME_MODE, runtimeMode)
            .apply()
        onHeartbeatAccepted?.invoke()
    }

    companion object {
        private const val TAG = "SSZ-CameraStatus"
        private const val TARGET_CAMERA_PACKAGE = "com.sec.android.app.camera"
        private const val MAX_HOOK_COUNT = 256
        private const val MAX_OBSERVER_FAILURES = 16
    }
}
