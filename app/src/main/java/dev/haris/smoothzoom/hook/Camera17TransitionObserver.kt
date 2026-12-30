package dev.haris.smoothzoom.hook

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only Camera 17 transition/lifecycle observer for Samsung Camera 17.0.00.43.
 *
 * The method map is based on the exact supplied DEX. Every hook calls chain.proceed() exactly
 * once, returns the original result, and never edits arguments, requests, results, or callbacks.
 * Preview result logging is deliberately sampled in bounded windows to avoid per-frame log spam.
 */
internal object Camera17TransitionObserver {
    const val TOTAL_TARGETS = 16
    private const val TAG_STATE = "CAMERA17_STATE"
    private const val TAG_MAKER = "CAMERA17_MAKER"
    private const val TAG_PREVIEW = "CAMERA17_PREVIEW"
    private const val TAG_CHARACTERISTICS = "CAMERA17_CHARACTERISTICS"

    private const val MAX_PREVIEW_SAMPLES_PER_WINDOW = 12

    private val eventSequence = AtomicLong(0L)
    private val transitionSequence = AtomicLong(0L)
    private val frameWindowLock = Any()

    private data class Target(
        val id: String,
        val owner: String,
        val methodName: String,
        val parameterTypeNames: List<String>
    )

    private data class FrameWindow(
        val id: Long,
        val reason: String,
        var remaining: Int,
        var sampleIndex: Int = 0,
        var previousSensorTimestampNs: Long = 0L,
        val startedFrameNumbers: MutableSet<Long> = LinkedHashSet(),
        val partialFrameNumbers: MutableSet<Long> = LinkedHashSet()
    )

    private data class FrameSample(
        val transitionId: Long,
        val reason: String,
        val sampleIndex: Int,
        val deltaSensorUs: Long?
    )

    private var frameWindow: FrameWindow? = null

    private data class CaptureStartInfo(
        val timestampNs: Long,
        val observedMonotonicNs: Long
    )

    /** Frame numbers are scoped to the callback session to avoid pairing stale results across session rebuilds. */
    private class CaptureStartKey(val session: Any?, val frameNumber: Long) {
        override fun equals(other: Any?): Boolean =
            other is CaptureStartKey && session === other.session && frameNumber == other.frameNumber

        override fun hashCode(): Int = 31 * System.identityHashCode(session) + frameNumber.hashCode()
    }

    private data class CameraFacts(
        val cameraId: String,
        val physicalCameraIds: List<String>,
        val availableResultKeyCount: Int?,
        val activePhysicalIdKeySupported: Boolean?,
        val logicalMultiCameraCapability: Boolean?,
        val sensorTimestampSource: String,
        val sensorSyncType: String,
        val lensFacing: String,
        val focalLengthsMm: String,
        val activeArraySize: String,
        val pixelArraySize: String,
        val sensorOrientation: String,
        val infoVersion: String
    )

    private val captureStartLock = Any()
    private val captureStarts = LinkedHashMap<CaptureStartKey, CaptureStartInfo>()
    private const val MAX_CAPTURE_START_ENTRIES = 64

    private val cameraFactsLock = Any()
    private val cameraFactsById = LinkedHashMap<String, CameraFacts>()
    private const val MAX_CAMERA_FACTS_ENTRIES = 32

    private val zoomTransitionCorrelator = Camera17ZoomTransitionCorrelator(
        preFrameCapacity = 6,
        postFrameLimit = 12,
        maxPendingTransitions = 4,
        stableFrameThreshold = 3,
        onEvent = ::logZoomCorrelationEvent
    )

    private val observedStates = setOf(
        "OPEN_CAMERA",
        "CLOSE_CAMERA",
        "PREPARE_OPEN_CAMERA",
        "PREPARE_SWITCH_CAMERA",
        "SWITCH_MULTI_CAMERA_ORDER",
        "INITIALIZE_MAKER",
        "SWITCH_TARGET_MAKER",
        "START_CONNECTING_MAKER",
        "UPDATE_MAKER",
        "UPDATE_MULTI_MAKER",
        "CONNECT_MAKER",
        "WAIT_PREVIEW_SURFACE",
        "WAIT_EXTRA_PREVIEW_SURFACE",
        "PREPARE_MAKER",
        "PREPARE_VIDEO_MAKER",
        "PREPARE_START_PREVIEW",
        "START_PREVIEW",
        "STOP_PREVIEW",
        "RESTART_PREVIEW",
        "START_VIDEO_PREVIEW",
        "STOP_VIDEO_PREVIEW",
        "START_MULTI_VIDEO_PREVIEW",
        "STOP_MULTI_VIDEO_PREVIEW"
    )

    private val frameWindowTriggerStates = setOf(
        "OPEN_CAMERA",
        "PREPARE_OPEN_CAMERA",
        "PREPARE_SWITCH_CAMERA",
        "SWITCH_MULTI_CAMERA_ORDER",
        "SWITCH_TARGET_MAKER",
        "START_CONNECTING_MAKER",
        "CONNECT_MAKER",
        "PREPARE_START_PREVIEW",
        "START_PREVIEW",
        "RESTART_PREVIEW",
        "START_VIDEO_PREVIEW",
        "START_MULTI_VIDEO_PREVIEW"
    )

    fun onZoomJumpTargetObserved(
        jumpTargetRatio: String,
        zoomEventId: Long,
        markerMonotonicNs: Long
    ) {
        zoomTransitionCorrelator.armZoomTarget(
            jumpTargetRatio = jumpTargetRatio,
            zoomEventId = zoomEventId,
            nowMonotonicNs = markerMonotonicNs
        )
    }

