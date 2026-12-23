package dev.haris.smoothzoom.hook

import android.os.Handler
import android.os.HandlerThread
import android.view.SurfaceView
import dev.haris.smoothzoom.log.TraceLog
import java.lang.reflect.Field
import java.lang.reflect.Proxy
import java.util.IdentityHashMap
import java.util.concurrent.Executor

/**
 * Optional read-only SurfaceView JankData observer. API is discovered at runtime because the
 * SurfaceView jank listener and desired/present timestamp accessors are not present on every API
 * 37 maintenance release. Absence is a supported result, not an installation failure.
 */
internal object SurfaceViewJankObserver {
    private data class Registration(
        val listener: Any,
        val registration: Any,
        val executor: Executor
    )

    private val lock = Any()
    private val registrations = IdentityHashMap<SurfaceView, Registration>()
    private var callbackThread: HandlerThread? = null
    private var callbackHandler: Handler? = null
    @Volatile private var availabilityLogged = false

    fun onSurfaceCreated(callbackReceiver: Any?, event: String) {
        val view = findSurfaceView(callbackReceiver)
        if (view == null) {
            TraceLog.w("SURFACE_JANK", "event=$event registration=skipped reason=surface_view_not_resolved")
            return
        }
        register(view, event)
    }

    fun onSurfaceDestroyed(callbackReceiver: Any?) {
        val view = findSurfaceView(callbackReceiver) ?: return
        val existing = synchronized(lock) { registrations.remove(view) }
        if (existing == null) return
        val removed = runCatching {
            val method = existing.registration.javaClass.methods.firstOrNull {
                it.name == "removeAfter" && it.parameterTypes.contentEquals(arrayOf(java.lang.Long.TYPE))
            } ?: error("removeAfter(long) unavailable")
            method.invoke(existing.registration, 0L)
            true
        }.getOrElse {
            TraceLog.w("SURFACE_JANK", "event=unregister result=failed reason=${it.javaClass.simpleName}:${it.message}")
            false
        }
        if (removed) TraceLog.i("SURFACE_JANK", "event=unregister result=scheduled removeAfterMs=0")
    }

    private fun findSurfaceView(callbackReceiver: Any?): SurfaceView? {
        if (callbackReceiver == null) return null
        val manager = readFieldInHierarchy(callbackReceiver, "this\$0") ?: callbackReceiver
        return readFieldInHierarchy(manager, "mSurfaceView") as? SurfaceView
    }

    private fun readFieldInHierarchy(receiver: Any, name: String): Any? {
        var type: Class<*>? = receiver.javaClass
        while (type != null) {
            val currentType = type
            val field: Field? = runCatching { currentType.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            type = type.superclass
        }
        return null
    }

    private fun register(view: SurfaceView, event: String) {
        synchronized(lock) {
            if (registrations.containsKey(view)) {
                TraceLog.i("SURFACE_JANK", "event=$event registration=already_active surfaceViewId=${identity(view)}")
                return
            }
        }

        val listenerClass = runCatching {
            Class.forName("android.view.SurfaceControl\$OnJankDataListener", false, SurfaceView::class.java.classLoader)
        }.getOrNull()
        val method = listenerClass?.let { listenerType ->
            SurfaceView::class.java.methods.firstOrNull { candidate ->
                candidate.name == "registerOnJankDataListener" && candidate.parameterTypes.size == 2 &&
                    Executor::class.java.isAssignableFrom(candidate.parameterTypes[0]) &&
                    candidate.parameterTypes[1] == listenerType
            }
        }
        if (listenerClass == null || method == null) {
            if (!availabilityLogged) {
                availabilityLogged = true
                TraceLog.w(
                    "SURFACE_JANK",
                    "event=registration_unavailable runtimeSdk=${android.os.Build.VERSION.SDK_INT} " +
                        "reason=SurfaceView_registerOnJankDataListener_not_exposed; SurfaceView_lifecycle_only"
                )
            }
            return
        }

        val handler = getCallbackHandler() ?: run {
            TraceLog.w("SURFACE_JANK", "event=registration_failed reason=callback_handler_unavailable")
            return
        }
        val executor = Executor { command ->
            if (!handler.post(command)) TraceLog.w("SURFACE_JANK", "event=callback_dispatch_failed")
        }
        val listener = Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { proxy, invoked, args ->
            when (invoked.name) {
                "onJankDataAvailable" -> {
                    val batch = args?.firstOrNull() as? List<*>
                    if (batch != null) {
                        batch.take(MAX_BATCH_ITEMS).forEach { data ->
                            if (data != null) emitSample(readSample(data))
                        }
                        if (batch.size > MAX_BATCH_ITEMS) {
                            TraceLog.w("SURFACE_JANK", "event=batch_truncated received=${batch.size} processed=$MAX_BATCH_ITEMS")
                        }
                    }
                    null
                }
                "toString" -> "SamsungSmoothZoomSurfaceJankListener"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> null
            }
        }

        val registration = runCatching {
            method.invoke(view, executor, listener) ?: error("registration returned null")
        }.getOrElse {
            TraceLog.w(
                "SURFACE_JANK",
                "event=registration_failed surfaceViewId=${identity(view)} reason=${it.cause?.javaClass?.simpleName ?: it.javaClass.simpleName}:${it.cause?.message ?: it.message}"
            )
            return
        }
        synchronized(lock) {
            registrations[view] = Registration(listener, registration, executor)
        }
        TraceLog.i(
            "SURFACE_JANK",
            "event=registered source=SurfaceView surfaceViewId=${identity(view)} " +
                "width=${view.width} height=${view.height} method=${method.name} callbackExecutor=SSZ-SurfaceJank"
        )
    }

    private fun getCallbackHandler(): Handler? = synchronized(lock) {
        callbackHandler?.let { return@synchronized it }
        runCatching {
            val thread = HandlerThread("SSZ-SurfaceJank")
            thread.start()
            val handler = Handler(thread.looper)
            callbackThread = thread
            callbackHandler = handler
            handler
        }.getOrNull()
    }

    private fun readSample(data: Any): SurfaceJankSample {
        fun number(name: String): Long? = runCatching {
            val method = data.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
                ?: return@runCatching null
            (method.invoke(data) as? Number)?.toLong()
        }.getOrNull()

        return SurfaceJankSample(
            vsyncId = number("getVsyncId"),
            jankType = number("getJankType"),
            actualAppFrameTimeNs = number("getActualAppFrameTimeNanos"),
            scheduledAppFrameTimeNs = number("getScheduledAppFrameTimeNanos"),
            desiredPresentTimeNs = number("getDesiredPresentTimeNanos"),
            presentTimeNs = number("getPresentTimeNanos")
        )
    }

    private fun emitSample(sample: SurfaceJankSample) {
        val callbackMonoNs = System.nanoTime()
        TransitionLatencyAnalyzer.recordSurfaceJank(sample, callbackMonoNs)
            .forEach { TraceLog.i("SURFACE_JANK", it) }
    }

    private fun identity(view: SurfaceView): String = Integer.toHexString(System.identityHashCode(view))

    private const val MAX_BATCH_ITEMS = 128
}
