package dev.haris.smoothzoom.hook

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Correlates Samsung Camera zoom/preview milestones with physical-camera CaptureResult updates
 * and main-thread Choreographer frames. Every event time used for latency math is System.nanoTime
 * based. This observer never changes camera requests, animation values, or view state.
 *
 * Important: Choreographer doFrame is a UI-frame callback, not proof that a SurfaceView camera
 * buffer was presented. SurfaceView does not expose per-buffer presentation timestamps here.
 */
internal object TransitionLatencyAnalyzer {
    private const val REQUEST_COALESCE_NS = 450_000_000L
    private const val SESSION_IDLE_TIMEOUT_NS = 2_000_000_000L
    private const val MAX_SESSION_AGE_NS = 6_000_000_000L

    private data class Session(
        val id: Long,
        val origin: String,
        val startMonoNs: Long,
        var lastActivityMonoNs: Long,
        var requestedZoom: String,
        var hasZoomRequest: Boolean
    ) {
        var requestMarkerCount = if (hasZoomRequest) 1 else 0
        var lastRequestMarkerMonoNs = startMonoNs
        var zoomSampleCount = 0L
        var firstZoomSampleMonoNs: Long? = null
        var lastZoomSampleMonoNs: Long? = null
        var firstZoomValue: String? = null
        var lastZoomValue: String? = null

        var lensSwitchRequestMonoNs: Long? = null
        var lensChangeRequestMonoNs: Long? = null
        var seamlessZoomStartMonoNs: Long? = null
        var previewAnimationRequestMonoNs: Long? = null
        var previewSnapshotMonoNs: Long? = null
        var previewAnimationStartMonoNs: Long? = null
        var previewAnimationHideMonoNs: Long? = null
        var previewAnimationCancelMonoNs: Long? = null
        var previewStartCompleteMonoNs: Long? = null

        var physicalTransitionCount = 0
        var firstPhysicalTransitionEntryMonoNs: Long? = null
        var firstPhysicalTransitionExitMonoNs: Long? = null
        var firstPhysicalTransitionFrom: String? = null
        var firstPhysicalTransitionTo: String? = null
        var lastPhysicalTransitionMonoNs: Long? = null
        var firstPhysicalFrameNumber: Long? = null

        var previewBackend = "UNKNOWN"
        var previewBackendEvent = "not-observed"
        var firstTextureUpdateMonoNs: Long? = null
        var firstTextureTimestampNs: Long? = null
        var firstTextureUpdateAfterPhysicalMonoNs: Long? = null

        var uiFrameCount = 0L
        var firstUiFrameTimeNs: Long? = null
        var lastUiFrameTimeNs: Long? = null
        var maxUiDispatchDelayNs = 0L
        var uiGapCandidates = 0L
        var uiTimestampRegressions = 0L
        val vsyncClassifier = VsyncIntervalClassifier()
        var maxUiFrameIntervalNs = 0L
        var uiDisplayThread = "main"
        var uiDisplayThreadId = -1L

        var surfaceJankSamples = 0L
        var surfaceJankNonZeroTypeSamples = 0L
        var surfacePresentationSamples = 0L
        var maxSurfacePresentationLatenessNs = 0L
        var surfaceJankTypeOr = 0L
        var firstSurfaceJankVsyncId: Long? = null
        var lastSurfaceJankVsyncId: Long? = null
    }

    private val lock = Any()
    private val sequence = AtomicLong(0L)
    private val untrackedSurfaceJankSequence = AtomicLong(0L)
    @Volatile private var activeSession: Session? = null
    @Volatile private var activePreviewBackend: String = "UNKNOWN"

    fun isTracking(): Boolean = activeSession != null