    fun onMakerZoomRatioStaged(value: String, makerEventId: Long) {
        zoomTransitionCorrelator.noteMakerZoomRatioStaged(value, makerEventId)
    }

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        targetVersionName: String = CameraVersionProfile.CAMERA_17.versionName,
        cameraManagerCharacteristicsAlreadyObserved: Boolean = false
    ): HookInstallationSummary {
        val targets = buildTargets()
        check(targets.size == TOTAL_TARGETS) { "Camera 17 transition target count changed unexpectedly" }
        var installed = 0
        var skipped = 0
        var failures = 0

        TraceLog.i(
            TAG_STATE,
            "install_begin targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                "targets=${targets.size} mode=READ_ONLY_SAMPLED"
        )

        targets.forEach { target ->
            if (cameraManagerCharacteristicsAlreadyObserved && target.id == "camera17.camera.characteristics") {
                skipped++
                TraceLog.i(
                    TAG_CHARACTERISTICS,
                    "target_deduplicated id=${target.id} reason=already_installed_by_Camera2MetadataObserver " +
                        "method=android.hardware.camera2.CameraManager#getCameraCharacteristics(String) " +
                        "targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName}"
                )
                return@forEach
            }
            try {
                val owner = Class.forName(target.owner, false, classLoader)
                val parameterTypes = target.parameterTypeNames.map { resolveType(it, classLoader) }.toTypedArray()
                val method = owner.getDeclaredMethod(target.methodName, *parameterTypes)
                register(module, target, method)
                installed++
            } catch (error: Throwable) {
                skipped++
                failures++
                TraceLog.w(
                    TAG_STATE,
                    "target_failed id=${target.id} owner=${target.owner} method=${target.methodName} " +
                        "reason=${error.javaClass.simpleName}:${error.message}"
                )
            }
        }

        armFrameWindow("observer_install_baseline")
        TraceLog.i(
            TAG_STATE,
            "install_complete targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                "installed=$installed skipped=$skipped total=${targets.size} failures=$failures " +
                "deduplicated=${if (cameraManagerCharacteristicsAlreadyObserved) 1 else 0} " +
                "frameSamplesPerWindow=$MAX_PREVIEW_SAMPLES_PER_WINDOW"
        )
        return HookInstallationSummary(installed, skipped, targets.size, failures)
    }

    private fun buildTargets(): List<Target> = listOf(
        // Core2's exact supplier returns cached logical/physical characteristics as well as
        // requesting them from CameraManager. Observe both layers to cover cache-hit paths.
        Target(
            "camera17.core2.logical.characteristics",
            "com.samsung.android.camera.core2.CamCapability\$1",
            "a",
            emptyList()
        ),
        Target(
            "camera17.core2.physical.characteristics",
            "com.samsung.android.camera.core2.CamCapability\$1",
            "b",
            listOf("java.lang.String")
        ),
        Target(
            "camera17.camera.characteristics",
            "android.hardware.camera2.CameraManager",
            "getCameraCharacteristics",
            listOf("java.lang.String")
        ),

        // p8.e0 wrappers around the Camera 17 request queue.
        Target("camera17.state.enqueue", "p8.e0", "a", listOf("z8.j1")),
        Target("camera17.state.enqueue.payload", "p8.e0", "b", listOf("z8.j1", "java.lang.Object")),
        Target("camera17.state.queue.completion", "p8.e0", "f0", listOf("z8.j1")),

        // u8.m implements MakerStateCallback in this exact DEX.
        Target(
            "camera17.maker.ready",
            "u8.m",
            "H",
            listOf("com.samsung.android.camera.core2.MakerInterface", "com.samsung.android.camera.core2.CamDevice")
        ),
        Target(
            "camera17.maker.disconnected",
            "u8.m",
            "M",
            listOf("com.samsung.android.camera.core2.maker.MakerBase", "com.samsung.android.camera.core2.CamDevice")
        ),
        Target(
            "camera17.maker.connected",
            "u8.m",
            "e0",
            listOf("com.samsung.android.camera.core2.maker.MakerBase", "com.samsung.android.camera.core2.CamDevice")
        ),
        Target(
            "camera17.maker.connect.failed",
            "u8.m",
            "i0",
            listOf("com.samsung.android.camera.core2.maker.MakerBase", "com.samsung.android.camera.core2.CamDevice")
        ),

        // The concrete preview repeating callback used by Camera 17's Core2 stack.
        Target(
            "camera17.preview.capture.started",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureStarted",
            listOf(
                "android.hardware.camera2.CameraCaptureSession",
                "android.hardware.camera2.CaptureRequest",
                "long",
                "long"
            )
        ),
        Target(
            "camera17.preview.capture.progressed",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureProgressed",
            listOf(
                "android.hardware.camera2.CameraCaptureSession",
                "android.hardware.camera2.CaptureRequest",
                "android.hardware.camera2.CaptureResult"
            )
        ),
        Target(
            "camera17.preview.capture.completed",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureCompleted",
            listOf(
                "android.hardware.camera2.CameraCaptureSession",
                "android.hardware.camera2.CaptureRequest",
                "android.hardware.camera2.TotalCaptureResult"
            )
        ),
        Target(
            "camera17.preview.capture.failed",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureFailed",
            listOf(
                "android.hardware.camera2.CameraCaptureSession",
                "android.hardware.camera2.CaptureRequest",
                "android.hardware.camera2.CaptureFailure"
            )
        ),
        Target(
            "camera17.preview.sequence.aborted",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureSequenceAborted",
            listOf("android.hardware.camera2.CameraCaptureSession", "int")
        ),
        Target(
            "camera17.preview.sequence.completed",
            "com.samsung.android.camera.core2.device.CamDevicePrevCaptureCallback",
            "onCaptureSequenceCompleted",
            listOf("android.hardware.camera2.CameraCaptureSession", "int", "long")
        )
    )

    private fun resolveType(name: String, classLoader: ClassLoader): Class<*> = when (name) {
        "int" -> Int::class.javaPrimitiveType!!
        "long" -> Long::class.javaPrimitiveType!!
        "boolean" -> Boolean::class.javaPrimitiveType!!
        else -> Class.forName(name, false, classLoader)
    }

    private fun register(module: XposedModule, target: Target, method: Method) {
        method.isAccessible = true
        module.hook(method)
            .setPriority(XposedInterface.PRIORITY_LOWEST)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val startedNs = System.nanoTime()
                val args = chain.args
                val eventId = eventSequence.incrementAndGet()
                val before = safeDescribeBefore(target.id, chain.thisObject, args)
                try {
                    // Observe only. Do not short-circuit, edit args, or replace the result.
                    val proceedStartedNs = System.nanoTime()
                    val result = chain.proceed()
                    val proceedReturnedNs = System.nanoTime()
                    safeLogAfter(
                        target.id, eventId, chain.thisObject, args, result, before,
                        startedNs, proceedStartedNs, proceedReturnedNs
                    )
                    result
                } catch (error: Throwable) {
                    TraceLog.e(
                        "CAMERA17_OBSERVER",
                        "original_callback_threw id=${target.id} event=$eventId " +
                            "error=${error.javaClass.simpleName}:${error.message}",
                        error
                    )
                    throw error
                }
            }

        TraceLog.i(
            TAG_STATE,
            "target_registered id=${target.id} method=${method.declaringClass.name}#${method.name} " +
                "params=${method.parameterTypes.joinToString { it.name }}"
        )
    }

    private fun safeDescribeBefore(id: String, receiver: Any?, args: List<Any?>): String =
        runCatching {
            when (id) {
                "camera17.core2.logical.characteristics" ->
                    "logicalCameraId=${safeCore2LogicalCameraId(receiver)} receiver=${safeIdentity(receiver)}"
                "camera17.core2.physical.characteristics" ->
                    "requestedPhysicalCameraId=${safeValue(args.getOrNull(0))} receiver=${safeIdentity(receiver)}"
                "camera17.camera.characteristics" -> "cameraId=${safeValue(args.getOrNull(0))}"
                "camera17.state.enqueue", "camera17.state.enqueue.payload", "camera17.state.queue.completion" -> {
                    val state = enumName(args.getOrNull(0))
                    if (state !in observedStates) return "ignored_state=$state"
                    val payload = if (id == "camera17.state.enqueue.payload") safeEnumOrIdentity(args.getOrNull(1)) else "none"
                    "state=$state payload=$payload"
                }
                "camera17.maker.ready",
                "camera17.maker.disconnected",
                "camera17.maker.connected",
                "camera17.maker.connect.failed" -> makerDescription(args.getOrNull(0), args.getOrNull(1))
                "camera17.preview.capture.started" -> "callback=onCaptureStarted"
                "camera17.preview.capture.progressed" -> "callback=onCaptureProgressed"
                "camera17.preview.capture.completed" -> "callback=onCaptureCompleted"
                "camera17.preview.capture.failed" -> "callback=onCaptureFailed"
                "camera17.preview.sequence.aborted" -> "sequenceId=${safeValue(args.getOrNull(1))}"
                "camera17.preview.sequence.completed" ->
                    "sequenceId=${safeValue(args.getOrNull(1))} lastFrameNumber=${safeValue(args.getOrNull(2))}"
                else -> "receiver=${safeIdentity(receiver)}"
            }
        }.getOrElse { "observer_pre_error=${it.javaClass.simpleName}" }

    private fun safeLogAfter(
        id: String,
        eventId: Long,
        receiver: Any?,
        args: List<Any?>,
        originalResult: Any?,
        before: String,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        runCatching {
            when (id) {
                "camera17.state.enqueue", "camera17.state.enqueue.payload" -> {
                    if (before.startsWith("ignored_state=")) return
                    val state = enumName(args.getOrNull(0))
                    TraceLog.i(
                        TAG_STATE,
                        "event=$eventId phase=request_enqueued $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                    if (state in frameWindowTriggerStates) armFrameWindow("state_$state")
                }
                "camera17.state.queue.completion" -> {
                    if (before.startsWith("ignored_state=")) return
                    TraceLog.i(
                        TAG_STATE,
                        "event=$eventId phase=queue_completion_signal $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                    val completedState = enumName(args.getOrNull(0))
                    if (completedState in setOf("STOP_PREVIEW", "STOP_VIDEO_PREVIEW", "CLOSE_CAMERA")) {
                        zoomTransitionCorrelator.closeAll("queue_completion_$completedState")
                    }
                }
                "camera17.core2.logical.characteristics" -> logCore2Characteristics(
                    source = "core2_logical_supplier",
                    cameraId = safeCore2LogicalCameraId(receiver),
                    eventId = eventId,
                    originalResult = originalResult,
                    observerEnterMonotonicNs = observerEnterMonotonicNs,
                    proceedStartMonotonicNs = proceedStartMonotonicNs,
                    proceedReturnMonotonicNs = proceedReturnMonotonicNs
                )
                "camera17.core2.physical.characteristics" -> logCore2Characteristics(
                    source = "core2_physical_supplier",
                    cameraId = args.getOrNull(0) as? String,
                    eventId = eventId,
                    originalResult = originalResult,
                    observerEnterMonotonicNs = observerEnterMonotonicNs,
                    proceedStartMonotonicNs = proceedStartMonotonicNs,
                    proceedReturnMonotonicNs = proceedReturnMonotonicNs
                )
                "camera17.camera.characteristics" -> logCameraCharacteristics(
                    args, eventId, originalResult,
                    observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs,
                    source = "camera_manager"
                )
                "camera17.maker.connected" -> {
                    val cameraId = before.substringAfter("camDeviceId=", "unavailable").substringBefore(' ')
                    TraceLog.i(
                        TAG_MAKER,
                        "event=$eventId phase=onCamDeviceConnected $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                    armFrameWindow("maker_connected_camera_$cameraId")
                }
                "camera17.maker.ready" -> {
                    TraceLog.i(
                        TAG_MAKER,
                        "event=$eventId phase=onCamDeviceReady $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                    armFrameWindow("maker_ready")
                }
                "camera17.maker.disconnected" -> {
                    TraceLog.i(
                        TAG_MAKER,
                        "event=$eventId phase=onCamDeviceDisconnected $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                    zoomTransitionCorrelator.closeAll("maker_disconnected")
                }
                "camera17.maker.connect.failed" ->
                    TraceLog.w(
                        TAG_MAKER,
                        "event=$eventId phase=onCamDeviceConnectFailed $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                "camera17.preview.capture.started" -> logPreviewStarted(
                    args, eventId, before, observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs
                )
                "camera17.preview.capture.progressed" -> logPreviewPartial(
                    args, eventId, observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs
                )
                "camera17.preview.capture.completed" -> logPreviewCapture(
                    args, eventId, observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs
                )
                "camera17.preview.capture.failed" -> logPreviewFailure(
                    args, eventId, observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs
                )
                "camera17.preview.sequence.aborted" ->
                    TraceLog.w(
                        TAG_PREVIEW,
                        "event=$eventId phase=sequence_aborted $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
                "camera17.preview.sequence.completed" ->
                    TraceLog.i(
                        TAG_PREVIEW,
                        "event=$eventId phase=sequence_completed $before " +
                            timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
                    )
            }
        }.onFailure {
            TraceLog.w("CAMERA17_OBSERVER", "post_log_failed id=$id reason=${it.javaClass.simpleName}")
        }
    }

    private fun logPreviewStarted(
        args: List<Any?>,
        eventId: Long,
        before: String,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        val request = args.getOrNull(1) as? CaptureRequest ?: return
        val timestampNs = args.getOrNull(2) as? Long ?: 0L
        val frameNumber = args.getOrNull(3) as? Long ?: return
        rememberCaptureStart(args.getOrNull(0), frameNumber, timestampNs, observerEnterMonotonicNs)
        val sample = takeAuxiliaryFrameSample(frameNumber, started = true) ?: return
        TraceLog.i(
            TAG_PREVIEW,
            "event=$eventId phase=capture_started transitionId=${sample.transitionId} " +
                "window=${sample.reason} sample=${sample.sampleIndex}/$MAX_PREVIEW_SAMPLES_PER_WINDOW " +
                "frameNumber=$frameNumber captureStartedTimestampNs=$timestampNs " +
                "requestZoom=${formatNumber(readRequestValue(request, "CONTROL_ZOOM_RATIO"))} " +
                "requestCrop=${describe(readRequestValue(request, "SCALER_CROP_REGION"))} " +
                "$before " +
                timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
        )
    }

    private fun logPreviewPartial(
        args: List<Any?>,
        eventId: Long,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        val request = args.getOrNull(1) as? CaptureRequest ?: return
        val result = args.getOrNull(2) as? CaptureResult ?: return
        val frameNumber = safeInvokeNoArg(result, "getFrameNumber") as? Long ?: return
        val sample = takeAuxiliaryFrameSample(frameNumber, started = false) ?: return
        val sensorTimestampNs = readResultValue(result, "SENSOR_TIMESTAMP") as? Long ?: 0L
        val activePhysical = readResultValue(result, "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID")
        TraceLog.i(
            TAG_PREVIEW,
            "event=$eventId phase=partial_capture_result transitionId=${sample.transitionId} " +
                "window=${sample.reason} sample=${sample.sampleIndex}/$MAX_PREVIEW_SAMPLES_PER_WINDOW " +
                "frameNumber=$frameNumber sequenceId=${safeValue(safeInvokeNoArg(result, "getSequenceId"))} " +
                "sensorTimestampNs=$sensorTimestampNs requestZoom=${formatNumber(readRequestValue(request, "CONTROL_ZOOM_RATIO"))} " +
                "resultZoom=${formatNumber(readResultValue(result, "CONTROL_ZOOM_RATIO"))} " +
                "requestCrop=${describe(readRequestValue(request, "SCALER_CROP_REGION"))} " +
                "resultCrop=${describe(readResultValue(result, "SCALER_CROP_REGION"))} " +
                "resultCameraId=${safeValue(safeInvokeNoArg(result, "getCameraId"))} " +
                "activePhysicalId=${safeValue(activePhysical)} " +
                timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
        )
    }

    private fun logPreviewCapture(
        args: List<Any?>,
        eventId: Long,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        val request = args.getOrNull(1) as? CaptureRequest ?: return
        val result = args.getOrNull(2) as? TotalCaptureResult ?: return
        val resultObservedNs = observerEnterMonotonicNs
        val sensorTimestampNs = readResultValue(result, "SENSOR_TIMESTAMP") as? Long
        val frameNumber = safeInvokeNoArg(result, "getFrameNumber") as? Long ?: return
        val sequenceId = safeInvokeNoArg(result, "getSequenceId")
        val startInfo = takeCaptureStart(args.getOrNull(0), frameNumber)
        val startToResultDeltaNs = if (startInfo != null && sensorTimestampNs != null && sensorTimestampNs > 0L) {
            sensorTimestampNs - startInfo.timestampNs
        } else {
            null
        }

        val requestedZoom = readRequestValue(request, "CONTROL_ZOOM_RATIO")
        val resultZoom = readResultValue(result, "CONTROL_ZOOM_RATIO")
        val requestCropValue = readRequestValue(request, "SCALER_CROP_REGION")
        val resultCropValue = readResultValue(result, "SCALER_CROP_REGION")
        val resultFocalLengthMm = readResultValue(result, "LENS_FOCAL_LENGTH")
        val activePhysical = readResultValue(result, "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID") as? String
        val resultCameraId = safeInvokeNoArg(result, "getCameraId") as? String
        val collectDetailedMetadata = zoomTransitionCorrelator.pendingCount() > 0 || hasActiveFrameWindow()
        val resultSensorFrameDurationNs = if (collectDetailedMetadata) {
            readResultValue(result, "SENSOR_FRAME_DURATION") as? Long
        } else {
            null
        }
        val resultKeyNames = if (collectDetailedMetadata) readResultKeyNames(result) else null
        val activePhysicalKeyName = if (collectDetailedMetadata) activePhysicalIdKeyName() else null
        val physicalResultMetadataIds = if (collectDetailedMetadata) {
            readPhysicalResultIds(result)
        } else {
            "not_sampled_prebuffer_only"
        }
        val lensState = if (collectDetailedMetadata) readResultValue(result, "LENS_STATE") else null
        val lensStateName = when ((lensState as? Number)?.toInt()) {
            0 -> "STATIONARY"
            1 -> "MOVING"
            null -> "null_or_unavailable"
            else -> "unknown"
        }
        val cameraFacts = resultCameraId?.let(::cameraFactsFor)
        val activeKeyPresentInResult = if (resultKeyNames != null && activePhysicalKeyName != null) {
            activePhysicalKeyName in resultKeyNames
        } else {
            null
        }
        val activePhysicalStatus = when {
            activePhysical != null -> "value_returned"
            cameraFacts == null -> "characteristics_not_observed"
            cameraFacts.activePhysicalIdKeySupported == false -> "not_advertised_by_characteristics"
            cameraFacts.activePhysicalIdKeySupported == true && activeKeyPresentInResult == true ->
                "advertised_and_listed_but_value_null"
            cameraFacts.activePhysicalIdKeySupported == true && activeKeyPresentInResult == false ->
                "advertised_but_not_listed_in_this_result"
            resultKeyNames == null -> "result_key_list_unavailable"
            else -> "support_status_unknown"
        }

        val evidence = Camera17ZoomTransitionCorrelator.FrameEvidence(
            frameNumber = frameNumber,
            callbackMonotonicNs = resultObservedNs,
            sensorTimestampNs = sensorTimestampNs,
            captureStartedTimestampNs = startInfo?.timestampNs,
            captureStartedObservedMonotonicNs = startInfo?.observedMonotonicNs,
            startToResultCallbackUs = startInfo?.let {
                ((resultObservedNs - it.observedMonotonicNs).coerceAtLeast(0L)) / 1_000L
            },
            startToResultSensorDeltaNs = startToResultDeltaNs,
            requestZoom = requestedZoom?.let(::formatNumber),
            resultZoom = resultZoom?.let(::formatNumber),
            requestCrop = requestCropValue?.let(::describe),
            resultCrop = resultCropValue?.let(::describe),
            resultCameraId = resultCameraId,
            activePhysicalId = activePhysical,
            activePhysicalIdSupported = cameraFacts?.activePhysicalIdKeySupported,
            activePhysicalIdPresentInResult = activeKeyPresentInResult,
            physicalCameraIds = cameraFacts?.physicalCameraIds?.joinToString(","),
            physicalResultMetadataIds = physicalResultMetadataIds,
            resultFocalLengthMm = resultFocalLengthMm?.let(::formatNumber),
            resultSensorFrameDurationNs = resultSensorFrameDurationNs,
            sensorTimestampSource = cameraFacts?.sensorTimestampSource
        )
        zoomTransitionCorrelator.recordFrame(evidence)

        val sample = sensorTimestampNs?.let(::takeFrameSample)
        if (sample == null) return

        TraceLog.i(
            TAG_PREVIEW,
            "event=$eventId phase=total_capture_result transitionId=${sample.transitionId} " +
                "window=${sample.reason} sample=${sample.sampleIndex}/$MAX_PREVIEW_SAMPLES_PER_WINDOW " +
                "frameNumber=$frameNumber sequenceId=${safeValue(sequenceId)} " +
                "sensorTimestampNs=$sensorTimestampNs deltaSensorUs=${sample.deltaSensorUs ?: "n/a"} " +
                "captureStartedTimestampNs=${startInfo?.timestampNs ?: "null"} " +
                "startToResultCallbackUs=${startInfo?.let { ((resultObservedNs - it.observedMonotonicNs).coerceAtLeast(0L)) / 1_000L } ?: "n/a"} " +
                "startToResultSensorDeltaNs=${startToResultDeltaNs ?: "n/a"} " +
                "requestZoom=${formatNumber(requestedZoom)} resultZoom=${formatNumber(resultZoom)} " +
                "requestCrop=${describe(requestCropValue)} resultCrop=${describe(resultCropValue)} " +
                "resultFocalLengthMm=${formatNumber(resultFocalLengthMm)} " +
                "resultSensorFrameDurationNs=${safeValue(resultSensorFrameDurationNs)} " +
                "resultCameraId=${safeValue(resultCameraId)} " +
                "physicalCameraIds=${cameraFacts?.physicalCameraIds?.joinToString(",") ?: "characteristics_not_observed"} " +
                "physicalResultMetadataIds=$physicalResultMetadataIds " +
                "activePhysicalIdSupported=${safeValue(cameraFacts?.activePhysicalIdKeySupported)} " +
                "activePhysicalIdPresentInResult=${safeValue(activeKeyPresentInResult)} " +
                "activePhysicalIdStatus=$activePhysicalStatus activePhysicalId=${safeValue(activePhysical)} " +
                "sensorTimestampSource=${cameraFacts?.sensorTimestampSource ?: "characteristics_not_observed"} " +
                "lensState=${safeValue(lensState)}($lensStateName) " +
                timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
        )
    }

    private fun logPreviewFailure(
        args: List<Any?>,
        eventId: Long,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        val failure = args.getOrNull(2) ?: return
        val frame = safeInvokeNoArg(failure, "getFrameNumber")
        val sequence = safeInvokeNoArg(failure, "getSequenceId")
        val reason = safeInvokeNoArg(failure, "getReason")
        val reasonName = when ((reason as? Number)?.toInt()) {
            0 -> "REASON_ERROR"
            1 -> "REASON_FLUSHED"
            else -> "UNKNOWN"
        }
        val imageCaptured = safeInvokeNoArg(failure, "wasImageCaptured")
        val physicalId = safeInvokeNoArg(failure, "getPhysicalCameraId")
        TraceLog.w(
            TAG_PREVIEW,
            "event=$eventId phase=capture_failed frameNumber=${safeValue(frame)} " +
                "sequenceId=${safeValue(sequence)} reason=${safeValue(reason)}($reasonName) " +
                "wasImageCaptured=${safeValue(imageCaptured)} failurePhysicalCameraId=${safeValue(physicalId)} " +
                timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
        )
    }

    private fun rememberCaptureStart(
        session: Any?,
        frameNumber: Long,
        timestampNs: Long,
        observedNs: Long
    ) {
        synchronized(captureStartLock) {
            captureStarts[CaptureStartKey(session, frameNumber)] = CaptureStartInfo(timestampNs, observedNs)
            while (captureStarts.size > MAX_CAPTURE_START_ENTRIES) {
                val oldestKey = captureStarts.keys.firstOrNull() ?: break
                captureStarts.remove(oldestKey)
            }
        }
    }

    private fun takeCaptureStart(session: Any?, frameNumber: Long): CaptureStartInfo? = synchronized(captureStartLock) {
        captureStarts.remove(CaptureStartKey(session, frameNumber))
    }

    private fun logCore2Characteristics(
        source: String,
        cameraId: String?,
        eventId: Long,
        originalResult: Any?,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long
    ) {
        TraceLog.i(
            TAG_CHARACTERISTICS,
            "event=$eventId phase=core2_characteristics_return source=$source " +
                "requestedCameraId=${cameraId ?: "unavailable"} " +
                "returnNonNull=${originalResult != null} returnType=${originalResult?.javaClass?.name ?: "null"} " +
                timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
        )
        if (cameraId == null || originalResult !is CameraCharacteristics) return
        logCameraCharacteristics(
            listOf(cameraId), eventId, originalResult,
            observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs,
            source = source
        )
    }

    private fun logCameraCharacteristics(
        args: List<Any?>,
        eventId: Long,
        originalResult: Any?,
        observerEnterMonotonicNs: Long,
        proceedStartMonotonicNs: Long,
        proceedReturnMonotonicNs: Long,
        source: String
    ) {
        runCatching {
            val cameraId = args.getOrNull(0) as? String ?: return
            val characteristics = originalResult as? CameraCharacteristics ?: return
            val physicalIds = (safeInvokeNoArg(characteristics, "getPhysicalCameraIds") as? Set<*>)
                ?.mapNotNull { it as? String }
                ?.sorted()
                .orEmpty()
            val resultKeyNames = (safeInvokeNoArg(characteristics, "getAvailableCaptureResultKeys") as? Iterable<*>)
                ?.mapNotNull { safeInvokeNoArg(it, "getName") as? String }
                ?.toSet()
            val activeKeyName = activePhysicalIdKeyName()
            val activeKeySupported = if (resultKeyNames != null && activeKeyName != null) {
                activeKeyName in resultKeyNames
            } else {
                null
            }
            val capabilities = readCharacteristicsValue(characteristics, "REQUEST_AVAILABLE_CAPABILITIES") as? IntArray
            val logicalCameraCode = readStaticInt(CameraMetadata::class.java, "REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA")
            val logicalCameraCapability = if (capabilities != null && logicalCameraCode != null) {
                capabilities.contains(logicalCameraCode)
            } else {
                null
            }
            val timestampRaw = readCharacteristicsValue(characteristics, "SENSOR_INFO_TIMESTAMP_SOURCE") as? Number
            val timestampSource = decodeTimestampSource(timestampRaw?.toInt())
            val syncRaw = readCharacteristicsValue(characteristics, "LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE") as? Number
            val syncType = decodeSensorSyncType(syncRaw?.toInt())
            val lensFacing = decodeLensFacing(readCharacteristicsValue(characteristics, "LENS_FACING") as? Number)
            val focalLengths = (readCharacteristicsValue(characteristics, "LENS_INFO_AVAILABLE_FOCAL_LENGTHS") as? FloatArray)
                ?.joinToString(",") { String.format(java.util.Locale.US, "%.3f", it) }
                ?: "unavailable"
            val activeArray = readCharacteristicsValue(characteristics, "SENSOR_INFO_ACTIVE_ARRAY_SIZE")
            val pixelArray = readCharacteristicsValue(characteristics, "SENSOR_INFO_PIXEL_ARRAY_SIZE")
            val sensorOrientation = readCharacteristicsValue(characteristics, "SENSOR_ORIENTATION")
            val infoVersion = readCharacteristicsValue(characteristics, "INFO_VERSION")
            val facts = CameraFacts(
                cameraId = cameraId,
                physicalCameraIds = physicalIds,
                availableResultKeyCount = resultKeyNames?.size,
                activePhysicalIdKeySupported = activeKeySupported,
                logicalMultiCameraCapability = logicalCameraCapability,
                sensorTimestampSource = timestampSource,
                sensorSyncType = syncType,
                lensFacing = lensFacing,
                focalLengthsMm = focalLengths,
                activeArraySize = describe(activeArray),
                pixelArraySize = describe(pixelArray),
                sensorOrientation = safeValue(sensorOrientation),
                infoVersion = safeValue(infoVersion)
            )
            synchronized(cameraFactsLock) {
                cameraFactsById[cameraId] = facts
                while (cameraFactsById.size > MAX_CAMERA_FACTS_ENTRIES) {
                    val oldestId = cameraFactsById.keys.firstOrNull() ?: break
                    cameraFactsById.remove(oldestId)
                }
            }
            TraceLog.i(
                TAG_CHARACTERISTICS,
                "event=$eventId phase=characteristics_observed source=$source cameraId=$cameraId " +
                    "logicalMultiCameraCapability=${safeValue(logicalCameraCapability)} " +
                    "physicalCameraIds=${physicalIds.joinToString(",").ifEmpty { "none" }} " +
                    "availableCaptureResultKeyCount=${safeValue(resultKeyNames?.size)} " +
                    "activePhysicalIdResultKeyName=${activeKeyName ?: "unavailable"} " +
                    "activePhysicalIdResultKeySupported=${safeValue(activeKeySupported)} " +
                    "sensorTimestampSource=$timestampSource sensorSyncType=$syncType " +
                    "lensFacing=$lensFacing focalLengthsMm=$focalLengths " +
                    "activeArraySize=${facts.activeArraySize} pixelArraySize=${facts.pixelArraySize} " +
                    "sensorOrientation=${facts.sensorOrientation} infoVersion=${facts.infoVersion} " +
                    timingFields(observerEnterMonotonicNs, proceedStartMonotonicNs, proceedReturnMonotonicNs)
            )
        }.onFailure {
            TraceLog.w(TAG_CHARACTERISTICS, "characteristics_observer_failed event=$eventId reason=${it.javaClass.simpleName}")
        }
    }

    private fun cameraFactsFor(cameraId: String): CameraFacts? = synchronized(cameraFactsLock) {
        cameraFactsById[cameraId]
    }

    private fun activePhysicalIdKeyName(): String? = readStaticKeyName(
        CaptureResult::class.java,
        "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID"
    )

    private fun readCharacteristicsValue(characteristics: CameraCharacteristics, keyFieldName: String): Any? = runCatching {
        val key = CameraCharacteristics::class.java.getField(keyFieldName).get(null)
        val getter = characteristics.javaClass.methods.firstOrNull { it.name == "get" && it.parameterCount == 1 }
            ?: CameraCharacteristics::class.java.methods.first { it.name == "get" && it.parameterCount == 1 }
        getter.invoke(characteristics, key)
    }.getOrNull()

    private fun readStaticInt(owner: Class<*>, fieldName: String): Int? = runCatching {
        owner.getField(fieldName).getInt(null)
    }.getOrNull()

    private fun decodeTimestampSource(value: Int?): String = when (value) {
        null -> "unavailable"
        readStaticInt(CameraMetadata::class.java, "SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN") -> "UNKNOWN"
        readStaticInt(CameraMetadata::class.java, "SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME") -> "REALTIME"
        else -> "unknown_value_$value"
    }

    private fun decodeSensorSyncType(value: Int?): String = when (value) {
        null -> "unavailable_or_not_logical"
        readStaticInt(CameraMetadata::class.java, "LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE_APPROXIMATE") -> "APPROXIMATE"
        readStaticInt(CameraMetadata::class.java, "LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE_CALIBRATED") -> "CALIBRATED"
        else -> "unknown_value_$value"
    }

    private fun decodeLensFacing(value: Number?): String = when (value?.toInt()) {
        null -> "unavailable"
        readStaticInt(CameraMetadata::class.java, "LENS_FACING_FRONT") -> "FRONT"
        readStaticInt(CameraMetadata::class.java, "LENS_FACING_BACK") -> "BACK"
        readStaticInt(CameraMetadata::class.java, "LENS_FACING_EXTERNAL") -> "EXTERNAL"
        else -> "unknown_value_${value.toInt()}"
    }

    private fun logZoomCorrelationEvent(event: Camera17ZoomTransitionCorrelator.Event) {
        when (event) {
            is Camera17ZoomTransitionCorrelator.Event.Armed -> {
                val preFrameSummary = event.preFrames.joinToString(",") { frame ->
                    "${frame.frameNumber}:z=${frame.resultZoom ?: "?"}:crop=${frame.resultCrop ?: "?"}:" +
                        "cam=${frame.resultCameraId ?: "?"}:physical=${frame.activePhysicalId ?: "?"}"
                }
                TraceLog.i(
                    TAG_PREVIEW,
                    "phase=zoom_transition_armed transitionId=${event.transitionId} " +
                        "zoomEventId=${event.zoomEventId} jumpTargetRatio=${event.jumpTargetRatio} " +
                        "preFrameCount=${event.preFrames.size} preFrames=$preFrameSummary postFrameLimit=12 " +
                        "armedAtMonotonicNs=${event.armedAtMonotonicNs}"
                )
            }
            is Camera17ZoomTransitionCorrelator.Event.MakerZoomRatioStaged -> {
                TraceLog.i(
                    TAG_PREVIEW,
                    "phase=zoom_transition_maker_ratio_staged makerEventId=${event.makerEventId} " +
                        "value=${event.value} temporallyMatchedTransitionId=${event.temporallyMatchedTransitionId ?: "none"} " +
                        "pendingTransitionCount=${event.pendingTransitionCount} association=latest_pending_by_observation_order"
                )
            }
            is Camera17ZoomTransitionCorrelator.Event.PostFrame -> {
                TraceLog.i(
                    TAG_PREVIEW,
                    "phase=zoom_transition_post_frame transitionId=${event.transitionId} " +
                        "zoomEventId=${event.zoomEventId} jumpTargetRatio=${event.jumpTargetRatio} " +
                        "stagedMakerZoomRatio=${event.stagedMakerZoomRatio ?: "not_observed"} " +
                        frameEvidenceFields(event.frame) +
                        " markerToResultCallbackUs=${event.markerToResultCallbackUs} " +
                        "changedFromPreTransition=${event.changedFromPreTransition} " +
                        "frameNumberConsecutiveWithPrevious=${event.frameNumberConsecutiveWithPrevious} " +
                        "consecutiveSignatureFrames=${event.consecutiveSignatureFrames} " +
                        "metadataStableSinceUs=${event.metadataStableSinceUs ?: "n/a"} " +
                        "metadataStableConfirmedAtUs=${event.metadataStableConfirmedAtUs ?: "n/a"}"
                )
            }
            is Camera17ZoomTransitionCorrelator.Event.Closed -> {
                TraceLog.i(
                    TAG_PREVIEW,
                    "phase=zoom_transition_closed transitionId=${event.transitionId} " +
                        "zoomEventId=${event.zoomEventId} jumpTargetRatio=${event.jumpTargetRatio} " +
                        "stagedMakerZoomRatio=${event.stagedMakerZoomRatio ?: "not_observed"} " +
                        "reason=${event.reason} status=${event.status} postFrameCount=${event.postFrameCount} " +
                        "markerToFirstMetadataChangeUs=${event.markerToFirstMetadataChangeUs ?: "n/a"} " +
                        "metadataStableSinceUs=${event.metadataStableSinceUs ?: "n/a"} " +
                        "metadataStableConfirmedAtUs=${event.metadataStableConfirmedAtUs ?: "n/a"}"
                )
            }
            is Camera17ZoomTransitionCorrelator.Event.Evicted -> {
                TraceLog.w(
                    TAG_PREVIEW,
                    "phase=zoom_transition_evicted transitionId=${event.transitionId} " +
                        "zoomEventId=${event.zoomEventId} jumpTargetRatio=${event.jumpTargetRatio} " +
                        "postFrameCount=${event.postFrameCount} reason=max_pending_transition_capacity"
                )
            }
            is Camera17ZoomTransitionCorrelator.Event.DuplicateFrame -> {
                TraceLog.w(
                    TAG_PREVIEW,
                    "phase=zoom_transition_duplicate_frame_ignored frameNumber=${event.frameNumber} " +
                        "identity=${event.identity} reason=single_consumption_guard"
                )
            }
        }
    }

    private fun frameEvidenceFields(frame: Camera17ZoomTransitionCorrelator.FrameEvidence): String =
        "frameNumber=${frame.frameNumber} sensorTimestampNs=${frame.sensorTimestampNs ?: "null"} " +
            "captureStartedTimestampNs=${frame.captureStartedTimestampNs ?: "null"} " +
            "captureStartedObservedMonotonicNs=${frame.captureStartedObservedMonotonicNs ?: "null"} " +
            "startToResultCallbackUs=${frame.startToResultCallbackUs ?: "n/a"} " +
            "startToResultSensorDeltaNs=${frame.startToResultSensorDeltaNs ?: "n/a"} " +
            "requestZoom=${frame.requestZoom ?: "null"} resultZoom=${frame.resultZoom ?: "null"} " +
            "requestCrop=${frame.requestCrop ?: "null"} resultCrop=${frame.resultCrop ?: "null"} " +
            "resultCameraId=${frame.resultCameraId ?: "unavailable"} " +
            "physicalCameraIds=${frame.physicalCameraIds ?: "characteristics_not_observed"} " +
            "activePhysicalIdSupported=${safeValue(frame.activePhysicalIdSupported)} " +
            "activePhysicalIdPresentInResult=${safeValue(frame.activePhysicalIdPresentInResult)} " +
            "activePhysicalId=${frame.activePhysicalId ?: "null"} " +
            "physicalResultMetadataIds=${frame.physicalResultMetadataIds ?: "unavailable"} " +
            "resultFocalLengthMm=${frame.resultFocalLengthMm ?: "null"} " +
            "resultSensorFrameDurationNs=${frame.resultSensorFrameDurationNs ?: "null"} " +
            "sensorTimestampSource=${frame.sensorTimestampSource ?: "characteristics_not_observed"} "

    private fun timingFields(enterNs: Long, proceedStartNs: Long, proceedReturnNs: Long): String {
        val observerPreProceedUs = ((proceedStartNs - enterNs).coerceAtLeast(0L)) / 1_000L
        val proceedElapsedUs = ((proceedReturnNs - proceedStartNs).coerceAtLeast(0L)) / 1_000L
        return "observerEnterMonotonicNs=$enterNs proceedStartMonotonicNs=$proceedStartNs " +
            "proceedReturnMonotonicNs=$proceedReturnNs observerPreProceedUs=$observerPreProceedUs " +
            "proceedElapsedUs=$proceedElapsedUs"
    }

    private fun armFrameWindow(reason: String) {
        val window = synchronized(frameWindowLock) {
            val next = FrameWindow(
                id = transitionSequence.incrementAndGet(),
                reason = reason.take(80),
                remaining = MAX_PREVIEW_SAMPLES_PER_WINDOW
            )
            frameWindow = next
            next
        }
        TraceLog.i(
            TAG_PREVIEW,
            "phase=frame_window_armed transitionId=${window.id} reason=${window.reason} " +
                "maxSamples=$MAX_PREVIEW_SAMPLES_PER_WINDOW"
        )
    }

    private fun takeAuxiliaryFrameSample(frameNumber: Long, started: Boolean): FrameSample? =
        synchronized(frameWindowLock) {
            val window = frameWindow ?: return@synchronized null
            val seenFrames = if (started) window.startedFrameNumbers else window.partialFrameNumbers
            if (frameNumber in seenFrames || seenFrames.size >= MAX_PREVIEW_SAMPLES_PER_WINDOW) {
                return@synchronized null
            }
            seenFrames.add(frameNumber)
            FrameSample(
                transitionId = window.id,
                reason = window.reason,
                sampleIndex = seenFrames.size,
                deltaSensorUs = null
            )
        }

    private fun hasActiveFrameWindow(): Boolean = synchronized(frameWindowLock) {
        frameWindow != null
    }

    private fun takeFrameSample(sensorTimestampNs: Long): FrameSample? = synchronized(frameWindowLock) {
        val window = frameWindow ?: return@synchronized null
        if (window.remaining <= 0) {
            frameWindow = null
            return@synchronized null
        }
        window.sampleIndex++
        window.remaining--
        val delta = if (sensorTimestampNs > 0L && window.previousSensorTimestampNs > 0L &&
            sensorTimestampNs >= window.previousSensorTimestampNs
        ) {
            (sensorTimestampNs - window.previousSensorTimestampNs) / 1_000L
        } else {
            null
        }
        if (sensorTimestampNs > 0L) window.previousSensorTimestampNs = sensorTimestampNs
        val sample = FrameSample(window.id, window.reason, window.sampleIndex, delta)
        if (window.remaining == 0) frameWindow = null
        sample
    }

    private fun makerDescription(maker: Any?, camDevice: Any?): String =
        "maker=${safeIdentity(maker)} camDevice=${safeIdentity(camDevice)} " +
            "camDeviceId=${safeCamDeviceId(camDevice)}"

    private fun safeCore2LogicalCameraId(receiver: Any?): String? {
        val outerCapability = readDeclaredField(receiver, "c") ?: return null
        return readDeclaredField(outerCapability, "c") as? String
    }

    private fun readDeclaredField(receiver: Any?, name: String): Any? {
        if (receiver == null) return null
        var type: Class<*>? = receiver.javaClass
        while (type != null) {
            val currentType = type
            val field = runCatching { currentType.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            type = currentType.superclass
        }
        return null
    }

    private fun safeCamDeviceId(camDevice: Any?): String {
        if (camDevice == null) return "null"
        return runCatching {
            val method = camDevice.javaClass.methods.firstOrNull { it.name == "m" && it.parameterCount == 0 }
                ?: camDevice.javaClass.getMethod("m")
            safeValue(method.invoke(camDevice))
        }.getOrDefault("<camera-id-unavailable:${camDevice.javaClass.simpleName}>")
    }

    private fun safeIdentity(value: Any?): String = if (value == null) {
        "null"
    } else {
        "${value.javaClass.name}@${Integer.toHexString(System.identityHashCode(value))}"
    }

    private fun safeEnumOrIdentity(value: Any?): String = when (value) {
        null -> "null"
        is Enum<*> -> value.name
        else -> safeIdentity(value)
    }

    private fun enumName(value: Any?): String = when (value) {
        is Enum<*> -> value.name
        null -> "null"
        else -> value.toString().take(80)
    }

    private fun readRequestValue(request: CaptureRequest, fieldName: String): Any? = runCatching {
        @Suppress("UNCHECKED_CAST")
        val key = CaptureRequest::class.java.getField(fieldName).get(null) as CaptureRequest.Key<Any>
        request.get(key)
    }.getOrNull()

    private fun readResultValue(result: CaptureResult, fieldName: String): Any? = runCatching {
        @Suppress("UNCHECKED_CAST")
        val key = CaptureResult::class.java.getField(fieldName).get(null) as CaptureResult.Key<Any>
        result.get(key)
    }.getOrNull()

    private fun readStaticKeyName(owner: Class<*>, fieldName: String): String? = runCatching {
        val key = owner.getField(fieldName).get(null)
        safeInvokeNoArg(key, "getName") as? String
    }.getOrNull()

    private fun readResultKeyNames(result: CaptureResult): Set<String>? {
        val keys = safeInvokeNoArg(result, "getKeys") as? Iterable<*> ?: return null
        return runCatching {
            keys.mapNotNull { safeInvokeNoArg(it, "getName") as? String }.toSet()
        }.getOrNull()
    }

    private fun readPhysicalResultIds(result: TotalCaptureResult): String {
        val physicalResults = safeInvokeNoArg(result, "getPhysicalCameraTotalResults") as? Map<*, *>
            ?: return "unavailable"
        val ids = physicalResults.keys.mapNotNull { it as? String }.sorted()
        return ids.joinToString(",").ifEmpty { "none" }
    }

    private fun safeInvokeNoArg(receiver: Any?, methodName: String): Any? {
        if (receiver == null) return null
        return runCatching {
            receiver.javaClass.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }
                ?.invoke(receiver)
        }.getOrNull()
    }

    private fun describe(value: Any?): String = when (value) {
        null -> "null"
        is Rect -> value.toShortString()
        else -> safeValue(value)
    }

    private fun formatNumber(value: Any?): String = when (value) {
        is Float -> String.format(java.util.Locale.US, "%.4f", value)
        is Double -> String.format(java.util.Locale.US, "%.4f", value)
        else -> safeValue(value)
    }

    private fun safeValue(value: Any?): String = runCatching {
        when (value) {
            null -> "null"
            is Float -> String.format(java.util.Locale.US, "%.4f", value)
            is Double -> String.format(java.util.Locale.US, "%.4f", value)
            is String -> value.take(120)
            is Number, is Boolean -> value.toString()
            else -> value.toString().take(120)
        }
    }.getOrDefault("<value-error>")
}
