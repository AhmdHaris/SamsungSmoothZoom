package dev.haris.smoothzoom.hook

import android.hardware.camera2.CaptureResult
import dev.haris.smoothzoom.log.TraceLog
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only observer at Samsung Core2 MakerBase.setRunningPhysicalId().
 *
 * Sensor timestamps are compared only across consecutive results from the same physical ID.
 * Callback arrival uses Android elapsed-realtime and monotonic clocks separately, while frame
 * numbers are tracked independently. This avoids treating a cross-sensor timestamp-domain
 * boundary as an ordinary same-sensor frame gap.
 */
internal object FrameContinuityTracker {
    private const val SAMPLE_EVERY = 30L
    private const val MAX_STREAMS = 12

    private data class State(
        var lastSensorTimestampNs: Long? = null,
        var lastFrameNumber: Long? = null,
        var lastPhysicalId: String? = null,
        var lastTimestampSource: String? = null,
        var lastCallbackElapsedRealtimeNs: Long? = null,
        var lastCallbackMonoNs: Long? = null,
        var samples: Long = 0L
    )

    private val states = LinkedHashMap<Int, State>(16, 0.75f, true)
    private val physicalTransitionSequence = AtomicLong(0L)

    /** Returns a non-zero local transition ID only when the observed main physical ID changes. */
    fun observe(
        captureResult: CaptureResult?,
        maker: Any?,
        physicalId: String?,
        subPhysicalId: String?,
        appLensSwitchId: Long,
        callbackEntryElapsedRealtimeNs: Long,
        callbackEntryMonoNs: Long,
        callbackExitElapsedRealtimeNs: Long,
        callbackExitMonoNs: Long,
        callbackThreadId: Long,
        callbackThreadName: String
    ): Long {
        if (captureResult == null || maker == null) return 0L

        val sensorTimestampNs = runCatching {
            captureResult.get(CaptureResult.SENSOR_TIMESTAMP)
        }.getOrNull()
        val frameDurationNs = runCatching {
            captureResult.get(CaptureResult.SENSOR_FRAME_DURATION)
        }.getOrNull()
        val frameNumber = runCatching { captureResult.frameNumber }.getOrDefault(-1L)
        val frameNumberOrNull = frameNumber.takeIf { it >= 0L }
        val streamKey = System.identityHashCode(maker)
        val streamName = "${maker.javaClass.simpleName}@${Integer.toHexString(streamKey)}"
        val timestampSource = Camera2MetadataObserver.timestampSourceForCameraId(physicalId)

        var message: String? = null
        var transitionId = 0L
        var previousPhysicalIdForLog: String? = null
        synchronized(states) {
            val state = states.getOrPut(streamKey) { State() }
            val previousPhysicalId = state.lastPhysicalId
            previousPhysicalIdForLog = previousPhysicalId
            val physicalIdChanged = previousPhysicalId != null && previousPhysicalId != physicalId
            val samePhysicalId = previousPhysicalId != null && physicalId != null && previousPhysicalId == physicalId
            val sameTimestampSource = state.lastTimestampSource == timestampSource

            if (physicalIdChanged) {
                transitionId = physicalTransitionSequence.incrementAndGet()
            }

            val sensorDeltaNs = if (samePhysicalId && sameTimestampSource && sensorTimestampNs != null) {
                state.lastSensorTimestampNs?.let { sensorTimestampNs - it }
            } else null
            val frameNumberDelta = if (frameNumberOrNull != null) {
                state.lastFrameNumber?.let { frameNumberOrNull - it }
            } else null
            val callbackArrivalDeltaNs = state.lastCallbackElapsedRealtimeNs?.let {
                callbackEntryElapsedRealtimeNs - it
            }
            val callbackArrivalMonoDeltaNs = state.lastCallbackMonoNs?.let {
                callbackEntryMonoNs - it
            }

            val flags = FrameTimingClassifier.classify(
                sensorTimestampDeltaNs = sensorDeltaNs,
                frameDurationNs = frameDurationNs,
                frameNumberDelta = frameNumberDelta,
                callbackArrivalDeltaNs = callbackArrivalDeltaNs
            )
            state.samples++

            val expectedMs = frameDurationNs?.let(::formatMs) ?: "?"
            val sensorDeltaMs = when {
                !samePhysicalId -> "not-compared:physical-boundary"
                !sameTimestampSource -> "not-compared:timestamp-source-change"
                sensorDeltaNs == null -> "first"
                else -> formatMs(sensorDeltaNs)
            }
            val callbackDeltaMs = callbackArrivalDeltaNs?.let(::formatMs) ?: "first"
            val processingUs = ((callbackExitMonoNs - callbackEntryMonoNs).coerceAtLeast(0L)) / 1_000L
            val sensorToCallbackOffsetMs = if (
                timestampSource.startsWith("REALTIME") && sensorTimestampNs != null
            ) {
                formatMs(callbackEntryElapsedRealtimeNs - sensorTimestampNs)
            } else "not-computed"
            val anyAnomaly = flags.hasAnomaly
            val shouldLog = state.samples == 1L || physicalIdChanged || anyAnomaly || state.samples % SAMPLE_EVERY == 0L

            if (shouldLog) {
                message = "appLensSwitchId=$appLensSwitchId physicalTransitionId=${transitionId.takeIf { it > 0L } ?: "none"} " +
                    "stream=$streamName sample=${state.samples} captureResult=${captureResult.javaClass.simpleName} " +
                    "frameNumber=${frameNumberOrNull ?: "unavailable"} frameNumberDelta=${frameNumberDelta ?: "first"} " +
                    "sensorTimestampNs=${sensorTimestampNs ?: "unavailable"} sensorDeltaMs=$sensorDeltaMs " +
                    "sensorFrameDurationMs=$expectedMs sensorTimestampSource=$timestampSource " +
                    "callbackEntryElapsedRealtimeNs=$callbackEntryElapsedRealtimeNs " +
                    "callbackArrivalDeltaMs=$callbackDeltaMs callbackArrivalMonoDeltaMs=${callbackArrivalMonoDeltaNs?.let(::formatMs) ?: "first"} " +
                    "callbackEntryMonoNs=$callbackEntryMonoNs callbackExitElapsedRealtimeNs=$callbackExitElapsedRealtimeNs " +
                    "callbackExitMonoNs=$callbackExitMonoNs " +
                    "callbackProcessingUs=$processingUs callbackThreadId=$callbackThreadId callbackThreadName=$callbackThreadName " +
                    "sensorToCallbackOffsetMs=$sensorToCallbackOffsetMs " +
                    "physicalId=${physicalId ?: "null"} previousPhysicalId=${previousPhysicalId ?: "null"} " +
                    "subPhysicalId=${subPhysicalId ?: "null"} physicalIdChanged=$physicalIdChanged " +
                    "sensorTimestampRegression=${flags.sensorTimestampRegression} " +
                    "sensorTimestampGapCandidate=${flags.sensorTimestampGapCandidate} " +
                    "frameNumberDuplicate=${flags.frameNumberDuplicate} " +
                    "frameNumberRegression=${flags.frameNumberRegression} " +
                    "frameNumberGapCandidate=${flags.frameNumberGapCandidate} " +
                    "callbackArrivalRegression=${flags.callbackArrivalRegression} " +
                    "callbackArrivalGapCandidate=${flags.callbackArrivalGapCandidate}"
            }

            // Keep the highest seen frame number so a late callback does not move the baseline back.
            if (frameNumberOrNull != null) {
                val previous = state.lastFrameNumber
                if (previous == null || frameNumberOrNull > previous) state.lastFrameNumber = frameNumberOrNull
            }
            if (sensorTimestampNs != null) state.lastSensorTimestampNs = sensorTimestampNs
            state.lastPhysicalId = physicalId
            state.lastTimestampSource = timestampSource
            // Store arrival order, not a value from the capture timestamp clock domain.
            val previousArrival = state.lastCallbackElapsedRealtimeNs
            if (previousArrival == null || callbackEntryElapsedRealtimeNs >= previousArrival) {
                state.lastCallbackElapsedRealtimeNs = callbackEntryElapsedRealtimeNs
                state.lastCallbackMonoNs = callbackEntryMonoNs
            }

            while (states.size > MAX_STREAMS) {
                val iterator = states.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                } else break
            }
        }
        message?.let { TraceLog.i("FRAME_CONTINUITY", it) }
        if (transitionId > 0L) {
            TraceLog.i(
                "PHYSICAL_TRANSITION",
                "physicalTransitionId=$transitionId appLensSwitchId=$appLensSwitchId " +
                    "previousPhysicalId=${previousPhysicalIdForLog ?: "unknown"} newPhysicalId=${physicalId ?: "null"} " +
                    "callbackEntryElapsedRealtimeNs=$callbackEntryElapsedRealtimeNs"
            )
        }
        return transitionId
    }

    private fun formatMs(nanos: Long): String = String.format(Locale.US, "%.3f", nanos / 1_000_000.0)
}