    /** Begin from the earliest app-side zoom intent currently observed. */
    fun beginRequest(origin: String, requestedZoom: String, nowMonoNs: Long): List<String> = synchronized(lock) {
        val lines = mutableListOf<String>()
        var existing = activeSession
        if (existing != null && shouldExpire(existing, nowMonoNs)) {
            lines += buildSummary(existing, "IDLE_TIMEOUT")
            activeSession = null
            existing = null
        }
        val shouldCreate = existing == null ||
            existing.previewAnimationHideMonoNs != null ||
            existing.previewAnimationCancelMonoNs != null ||
            (isZoomIntentOrigin(origin) && !existing.hasZoomRequest) ||
            nowMonoNs - existing.startMonoNs > MAX_SESSION_AGE_NS ||
            (isZoomIntentOrigin(origin) && nowMonoNs - existing.lastRequestMarkerMonoNs > REQUEST_COALESCE_NS)

        if (shouldCreate) {
            if (existing != null) lines += buildSummary(existing, "SUPERSEDED_BY_NEW_REQUEST")
            val session = Session(
                id = sequence.incrementAndGet(),
                origin = origin,
                startMonoNs = nowMonoNs,
                lastActivityMonoNs = nowMonoNs,
                requestedZoom = requestedZoom,
                hasZoomRequest = isZoomIntentOrigin(origin)
            )
            session.previewBackend = activePreviewBackend
            if (origin == "LENS_SWITCH_REQUEST") session.lensSwitchRequestMonoNs = nowMonoNs
            activeSession = session
            lines += "event=begin sessionId=${session.id} origin=$origin requestedZoom=$requestedZoom " +
                "previewBackend=${session.previewBackend} clock=System.nanoTime"
        } else {
            existing!!.lastActivityMonoNs = nowMonoNs
            existing.lastRequestMarkerMonoNs = nowMonoNs
            existing.requestMarkerCount++
            if (requestedZoom.isNotBlank()) existing.requestedZoom = requestedZoom
            if (origin == "LENS_SWITCH_REQUEST" && existing.lensSwitchRequestMonoNs == null) {
                existing.lensSwitchRequestMonoNs = nowMonoNs
            }
            lines += "event=request_attached sessionId=${existing.id} origin=$origin " +
                "requestedZoom=$requestedZoom requestMarkerCount=${existing.requestMarkerCount}"
        }
        lines
    }

    fun recordMilestone(name: String, nowMonoNs: Long, detail: String = ""): List<String> = synchronized(lock) {
        val lines = mutableListOf<String>()
        var session = activeSession
        if (session != null && shouldExpire(session, nowMonoNs)) {
            lines += buildSummary(session, "IDLE_TIMEOUT")
            activeSession = null
            session = null
        }
        if (session == null) {
            session = newOrphanSession("OBSERVED_WITHOUT_ZOOM_REQUEST", nowMonoNs)
            activeSession = session
            lines += "event=begin sessionId=${session.id} origin=OBSERVED_WITHOUT_ZOOM_REQUEST " +
                "requestedZoom=unknown previewBackend=${session.previewBackend} clock=System.nanoTime"
        }

        when (name) {
            "LENS_CHANGE_REQUEST" -> if (session.lensChangeRequestMonoNs == null) session.lensChangeRequestMonoNs = nowMonoNs
            "SEAMLESS_ZOOM_START" -> if (session.seamlessZoomStartMonoNs == null) session.seamlessZoomStartMonoNs = nowMonoNs
            "PREVIEW_ANIMATION_REQUEST" -> if (session.previewAnimationRequestMonoNs == null) session.previewAnimationRequestMonoNs = nowMonoNs
            "PREVIEW_SNAPSHOT_READY" -> if (session.previewSnapshotMonoNs == null) session.previewSnapshotMonoNs = nowMonoNs
            "PREVIEW_ANIMATION_START" -> if (session.previewAnimationStartMonoNs == null) session.previewAnimationStartMonoNs = nowMonoNs
            "PREVIEW_ANIMATION_HIDE" -> if (session.previewAnimationHideMonoNs == null) session.previewAnimationHideMonoNs = nowMonoNs
            "PREVIEW_ANIMATION_CANCEL" -> if (session.previewAnimationCancelMonoNs == null) session.previewAnimationCancelMonoNs = nowMonoNs
            "PREVIEW_START_COMPLETED" -> if (session.previewStartCompleteMonoNs == null) session.previewStartCompleteMonoNs = nowMonoNs
        }
        session.lastActivityMonoNs = nowMonoNs
        lines += "event=milestone sessionId=${session.id} name=$name " +
            "sinceRequestMs=${durationFromStart(session, nowMonoNs)} detail=${detail.ifBlank { "none" }}"

        if (name == "PREVIEW_ANIMATION_HIDE" || name == "PREVIEW_ANIMATION_CANCEL") {
            // Keep the correlation window alive briefly: SurfaceControl JankData callbacks are
            // delivered out-of-band and may arrive after Samsung hides the preview overlay.
            lines += "event=terminal_milestone sessionId=${session.id} name=$name " +
                "presentationCorrelationWindowMs=${formatMs(SESSION_IDLE_TIMEOUT_NS)} " +
                "summary=deferred_until_idle_or_next_request"
        }
        lines
    }

