package dev.haris.smoothzoom.hook

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.haris.smoothzoom.SmoothZoomEntry
import dev.haris.smoothzoom.log.TraceLog
import dev.haris.smoothzoom.status.CameraProcessStatusContract
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Version-family hook dispatcher. Camera 16.x and Camera 17.x (except 17.5.x) enter the
 * Universal Cubic TESTING lane with the combined Camera 16/17 observer suites. Exact DEX
 * contracts are still checked by each adapter/observer before individual hooks are installed.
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

        val decision = CameraCompatibilityPolicy.classify(SmoothZoomEntry.TARGET_PACKAGE, versionName)
        TraceLog.i(
            "CAMERA_ROUTER",
            "detected package=${SmoothZoomEntry.TARGET_PACKAGE} versionName=$versionName " +
                "major=${decision.majorVersion ?: "unknown"} minor=${decision.minorVersion ?: "unknown"} mode=${decision.mode} " +
                "profile=${decision.profile?.name ?: "NONE"} reason=${decision.reason} " +
                "classLoader=${classLoader.javaClass.name}"
        )

        when (decision.mode) {
            CameraCompatibilityPolicy.Mode.CAMERA15_LOCKED -> TraceLog.w(
                "CAMERA_ROUTER",
                "camera15_locked=true camera_feature_hooks=0 samsung_observers=0 generic_observers=0 cubic=disabled remote_config=not_installed native_camera_untouched=true bootstrap_context_capture_only=true"
            )
            CameraCompatibilityPolicy.Mode.CUBIC_SUPPORTED -> when (decision.profile) {
                CameraVersionProfile.CAMERA_16 -> installCamera16(owner, classLoader)
                CameraVersionProfile.CAMERA_17 -> installCamera17(owner, classLoader)
                null -> TraceLog.e("CAMERA_ROUTER", "registry_invariant_failed=true profile_missing=true fail_closed=true")
            }
            CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING ->
                installUniversalCubicTesting(owner, classLoader, versionName.orEmpty())
            CameraCompatibilityPolicy.Mode.OBSERVER_ONLY -> installGenericObserverOnly(owner)
            CameraCompatibilityPolicy.Mode.UNSUPPORTED -> TraceLog.w(
                "CAMERA_ROUTER",
                "fail_closed=true reason=${decision.reason} versionName=$versionName cameraHooksInstalled=0 observersInstalled=0"
            )
        }
    }

    /**
     * Unknown Camera 16+ builds may use only generic Android read-only observers.
     * This path deliberately avoids RemoteZoomConfigReader, Samsung obfuscated classes,
     * Camera17LensSelectionObserver, and every cubic/injection component.
     */
    private fun installGenericObserverOnly(owner: XposedModule) {
        val camera2Failures = runCatching {
            Camera2MetadataObserver.install(owner)
        }.getOrElse { error ->
            TraceLog.e("HOOK_OBSERVER_ONLY", "Camera2 observer failed: ${error.javaClass.simpleName}:${error.message}", error)
            2
        }.coerceIn(0, 2)

        val choreographerInstalled = runCatching {
            ChoreographerObserver.install(owner)
        }.getOrElse { error ->
            TraceLog.e("HOOK_OBSERVER_ONLY", "Choreographer observer failed: ${error.javaClass.simpleName}:${error.message}", error)
            false
        }

        val installed = (2 - camera2Failures) + if (choreographerInstalled) 1 else 0
        val total = 3
        val skipped = total - installed
        val failures = camera2Failures + if (choreographerInstalled) 0 else 1
        val summary = HookInstallationSummary(
            installed = installed,
            skipped = skipped,
            total = total,
            observerSetupFailures = failures
        )
        TraceLog.i(
            "HOOK_OBSERVER_ONLY",
            "mode=OBSERVER_ONLY camera2=${2 - camera2Failures}/2 choreographer=${if (choreographerInstalled) 1 else 0}/1 " +
                "installed=$installed skipped=$skipped total=$total custom_hooks=0 cubic=disabled remote_config=not_installed"
        )
        CameraProcessHeartbeat.start(
            SmoothZoomEntry.MODULE_VERSION,
            configBridgeReady = false,
            summary,
            CameraProcessStatusContract.RUNTIME_MODE_OBSERVER_ONLY
        )
    }


    /**
     * All Camera 16.x and Camera 17.x builds except 17.5.x enter this shared experiment.
     * The 79-target Camera 16 observer suite and Camera 17 reference observers run together.
     * Camera16's legacy curve injector is explicitly disabled, so only Universal Cubic may
     * attempt a curve change. The adapter's pinned Camera 17 DEX contract must pass at runtime.
     */
    private fun installUniversalCubicTesting(
        owner: XposedModule,
        classLoader: ClassLoader,
        targetVersionName: String
    ) {
        val runId = "UC-${System.currentTimeMillis()}-${System.nanoTime()}-${android.os.Process.myPid()}"
        TraceLog.beginDiagnosticSession(runId)
        TraceLog.i(
            "UNIVERSAL_CUBIC_TEST",
            "run_begin runId=$runId targetVersion=$targetVersionName " +
                "mode=TESTING_AND_FULL_OBSERVER verified=false policy=CAMERA16_ALL_AND_CAMERA17_EXCEPT_17_5 " +
                "nativeLensSelection=untouched camera16LegacyCurveInjection=false " +
                "camera17ReferenceAdapter=attempted camera17AutoEnable=true savedCamera17PreferencePreserved=true"
        )

        val remoteConfigReady = runCatching { RemoteZoomConfigReader.install(owner) }
            .getOrElse { error ->
                TraceLog.e("UNIVERSAL_CUBIC_TEST", "remote_config_install_failed reason=${error.javaClass.simpleName}:${error.message}", error)
                false
            }

        val camera16Observers = runCatching {
            val camera16Bundle = CameraHookInstaller(
                owner,
                classLoader,
                enableCustomCurveInjection = false
            ).install()
            // CameraHookInstaller's legacy-compatible summary historically reports the 79 Samsung
            // targets only. Add its two Camera2 + one Choreographer observers to experimental
            // coverage without changing the exact Camera 16 reporting contract.
            val platformInstalled = (3 - camera16Bundle.observerSetupFailures).coerceIn(0, 3)
            HookInstallationSummary(
                installed = camera16Bundle.installed + platformInstalled,
                skipped = camera16Bundle.skipped + (3 - platformInstalled),
                total = camera16Bundle.total + 3,
                observerSetupFailures = camera16Bundle.observerSetupFailures
            )
        }.getOrElse { error ->
            TraceLog.e("UNIVERSAL_CUBIC_TEST", "camera16_observer_bundle_failed reason=${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, HookTargets.all.size + 3, HookTargets.all.size + 3, 3)
        }

        val universalCurve = runCatching {
            Camera17CubicCurveHook.install(
                owner,
                classLoader,
                targetVersionName = targetVersionName,
                adapterMode = "UNIVERSAL_CUBIC_TESTING"
            )
        }.getOrElse { error ->
            TraceLog.e("UNIVERSAL_CUBIC_TEST", "universal_adapter_attempt_failed reason=${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, 4, 4, 4)
        }

        val camera17ZoomObservers = runCatching {
            Camera17ZoomObserver.install(owner, classLoader, targetVersionName)
        }.getOrElse { error ->
            TraceLog.e("UNIVERSAL_CUBIC_TEST", "camera17_zoom_observers_failed reason=${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, 6, 6, 6)
        }
        val camera17TransitionObservers = runCatching {
            Camera17TransitionObserver.install(
                owner, classLoader, targetVersionName,
                cameraManagerCharacteristicsAlreadyObserved = true
            )
        }.getOrElse { error ->
            TraceLog.e("UNIVERSAL_CUBIC_TEST", "camera17_transition_observers_failed reason=${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, Camera17TransitionObserver.TOTAL_TARGETS, Camera17TransitionObserver.TOTAL_TARGETS, Camera17TransitionObserver.TOTAL_TARGETS)
        }
        val camera17LensObserver = runCatching {
            Camera17LensSelectionObserver.install(owner, classLoader, targetVersionName)
        }.getOrElse { error ->
            TraceLog.e("UNIVERSAL_CUBIC_TEST", "camera17_lens_observer_failed reason=${error.javaClass.simpleName}:${error.message}", error)
            HookInstallationSummary(0, 1, 1, 1)
        }

        val components = listOf(
            "camera16_observers" to camera16Observers,
            "universal_cubic_adapter" to universalCurve,
            "camera17_zoom_observers" to camera17ZoomObservers,
            "camera17_transition_observers" to camera17TransitionObservers,
            "camera17_lens_observer" to camera17LensObserver
        )
        val installation = HookInstallationSummary(
            installed = components.sumOf { it.second.installed },
            skipped = components.sumOf { it.second.skipped },
            total = components.sumOf { it.second.total },
            observerSetupFailures = components.sumOf { it.second.observerSetupFailures }
        )
        val componentSummary = components.joinToString(" ") { (name, value) ->
            "$name=${value.installed}/${value.total}:skipped${value.skipped}:failures${value.observerSetupFailures}"
        }
        TraceLog.i(
            "UNIVERSAL_CUBIC_TEST",
            "run_install_summary runId=$runId targetVersion=$targetVersionName " +
                "remoteConfigReady=$remoteConfigReady $componentSummary " +
                "installed=${installation.installed} skipped=${installation.skipped} total=${installation.total} " +
                "observerSetupFailures=${installation.observerSetupFailures} " +
                "camera16CurveInjector=DISABLED universalCubicAdapter=ATTEMPTED autoEnable=true " +
                "coverage=CAMERA16_ALL+CAMERA17_EXCEPT_17_5 " +
                "savedCamera17PreferencePreserved=true fullObserver=true pendingLogDrops=${TraceLog.droppedEventCount()}"
        )
        CameraProcessHeartbeat.start(
            SmoothZoomEntry.MODULE_VERSION,
            remoteConfigReady,
            installation,
            CameraProcessStatusContract.RUNTIME_MODE_UNIVERSAL_CUBIC_TESTING
        )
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
        val lensSelectionInstallation = runCatching {
            Camera17LensSelectionObserver.install(owner, classLoader)
        }.getOrElse { error ->
            TraceLog.e(
                "HOOK_CAMERA17_LENS_SELECT",
                "lens_selection_observer_installation_failed: ${error.javaClass.simpleName}:${error.message}",
                error
            )
            HookInstallationSummary(installed = 0, skipped = 1, total = 1, observerSetupFailures = 1)
        }
        val installation = HookInstallationSummary(
            installed = curveInstallation.installed + zoomInstallation.installed + transitionInstallation.installed + lensSelectionInstallation.installed,
            skipped = curveInstallation.skipped + zoomInstallation.skipped + transitionInstallation.skipped + lensSelectionInstallation.skipped,
            total = curveInstallation.total + zoomInstallation.total + transitionInstallation.total + lensSelectionInstallation.total,
            observerSetupFailures = curveInstallation.observerSetupFailures + zoomInstallation.observerSetupFailures + transitionInstallation.observerSetupFailures + lensSelectionInstallation.observerSetupFailures
        )
        TraceLog.i(
            "HOOK_CAMERA17_ADAPTIVE",
            "camera17_adaptive_plus_universal_cubic_adapter=true remoteConfigReady=$remoteConfigReady " +
                "curve=${curveInstallation.installed}/${curveInstallation.total} " +
                "zoom=${zoomInstallation.installed}/${zoomInstallation.total} " +
                "transition=${transitionInstallation.installed}/${transitionInstallation.total} " +
                "lensSelect=${lensSelectionInstallation.installed}/${lensSelectionInstallation.total} " +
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
