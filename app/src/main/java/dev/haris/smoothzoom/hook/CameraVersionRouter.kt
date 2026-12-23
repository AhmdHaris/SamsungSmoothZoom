package dev.haris.smoothzoom.hook

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.haris.smoothzoom.SmoothZoomEntry
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Version-isolated hook dispatcher. The version is read from PackageInfo only after an
 * Application context exists. Unknown builds fail closed and receive no camera hooks.
 */
internal object CameraVersionRouter {
    private val dispatchStarted = AtomicBoolean(false)

    @Volatile private var module: XposedModule? = null
    @Volatile private var applicationContext: Context? = null
    @Volatile private var cameraClassLoader: ClassLoader? = null

    @Synchronized
    fun onApplicationAttached(owner: XposedModule, context: Context) {
        module = owner
        applicationContext = context.applicationContext ?: context
        dispatchIfReady()
    }

    @Synchronized
    fun onPackageReady(owner: XposedModule, packageName: String, classLoader: ClassLoader) {
        if (packageName != SmoothZoomEntry.TARGET_PACKAGE) return
        module = owner
        cameraClassLoader = classLoader
        dispatchIfReady()
    }

    private fun dispatchIfReady() {
        if (dispatchStarted.get()) return
        val owner = module ?: return
        val context = applicationContext ?: return
        val classLoader = cameraClassLoader ?: return
        if (!dispatchStarted.compareAndSet(false, true)) return

        val versionName = try {
            readCameraVersionName(context)
        } catch (error: Throwable) {
            dispatchStarted.set(false)
            TraceLog.e(
                "CAMERA_ROUTER",
                "dispatch_aborted reason=version_lookup_failed retry_allowed=true error=${error.javaClass.simpleName}:${error.message}",
                error
            )
            return
        }

        val profile = CameraVersionProfile.fromVersionName(versionName)
        TraceLog.i(
            "CAMERA_ROUTER",
            "detected package=${SmoothZoomEntry.TARGET_PACKAGE} versionName=$versionName " +
                "profile=${profile?.name ?: "UNSUPPORTED"} classLoader=${classLoader.javaClass.name}"
        )

        when (profile) {
            CameraVersionProfile.CAMERA_16 -> installCamera16(owner, classLoader)
            CameraVersionProfile.CAMERA_17 -> installCamera17(owner, classLoader)
            null -> TraceLog.w(
                "CAMERA_ROUTER",
                "fail_closed=true reason=unverified_camera_build versionName=$versionName cameraHooksInstalled=0"
            )
        }
    }

    private fun installCamera16(owner: XposedModule, classLoader: ClassLoader) {
        // Keep the established Camera 16 pipeline unchanged. This is the only branch that
        // invokes the original 79-target installer and Camera16 curve injector. The remote config
        // transport is shared; Camera17 reads only its separate schema-5 camera17 settings object.
        val remoteConfigReady = RemoteZoomConfigReader.install(owner)
        val installation = runCatching {
            CameraHookInstaller(owner, classLoader).install()
        }.getOrElse { error ->
            TraceLog.e(
                "HOOK_CAMERA16",
                "unexpected installation failure: ${error.javaClass.simpleName}:${error.message}",
                error
            )
            HookInstallationSummary(installed = 0, skipped = 79, total = 79, observerSetupFailures = 2)
        }
        TraceLog.i(
            "HOOK_CAMERA16",
            "camera16_original_installer_only=true installed=${installation.installed} " +
                "skipped=${installation.skipped} total=${installation.total}"
        )
        CameraProcessHeartbeat.start(
            SmoothZoomEntry.MODULE_VERSION,
            remoteConfigReady,
            installation,
            CameraVersionProfile.CAMERA_16.runtimeMode
        )
    }

    private fun installCamera17(owner: XposedModule, classLoader: ClassLoader) {
        // Camera 17 keeps its own adapter and configuration path. The math engine is device-
        // independent; only the verified 17.0.00.43 sample contract is Samsung-specific.
        val remoteConfigReady = RemoteZoomConfigReader.install(owner)
        val curveInstallation = runCatching {
            Camera17CubicCurveHook.install(owner, classLoader)
        }.getOrElse { error ->
            TraceLog.e("HOOK_CAMERA17_CUBIC", "curve_hook_installation_failed: ${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, 4, 4, 4)
        }
        val zoomInstallation = runCatching {
            Camera17ZoomObserver.install(owner, classLoader)
        }.getOrElse { error ->
            TraceLog.e(
                "HOOK_CAMERA17_ADAPTIVE",
                "zoom_observer_installation_failed: ${error.javaClass.simpleName}:${error.message}",
                error
            )
            HookInstallationSummary(installed = 0, skipped = 6, total = 6, observerSetupFailures = 6)
        }
        val transitionInstallation = runCatching {
            Camera17TransitionObserver.install(owner, classLoader)
        }.getOrElse { error ->
            TraceLog.e(
                "HOOK_CAMERA17_ADAPTIVE",
                "transition_observer_installation_failed: ${error.javaClass.simpleName}:${error.message}",
                error
            )
            HookInstallationSummary(
                installed = 0,
                skipped = Camera17TransitionObserver.TOTAL_TARGETS,
                total = Camera17TransitionObserver.TOTAL_TARGETS,
                observerSetupFailures = Camera17TransitionObserver.TOTAL_TARGETS
            )
        }
        val installation = HookInstallationSummary(
            installed = curveInstallation.installed + zoomInstallation.installed + transitionInstallation.installed,
            skipped = curveInstallation.skipped + zoomInstallation.skipped + transitionInstallation.skipped,
            total = curveInstallation.total + zoomInstallation.total + transitionInstallation.total,
            observerSetupFailures = curveInstallation.observerSetupFailures + zoomInstallation.observerSetupFailures + transitionInstallation.observerSetupFailures
        )
        TraceLog.i(
            "HOOK_CAMERA17_ADAPTIVE",
            "camera17_adaptive_plus_universal_cubic_adapter=true remoteConfigReady=$remoteConfigReady " +
                "curve=${curveInstallation.installed}/${curveInstallation.total} " +
                "zoom=${zoomInstallation.installed}/${zoomInstallation.total} " +
                "transition=${transitionInstallation.installed}/${transitionInstallation.total} " +
                "installed=${installation.installed} skipped=${installation.skipped} total=${installation.total} " +
                "observerSetupFailures=${installation.observerSetupFailures}"
        )
        CameraProcessHeartbeat.start(
            SmoothZoomEntry.MODULE_VERSION,
            remoteConfigReady,
            installation,
            CameraVersionProfile.CAMERA_17.runtimeMode
        )
    }

    @Suppress("DEPRECATION")
    private fun readCameraVersionName(context: Context): String {
        val packageManager = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(
                SmoothZoomEntry.TARGET_PACKAGE,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            packageManager.getPackageInfo(SmoothZoomEntry.TARGET_PACKAGE, 0)
        }
        return info.versionName.orEmpty()
    }
}