    fun recordZoomSample(value: String, nowMonoNs: Long) {
        synchronized(lock) {
            val session = activeSession ?: return
            if (shouldExpire(session, nowMonoNs)) return
            session.zoomSampleCount++
            if (session.firstZoomSampleMonoNs == null) {
                session.firstZoomSampleMonoNs = nowMonoNs
                session.firstZoomValue = value
            }
            session.lastZoomSampleMonoNs = nowMonoNs
            session.lastZoomValue = value
        }
    }

    fun recordPhysicalTransition(
        transitionId: Long,
        previousPhysicalId: String?,
        newPhysicalId: String?,
        callbackEntryMonoNs: Long,
        callbackExitMonoNs: Long,
        frameNumber: Long?,
        sensorTimestampNs: Long?
    ): List<String> = synchronized(lock) {
        val lines = mutableListOf<String>()
        var session = activeSession
        if (session != null && shouldExpire(session, callbackEntryMonoNs)) {
            lines += buildSummary(session, "IDLE_TIMEOUT_BEFORE_PHYSICAL_CHANGE")
            activeSession = null
            session = null
        }
        if (session == null) {
            session = newOrphanSession("PHYSICAL_CHANGE_WITHOUT_REQUEST", callbackEntryMonoNs)
            activeSession = session
            lines += "event=begin sessionId=${session.id} origin=PHYSICAL_CHANGE_WITHOUT_REQUEST " +
                "requestedZoom=unknown previewBackend=${session.previewBackend} clock=System.nanoTime"
        }

        session.physicalTransitionCount++
        if (session.firstPhysicalTransitionEntryMonoNs == null) {
            session.firstPhysicalTransitionEntryMonoNs = callbackEntryMonoNs
            session.firstPhysicalTransitionExitMonoNs = callbackExitMonoNs
            session.firstPhysicalTransitionFrom = previousPhysicalId
            session.firstPhysicalTransitionTo = newPhysicalId
            session.firstPhysicalFrameNumber = frameNumber
        }
        session.lastPhysicalTransitionMonoNs = callbackEntryMonoNs
        session.lastActivityMonoNs = callbackExitMonoNs

        lines += "event=physical_transition sessionId=${session.id} physicalTransitionId=$transitionId " +
            "from=${previousPhysicalId ?: "unknown"} to=${newPhysicalId ?: "unknown"} " +
            "requestToDetectionWindowMs=${requestWindow(session, callbackEntryMonoNs, callbackExitMonoNs)} " +
            "callbackDurationMs=${formatMs((callbackExitMonoNs - callbackEntryMonoNs).coerceAtLeast(0L))} " +
            "captureResultFrameNumber=${frameNumber ?: "unknown"} sensorTimestampNs=${sensorTimestampNs ?: "unknown"}"
        lines
    }

    fun notePreviewBackend(backend: String, event: String) {
        synchronized(lock) {
            activePreviewBackend = backend
            activeSession?.let {
                it.previewBackend = backend
                it.previewBackendEvent = event
            }
        }
    }

    fun recordTextureUpdate(callbackMonoNs: Long, textureTimestampNs: Long?): List<String> = synchronized(lock) {
        val session = activeSession ?: return@synchronized emptyList()
        if (shouldExpire(session, callbackMonoNs)) {
            activeSession = null
            return@synchronized listOf(buildSummary(session, "IDLE_TIMEOUT"))
        }
        if (session.firstTextureUpdateMonoNs == null) {
            session.firstTextureUpdateMonoNs = callbackMonoNs
            session.firstTextureTimestampNs = textureTimestampNs
        }
        val firstPhysicalEntryNs = session.firstPhysicalTransitionEntryMonoNs
        if (firstPhysicalEntryNs != null && callbackMonoNs >= firstPhysicalEntryNs &&
            session.firstTextureUpdateAfterPhysicalMonoNs == null
        ) {
            session.firstTextureUpdateAfterPhysicalMonoNs = callbackMonoNs
        }
        session.lastActivityMonoNs = callbackMonoNs
        listOf(
            "event=texture_update sessionId=${session.id} sinceRequestMs=${durationFromStart(session, callbackMonoNs)} " +
                "sincePhysicalTransitionMs=${session.lastPhysicalTransitionMonoNs?.let { formatMs(callbackMonoNs - it) } ?: "not-yet"} " +
                "textureTimestampNs=${textureTimestampNs ?: "unknown"} " +
                "measurement=TextureView_callback_not_SurfaceFlinger_present"
        )
    }

