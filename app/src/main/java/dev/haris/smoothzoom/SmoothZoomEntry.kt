package dev.haris.smoothzoom

import dev.haris.smoothzoom.hook.CameraProcessHeartbeat
import dev.haris.smoothzoom.hook.CameraVersionRouter
import dev.haris.smoothzoom.log.TraceLog
import android.os.Build
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/** Modern libxposed entry. No work is performed before onModuleLoaded(). */
class SmoothZoomEntry : XposedModule() {
    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        val process = param.processName
        TraceLog.attach(this)
        TraceLog.i("ENTRY", "module loaded; moduleVersion=$MODULE_VERSION; process=$process; api=$apiVersion")

        // libxposed modern API is process-scoped. Do not install hooks in unrelated processes.
        if (process != TARGET_PACKAGE) {
            TraceLog.i("ENTRY", "detach: unexpected process")
            detach()
        }
    }


    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName != TARGET_PACKAGE) return

        // This early context hook is retained for process liveness and also gives the router
        // a real Context from which PackageManager can read the installed Camera version.
        val installed = CameraProcessHeartbeat.installContextCapture(this) { context ->
            CameraVersionRouter.onApplicationAttached(this, context)
        }
        TraceLog.i(
            "CAMERA_STATUS",
            "context_capture_hook_installed=$installed package=${param.packageName} api=${Build.VERSION.SDK_INT}"
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return

        TraceLog.i("ENTRY", "camera classloader ready; package=${param.packageName}")
        // The router waits until both the app Context and final classloader are available.
        // It applies the family policy, then checks each version-pinned runtime contract.
        CameraVersionRouter.onPackageReady(this, param.packageName, param.classLoader)
    }

    companion object {
        const val TARGET_PACKAGE = "com.sec.android.app.camera"
        const val MODULE_VERSION = "0.5.6-material-container-delete-alert"
    }
}
