package dev.haris.smoothzoom.hook

import android.app.Application
import android.app.BroadcastOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import dev.haris.smoothzoom.status.CameraProcessStatusContract
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Best-effort liveness signal from the scoped Samsung Camera process to the control app.
 * Context is captured through the public ContextWrapper.attachBaseContext API, installed
 * from libxposed's onPackageLoaded callback before AppComponentFactory/Application creation.
 * The sender never writes to libxposed remote preferences (read-only in hooked apps).
 */
internal object CameraProcessHeartbeat {
    private const val INTERVAL_MS = 2_500L
    private const val WARNING_LOG_INTERVAL_MS = 30_000L
    private const val TAG = "SSZ-CameraHeartbeat"
    private const val MODULE_PACKAGE = "dev.haris.smoothzoom"
    private const val TARGET_CAMERA_PACKAGE = "com.sec.android.app.camera"

    private val contextHookAttempted = AtomicBoolean(false)
    private val contextCaptured = AtomicBoolean(false)
    private val workerStarted = AtomicBoolean(false)
    private val thread = HandlerThread("SSZ-CameraHeartbeat", android.os.Process.THREAD_PRIORITY_BACKGROUND)

    @Volatile private var context: Context? = null
    @Volatile private var contextCaptureListener: ((Context) -> Unit)? = null
    @Volatile private var configured = false
    @Volatile private var moduleVersion: String = "unknown"
    @Volatile private var configBridgeReady = false
    @Volatile private var runtimeMode: String = CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
    @Volatile private var installationSummary = HookInstallationSummary(0, 0, 0)
    @Volatile private var lastWarningLogAtMs = 0L
    private lateinit var handler: Handler

    /** Install before Application.attachBaseContext so no hidden ActivityThread API is needed. */
    fun installContextCapture(
        module: XposedModule,
        onContextCaptured: ((Context) -> Unit)? = null
    ): Boolean {
        contextCaptureListener = onContextCaptured
        // Context capture is also the version-router bootstrap, so it must run on every
        // supported module API. The heartbeat sender itself remains gated in start().
        if (!contextHookAttempted.compareAndSet(false, true)) return true

        return try {
            val attachBaseContext = ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            module.hook(attachBaseContext)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    if (chain.thisObject is Application && contextCaptured.compareAndSet(false, true)) {
                        runCatching {
                            val baseContext = chain.args.getOrNull(0) as? Context
                                ?: error("Application attachBaseContext had no Context argument")
                            if (baseContext.packageName != TARGET_CAMERA_PACKAGE) {
                                contextCaptured.set(false)
                                return@runCatching
                            }
                            val appContext = runCatching { baseContext.applicationContext }.getOrNull() ?: baseContext
                            context = appContext
                            contextCaptureListener?.invoke(appContext)
                            startWorkerIfReady()
                            Log.i(TAG, "Captured camera Application base context")
                        }.onFailure { error ->
                            contextCaptured.set(false)
                            logWarningThrottled("Context capture failed: ${error.javaClass.simpleName}: ${error.message}")
                        }
                    }
                    result
                }
            true
        } catch (t: Throwable) {
            contextHookAttempted.set(false)
            logWarningThrottled("Context capture hook failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    fun start(
        moduleVersion: String,
        configBridgeReady: Boolean,
        summary: HookInstallationSummary,
        runtimeMode: String
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Log.w(TAG, "Heartbeat status is disabled below Android 14; camera hooks remain unaffected")
            return
        }
        this.moduleVersion = moduleVersion
        this.configBridgeReady = configBridgeReady
        this.installationSummary = summary
        this.runtimeMode = runtimeMode.takeIf {
            it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE ||
                it == CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_OBSERVER ||
                it == CameraProcessStatusContract.RUNTIME_MODE_UNIVERSAL_CUBIC_TESTING ||
                it == CameraProcessStatusContract.RUNTIME_MODE_OBSERVER_ONLY
        } ?: CameraProcessStatusContract.RUNTIME_MODE_UNKNOWN
        configured = true
        startWorkerIfReady()
    }

    @Synchronized
    private fun startWorkerIfReady() {
        if (!configured || context == null || !workerStarted.compareAndSet(false, true)) return
        thread.start()
        handler = Handler(thread.looper)
        handler.post(heartbeatRunnable)
    }

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            try {
                val appContext = context ?: return
                val summary = installationSummary
                val intent = Intent(CameraProcessStatusContract.ACTION_HEARTBEAT).apply {
                    // A package-scoped broadcast is received only while the control app has
                    // its dynamic receiver registered. It does not wake the app in background.
                    setPackage(MODULE_PACKAGE)
                    putExtra(CameraProcessStatusContract.EXTRA_MODULE_VERSION, moduleVersion)
                    putExtra(CameraProcessStatusContract.EXTRA_CONFIG_BRIDGE_READY, configBridgeReady)
                    putExtra(CameraProcessStatusContract.EXTRA_HOOK_INSTALLATION_COMPLETED, true)
                    putExtra(CameraProcessStatusContract.EXTRA_HOOKS_INSTALLED, summary.installed)
                    putExtra(CameraProcessStatusContract.EXTRA_HOOKS_SKIPPED, summary.skipped)
                    putExtra(CameraProcessStatusContract.EXTRA_HOOKS_TOTAL, summary.total)
                    putExtra(CameraProcessStatusContract.EXTRA_OBSERVER_SETUP_FAILURES, summary.observerSetupFailures)
                    putExtra(CameraProcessStatusContract.EXTRA_RUNTIME_MODE, runtimeMode)
                }
                val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
                appContext.sendBroadcast(intent, null, options)
            } catch (t: Throwable) {
                logWarningThrottled("Heartbeat dispatch failed: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                if (workerStarted.get()) handler.postDelayed(this, INTERVAL_MS)
            }
        }
    }

    private fun logWarningThrottled(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWarningLogAtMs >= WARNING_LOG_INTERVAL_MS) {
            lastWarningLogAtMs = now
            Log.w(TAG, message)
        }
    }
}