    /**
     * Called from the runtime-discovered Choreographer#doFrame overload. Android 16 and Android 17
     * expose different private signatures; frameTimeNanos uses the System.nanoTime timebase.
     */
    fun recordUiFrame(
        frameTimeNs: Long,
        callbackEntryMonoNs: Long,
        choreographerFrameNumber: Int,
        threadId: Long,
        threadName: String,
        isMainLooperThread: Boolean = threadName == "main"
    ): List<String> = synchronized(lock) {
        if (!isMainLooperThread) return@synchronized emptyList()
        val session = activeSession ?: return@synchronized emptyList()
        if (shouldExpire(session, callbackEntryMonoNs)) {
            activeSession = null
            return@synchronized listOf(buildSummary(session, "IDLE_TIMEOUT"))
        }
        if (frameTimeNs < session.startMonoNs || frameTimeNs - session.startMonoNs > MAX_SESSION_AGE_NS) {
            return@synchronized emptyList()
        }

        val sample = session.vsyncClassifier.observe(frameTimeNs)
        session.uiFrameCount++
        if (session.firstUiFrameTimeNs == null) session.firstUiFrameTimeNs = frameTimeNs
        session.lastUiFrameTimeNs = frameTimeNs
        session.uiDisplayThread = threadName
        session.uiDisplayThreadId = threadId
        val dispatchDelay = (callbackEntryMonoNs - frameTimeNs).coerceAtLeast(0L)
        if (dispatchDelay > session.maxUiDispatchDelayNs) session.maxUiDispatchDelayNs = dispatchDelay
        val interval = sample.intervalNs
        if (interval != null && interval > session.maxUiFrameIntervalNs) session.maxUiFrameIntervalNs = interval
        if (sample.gapCandidate) session.uiGapCandidates++
        if (sample.timestampRegression) session.uiTimestampRegressions++

        when {
            sample.timestampRegression -> listOf(
                "event=ui_vsync_timestamp_regression sessionId=${session.id} choreographerFrameNumber=$choreographerFrameNumber " +
                    "intervalMs=${sample.intervalNs?.let(::formatMs)} note=UI_Choreographer_only"
            )
            sample.gapCandidate -> listOf(
                "event=ui_vsync_interval_gap_candidate sessionId=${session.id} choreographerFrameNumber=$choreographerFrameNumber " +
                    "intervalMs=${sample.intervalNs?.let(::formatMs)} baselineMs=${sample.baselineNs?.let(::formatMs)} " +
                    "dispatchDelayMs=${formatMs(dispatchDelay)} note=UI_Choreographer_only"
            )
            else -> emptyList()
        }
    }

    /** Records SurfaceControl JankData without assuming that fields absent on this API are zero. */
    fun recordSurfaceJank(sample: SurfaceJankSample, callbackMonoNs: Long): List<String> = synchronized(lock) {
        val lines = mutableListOf<String>()
        var session = activeSession
        if (session != null && shouldExpire(session, callbackMonoNs)) {
            lines += buildSummary(session, "IDLE_TIMEOUT_BEFORE_SURFACE_JANK")
            activeSession = null
            session = null
        }

        val sampleIndex = if (session != null) {
            session.surfaceJankSamples++
            sample.jankType?.takeIf { it != 0L }?.let {
                session.surfaceJankNonZeroTypeSamples++
                session.surfaceJankTypeOr = session.surfaceJankTypeOr or it
            }
            sample.vsyncId?.let {
                if (session.firstSurfaceJankVsyncId == null) session.firstSurfaceJankVsyncId = it
                session.lastSurfaceJankVsyncId = it
            }
            sample.presentationDeltaNs?.let { delta ->
                session.surfacePresentationSamples++
                if (delta > session.maxSurfacePresentationLatenessNs) {
                    session.maxSurfacePresentationLatenessNs = delta
                }
            }
            session.surfaceJankSamples
        } else untrackedSurfaceJankSequence.incrementAndGet()

        val jankType = sample.jankType ?: 0L
        val shouldLog = jankType != 0L || sampleIndex == 1L || sampleIndex % 60L == 0L
        if (shouldLog) {
            lines += "event=surface_jank sessionId=${session?.id ?: "none"} sampleIndex=$sampleIndex " +
                "vsyncId=${sample.vsyncId ?: "not-exposed"} jankType=${sample.jankType?.let { "0x${it.toString(16)}" } ?: "not-exposed"} " +
                "actualAppFrameTimeNs=${sample.actualAppFrameTimeNs ?: "not-exposed"} " +
                "scheduledAppFrameTimeNs=${sample.scheduledAppFrameTimeNs ?: "not-exposed"} " +
                "desiredPresentTimeNs=${sample.desiredPresentTimeNs ?: "not-exposed"} " +
                "presentTimeNs=${sample.presentTimeNs ?: "not-exposed"} " +
                "presentation=${sample.presentationStatus} " +
                "presentMinusDesiredMs=${sample.presentationDeltaNs?.let(::formatMs) ?: "not-measured"} " +
                "callbackMonoNs=$callbackMonoNs"
        }
        lines
    }

