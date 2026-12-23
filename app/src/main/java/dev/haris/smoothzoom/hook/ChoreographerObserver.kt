package dev.haris.smoothzoom.hook

import android.os.Build
import android.os.Looper
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/**
 * Runtime-discovered Choreographer observer. Android platform releases have changed the private
 * doFrame signature; discover the overload actually present instead of guessing from SDK_INT.
 * The observer measures main-looper UI callback cadence, not camera-buffer presentation.
 */
internal object ChoreographerObserver {
    private fun signature(method: java.lang.reflect.Method): String = ChoreographerMethodResolver.signature(method)

    /** Returns true only when the runtime doFrame observer hook was registered. */
    fun install(module: XposedModule): Boolean {
        try {
            val choreographerClass = Class.forName("android.view.Choreographer", false, null)
            // Android 17 uses doFrame(long,int); Android 16 used doFrame(long,int,VsyncEventData).
            // Prefer the 2-argument implementation when present, with a 3-argument fallback.
            val method = ChoreographerMethodResolver.find(choreographerClass)
                ?: error("no supported doFrame(long,int[,VsyncEventData]) method; candidates=${choreographerClass.declaredMethods.filter { it.name == "doFrame" }.joinToString { signature(it) }}")

            module.hook(method)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val args = chain.args
                    val frameTimeNs = args.getOrNull(0) as? Long
                    val choreographerFrameNumber = (args.getOrNull(1) as? Number)?.toInt() ?: -1
                    val thread = Thread.currentThread()
                    val isMainLooper = runCatching {
                        val mainLooper = Looper.getMainLooper()
                        mainLooper != null && Looper.myLooper() === mainLooper
                    }.getOrDefault(false)

                    if (frameTimeNs != null && isMainLooper && TransitionLatencyAnalyzer.isTracking()) {
                        val callbackEntryMonoNs = System.nanoTime()
                        TransitionLatencyAnalyzer.recordUiFrame(
                            frameTimeNs = frameTimeNs,
                            callbackEntryMonoNs = callbackEntryMonoNs,
                            choreographerFrameNumber = choreographerFrameNumber,
                            threadId = thread.id,
                            threadName = thread.name,
                            isMainLooperThread = true
                        ).forEach { TraceLog.i("DISPLAY_FRAME", it) }
                    }
                    chain.proceed()
                }

            TraceLog.i(
                "HOOK",
                "registered framework.choreographer.doFrame -> ${method.declaringClass.name}#${method.name}(${signature(method)}) " +
                    "runtimeSdk=${Build.VERSION.SDK_INT} mainLooperCheck=Looper_identity clock=System.nanoTime"
            )
            return true
        } catch (t: Throwable) {
            TraceLog.e(
                "HOOK",
                "failed framework.choreographer.doFrame runtimeSdk=${Build.VERSION.SDK_INT}: ${t.javaClass.simpleName}: ${t.message}",
                t
            )
            return false
        }
    }
}
