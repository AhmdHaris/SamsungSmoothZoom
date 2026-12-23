package dev.haris.smoothzoom.hook

import java.util.ArrayDeque
import java.util.LinkedHashMap

/**
 * Pure in-memory correlator for Camera 17 zoom-target transitions.
 *
 * It never talks to Camera2 and never mutates camera state. Callers provide immutable metadata
 * snapshots captured by read-only hooks. All buffers and transition windows are bounded.
 */
internal class Camera17ZoomTransitionCorrelator(
    private val preFrameCapacity: Int = 6,
    private val postFrameLimit: Int = 12,
    private val maxPendingTransitions: Int = 4,
    private val stableFrameThreshold: Int = 3,
    private val onEvent: (Event) -> Unit
) {
    data class FrameEvidence(
        val frameNumber: Long,
        val callbackMonotonicNs: Long,
        val sensorTimestampNs: Long?,
        val captureStartedTimestampNs: Long?,
        /** Observer-entry time for onCaptureStarted; same System.nanoTime domain as the marker. */
        val captureStartedObservedMonotonicNs: Long?,
        val startToResultCallbackUs: Long?,
        val startToResultSensorDeltaNs: Long?,
        val requestZoom: String?,
        val resultZoom: String?,
        val requestCrop: String?,
        val resultCrop: String?,
        val resultCameraId: String?,
        val activePhysicalId: String?,
        val activePhysicalIdSupported: Boolean?,
        val activePhysicalIdPresentInResult: Boolean?,
        val physicalCameraIds: String?,
        val physicalResultMetadataIds: String?,
        val resultFocalLengthMm: String?,
        val resultSensorFrameDurationNs: Long?,
        val sensorTimestampSource: String?
    ) {
        /** Only output-side metadata participates in the plateau test. Request echo is logged separately. */
        fun metadataSignature(): String? {
            val values = listOf(
                "resultCameraId" to resultCameraId,
                "resultZoom" to resultZoom,
                "resultCrop" to resultCrop,
                "activePhysicalId" to activePhysicalId,
                "focalLengthMm" to resultFocalLengthMm
            ).mapNotNull { (name, value) -> value?.let { "$name=$it" } }
            return values.takeIf { it.isNotEmpty() }?.joinToString("|")
        }
    }

    sealed interface Event {
        data class Armed(
            val transitionId: Long,
            val zoomEventId: Long,
            val jumpTargetRatio: String,
            val armedAtMonotonicNs: Long,
            val preFrames: List<FrameEvidence>
        ) : Event

        data class MakerZoomRatioStaged(
            val makerEventId: Long,
            val value: String,
            val temporallyMatchedTransitionId: Long?,
            val pendingTransitionCount: Int
        ) : Event

        data class PostFrame(
            val transitionId: Long,
            val zoomEventId: Long,
            val jumpTargetRatio: String,
            val stagedMakerZoomRatio: String?,
            val frame: FrameEvidence,
            val markerToResultCallbackUs: Long,
            val changedFromPreTransition: Boolean,
            val frameNumberConsecutiveWithPrevious: Boolean,
            val consecutiveSignatureFrames: Int,
            val metadataStableSinceUs: Long?,
            val metadataStableConfirmedAtUs: Long?
        ) : Event

        data class Closed(
            val transitionId: Long,
            val zoomEventId: Long,
            val jumpTargetRatio: String,
            val stagedMakerZoomRatio: String?,
            val reason: String,
            val status: String,
            val postFrameCount: Int,
            val markerToFirstMetadataChangeUs: Long?,
            val metadataStableSinceUs: Long?,
            val metadataStableConfirmedAtUs: Long?
        ) : Event

        data class Evicted(
            val transitionId: Long,
            val zoomEventId: Long,
            val jumpTargetRatio: String,
            val postFrameCount: Int
        ) : Event

        data class DuplicateFrame(
            val frameNumber: Long,
            val identity: String
        ) : Event
    }

    private data class PendingTransition(
        val id: Long,
        val zoomEventId: Long,
        val jumpTargetRatio: String,
        val armedAtNs: Long,
        val baselineSignature: String?,
        var stagedMakerZoomRatio: String? = null,
        var postFrameCount: Int = 0,
        var changedFromBaseline: Boolean = false,
        var firstMetadataChangeNs: Long? = null,
        var lastSignature: String? = null,
        var consecutiveSignatureFrames: Int = 0,
        var currentSignatureRunStartNs: Long? = null,
        var lastFrameNumber: Long? = null,
        var metadataStableSinceNs: Long? = null,
        var metadataStableConfirmedAtNs: Long? = null
    )

    private val recentFrames = ArrayDeque<FrameEvidence>(preFrameCapacity)
    private val pending = LinkedHashMap<Long, PendingTransition>()
    private val consumedFrameIdentities = LinkedHashSet<String>()
    private var nextTransitionId = 1L

    init {
        require(preFrameCapacity in 1..32)
        require(postFrameLimit in 1..60)
        require(maxPendingTransitions in 1..16)
        require(stableFrameThreshold in 2..postFrameLimit)
    }

    @Synchronized
    fun armZoomTarget(jumpTargetRatio: String, zoomEventId: Long, nowMonotonicNs: Long): Long {
        // Camera17 does not expose a reliable per-request transition token at this observer
        // boundary. Therefore overlapping markers cannot be independently attributed. Close the
        // previous window at the new marker instead of allowing future frames to satisfy both.
        if (pending.isNotEmpty()) {
            val superseded = pending.values.toList()
            pending.clear()
            superseded.forEach { close(it, "superseded_by_new_zoom_marker") }
        }
        val preFrames = recentFrames.toList()
        if (pending.size >= maxPendingTransitions) {
            val oldest = pending.entries.firstOrNull()?.value
            if (oldest != null) {
                pending.remove(oldest.id)
                onEvent(
                    Event.Evicted(
                        transitionId = oldest.id,
                        zoomEventId = oldest.zoomEventId,
                        jumpTargetRatio = oldest.jumpTargetRatio,
                        postFrameCount = oldest.postFrameCount
                    )
                )
            }
        }

        val id = nextTransitionId++
        val transition = PendingTransition(
            id = id,
            zoomEventId = zoomEventId,
            jumpTargetRatio = jumpTargetRatio,
            armedAtNs = nowMonotonicNs,
            baselineSignature = preFrames.lastOrNull()?.metadataSignature()
        )
        pending[id] = transition

        onEvent(
            Event.Armed(
                transitionId = id,
                zoomEventId = zoomEventId,
                jumpTargetRatio = jumpTargetRatio,
                armedAtMonotonicNs = nowMonotonicNs,
                preFrames = preFrames
            )
        )
        return id
    }

    @Synchronized
    fun noteMakerZoomRatioStaged(value: String, makerEventId: Long) {
        // Associate only with the newest outstanding marker. Assigning one setter to every
        // overlapping zoom transition would manufacture false per-transition correlations.
        val newestPending = pending.values.lastOrNull()
        newestPending?.stagedMakerZoomRatio = value
        onEvent(
            Event.MakerZoomRatioStaged(
                makerEventId = makerEventId,
                value = value,
                temporallyMatchedTransitionId = newestPending?.id,
                pendingTransitionCount = pending.size
            )
        )
    }

    @Synchronized
    fun recordFrame(frame: FrameEvidence) {
        val identityClock = frame.sensorTimestampNs
            ?: frame.captureStartedTimestampNs
            ?: "no-sensor-time"
        val callbackStartClock = frame.captureStartedObservedMonotonicNs
            ?: frame.callbackMonotonicNs
        val identity = "${frame.frameNumber}:$identityClock:$callbackStartClock:${frame.resultCameraId ?: "unknown"}"
        if (!consumedFrameIdentities.add(identity)) {
            onEvent(Event.DuplicateFrame(frame.frameNumber, identity))
            return
        }
        while (consumedFrameIdentities.size > 128) {
            consumedFrameIdentities.remove(consumedFrameIdentities.first())
        }

        recentFrames.addLast(frame)
        while (recentFrames.size > preFrameCapacity) recentFrames.removeFirst()

        if (pending.isEmpty()) return
        val iterator = pending.values.iterator()
        val completed = ArrayList<PendingTransition>()

        while (iterator.hasNext()) {
            val transition = iterator.next()
            // Prefer onCaptureStarted callback-observation order when it was captured. A result
            // callback can arrive after the marker for a frame whose start callback was already
            // observed before it. If start observation is unavailable, fall back to result
            // callback-observation order. This is callback-order evidence, not sensor-time proof.
            val frameObservationNs = frame.captureStartedObservedMonotonicNs
                ?: frame.callbackMonotonicNs
            if (frameObservationNs < transition.armedAtNs) continue
            transition.postFrameCount++
            val signature = frame.metadataSignature()
            val baseline = transition.baselineSignature
            val meaningfulSignature = signature != null
            val previousFrameNumber = transition.lastFrameNumber
            val frameNumberConsecutive = previousFrameNumber == null || frame.frameNumber == previousFrameNumber + 1L
            transition.lastFrameNumber = frame.frameNumber
            val changed = meaningfulSignature && baseline != null && signature != baseline

            if (changed && !transition.changedFromBaseline) {
                transition.changedFromBaseline = true
                transition.firstMetadataChangeNs = frame.callbackMonotonicNs
            }

            if (meaningfulSignature) {
                if (signature == transition.lastSignature && frameNumberConsecutive) {
                    transition.consecutiveSignatureFrames++
                } else {
                    transition.lastSignature = signature
                    transition.consecutiveSignatureFrames = 1
                    transition.currentSignatureRunStartNs = frame.callbackMonotonicNs
                    transition.metadataStableSinceNs = null
                    transition.metadataStableConfirmedAtNs = null
                }

                if (changed &&
                    transition.consecutiveSignatureFrames >= stableFrameThreshold &&
                    transition.metadataStableSinceNs == null
                ) {
                    transition.metadataStableSinceNs = transition.currentSignatureRunStartNs
                    transition.metadataStableConfirmedAtNs = frame.callbackMonotonicNs
                }
            }

            val markerToResultUs = ((frame.callbackMonotonicNs - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
            val stableSinceUs = transition.metadataStableSinceNs?.let {
                ((it - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
            }
            val stableConfirmedAtUs = transition.metadataStableConfirmedAtNs?.let {
                ((it - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
            }

            onEvent(
                Event.PostFrame(
                    transitionId = transition.id,
                    zoomEventId = transition.zoomEventId,
                    jumpTargetRatio = transition.jumpTargetRatio,
                    stagedMakerZoomRatio = transition.stagedMakerZoomRatio,
                    frame = frame,
                    markerToResultCallbackUs = markerToResultUs,
                    changedFromPreTransition = changed,
                    frameNumberConsecutiveWithPrevious = frameNumberConsecutive,
                    consecutiveSignatureFrames = transition.consecutiveSignatureFrames,
                    metadataStableSinceUs = stableSinceUs,
                    metadataStableConfirmedAtUs = stableConfirmedAtUs
                )
            )

            if (transition.postFrameCount >= postFrameLimit) {
                iterator.remove()
                completed += transition
            }
        }

        completed.forEach { close(it, "post_frame_limit") }
    }

    @Synchronized
    fun closeAll(reason: String) {
        if (pending.isEmpty()) return
        val closing = pending.values.toList()
        pending.clear()
        closing.forEach { close(it, reason) }
    }

    @Synchronized
    fun pendingCount(): Int = pending.size

    private fun close(transition: PendingTransition, reason: String) {
        val status = when {
            reason == "superseded_by_new_zoom_marker" -> "superseded_unmeasured"
            transition.metadataStableSinceNs != null -> "metadata_plateau_observed"
            transition.changedFromBaseline -> "metadata_changed_without_plateau"
            transition.baselineSignature == null -> "insufficient_pre_transition_metadata"
            transition.lastSignature == null -> "no_post_transition_metadata"
            else -> "no_observed_metadata_change"
        }
        val firstChangeUs = transition.firstMetadataChangeNs?.let {
            ((it - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
        }
        val stableSinceUs = transition.metadataStableSinceNs?.let {
            ((it - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
        }
        val stableConfirmedAtUs = transition.metadataStableConfirmedAtNs?.let {
            ((it - transition.armedAtNs).coerceAtLeast(0L)) / 1_000L
        }
        onEvent(
            Event.Closed(
                transitionId = transition.id,
                zoomEventId = transition.zoomEventId,
                jumpTargetRatio = transition.jumpTargetRatio,
                stagedMakerZoomRatio = transition.stagedMakerZoomRatio,
                reason = reason,
                status = status,
                postFrameCount = transition.postFrameCount,
                markerToFirstMetadataChangeUs = firstChangeUs,
                metadataStableSinceUs = stableSinceUs,
                metadataStableConfirmedAtUs = stableConfirmedAtUs
            )
        )
    }
}