    fun finish(reason: String): List<String> = synchronized(lock) {
        val session = activeSession ?: return@synchronized emptyList()
        activeSession = null
        listOf(buildSummary(session, reason))
    }

    private fun isZoomIntentOrigin(origin: String): Boolean =
        origin == "PRESENTER_ZOOM_REQUEST" || origin == "LENS_SWITCH_REQUEST"

    private fun newOrphanSession(origin: String, nowMonoNs: Long): Session = Session(
        id = sequence.incrementAndGet(),
        origin = origin,
        startMonoNs = nowMonoNs,
        lastActivityMonoNs = nowMonoNs,
        requestedZoom = "unknown",
        hasZoomRequest = false
    ).also { it.previewBackend = activePreviewBackend }

    private fun shouldExpire(session: Session, nowMonoNs: Long): Boolean =
        nowMonoNs - session.startMonoNs > MAX_SESSION_AGE_NS ||
            nowMonoNs - session.lastActivityMonoNs > SESSION_IDLE_TIMEOUT_NS

    private fun requestWindow(session: Session, entryNs: Long, exitNs: Long): String {
        if (!session.hasZoomRequest) return "not-measurable:no-app-zoom-request"
        val lower = entryNs - session.startMonoNs
        val upper = exitNs - session.startMonoNs
        if (lower < 0L || upper < lower) return "invalid-clock-order"
        return "[${formatMs(lower)},${formatMs(upper)}]"
    }

    private fun durationFromStart(session: Session, nowNs: Long): String =
        if (session.hasZoomRequest && nowNs >= session.startMonoNs) formatMs(nowNs - session.startMonoNs)
        else "not-measurable"

