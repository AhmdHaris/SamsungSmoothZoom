package dev.haris.smoothzoom.hook

import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.SystemClock
import android.animation.ValueAnimator
import dev.haris.smoothzoom.log.TraceLog
import dev.haris.smoothzoom.engine.CustomZoomCurveInjector
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal data class HookInstallationSummary(
    val installed: Int,
    val skipped: Int,
    val total: Int,
    val observerSetupFailures: Int = 0
)

internal class CameraHookInstaller(
    private val module: XposedModule,
    private val classLoader: ClassLoader,
    /** False keeps all 79 Camera16 telemetry hooks but never replaces ZoomCurveData results. */
    private val enableCustomCurveInjection: Boolean = true
) {
    private val lensSwitchSequence = AtomicLong(0)
    @Volatile private var activeLensSwitchId: Long = 0L

    private data class RunningPhysicalIdSnapshot(
        val mainId: String?,
        val subId: String?
    )

    fun install(): HookInstallationSummary {
        TraceLog.i(
            "HOOK_CAMERA16_OBSERVER_BUNDLE",
            "install_begin targets=${HookTargets.all.size} customCurveInjection=$enableCustomCurveInjection " +
                "mode=${if (enableCustomCurveInjection) "LEGACY_ENGINE" else "READ_ONLY_OBSERVER"}"
        )
        var installed = 0
        var skipped = 0
        HookTargets.all.forEach { target ->
            try {
                val clazz = Class.forName(target.className, false, classLoader)
                val method = findMethod(clazz, target.methodName, target.parameterTypeNames)
                if (method == null) {
                    skipped++
                    TraceLog.w("HOOK", "not found ${target.id}: ${target.className}#${target.methodName}${target.parameterTypeNames}")
                    return@forEach
                }
                register(target, method)
                installed++
            } catch (t: Throwable) {
                skipped++
                TraceLog.e("HOOK", "failed ${target.id}: ${t.javaClass.simpleName}: ${t.message}", t)
            }
        }
        var observerSetupFailures = 0
        TraceLog.i("HOOK", "installation finished; installed=$installed/${HookTargets.all.size} skipped=$skipped")
        observerSetupFailures += runCatching { Camera2MetadataObserver.install(module) }
            .getOrElse {
                TraceLog.e("HOOK", "Camera2 metadata observer installation failed unexpectedly: ${it.javaClass.simpleName}:${it.message}", it)
                2
            }
        val choreographerInstalled = runCatching { ChoreographerObserver.install(module) }
            .getOrElse {
                TraceLog.e("HOOK", "Choreographer observer installation failed unexpectedly: ${it.javaClass.simpleName}:${it.message}", it)
                false
            }
        if (!choreographerInstalled) observerSetupFailures++
        TraceLog.i("HOOK", "observer setup failures=$observerSetupFailures")
        return HookInstallationSummary(installed, skipped, HookTargets.all.size, observerSetupFailures)
    }

    private fun findMethod(clazz: Class<*>, name: String, params: List<String>): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val match = current.declaredMethods.firstOrNull { method ->
                method.name == name && method.parameterTypes.map { it.name } == params
            }
            if (match != null) return match
            current = current.superclass
        }
        return null
    }

    private fun register(target: HookTargets.Target, method: Method) {
        module.hook(method)
            .setPriority(XposedInterface.PRIORITY_LOWEST)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val args = chain.args
                val receiver = chain.thisObject
                if (target.id == "maker.public.setting" ||
                    target.id == "core2.capture.request.map.apply" ||
                    target.id == "core2.capture.request.builder.set"
                ) {
                    val keyArgIndex = when (target.id) {
                        "maker.public.setting" -> 0
                        "core2.capture.request.map.apply", "core2.capture.request.builder.set" -> 2
                        else -> -1
                    }
                    if (!CameraZoomPayloadTrace.isRelevantKey(args.getOrNull(keyArgIndex))) {
                        return@intercept chain.proceed()
                    }
                }
                val requestLabel = if (target.onlyApplySettingsRequest) {
                    when (val requestId = args.firstOrNull()) {
                        is Enum<*> -> requestId.name
                        null -> ""
                        else -> requestId.toString()
                    }
                } else ""

                // The request queue is shared by multiple settings; keep only APPLY_SETTINGS.
                if (target.onlyApplySettingsRequest && requestLabel != "APPLY_SETTINGS") {
                    return@intercept chain.proceed()
                }

                // Establish a correlation token before Samsung enters the lens-switch method.
                // Nested calls (onLensChange/startSeamlessZoomAnimation) inherit this ID.
                if (target.id == "lens.switch.request") {
                    val id = lensSwitchSequence.incrementAndGet()
                    activeLensSwitchId = id
                    TraceLog.i(
                        "LENS",
                        "begin switchId=$id requestedZoomValue=${safeValue(args.getOrNull(0))} ${describeLensContext(receiver)}"
                    )
                }
                val lensSwitchId = activeLensSwitchId
                val lensContextBefore = if (target.id.startsWith("lens.")) describeLensContext(receiver) else ""
                val previewStateBefore = if (target.id.startsWith("preview.animation.")) describePreviewAnimationState(receiver) else ""
                val policyCallerBefore = if (target.id == "lens.auto.policy.configure" || target.id == "maker.connection.parameters.snapshot") describePolicyCaller() else ""
                val physicalIdBefore = if (target.id == "maker.physical.id.update") {
                    readRunningPhysicalIdSnapshot(receiver)
                } else null
                val capturePhysicalBefore = when (target.id) {
                    "maker.capture.physical.id" -> receiver?.let { findFieldValue(it, "mCapturePhysicalId") }
                    "maker.capture.sub.physical.id" -> receiver?.let { findFieldValue(it, "mCaptureSubPhysicalId") }
                    else -> null
                }
                val zoomPayloadBefore = when (target.id) {
                    "maker.public.setting" -> safeZoomPayloadTrace("maker_public_setting") {
                        CameraZoomPayloadTrace.describeMakerPublicSetting(receiver, args.toList())
                    }
                    // Builder readback must happen after chain.proceed(); the before-call
                    // value would simply report the previous request state.
                    "device.picture.capture.submit" -> safeZoomPayloadTrace("picture_capture_options") {
                        CameraZoomPayloadTrace.describePictureOptions(args.getOrNull(0))
                    }
                    "device.multi.picture.submit" -> safeZoomPayloadTrace("multi_picture_options") {
                        CameraZoomPayloadTrace.describePictureOptionsList(args.getOrNull(0))
                    }
                    "device.multi.picture.sequence.submit" -> safeZoomPayloadTrace("multi_picture_sequence_options") {
                        "sequence=${args.getOrNull(0)?.javaClass?.name ?: "null"} " +
                            CameraZoomPayloadTrace.describePictureOptionsList(args.getOrNull(1))
                    }
                    else -> null
                }

                val isFrameCallback = target.id == "maker.physical.id.update"
                val callbackEntryElapsedRealtimeNs = if (isFrameCallback) SystemClock.elapsedRealtimeNanos() else 0L
                val callbackThread = if (isFrameCallback) Thread.currentThread() else null
                val customTransitionContext = if (target.id == "view.transition.start") {
                    runCatching { CustomZoomEngineContext.begin(receiver, args.toTypedArray()) }.getOrNull()
                } else null
                if (customTransitionContext != null) {
                    TraceLog.i("CUSTOM_ZOOM", "transition_context from=${customTransitionContext.fromZoomLevel} " +
                        "to=${customTransitionContext.toZoomLevel} category=${customTransitionContext.category} " +
                        "smoothSupported=${customTransitionContext.smoothSupported}")
                }
                val curveTransitionBegin = if (target.id == "view.transition.start") {
                    safeCurveTrace("transition_begin") {
                        ZoomCurveTrace.beginTransition(
                            receiver,
                            (args.getOrNull(0) as? Number)?.toInt(),
                            (args.getOrNull(1) as? Number)?.toInt()
                        )
                    }.also { TraceLog.i("ZOOM_CURVE", "transition_begin $it") }
                } else null
                val curveCallbackBegin = if (target.id == "view.curve.callback.execute") {
                    safeCurveTrace("callback_enter") { ZoomCurveTrace.beginCallback(receiver, args.toList()) }.also {
                        TraceLog.i("ZOOM_CURVE", "callback_enter $it")
                    }
                } else null
                val curveSmoothStartBefore = if (target.id == "view.curve.animation.start") {
                    safeCurveTrace("smooth_start_enter") {
                        ZoomCurveTrace.describeSmoothStartEntry(receiver, args.getOrNull(0))
                    }.also { TraceLog.i("ZOOM_CURVE", "smooth_start_enter $it") }
                } else null
                val curveScheduleBegin = if (target.id == "view.curve.schedule.sample") {
                    val trace = safeCurveTrace("sample_schedule_enter") {
                        ZoomCurveTrace.recordScheduledSample(receiver, args.toList())
                    }
                    TraceLog.i("ZOOM_CURVE", "sample_schedule_enter ${describeScheduledCurveSample(args)} $trace")
                    trace
                } else null
                val curveHandlerBefore = when (target.id) {
                    "view.curve.handler.create" -> safeCurveTrace("handler_before_create") { ZoomCurveTrace.handlerState(receiver, "before_create") }
                    "view.curve.handler.stop" -> safeCurveTrace("handler_before_stop") { ZoomCurveTrace.handlerState(receiver, "before_stop") }
                    "view.curve.view.clear" -> safeCurveTrace("view_clear_before") {
                        "${ZoomCurveTrace.transitionHistorySummary(receiver)} " + ZoomCurveTrace.handlerState(receiver, "before_clear")
                    }
                    "view.curve.animation.cancel" -> safeCurveTrace("animation_cancel_before") {
                        ZoomCurveTrace.runtimeTransitionState(receiver, "before_cancel")
                    }
                    "view.curve.animation.end" -> safeCurveTrace("animation_end_before") {
                        ZoomCurveTrace.runtimeTransitionState(receiver, "before_end")
                    }
                    else -> null
                }
                val startedNs = System.nanoTime()
                when (target.id) {
                    "presenter.transition.request" -> {
                        TransitionLatencyAnalyzer.beginRequest(
                            origin = "PRESENTER_ZOOM_REQUEST",
                            requestedZoom = safeValue(args.getOrNull(0)),
                            nowMonoNs = startedNs
                        ).forEach { TraceLog.i("TRANSITION_LATENCY", it) }
                    }
                    "lens.switch.request" -> {
                        TransitionLatencyAnalyzer.beginRequest(
                            origin = "LENS_SWITCH_REQUEST",
                            requestedZoom = safeValue(args.getOrNull(0)),
                            nowMonoNs = startedNs
                        ).forEach { TraceLog.i("TRANSITION_LATENCY", it) }
                    }
                }
                var curveTransitionExit: String? = null
                var curveCallbackExit: String? = null
                var curveScheduleExit: String? = null
                var curveScheduleMethodReturned = false
                var result: Any? = try {
                    chain.proceed().also {
                        if (target.id == "view.curve.schedule.sample") curveScheduleMethodReturned = true
                    } // Original Samsung method always runs; eligible curve-list results may be replaced afterward.
                } finally {
                    // The curve lookup is nested synchronously inside startZoomTransition(from,to).
                    // Always clear the ThreadLocal correlation, even if Samsung throws.
                    if (target.id == "view.transition.start") {
                        curveTransitionExit = safeCurveTrace("transition_exit") { ZoomCurveTrace.endSynchronousRequest() }
                        if (customTransitionContext != null) runCatching { CustomZoomEngineContext.end() }
                    }
                    if (target.id == "view.curve.callback.execute") {
                        curveCallbackExit = safeCurveTrace("callback_exit") { ZoomCurveTrace.endCallback() }
                    }
                    if (target.id == "view.curve.schedule.sample") {
                        curveScheduleExit = safeCurveTrace("schedule_exit") {
                            ZoomCurveTrace.endScheduledSample(curveScheduleMethodReturned)
                        }
                    }
                }
                val nativeCurveResult = if (target.id == "view.curve.data.list") result else null
                var customCurveDecision = "not_applicable"
                var effectiveCurveTrace = "not_recorded"
                if (target.id == "view.curve.data.list") {
                    // Keep diagnostic context available to the common trace line in both modes.
                    // The read-only family lane may inspect these values, but never consumes them
                    // to replace the native Camera 16 curve result.
                    val context = CustomZoomEngineContext.current()
                    val snapshot = RemoteZoomConfigReader.currentSnapshot()
                    val config = snapshot?.config
                    if (!enableCustomCurveInjection) {
                        // The Universal Cubic family-testing lane uses this legacy observer only to capture
                        // native curve input/output. The Universal Cubic adapter is the sole
                        // component allowed to attempt a curve mutation in that lane.
                        customCurveDecision = "disabled:read_only_observer_bundle_universal_adapter_owns_experiment"
                    } else {
                        val skipReason = CustomZoomEligibility.skipReason(context, config)
                        if (skipReason != null) {
                            customCurveDecision = "skipped:$skipReason"
                        } else {
                            val eligibleContext = requireNotNull(context)
                            val eligibleConfig = requireNotNull(config)
                            val outcome = runCatching {
                                val sampleClass = Class.forName("C2.w", false, classLoader)
                                CustomZoomCurveInjector.build(
                                    nativeResult = nativeCurveResult,
                                    fromZoomLevel = eligibleContext.fromZoomLevel,
                                    toZoomLevel = eligibleContext.toZoomLevel,
                                    config = eligibleConfig,
                                    sampleClass = sampleClass
                                )
                            }.getOrElse { error ->
                                CustomZoomCurveInjector.Outcome(null, false, "injector_exception", "${error.javaClass.simpleName}:${error.message}")
                            }
                            customCurveDecision = "decision=${outcome.reason} ${outcome.detail}"
                            if (outcome.applied && outcome.replacement != null) {
                                result = outcome.replacement
                            }
                        }
                    }
                    effectiveCurveTrace = safeCurveTrace("effective_curve") {
                        ZoomCurveTrace.recordEffectiveCurve(result, customCurveDecision.startsWith("decision=applied"))
                    }
                    TraceLog.i(
                        "CUSTOM_ZOOM",
                        "${if (customCurveDecision.startsWith("decision=applied")) "APPLIED" else "FALLBACK_NATIVE"} " +
                            "${customCurveDecision.replace('\n', ' ')} " +
                            "revision=${snapshot?.revision ?: -1} profile=${config?.profileName ?: "none"} " +
                            "enabled=${config?.customEngineEnabled ?: false} category=${context?.category ?: "unknown"} " +
                            "from=${context?.fromZoomLevel ?: -1} to=${context?.toZoomLevel ?: -1}"
                    )
                }
                val finishedNs = System.nanoTime()
                val zoomPayloadAfter = when (target.id) {
                    "maker.public.setting" -> safeZoomPayloadTrace("maker_public_setting_after") {
                        CameraZoomPayloadTrace.describeMakerPublicSettingAfter(receiver, args.toList())
                    }
                    "core2.capture.request.map.apply" -> safeZoomPayloadTrace("builder_map_apply_after") {
                        CameraZoomPayloadTrace.describeBuilderMapApply(args.toList())
                    }
                    "core2.capture.request.builder.set" -> safeZoomPayloadTrace("builder_set_after") {
                        CameraZoomPayloadTrace.describeBuilderSet(args.toList())
                    }
                    else -> null
                }
                val callbackExitElapsedRealtimeNs = if (isFrameCallback) SystemClock.elapsedRealtimeNanos() else 0L
                val elapsedUs = (finishedNs - startedNs) / 1_000L
                val physicalIdAfter = if (isFrameCallback) {
                    readRunningPhysicalIdSnapshot(receiver)
                } else null
                val physicalTransitionId = if (isFrameCallback) {
                    FrameContinuityTracker.observe(
                        captureResult = args.getOrNull(1) as? CaptureResult,
                        maker = receiver,
                        physicalId = physicalIdAfter?.mainId,
                        subPhysicalId = physicalIdAfter?.subId,
                        appLensSwitchId = lensSwitchId,
                        callbackEntryElapsedRealtimeNs = callbackEntryElapsedRealtimeNs,
                        callbackEntryMonoNs = startedNs,
                        callbackExitElapsedRealtimeNs = callbackExitElapsedRealtimeNs,
                        callbackExitMonoNs = finishedNs,
                        callbackThreadId = callbackThread?.id ?: -1L,
                        callbackThreadName = callbackThread?.name ?: "unknown"
                    )
                } else 0L
                val physicalIdDetails = if (isFrameCallback) {
                    describeRunningPhysicalIdUpdate(receiver, args, physicalIdBefore)
                        ?.let {
                            val captureContext = describeCaptureResultContext(args.getOrNull(1) as? CaptureResult)
                            "physicalTransitionId=${physicalTransitionId.takeIf { id -> id > 0L } ?: "none"} $it $captureContext"
                        }
                } else null
                if (isFrameCallback && physicalTransitionId > 0L) {
                    val captureResult = args.getOrNull(1) as? CaptureResult
                    val sensorTimestamp = runCatching { captureResult?.get(CaptureResult.SENSOR_TIMESTAMP) }.getOrNull()
                    TransitionLatencyAnalyzer.recordPhysicalTransition(
                        transitionId = physicalTransitionId,
                        previousPhysicalId = physicalIdBefore?.mainId,
                        newPhysicalId = physicalIdAfter?.mainId,
                        callbackEntryMonoNs = startedNs,
                        callbackExitMonoNs = finishedNs,
                        frameNumber = captureResult?.frameNumber?.takeIf { it >= 0L },
                        sensorTimestampNs = sensorTimestamp
                    ).forEach { TraceLog.i("TRANSITION_LATENCY", it) }
                }
                val previewSurfaceDetails = when (target.id) {
                    "preview.surface.created" -> PreviewSurfaceObserver.describeSurfaceHolderEvent("surfaceCreated", args)
                    "preview.surface.changed" -> PreviewSurfaceObserver.describeSurfaceHolderEvent("surfaceChanged", args)
                    "preview.surface.destroyed" -> PreviewSurfaceObserver.describeSurfaceHolderEvent("surfaceDestroyed", args)
                    "preview.surface.current" -> PreviewSurfaceObserver.describeCurrentPreviewSurface(args.getOrNull(0), result)
                    "preview.texture.available" -> PreviewSurfaceObserver.observeTextureEvent("onSurfaceTextureAvailable", args)
                    "preview.texture.size.changed" -> PreviewSurfaceObserver.observeTextureEvent("onSurfaceTextureSizeChanged", args)
                    "preview.texture.destroyed" -> PreviewSurfaceObserver.observeTextureEvent("onSurfaceTextureDestroyed", args)
                    "preview.texture.updated" -> PreviewSurfaceObserver.observeTextureEvent("onSurfaceTextureUpdated", args)
                    else -> null
                }
                when (target.id) {
                    "preview.surface.created", "preview.surface.changed" -> {
                        TransitionLatencyAnalyzer.notePreviewBackend("SURFACE_VIEW", target.id)
                        SurfaceViewJankObserver.onSurfaceCreated(receiver, target.id)
                    }
                    "preview.surface.destroyed" -> SurfaceViewJankObserver.onSurfaceDestroyed(receiver)
                    "preview.texture.available", "preview.texture.size.changed" -> {
                        TransitionLatencyAnalyzer.notePreviewBackend("TEXTURE_VIEW", target.id)
                    }
                    "preview.texture.updated" -> {
                        TransitionLatencyAnalyzer.recordTextureUpdate(
                            callbackMonoNs = finishedNs,
                            textureTimestampNs = PreviewSurfaceObserver.readTextureTimestampNs(args)
                        ).forEach { TraceLog.i("TRANSITION_LATENCY", it) }
                    }
                }
                if (target.id == "preview.texture.updated" && previewSurfaceDetails == null) {
                    return@intercept result
                }
                // MakerBase.setRunningPhysicalId() can run for every capture result. Emit only
                // when one of the stored physical-ID values changes, not once per frame.
                if (target.id == "maker.physical.id.update" && physicalIdDetails == null) {
                    return@intercept result
                }
                if (target.id == "presenter.zoom.value") {
                    TransitionLatencyAnalyzer.recordZoomSample(safeValue(args.getOrNull(0)), finishedNs)
                }
                val latencyMilestone = when (target.id) {
                    "lens.change.request" -> "LENS_CHANGE_REQUEST"
                    "lens.seamless.animation.start" -> "SEAMLESS_ZOOM_START"
                    "preview.animation.presenter.request", "preview.animation.request" -> "PREVIEW_ANIMATION_REQUEST"
                    "preview.animation.presenter.snapshot" -> "PREVIEW_SNAPSHOT_READY"
                    "preview.animation.start" -> "PREVIEW_ANIMATION_START"
                    "preview.animation.hide", "preview.animation.seamless.hide" -> "PREVIEW_ANIMATION_HIDE"
                    "preview.animation.cancel" -> "PREVIEW_ANIMATION_CANCEL"
                    "lens.preview.start.completed" -> "PREVIEW_START_COMPLETED"
                    else -> null
                }
                if (latencyMilestone != null) {
                    TransitionLatencyAnalyzer.recordMilestone(
                        name = latencyMilestone,
                        nowMonoNs = finishedNs,
                        detail = "target=${target.id} durationUs=$elapsedUs"
                    ).forEach { TraceLog.i("TRANSITION_LATENCY", it) }
                }
                val receiverName = receiver?.javaClass?.name ?: "<static>"
                val argSummary = args.mapIndexed { index, value -> describeArg(index, value) }
                    .joinToString(prefix = "[", postfix = "]")
                val details = when (target.id) {
                    "controller.zoom.level.maker.update" ->
                        " cameraFacing=${safeValue(args.getOrNull(0))} zoomLevel=${safeValue(args.getOrNull(1))}"
                    "presenter.zoom.value" ->
                        " requestedZoomLevel=${safeValue(args.getOrNull(0))} ${safeCurveTrace("presenter_zoom") { ZoomCurveTrace.recordPresenterZoomRequest(args.getOrNull(0)) }}"
                    "video.initial.back.zoom" ->
                        " minDigitalZoomRatio=${safeValue(args.getOrNull(0))} ${describeVideoInitialBackContext(receiver)}"
                    "view.transition.start" ->
                        " ${curveTransitionBegin ?: ""} requestExit={${curveTransitionExit ?: "unknown"}}"
                    "view.smooth.available" ->
                        " ${safeCurveTrace("smooth_decision") { ZoomCurveTrace.recordSmoothDecision(receiver, result, args.getOrNull(0)) }}"
                    "view.curve.data.list" ->
                        " native={${describeZoomCurveData(nativeCurveResult)}} active={${describeZoomCurveData(result)}} " +
                            "custom={$customCurveDecision} effectiveTrace={$effectiveCurveTrace} ${safeCurveTrace("curve_lookup") {
                                ZoomCurveTrace.recordCurveLookup(
                                    (args.getOrNull(0) as? Number)?.toInt(),
                                    (args.getOrNull(1) as? Number)?.toInt(),
                                    nativeCurveResult
                                )
                            }}"
                    "view.curve.animation.start" ->
                        " before={${curveSmoothStartBefore ?: "unknown"}} after={${safeCurveTrace("smooth_start") { ZoomCurveTrace.recordSmoothStart(receiver, args.getOrNull(0)) }}}"
                    "view.curve.schedule.sample" ->
                        " scheduleBefore={${curveScheduleBegin ?: "unknown"}} scheduleAfter={${curveScheduleExit ?: "unknown"}}"
                    "view.curve.callback.execute" ->
                        " callbackBefore={${curveCallbackBegin ?: "unknown"}} callbackAfter={${curveCallbackExit ?: "unknown"}}"
                    "view.curve.animation.start.state" ->
                        " ${safeCurveTrace("animation_start_state") { ZoomCurveTrace.activeTransitionSummary(receiver) }} transitionRunning=${findFieldValue(receiver, "mIsTransitionAnimationRunning") ?: "?"}"
                    "view.curve.animation.end" ->
                        " before={${curveHandlerBefore ?: "unknown"}} after={${safeCurveTrace("animation_end") { ZoomCurveTrace.recordAnimationEnd(receiver) }}}"
                    "view.curve.animation.cancel" ->
                        " before={${curveHandlerBefore ?: "unknown"}} after={${safeCurveTrace("animation_cancel") { ZoomCurveTrace.recordCancel(receiver) }}}"
                    "view.curve.simple.animation.start" ->
                        " ${safeCurveTrace("simple_animation") { ZoomCurveTrace.recordSimpleAnimation(receiver, args.toList()) }}"
                    "view.curve.zoom.direct.set" ->
                        " ${safeCurveTrace("direct_zoom_set") { ZoomCurveTrace.recordDirectSet(receiver, args.toList()) }}"
                    "view.curve.handler.create" ->
                        " before={${curveHandlerBefore ?: "unknown"}} after={${safeCurveTrace("handler_after_create") { ZoomCurveTrace.handlerState(receiver, "after_create") }}}"
                    "view.curve.handler.stop" ->
                        " before={${curveHandlerBefore ?: "unknown"}} after={${safeCurveTrace("handler_after_stop") { ZoomCurveTrace.handlerState(receiver, "after_stop") }}}"
                    "view.curve.view.clear" ->
                        " before={${curveHandlerBefore ?: "unknown"}} after={${safeCurveTrace("view_clear_after") { ZoomCurveTrace.recordClear(receiver) }}} history={${safeCurveTrace("view_clear_history") { ZoomCurveTrace.transitionHistorySummary(receiver) }}} handler={${safeCurveTrace("handler_after_clear") { ZoomCurveTrace.handlerState(receiver, "after_clear") }}}"
                    "lens.auto.policy.configure" ->
                        " requestedAutoLensSwitching=${safeValue(args.getOrNull(0))} ${describeAutoLensPolicy(receiver)} caller=$policyCallerBefore"
                    "maker.connection.parameters.snapshot" ->
                        " ${describeConnectionParameters(result)} caller=$policyCallerBefore"
                    "maker.connect.camera.id" ->
                        " requestedCameraId=${describeCameraId(args.getOrNull(0))}"
                    "maker.physical.id.update" -> " switchId=$lensSwitchId $physicalIdDetails"
                    "maker.capture.physical.id" ->
                        " ${describeCapturePhysicalId(receiver, args, sub = false, captureBefore = capturePhysicalBefore)}"
                    "maker.capture.sub.physical.id" ->
                        " ${describeCapturePhysicalId(receiver, args, sub = true, captureBefore = capturePhysicalBefore)}"
                    "maker.running.physical.callback.enable" ->
                        " callbackEnabled=${safeValue(args.getOrNull(0))}"
                    "maker.running.physical.callback" -> {
                        val reportedId = args.getOrNull(1) as? String
                        " switchId=$lensSwitchId captureTimestampNs=${safeValue(args.getOrNull(0))} " +
                            "reportedPhysicalCameraId=${safeValue(reportedId)} ${Camera2MetadataObserver.matchPhysicalId(reportedId)} " +
                            "camDevice=${describeCamDevice(args.getOrNull(2))}"
                    }
                    "lens.camera.id.by.lens" ->
                        " lensIndex=${safeValue(args.getOrNull(0))} resolvedCameraId=${describeCameraId(result)}"
                    "lens.by.camera.id" ->
                        " cameraId=${describeCameraId(args.getOrNull(0))} resolvedLensIndex=${safeValue(result)}"
                    "device.repeating.state.dispatch" ->
                        " activeRepeatingState=${describeCurrentRepeatingState(receiver)} result=$result"
                    "device.preview.camera2.submit" ->
                        " requestCount=${describeRepeatingRequestCount(args.getOrNull(0))} highSpeed=${safeValue(args.getOrNull(2))} sessionMode=${describeDeviceSessionMode(receiver)}"
                    "device.record.camera2.submit" ->
                        " requestCount=${describeRepeatingRequestCount(args.getOrNull(0))} highSpeed=${safeValue(args.getOrNull(2))} sessionMode=${describeDeviceSessionMode(receiver)}"
                    "video.zoom.value.changed" ->
                        " previousZoom=${safeValue(args.getOrNull(0))} newZoom=${safeValue(args.getOrNull(1))} ${describeVideoZoomState(receiver)}"
                    "video.zoom.value.saved", "video.zoom.value.reset" ->
                        " ${describeVideoZoomState(receiver)}"
                    "maker.public.setting" -> " before={${zoomPayloadBefore ?: "payloadTrace=unavailable"}} after={${zoomPayloadAfter ?: "payloadTrace=unavailable"}}"
                    "core2.capture.request.map.apply" -> " ${zoomPayloadAfter ?: "builderMap=unavailable"}"
                    "core2.capture.request.builder.set" -> " ${zoomPayloadAfter ?: "builderSet=unavailable"}"
                    "device.picture.capture.submit" ->
                        " requestOptionsBefore={${zoomPayloadBefore ?: "unavailable"}} sequenceId=${safeValue(result)} " +
                            "deviceState=${describeDeviceSessionMode(receiver)}"
                    "device.multi.picture.submit" ->
                        " requestOptionsBefore={${zoomPayloadBefore ?: "unavailable"}} sequenceId=${safeValue(result)} " +
                            "deviceState=${describeDeviceSessionMode(receiver)}"
                    "device.multi.picture.sequence.submit" ->
                        " requestOptionsBefore={${zoomPayloadBefore ?: "unavailable"}} sequenceId=${safeValue(result)} " +
                            "deviceState=${describeDeviceSessionMode(receiver)}"
                    "engine.apply.request.execute" ->
                        " updater=${describeUpdater(receiver)}"
                    "lens.switch.request" ->
                        " switchId=$lensSwitchId requestedZoomValue=${safeValue(args.getOrNull(0))} result=$result contextBefore={$lensContextBefore} contextAfter={${describeLensContext(receiver)}}"
                    "lens.change.request", "lens.seamless.animation.start" ->
                        " switchId=$lensSwitchId targetCameraId=${safeValue(args.getOrNull(0))} targetZoomValue=${safeValue(args.getOrNull(1))} contextBefore={$lensContextBefore}"
                    "lens.seamless.animation.end" ->
                        " switchId=$lensSwitchId contextAfter={${describeLensContext(receiver)}}"
                    "lens.preview.start.completed" ->
                        " switchId=$lensSwitchId contextAfter={${describeLensContext(receiver)}}"
                    "lens.physical.camera.id" ->
                        " switchId=$lensSwitchId reportedPhysicalCameraId=${safeValue(args.getOrNull(0))} contextAfter={${describeLensContext(receiver)}}"
                    "lens.general.type.changed" ->
                        " switchId=$lensSwitchId generalLensType=${safeValue(args.getOrNull(0))} contextAfter={${describeLensContext(receiver)}}"
                    "lens.seamless.zoom.value" ->
                        " switchId=$lensSwitchId requestedZoomValue=${safeValue(args.getOrNull(0))} currentZoomValue=${safeValue(args.getOrNull(1))} contextBefore={$lensContextBefore}"
                    "preview.animation.request" ->
                        " switchId=$lensSwitchId selectedAnimationType=${enumName(args.getOrNull(0))} snapshotRect=${describeRect(args.getOrNull(2))} stateBefore={$previewStateBefore} stateAfter={${describePreviewAnimationState(receiver)}}"
                    "preview.animation.presenter.request" ->
                        " switchId=$lensSwitchId requestedAnimationType=${enumName(args.getOrNull(0))}"
                    "preview.animation.presenter.snapshot" ->
                        " switchId=$lensSwitchId snapshotAnimationType=${enumName(args.getOrNull(1))} bitmap=${describeBitmap(args.getOrNull(0))}"
                    "preview.animation.start" ->
                        " switchId=$lensSwitchId stateBefore={$previewStateBefore} bitmap=${describeBitmap(args.getOrNull(0))} targetRect=${describeRect(args.getOrNull(1))} stateAfter={${describePreviewAnimationState(receiver)}}"
                    "preview.animation.seamless.start" ->
                        " switchId=$lensSwitchId stateBefore={$previewStateBefore} animatorAfter={${describeSeamlessAnimator(receiver)}}"
                    "preview.animation.hide" ->
                        " switchId=$lensSwitchId targetRect=${describeRect(args.getOrNull(0))} stateBefore={$previewStateBefore} stateAfter={${describePreviewAnimationState(receiver)}} animatorAfter={${describeSeamlessAnimator(receiver)}}"
                    "preview.animation.seamless.hide" ->
                        " switchId=$lensSwitchId stateBefore={$previewStateBefore} animatorAfter={${describeSeamlessAnimator(receiver)}}"
                    "preview.animation.cancel" ->
                        " switchId=$lensSwitchId stateBefore={$previewStateBefore} stateAfter={${describePreviewAnimationState(receiver)}}"
                    "preview.animation.snapshot.error" ->
                        " switchId=$lensSwitchId stateAfter={${describePreviewAnimationState(receiver)}}"
                    "preview.surface.created", "preview.surface.changed", "preview.surface.destroyed",
                    "preview.surface.current", "preview.texture.available", "preview.texture.size.changed",
                    "preview.texture.destroyed", "preview.texture.updated" -> " $previewSurfaceDetails"
                    else -> ""
                }
                TraceLog.i(
                    when {
                        target.id == "maker.public.setting" -> "MAKER_ZOOM_PAYLOAD"
                        target.id == "core2.capture.request.map.apply" || target.id == "core2.capture.request.builder.set" -> "CAMERA_REQUEST_PAYLOAD"
                        target.id.startsWith("device.picture.capture.") || target.id.startsWith("device.multi.picture.") -> "STILL_CAPTURE_PAYLOAD"
                        target.id.startsWith("maker.physical.") || target.id.startsWith("maker.running.physical.") || target.id.startsWith("maker.capture.") -> "PHYSICAL_CAMERA"
                        target.id.startsWith("maker.connection.") -> "MAKER_CONNECT"
                        target.id.startsWith("lens.camera.") || target.id.startsWith("lens.by.") -> "LENS_MAP"
                        target.id.startsWith("device.") -> "REPEATING_PIPELINE"
                        target.id.startsWith("lens.auto.") -> "AUTO_LENS"
                        target.id.startsWith("maker.connect.") -> "MAKER_CONNECT"
                        target.id.startsWith("lens.") -> "LENS"
                        target.id.startsWith("preview.animation.") -> "PREVIEW_ANIM"
                        target.id.startsWith("preview.surface.") || target.id.startsWith("preview.texture.") -> "PREVIEW_SURFACE"
                        target.id.startsWith("view.curve.") || target.id == "view.transition.start" ||
                            target.id == "view.smooth.available" || target.id == "presenter.zoom.value" -> "ZOOM_CURVE"
                        else -> "CALL"
                    },
                    "${target.id} receiver=$receiverName args=$argSummary result=${safeResult(target, result)}$details elapsedUs=$elapsedUs"
                )

                // The animation-end callback is the only verified terminal notification in
                // this observer set. Keep the token alive until this callback arrives.
                if (target.id == "lens.seamless.animation.end" && activeLensSwitchId == lensSwitchId) {
                    activeLensSwitchId = 0L
                    TraceLog.i("LENS", "end switchId=$lensSwitchId")
                }
                result
            }
        TraceLog.i(
            "HOOK",
            "registered ${target.id} -> ${method.declaringClass.name}#${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
        )
    }

    /**
     * Diagnostic failures must never prevent or replace Samsung's camera operation.
     * Keep all new curve-trace reflection and state accounting fail-open to the original call.
     */
    private inline fun safeCurveTrace(label: String, action: () -> String): String = try {
        action()
    } catch (t: Throwable) {
        "traceError=$label:${t.javaClass.simpleName}:${t.message ?: "no-message"}"
    }

    /** New payload observers must never interfere with the original camera operation. */
    private inline fun safeZoomPayloadTrace(label: String, action: () -> String): String = try {
        action()
    } catch (t: Throwable) {
        "payloadTraceError=$label:${t.javaClass.simpleName}:${t.message ?: "no-message"}"
    }

    private fun describeArg(index: Int, value: Any?): String {
        if (value is CaptureRequest.Key<*>) {
            val keyName = runCatching {
                value.javaClass.getMethod("getName").invoke(value) as? String
            }.getOrNull()
            return "arg$index:key=${keyName ?: value.javaClass.name}"
        }
        if (value is Enum<*>) return "arg$index:enum=${value.name}"
        if (value is Rect) return "arg$index:${describeRect(value)}"
        if (value is Bitmap) return "arg$index:${describeBitmap(value)}"
        if (value is Collection<*>) return "arg$index:${value.javaClass.simpleName}(size=${value.size})"
        if (value is Number || value is Boolean || value is CharSequence || value == null) {
            return "arg$index:${safeValue(value)}"
        }
        return "arg$index:${value.javaClass.name}"
    }

    private fun safeResult(target: HookTargets.Target, value: Any?): String =
        if (target.id == "view.curve.data.list") "ArrayList(size=${(value as? List<*>)?.size ?: -1})" else safeValue(value)

    /**
     * C2.w is a public final DEX class with public float field `a` (zoom ratio)
     * and public int field `b` (per-sample Handler.postDelayed delay in milliseconds).
     */
    private fun describeZoomCurveData(value: Any?): String {
        if (value !is List<*>) return "curveData=${safeValue(value)}"
        if (value.isEmpty()) return "curveSamples=0 sumDelayToNextMs=0 points=[]"

        val pointValues = ArrayList<String>(value.size)
        var sumDelayToNextMs = 0L
        var readCount = 0
        value.forEachIndexed { index, sample ->
            if (sample == null) return@forEachIndexed
            val point = runCatching {
                val ratioField = sample.javaClass.getField("a")
                val delayField = sample.javaClass.getField("b")
                val ratio = ratioField.getFloat(sample)
                val delayMs = delayField.getInt(sample)
                // The last list item's delay has no next item to schedule.
                if (index < value.lastIndex) sumDelayToNextMs += delayMs.toLong()
                readCount++
                String.format(Locale.US, "%.3f@%dms", ratio, delayMs)
            }.getOrNull()
            if (point != null) pointValues += point
        }
        return "curveSamples=${value.size} readable=$readCount sumDelayToNextMs=$sumDelayToNextMs points=${pointValues.joinToString(prefix = "[", postfix = "]")}"
    }

    private fun enumName(value: Any?): String = (value as? Enum<*>)?.name ?: safeValue(value)

    private fun describeRect(value: Any?): String = when (value) {
        is Rect -> "${value.left},${value.top}-${value.right},${value.bottom}(${value.width()}x${value.height()})"
        else -> safeValue(value)
    }

    private fun describeBitmap(value: Any?): String = when (value) {
        is Bitmap -> runCatching {
            "${value.width}x${value.height},config=${value.config},recycled=${value.isRecycled}"
        }.getOrElse {
            "Bitmap(recycled=${runCatching { value.isRecycled }.getOrDefault(true)})"
        }
        else -> safeValue(value)
    }

    /**
     * Read-only snapshot of the concrete Samsung PreviewAnimationLayerView state.
     * Field and animator inspection is guarded because this is a ROM-specific private implementation.
     */
    private fun describePreviewAnimationState(receiver: Any?): String {
        if (receiver == null) return "animationType=? snapshotTaken=? nextRect=?"
        val animationType = (findFieldValue(receiver, "mCurrentAnimationType") as? Enum<*>)?.name ?: "?"
        val snapshotTaken = findFieldValue(receiver, "mSnapShotTaken")?.toString() ?: "?"
        val nextRect = describeRect(findFieldValue(receiver, "mNextPreviewRect"))
        val seamlessAnimator = describeSeamlessAnimator(receiver)
        val blurAnimator = describeAnimator(findFieldValue(receiver, "mBlurImageAnimator"))
        return "animationType=$animationType snapshotTaken=$snapshotTaken nextRect=$nextRect seamless={$seamlessAnimator} blur={$blurAnimator}"
    }

    private fun describeSeamlessAnimator(receiver: Any?): String =
        describeAnimator(receiver?.let { findFieldValue(it, "mSeamlessAnimator") })

    private fun describeAnimator(value: Any?): String {
        val animator = value as? ValueAnimator ?: return if (value == null) "null" else "unavailable:${value.javaClass.name}"
        return runCatching {
            val interpolatorName = runCatching { animator.interpolator?.javaClass?.name ?: "null" }.getOrDefault("unavailable")
            "durationMs=${animator.duration} startDelayMs=${animator.startDelay} running=${animator.isRunning} started=${animator.isStarted} playTimeMs=${animator.currentPlayTime} interpolator=$interpolatorName"
        }.getOrElse { "unavailable:${it.javaClass.simpleName}" }
    }

    private fun describeUpdater(receiver: Any?): String {
        if (receiver == null) return "unknown"
        var type: Class<*>? = receiver.javaClass
        var updaterField: Field? = null
        while (type != null && updaterField == null) {
            val current = type
            updaterField = runCatching { current.getDeclaredField("mUpdater") }.getOrNull()
            type = current.superclass
        }
        val field = updaterField ?: return "mUpdater-not-found"
        return runCatching {
            field.isAccessible = true
            field.get(receiver)?.javaClass?.name ?: "null"
        }.getOrElse { "unavailable:${it.javaClass.simpleName}" }
    }


    /**
     * The private ZoomView method receives the current C2.w sample and uses its `b`
     * field to schedule the NEXT list index with Handler.postDelayed(). The `index`
     * argument is that next index, so the delay source is index - 1. This helper is
     * called from the before-call observer so a zero-delay callback cannot race ahead
     * of the schedule-entry record.
     */
    private fun describeScheduledCurveSample(args: List<Any?>): String {
        // The first long is Samsung's mActivatedSmoothZoomTransitionId widened to Long,
        // not an elapsed-realtime or monotonic timestamp.
        val transitionId = args.getOrNull(0) as? Long
        val sampleList = args.getOrNull(1) as? Collection<*>
        val sample = args.getOrNull(2) ?: return "sample=null"
        val nextIndex = (args.getOrNull(3) as? Number)?.toInt()
        val delaySourceIndex = nextIndex?.minus(1)
        val sampleDescription = runCatching {
            val ratio = sample.javaClass.getField("a").getFloat(sample)
            val delayMs = sample.javaClass.getField("b").getInt(sample)
            String.format(Locale.US, "delaySourceRatio=%.3f delayToNextMs=%d", ratio, delayMs)
        }.getOrElse { "sampleFields=${it.javaClass.simpleName}" }
        return "delaySourceIndex=${safeValue(delaySourceIndex)} nextSampleIndex=${safeValue(nextIndex)} listSize=${sampleList?.size ?: -1} samsungTransitionId=${safeValue(transitionId)} $sampleDescription"
    }

    /**
     * Read-only trace of the Auto Lens Switching policy written by Samsung's own method.
     * In Camera 16.0.00.74, PrepareMakerRequest and PrepareVideoMakerRequest derive this
     * boolean from CameraSettings.Key.AUTO_LENS_SWITCHING before calling this method.
     * enableAutoFallBack(true) clears bit 0x2; false sets it. We never write this state.
     */
    private fun describeAutoLensPolicy(receiver: Any?): String {
        if (receiver == null) return "policy=unavailable:no-receiver"
        val parameters = findFieldValue(receiver, "mParameters")
            ?: return "policy=unavailable:no-mParameters"

        val policy = (findFieldValue(parameters, "j") as? Number)?.toLong()
        val parameterMap = findFieldValue(parameters, "a") as? Map<*, *>
        val vendorKey = runCatching {
            val keyClass = Class.forName(
                "com.samsung.android.camera.core2.local.vendorkey.SemCaptureRequest",
                false,
                classLoader
            )
            keyClass.getField("k0").get(null) as? CaptureRequest.Key<*>
        }.getOrNull()
        val vendorKeyName = runCatching {
            vendorKey?.javaClass?.getMethod("getName")?.invoke(vendorKey) as? String
        }.getOrNull()
        val mappedValue = vendorKey?.let { key -> parameterMap?.get(key) }
        val bit2Set = policy?.let { (it and 0x2L) != 0L }
        val policyText = policy?.let { "0x${java.lang.Long.toHexString(it)}($it)" } ?: "?"

        return "specialImageQualityPolicy=$policyText bit0x2Set=${bit2Set ?: "?"} " +
            "vendorKey=${vendorKeyName ?: "?"} vendorMapValue=${safeValue(mappedValue)}"
    }

    /**
     * Snapshot the exact DeviceConfiguration.Parameters object returned by
     * MakerConnectionInfo.getParameters(). ConnectMakerRequest assigns this object to
     * DeviceConfiguration.p immediately before calling MakerInterface.connectCamDevice().
     */
    private fun describeConnectionParameters(value: Any?): String {
        if (value == null) return "connectionParameters=unavailable"
        val policy = (findFieldValue(value, "j") as? Number)?.toLong()
        val parameterMap = findFieldValue(value, "a") as? Map<*, *>
        val vendorKey = runCatching {
            val keyClass = Class.forName(
                "com.samsung.android.camera.core2.local.vendorkey.SemCaptureRequest",
                false,
                classLoader
            )
            keyClass.getField("k0").get(null) as? CaptureRequest.Key<*>
        }.getOrNull()
        val keyName = runCatching {
            vendorKey?.javaClass?.getMethod("getName")?.invoke(vendorKey) as? String
        }.getOrNull()
        val mappedValue = vendorKey?.let { parameterMap?.get(it) }
        val bit2Set = policy?.let { (it and 0x2L) != 0L }
        val policyText = policy?.let { "0x${java.lang.Long.toHexString(it)}($it)" } ?: "?"
        return "connectionParameters=${value.javaClass.name}@${Integer.toHexString(System.identityHashCode(value))} " +
            "specialImageQualityPolicy=$policyText bit0x2Set=${bit2Set ?: "?"} " +
            "vendorKey=${keyName ?: "?"} vendorMapValue=${safeValue(mappedValue)}"
    }

    /** Capture-time caller context; limited to Samsung request-preparation frames. */
    private fun describePolicyCaller(): String {
        val frames = Thread.currentThread().stackTrace
            .filter { it.className.startsWith("com.sec.android.app.camera.engine.core.request.") }
            .take(4)
        return frames.joinToString(prefix = "[", postfix = "]", separator = " > ") {
            "${it.className.substringAfterLast('.')}#${it.methodName}"
        }.ifEmpty { "unavailable" }
    }

    /**
     * Mirrors only the values MakerBase itself reads/writes in setCapturePhysicalId and
     * setCaptureSubPhysicalId. It distinguishes a DynamicShotInfo override from the
     * currently reported running physical ID; it does not choose or modify either value.
     */
    private fun describeCapturePhysicalId(
        receiver: Any?,
        args: List<Any?>,
        sub: Boolean,
        captureBefore: Any?
    ): String {
        if (receiver == null) return "capturePhysicalId=unavailable:no-maker"
        val dynamicInfo = args.getOrNull(0)
        val dynamicField = if (sub) "f" else "e"
        val requestedId = dynamicInfo?.let { findFieldValue(it, dynamicField) }
        val runningField = if (sub) "mRunningSubPhysicalId" else "mRunningPhysicalId"
        val captureField = if (sub) "mCaptureSubPhysicalId" else "mCapturePhysicalId"
        val runningId = findFieldValue(receiver, runningField)
        val capability = args.getOrNull(1)
        val logicalMainId = if (!sub && capability != null) {
            runCatching { capability.javaClass.getMethod("U").invoke(capability) }.getOrNull()
        } else null
        val cameraId = if (!sub && capability != null) {
            runCatching { capability.javaClass.getMethod("a").invoke(capability) }.getOrNull()
        } else null
        // The hook calls this helper after the original method; capture field is the new value.
        val captureAfter = findFieldValue(receiver, captureField)
        return "captureKind=${if (sub) "sub" else "main"} dynamicShotInfo.$dynamicField=${safeValue(requestedId)} " +
            "runningPhysicalId=${safeValue(runningId)} logicalMultiCameraMainPhysicalId=${safeValue(logicalMainId)} " +
            "capabilityCameraId=${safeValue(cameraId)} capturePhysicalIdBefore=${safeValue(captureBefore)} " +
            "capturePhysicalIdAfter=${safeValue(captureAfter)}"
    }

    /**
     * CaptureResult context sampled only when MakerBase reports a physical-ID change.
     * Reflection keeps fields introduced after minSdk from becoming hard class references.
     */
    private fun describeCaptureResultContext(result: CaptureResult?): String {
        if (result == null) return "captureMetadata=unavailable"
        fun resultValue(name: String): String = safeValue(readCamera2Key(result, CaptureResult::class.java, name))
        val request = runCatching { result.request }.getOrNull()
        fun requestValue(name: String): String = safeValue(
            if (request == null) null else readCamera2Key(request, CaptureRequest::class.java, name)
        )
        val samsungCrop = readSamsungMetadataKey(
            result,
            "com.samsung.android.camera.core2.local.vendorkey.SemCaptureResult",
            "n1",
            CaptureResult.Key::class.java
        )
        val samsungDigitalZoom = readSamsungMetadataKey(
            result,
            "com.samsung.android.camera.core2.local.vendorkey.SemCaptureResult",
            "o1",
            CaptureResult.Key::class.java
        )
        val samsungZoom = readSamsungMetadataKey(
            result,
            "com.samsung.android.camera.core2.local.vendorkey.SemCaptureResult",
            "t1",
            CaptureResult.Key::class.java
        )
        val requestSamsungZoom = if (request != null) readSamsungMetadataKey(
            request,
            "com.samsung.android.camera.core2.local.vendorkey.SemCaptureRequest",
            "E0",
            CaptureRequest.Key::class.java
        ) else null
        val requestZoomJumpTarget = if (request != null) readSamsungMetadataKey(
            request,
            "com.samsung.android.camera.core2.local.vendorkey.SemCaptureRequest",
            "y0",
            CaptureRequest.Key::class.java
        ) else null
        return "captureResultMetadata={zoomRatio=${resultValue("CONTROL_ZOOM_RATIO")}," +
            "crop=${resultValue("SCALER_CROP_REGION")},samsungCrop=${CameraZoomPayloadTrace.describeValue(samsungCrop)}," +
            "samsungZoomRatio=${CameraZoomPayloadTrace.describeValue(samsungZoom)}," +
            "samsungDigitalZoomRatio=${CameraZoomPayloadTrace.describeValue(samsungDigitalZoom)}," +
            "af=${resultValue("CONTROL_AF_STATE")},ae=${resultValue("CONTROL_AE_STATE")}," +
            "awb=${resultValue("CONTROL_AWB_STATE")},exposureNs=${resultValue("SENSOR_EXPOSURE_TIME")}," +
            "iso=${resultValue("SENSOR_SENSITIVITY")},focusDistance=${resultValue("LENS_FOCUS_DISTANCE")}," +
            "lensState=${resultValue("LENS_STATE")}} " +
            "captureRequestMetadata={zoomRatio=${requestValue("CONTROL_ZOOM_RATIO")}," +
            "crop=${requestValue("SCALER_CROP_REGION")},samsungZoomRatio=${CameraZoomPayloadTrace.describeValue(requestSamsungZoom)}," +
            "zoomJumpTargetRatio=${CameraZoomPayloadTrace.describeValue(requestZoomJumpTarget)}," +
            "afMode=${requestValue("CONTROL_AF_MODE")},aeMode=${requestValue("CONTROL_AE_MODE")}," +
            "awbMode=${requestValue("CONTROL_AWB_MODE")},captureIntent=${requestValue("CONTROL_CAPTURE_INTENT")}," +
            "videoStabilization=${requestValue("CONTROL_VIDEO_STABILIZATION_MODE")}}"
    }

    private fun readSamsungMetadataKey(owner: Any, keyOwnerClassName: String, fieldName: String, keyType: Class<*>): Any? = runCatching {
        val keyOwnerClass = Class.forName(keyOwnerClassName, false, classLoader)
        val key = keyOwnerClass.getField(fieldName).get(null)
        owner.javaClass.getMethod("get", keyType).invoke(owner, key)
    }.getOrNull()

    private fun readCamera2Key(owner: Any, ownerClass: Class<*>, fieldName: String): Any? = runCatching {
        val key = ownerClass.getField(fieldName).get(null)
        val keyClass = if (ownerClass == CaptureResult::class.java) CaptureResult.Key::class.java else CaptureRequest.Key::class.java
        ownerClass.getMethod("get", keyClass).invoke(owner, key)
    }.getOrNull()

    /** CameraId is Samsung's logical camera identifier; it is not a physical ID proof. */
    private fun describeCameraId(value: Any?): String = when (value) {
        null -> "null"
        is Enum<*> -> "${value.javaClass.name}.${value.name}"
        is CharSequence, is Number -> value.toString()
        else -> runCatching { value.toString() }.getOrElse { value.javaClass.name }
    }

    /**
     * getInitialBackZoomValue() is called when Video chooses its initial back zoom.
     * Read only the exact CameraSettings keys used by the inspected DEX so a returned
     * 1000 can be attributed to the observed branch instead of guessed from the result.
     * This diagnostic runs once per initial-value call, not on every frame.
     */
    private fun describeVideoInitialBackContext(receiver: Any?): String {
        if (receiver == null) return "initialBackContext=unavailable:no-receiver"
        val loader = receiver.javaClass.classLoader ?: classLoader
        val settingsObject = findFieldValue(receiver, "mCameraSettings")
            ?: return "initialBackContext=unavailable:no-camera-settings"
        val settingKeys = listOf(
            "FACING",
            "BACK_CAMERA_LENS_TYPE",
            "SUPER_VIDEO_STABILIZATION",
            "SUPER_STEADY_ZOOM_TYPE",
            "VIDEO_AUTO_FRAMING",
            "BACK_CAMERA_VIDEO_AUTO_FRAMING_LENS_TYPE",
            "QUICK_TAKE_RECORDING_STATUS",
            "ZOOM_VALUE"
        )
        val values = LinkedHashMap<String, Int?>()
        runCatching {
            val settingsClass = Class.forName("com.sec.android.app.camera.interfaces.CameraSettings", false, loader)
            val keyClass = Class.forName("com.sec.android.app.camera.interfaces.CameraSettings\$Key", false, loader)
            val getter = settingsClass.getMethod("get", keyClass)
            settingKeys.forEach { keyName ->
                values[keyName] = runCatching {
                    val key = keyClass.getField(keyName).get(null)
                    (getter.invoke(settingsObject, key) as? Number)?.toInt()
                }.getOrNull()
            }
        }.onFailure {
            return "initialBackContext=unavailable:${it.javaClass.simpleName}"
        }

        val savedBack = readIntField(receiver, "mBackZoomValueWhileRecording")
        val seamlessLensChangeVi = readSeamlessLensChangeVi(loader)
        val facing = values["FACING"]
        val backLens = values["BACK_CAMERA_LENS_TYPE"]
        val seamlessCondition = when {
            seamlessLensChangeVi == false -> false
            facing != null && facing != 0 -> false
            backLens != null && backLens != 1 -> false
            seamlessLensChangeVi == true && facing == 0 && backLens == 1 -> true
            else -> null
        }
        val branchCandidate = when {
            seamlessCondition == true -> "SEAMLESS_LENS_CHANGE_VI"
            seamlessCondition == null -> "INDETERMINATE_SEAMLESS_LENS_BRANCH"
            savedBack == null -> "INDETERMINATE_SAVED_ZOOM_STATE"
            savedBack != Int.MIN_VALUE -> "SAVED_BACK_ZOOM"
            equalsOneCondition(
                values["SUPER_VIDEO_STABILIZATION"],
                values["SUPER_STEADY_ZOOM_TYPE"]
            ) == true -> "SUPER_VIDEO_STABILIZATION_MIN_ZOOM"
            equalsOneCondition(
                values["SUPER_VIDEO_STABILIZATION"],
                values["SUPER_STEADY_ZOOM_TYPE"]
            ) == null && values["SUPER_VIDEO_STABILIZATION"] == 1 -> "INDETERMINATE_SUPER_STEADY_BRANCH"
            equalsOneCondition(
                values["VIDEO_AUTO_FRAMING"],
                values["BACK_CAMERA_VIDEO_AUTO_FRAMING_LENS_TYPE"]
            ) == true -> "VIDEO_AUTO_FRAMING_MIN_ZOOM"
            equalsOneCondition(
                values["VIDEO_AUTO_FRAMING"],
                values["BACK_CAMERA_VIDEO_AUTO_FRAMING_LENS_TYPE"]
            ) == null && values["VIDEO_AUTO_FRAMING"] == 1 -> "INDETERMINATE_AUTO_FRAMING_BRANCH"
            values["QUICK_TAKE_RECORDING_STATUS"] == 1 -> "QUICK_TAKE_DEFAULT_1X"
            values["SUPER_VIDEO_STABILIZATION"] == null || values["SUPER_STEADY_ZOOM_TYPE"] == null ||
                values["VIDEO_AUTO_FRAMING"] == null || values["BACK_CAMERA_VIDEO_AUTO_FRAMING_LENS_TYPE"] == null ||
                values["QUICK_TAKE_RECORDING_STATUS"] == null || values["ZOOM_VALUE"] == null ->
                "INDETERMINATE_CAMERA_SETTINGS_BRANCH"
            else -> "CAMERA_SETTINGS_ZOOM_VALUE_FALLBACK"
        }
        val settingsText = values.entries.joinToString(prefix = "settings={", postfix = "}") { "${it.key}=${it.value ?: "?"}" }
        return "branchCandidate=$branchCandidate seamlessLensChangeVi=$seamlessLensChangeVi savedBack=${savedBack ?: "?"} $settingsText"
    }

    private fun findFieldValue(receiver: Any, fieldName: String): Any? {
        var type: Class<*>? = receiver.javaClass
        while (type != null) {
            val current = type
            val field = runCatching { current.getDeclaredField(fieldName) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            type = current.superclass
        }
        return null
    }

    private fun equalsOneCondition(first: Int?, second: Int?): Boolean? = when {
        first != null && first != 1 -> false
        second != null && second != 1 -> false
        first == 1 && second == 1 -> true
        else -> null
    }

    private fun readIntField(receiver: Any, fieldName: String): Int? {
        val value = findFieldValue(receiver, fieldName)
        return (value as? Number)?.toInt()
    }

    private fun readSeamlessLensChangeVi(loader: ClassLoader): Boolean? = runCatching {
        val featureClass = Class.forName("x1.c", false, loader)
        val feature = featureClass.getField("SUPPORT_SEAMLESS_LENS_CHANGE_VI").get(null)
        val helperClass = Class.forName("i0.b", false, loader)
        helperClass.getMethod("g", featureClass).invoke(null, feature) as? Boolean
    }.getOrNull()

    /**
     * Read only already-existing CameraSettings values for lens-transition diagnostics.
     * Every reflected access is guarded because ROM ports may alter fields or setting keys.
     */
    private fun describeLensContext(receiver: Any?): String {
        if (receiver == null) return "cameraId=? zoomValue=? runningPhysicalCameraId=? lensType=? seamlessVi=?"
        val settings = findFieldValue(receiver, "mCameraSettings")
            ?: return "cameraId=? zoomValue=? runningPhysicalCameraId=? lensType=? seamlessVi=${readSeamlessLensChangeVi(classLoader)}"
        val loader = settings.javaClass.classLoader ?: classLoader
        val cameraId = runCatching {
            settings.javaClass.methods.firstOrNull { it.name == "getCameraId" && it.parameterCount == 0 }
                ?.invoke(settings)?.toString()
        }.getOrNull() ?: "?"
        val zoomValue = readCameraSetting(settings, loader, "ZOOM_VALUE")
        val physicalId = readCameraSetting(settings, loader, "RUNNING_PHYSICAL_CAMERA_ID")
        val lensType = readCameraSetting(settings, loader, "CAMERA_LENS_TYPE")
        return "cameraId=$cameraId zoomValue=${zoomValue ?: "?"} runningPhysicalCameraId=${physicalId ?: "?"} lensType=${lensType ?: "?"} seamlessVi=${readSeamlessLensChangeVi(loader) ?: "?"}"
    }

    private fun readCameraSetting(settings: Any, loader: ClassLoader, keyName: String): String? = runCatching {
        val keyClass = Class.forName("com.sec.android.app.camera.interfaces.CameraSettings\$Key", false, loader)
        val key = keyClass.getField(keyName).get(null)
        val getter = settings.javaClass.methods.firstOrNull {
            it.name == "get" && it.parameterCount == 1 && it.parameterTypes[0] == keyClass
        } ?: return@runCatching null
        getter.invoke(settings, key)?.toString()
    }.getOrNull()

    /**
     * MakerBase.setRunningPhysicalId() reads SemCaptureResult.E0/F0 into these two fields.
     * The snapshot is read before/after the original method and never written by this module.
     */
    private fun readRunningPhysicalIdSnapshot(receiver: Any?): RunningPhysicalIdSnapshot? {
        if (receiver == null) return null
        return RunningPhysicalIdSnapshot(
            mainId = findFieldValue(receiver, "mRunningPhysicalId") as? String,
            subId = findFieldValue(receiver, "mRunningSubPhysicalId") as? String
        )
    }

    private fun describeRunningPhysicalIdUpdate(
        receiver: Any?,
        args: List<Any?>,
        before: RunningPhysicalIdSnapshot?
    ): String? {
        val after = readRunningPhysicalIdSnapshot(receiver) ?: return null
        if (before == null || before == after) return null
        val captureResult = args.getOrNull(1) as? CaptureResult
        val sensorTimestamp = runCatching {
            captureResult?.get(CaptureResult.SENSOR_TIMESTAMP)?.toString()
        }.getOrNull() ?: "?"
        val metadataMain = readSemCaptureResultString(captureResult, "E0")
        val metadataSub = readSemCaptureResultString(captureResult, "F0")
        return "mainPhysicalId=${before.mainId ?: "null"}->${after.mainId ?: "null"} " +
            "subPhysicalId=${before.subId ?: "null"}->${after.subId ?: "null"} " +
            "SemCaptureResult.E0=${metadataMain ?: "null"} SemCaptureResult.F0=${metadataSub ?: "null"} " +
            "${Camera2MetadataObserver.matchPhysicalId(after.mainId)} " +
            "sensorTimestampNs=$sensorTimestamp"
    }

    private fun readSemCaptureResultString(captureResult: CaptureResult?, keyFieldName: String): String? {
        if (captureResult == null) return null
        return runCatching {
            val keyClass = Class.forName(
                "com.samsung.android.camera.core2.local.vendorkey.SemCaptureResult",
                false,
                classLoader
            )
            val key = keyClass.getField(keyFieldName).get(null) as? CaptureResult.Key<*> ?: return@runCatching null
            val getter = CaptureResult::class.java.getMethod("get", CaptureResult.Key::class.java)
            getter.invoke(captureResult, key) as? String
        }.getOrNull()
    }

    private fun describeCamDevice(value: Any?): String = when (value) {
        null -> "null"
        else -> "${value.javaClass.name}@${Integer.toHexString(System.identityHashCode(value))}"
    }

    /** The DEX gives CamDeviceRepeatingRequestCnt.toString() named stream counts. */
    private fun describeRepeatingRequestCount(value: Any?): String = when (value) {
        null -> "null"
        else -> runCatching { value.toString() }.getOrElse { "${value.javaClass.name}(unavailable)" }
    }

    /** CamDeviceImpl.f0 is the active CamDeviceRepeatingState in the inspected Core2 build. */
    private fun describeCurrentRepeatingState(receiver: Any?): String {
        if (receiver == null) return "unknown"
        val state = findFieldValue(receiver, "f0")
        return state?.javaClass?.name ?: "null-or-unavailable"
    }

    private fun describeDeviceSessionMode(receiver: Any?): String {
        if (receiver == null) return "unknown"
        return findFieldValue(receiver, "I")?.toString() ?: "unavailable"
    }

    private fun describeVideoZoomState(receiver: Any?): String {
        if (receiver == null) return "savedZoomState=unknown"
        fun readIntField(name: String): String = runCatching {
            val field = receiver.javaClass.getDeclaredField(name)
            field.isAccessible = true
            field.getInt(receiver).toString()
        }.getOrElse { "unavailable" }
        return "savedBack=${readIntField("mBackZoomValueWhileRecording")} savedFront=${readIntField("mFrontZoomValueWhileRecording")}"
    }

    private fun safeValue(value: Any?): String = when (value) {
        null -> "null"
        is Number, is Boolean, is CharSequence -> value.toString()
        is Rect -> describeRect(value)
        is Collection<*> -> "${value.javaClass.simpleName}(size=${value.size})"
        else -> value.javaClass.name
    }
}