    private fun buildSummary(session: Session, reason: String): String {
        val firstTransitionLatency = when {
            session.firstPhysicalTransitionEntryMonoNs == null -> "not-observed"
            !session.hasZoomRequest -> "not-measurable:no-app-zoom-request"
            else -> requestWindow(
                session,
                session.firstPhysicalTransitionEntryMonoNs!!,
                session.firstPhysicalTransitionExitMonoNs ?: session.firstPhysicalTransitionEntryMonoNs!!
            )
        }
        val firstTextureLatency = session.firstTextureUpdateAfterPhysicalMonoNs?.let { callbackNs ->
            session.firstPhysicalTransitionEntryMonoNs?.let { transitionNs ->
                if (callbackNs >= transitionNs) formatMs(callbackNs - transitionNs) else "clock-order-invalid"
            }
        } ?: "not-observed"
        val uiFrameLatency = session.firstUiFrameTimeNs?.let { frameNs ->
            if (frameNs >= session.startMonoNs && session.hasZoomRequest) formatMs(frameNs - session.startMonoNs)
            else "not-measurable"
        } ?: "not-observed"
        val zoomSampleSpan = if (session.firstZoomSampleMonoNs != null && session.lastZoomSampleMonoNs != null) {
            formatMs(session.lastZoomSampleMonoNs!! - session.firstZoomSampleMonoNs!!)
        } else "not-observed"
        val medianUiInterval = session.vsyncClassifier.medianIntervalNs()?.let(::formatMs) ?: "not-enough-samples"
        val backendPresentation = when (session.previewBackend) {
            "SURFACE_VIEW" -> when {
                session.surfacePresentationSamples > 0L -> "SurfaceControl_JankData_presentation_timestamps_measured"
                session.surfaceJankSamples > 0L -> "SurfaceControl_JankData_received_without_valid_present_timestamp_pair"
                else -> "SurfaceControl_JankData_not_observed_or_API_unavailable"
            }
            "TEXTURE_VIEW" -> "TextureView_update_callback_only_not_SurfaceControl_present"
            else -> "unavailable:preview_backend_not_confirmed"
        }
        return "event=summary sessionId=${session.id} origin=${session.origin} endReason=$reason " +
            "requestMarkerCount=${session.requestMarkerCount} requestedZoom=${session.requestedZoom} " +
            "zoomSamples=${session.zoomSampleCount} zoomSampleSpanMs=$zoomSampleSpan " +
            "zoomFirst=${session.firstZoomValue ?: "unknown"} zoomLast=${session.lastZoomValue ?: "unknown"} " +
            "lensSwitchRequestMs=${relative(session, session.lensSwitchRequestMonoNs)} " +
            "lensChangeRequestMs=${relative(session, session.lensChangeRequestMonoNs)} " +
            "seamlessZoomStartMs=${relative(session, session.seamlessZoomStartMonoNs)} " +
            "previewAnimationRequestMs=${relative(session, session.previewAnimationRequestMonoNs)} " +
            "previewSnapshotMs=${relative(session, session.previewSnapshotMonoNs)} " +
            "previewAnimationStartMs=${relative(session, session.previewAnimationStartMonoNs)} " +
            "previewAnimationHideMs=${relative(session, session.previewAnimationHideMonoNs)} " +
            "previewAnimationCancelMs=${relative(session, session.previewAnimationCancelMonoNs)} " +
            "previewStartCompleteMs=${relative(session, session.previewStartCompleteMonoNs)} " +
            "physicalTransitions=${session.physicalTransitionCount} " +
            "firstPhysicalTransition=${session.firstPhysicalTransitionFrom ?: "unknown"}->${session.firstPhysicalTransitionTo ?: "unknown"} " +
            "firstPhysicalTransitionFrame=${session.firstPhysicalFrameNumber ?: "unknown"} " +
            "requestToPhysicalCallbackWindowMs=$firstTransitionLatency " +
            "firstTextureUpdateAfterPhysicalMs=$firstTextureLatency " +
            "uiChoreographerFrames=${session.uiFrameCount} firstUiFrameAfterRequestMs=$uiFrameLatency " +
            "uiVsyncGapCandidates=${session.uiGapCandidates} uiVsyncTimestampRegressions=${session.uiTimestampRegressions} " +
            "medianUiIntervalMs=$medianUiInterval maxUiIntervalMs=${formatMs(session.maxUiFrameIntervalNs)} " +
            "maxUiDispatchDelayMs=${formatMs(session.maxUiDispatchDelayNs)} uiThread=${session.uiDisplayThread} " +
            "surfaceJankSamples=${session.surfaceJankSamples} surfaceJankNonZeroTypeSamples=${session.surfaceJankNonZeroTypeSamples} " +
            "surfaceJankTypeOr=0x${session.surfaceJankTypeOr.toString(16)} " +
            "surfacePresentationSamples=${session.surfacePresentationSamples} " +
            "maxSurfacePresentationLatenessMs=${formatMs(session.maxSurfacePresentationLatenessNs)} " +
            "surfaceJankVsyncRange=${session.firstSurfaceJankVsyncId ?: "unknown"}..${session.lastSurfaceJankVsyncId ?: "unknown"} " +
            "previewBackend=${session.previewBackend} previewBackendEvidence=${session.previewBackendEvent} " +
            "previewPresentation=$backendPresentation presentationTimingSource=SurfaceControl_JankData_when_exposed " +
            "surfaceFlingerFullFrameTimeline=not_directly_traced " +
            "uiDisplayThreadId=${session.uiDisplayThreadId}"
    }

    private fun relative(session: Session, timeNs: Long?): String = when {
        timeNs == null -> "not-observed"
        !session.hasZoomRequest -> "not-measurable:no-app-zoom-request"
        timeNs < session.startMonoNs -> "clock-order-invalid"
        else -> formatMs(timeNs - session.startMonoNs)
    }

    private fun formatMs(nanos: Long): String = String.format(Locale.US, "%.3f", nanos / 1_000_000.0)
}
