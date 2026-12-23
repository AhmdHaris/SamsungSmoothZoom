package dev.haris.smoothzoom.hook

import java.lang.reflect.Field
import java.util.ArrayDeque
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only correlation for Samsung Camera 16.0.00.74's native ZoomView curve pipeline.
 *
 * The Samsung handler posts a Runnable carrying mActivatedSmoothZoomTransitionId. The
 * Runnable delegates to lambda$handleSmoothZoomTransitionData$18(), whose first gate
 * compares that captured ID with the live mActivatedSmoothZoomTransitionId before it
 * checks animation-running/smooth-availability and forwards the sample to the Presenter.
 *
 * Keep a small per-View history so late callbacks can be attributed to the transition that
 * created them instead of being silently discarded or charged to a newer transition.
 * This class remains observational; custom sample construction is isolated in CustomZoomCurveInjector.
 */
internal object ZoomCurveTrace {
    private const val MAX_TRANSITIONS_PER_VIEW = 8

    private data class TransitionState(
        val observerId: Long,
        val fromZoom: Int,
        val toZoom: Int,
        val startedMonoNs: Long
    ) {
        var curveSize: Int = -1
        var readableSamples: Int = 0
        var expectedDurationMs: Long = -1L
        var effectiveCurveSize: Int = -1
        var effectiveDurationMs: Long = -1L
        var customCurveApplied: Boolean = false
        var smoothAvailable: Boolean? = null
        var smoothStarted: Boolean = false
        var samsungTransitionId: Long? = null
        var scheduledCallbacks: Int = 0
        var scheduleMethodReturns: Int = 0
        var scheduleMethodThrows: Int = 0
        var scheduledDelaySumMs: Long = 0L
        var scheduleAttemptsAfterTerminal: Int = 0
        var scheduleReturnsAfterTerminal: Int = 0
        var callbacksEntered: Int = 0
        var callbacksReturned: Int = 0
        var callbacksAfterTerminal: Int = 0
        var presenterRequests: Int = 0
        var presenterRequestsAfterTerminal: Int = 0
        var completed: Boolean = false
        var cancelled: Boolean = false
        var superseded: Boolean = false
        var terminalReason: String = "active"
    }

    private data class ScheduleContext(
        val state: TransitionState?,
        val afterTerminal: Boolean
    )

    private data class CallbackContext(
        val state: TransitionState?,
        val index: Int?,
        val expectedZoomLevel: Int?,
        val idMatches: Boolean?,
        val observerStateMatches: Boolean?,
        val candidateObserverId: Long?,
        val animationRunning: Boolean?,
        val afterTerminal: Boolean,
        var presenterZoomLevel: Int? = null
    )

    private val lock = Any()
    private val sequence = AtomicLong(0L)
    private val states = WeakHashMap<Any, ArrayDeque<TransitionState>>()
    private val requestStack = ThreadLocal.withInitial { ArrayDeque<TransitionState>() }
    private val callbackStack = ThreadLocal.withInitial { ArrayDeque<CallbackContext>() }
    private val scheduleStack = ThreadLocal.withInitial { ArrayDeque<ScheduleContext>() }

    fun beginTransition(view: Any?, fromZoom: Int?, toZoom: Int?): String {
        if (view == null || fromZoom == null || toZoom == null) return "correlation=unavailable"
        val state = TransitionState(
            observerId = sequence.incrementAndGet(),
            fromZoom = fromZoom,
            toZoom = toZoom,
            startedMonoNs = System.nanoTime()
        )
        var supersededSummary = "none"
        synchronized(lock) {
            val history = states.getOrPut(view) { ArrayDeque() }
            val previous = history.peekLast()
            if (previous != null) {
                synchronized(previous) {
                    if (previous.terminalReason == "active") {
                        previous.cancelled = true
                        previous.superseded = true
                        previous.terminalReason = "superseded_by_transition_${state.observerId}"
                        supersededSummary = "observerTransitionId=${previous.observerId}:superseded"
                    }
                }
            }
            history.addLast(state)
            while (history.size > MAX_TRANSITIONS_PER_VIEW) history.removeFirst()
        }
        requestStack.get().addLast(state)
        return "observerTransitionId=${state.observerId} fromZoom=$fromZoom toZoom=$toZoom " +
            "direction=${direction(fromZoom, toZoom)} supersededPrevious=$supersededSummary view=${identity(view)}"
    }

    fun endSynchronousRequest(): String {
        val stack = requestStack.get()
        if (stack.isEmpty()) {
            requestStack.remove()
            return "requestContext=missing"
        }
        val state = stack.removeLast()
        if (stack.isEmpty()) requestStack.remove()
        return "observerTransitionId=${state.observerId} curveLookup=${state.curveSize >= 0} " +
            "nativeCurveSize=${state.curveSize} effectiveCurveSize=${state.effectiveCurveSize} " +
            "customCurveApplied=${state.customCurveApplied} effectiveDurationMs=${state.effectiveDurationMs} " +
            "smoothAvailable=${state.smoothAvailable ?: "unknown"} smoothStarted=${state.smoothStarted}"
    }

    fun recordCurveLookup(fromZoom: Int?, toZoom: Int?, samples: Any?): String {
        val stack = requestStack.get()
        val state = stack.peekLast()
        val summary = sampleSummary(samples)
        val formattedSummary = formatSampleSummary(summary)
        if (state == null) {
            requestStack.remove()
            return "correlation=unmatched lookupFrom=$fromZoom lookupTo=$toZoom $formattedSummary"
        }
        val list = samples as? List<*>
        synchronized(state) {
            state.curveSize = list?.size ?: -1
            state.readableSamples = summary.readable
            state.expectedDurationMs = summary.durationMs
        }
        return "observerTransitionId=${state.observerId} lookupFrom=$fromZoom lookupTo=$toZoom " +
            "lookupMatches=${fromZoom == state.fromZoom && toZoom == state.toZoom} $formattedSummary"
    }

    /** Records the exact list returned to ZoomView, separately from Samsung's native list. */
    fun recordEffectiveCurve(samples: Any?, customApplied: Boolean): String {
        val state = requestStack.get().peekLast()
            ?: return "correlation=unmatched customApplied=$customApplied ${formatSampleSummary(sampleSummary(samples))}"
        val summary = sampleSummary(samples)
        synchronized(state) {
            state.effectiveCurveSize = (samples as? List<*>)?.size ?: -1
            state.effectiveDurationMs = summary.durationMs
            state.customCurveApplied = customApplied
        }
        return "observerTransitionId=${state.observerId} customApplied=$customApplied " +
            "effectiveCurveSize=${state.effectiveCurveSize} effectiveDurationMs=${state.effectiveDurationMs} " + formatSampleSummary(summary)
    }

    fun recordSmoothDecision(view: Any?, result: Any?, samples: Any?): String {
        val state = stateFor(view)
        val supported = result as? Boolean
        if (state != null) synchronized(state) { state.smoothAvailable = supported }
        val category = readField(view, "mCurrentZoomCategory")?.let { (it as? Enum<*>)?.name ?: it.toString() } ?: "unknown"
        return "observerTransitionId=${state?.observerId ?: "unmatched"} smoothAvailable=$supported " +
            "zoomCategory=$category ${formatSampleSummary(sampleSummary(samples))}"
    }

    fun describeSmoothStartEntry(view: Any?, samples: Any?): String {
        val activeIdBefore = (readField(view, "mActivatedSmoothZoomTransitionId") as? Number)?.toLong()
        val runningBefore = readField(view, "mIsTransitionAnimationRunning") as? Boolean
        return "activeTransitionIdBefore=${activeIdBefore ?: "?"} " +
            "transitionAnimationRunningBefore=${runningBefore ?: "?"} " +
            "${formatSampleSummary(sampleSummary(samples))} thread=${threadLabel()}"
    }

    fun recordSmoothStart(view: Any?, samples: Any?): String {
        val state = stateFor(view)
        val samsungId = (readField(view, "mActivatedSmoothZoomTransitionId") as? Number)?.toLong()
        if (state != null) synchronized(state) {
            state.smoothStarted = true
            if (samsungId != null) state.samsungTransitionId = samsungId
        }
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "activatedTransitionId=${samsungId ?: "?"} " +
            "transitionAnimationRunning=${readField(view, "mIsTransitionAnimationRunning") ?: "?"} " +
            "${formatSampleSummary(sampleSummary(samples))}"
    }

    /** Called before Samsung enters handleSmoothZoomTransitionData() and posts its Runnable. */
    fun recordScheduledSample(view: Any?, args: List<Any?>): String {
        val currentState = stateFor(view)
        val transitionIdArg = (args.getOrNull(0) as? Number)?.toLong()
        val historicalState = stateForSamsungId(view, transitionIdArg)
        val activeId = (readField(view, "mActivatedSmoothZoomTransitionId") as? Number)?.toLong()
        val state = historicalState ?: currentState.takeIf {
            transitionIdArg == null || activeId == null || activeId == transitionIdArg
        }
        val stateTransitionId = state?.let { synchronized(it) { it.samsungTransitionId } }
        val stateMatches = when {
            state == null || transitionIdArg == null -> null
            activeId != null && activeId != transitionIdArg -> false
            stateTransitionId != null -> stateTransitionId == transitionIdArg
            else -> null
        }
        if (state != null && transitionIdArg != null && stateMatches != false) synchronized(state) {
            if (state.samsungTransitionId == null) state.samsungTransitionId = transitionIdArg
        }
        val afterTerminal = state?.let { synchronized(it) { it.terminalReason != "active" } } ?: false
        val samples = args.getOrNull(1) as? List<*>
        val sample = args.getOrNull(2)
        val nextIndex = (args.getOrNull(3) as? Number)?.toInt()
        val point = readSample(sample)
        if (state != null) synchronized(state) {
            state.scheduledCallbacks++
            state.scheduledDelaySumMs += point.delayMs?.toLong() ?: 0L
            if (afterTerminal) state.scheduleAttemptsAfterTerminal++
        }
        scheduleStack.get().addLast(ScheduleContext(state, afterTerminal))
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "currentObserverTransitionId=${currentState?.observerId ?: "none"} " +
            "samsungTransitionIdArg=${transitionIdArg ?: "?"} activeTransitionId=${activeId ?: "?"} " +
            "observerStateMatchesSamsungId=${stateMatches ?: "unknown"} afterTerminal=$afterTerminal " +
            "nextIndex=$nextIndex listSize=${samples?.size ?: -1} " +
            "delaySourceRatio=${fmt(point.ratio)} delayToNextMs=${point.delayMs ?: "?"} " +
            "scheduleCallEnteredCount=${state?.scheduledCallbacks ?: "?"} thread=${threadLabel()}"
    }

    fun endScheduledSample(methodReturned: Boolean): String {
        val stack = scheduleStack.get()
        if (stack.isEmpty()) {
            scheduleStack.remove()
            return "scheduleContext=missing methodReturned=$methodReturned"
        }
        val context = stack.removeLast()
        if (stack.isEmpty()) scheduleStack.remove()
        val state = context.state
        val afterTerminalAtReturn = if (state != null) synchronized(state) {
            context.afterTerminal || state.terminalReason != "active"
        } else context.afterTerminal
        if (state != null) synchronized(state) {
            if (methodReturned) {
                state.scheduleMethodReturns++
                if (afterTerminalAtReturn) state.scheduleReturnsAfterTerminal++
                Unit
            } else {
                state.scheduleMethodThrows++
            }
        }
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "afterTerminalAtEntry=${context.afterTerminal} afterTerminalAtReturn=$afterTerminalAtReturn scheduleMethodReturned=$methodReturned " +
            "scheduleMethodReturnCount=${state?.scheduleMethodReturns ?: "?"} " +
            "scheduleMethodThrowCount=${state?.scheduleMethodThrows ?: "?"}"
    }

    /**
     * The target method's first operation compares the captured Samsung ID against the
     * live mActivatedSmoothZoomTransitionId. A mismatch returns before Presenter invocation.
     */
    fun beginCallback(view: Any?, args: List<Any?>): String {
        val currentState = stateFor(view)
        val internalId = (args.getOrNull(0) as? Number)?.toLong()
        val historicalState = stateForSamsungId(view, internalId)
        val samples = args.getOrNull(1) as? List<*>
        val index = (args.getOrNull(2) as? Number)?.toInt()
        val point = index?.let { samples?.getOrNull(it) }?.let(::readSample) ?: SampleValue(null, null)
        val activeId = (readField(view, "mActivatedSmoothZoomTransitionId") as? Number)?.toLong()
        val idMatches = if (activeId != null && internalId != null) activeId == internalId else null
        val state = historicalState ?: currentState.takeIf { idMatches != false }
        val stateTransitionId = state?.let { synchronized(it) { it.samsungTransitionId } }
        val stateMatches = when {
            state == null || internalId == null -> null
            activeId != null && activeId != internalId -> false
            stateTransitionId != null -> stateTransitionId == internalId
            else -> null
        }
        val animationRunning = readField(view, "mIsTransitionAnimationRunning") as? Boolean
        val terminalBefore = state?.let { synchronized(it) { it.terminalReason != "active" } } ?: false
        val staleAtEntry = (idMatches == false) || (stateMatches == false) || terminalBefore
        val expectedZoom = point.ratio?.let { (it * 1000f).toInt() }
        val context = CallbackContext(
            state = state,
            index = index,
            expectedZoomLevel = expectedZoom,
            idMatches = idMatches,
            observerStateMatches = stateMatches,
            candidateObserverId = currentState?.observerId,
            animationRunning = animationRunning,
            afterTerminal = staleAtEntry
        )
        callbackStack.get().addLast(context)
        if (state != null) synchronized(state) {
            state.callbacksEntered++
            if (staleAtEntry) state.callbacksAfterTerminal++
        }
        val samsungGateAtEntry = when {
            idMatches == false -> "reject_transition_id"
            animationRunning == false -> "animation_not_running"
            idMatches == true && animationRunning == true -> "id_and_running_pass_smooth_gate_still_unknown"
            else -> "gate_state_unknown"
        }
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "currentObserverTransitionId=${currentState?.observerId ?: "none"} " +
            "internalTransitionId=$internalId stateSamsungTransitionId=${stateTransitionId ?: "?"} " +
            "activeTransitionId=${activeId ?: "?"} observerStateMatchesSamsungId=${stateMatches ?: "unknown"} " +
            "transitionIdMatches=$idMatches animationRunning=${animationRunning ?: "?"} " +
            "samsungGateAtEntry=$samsungGateAtEntry callbackAfterTerminal=$staleAtEntry " +
            "sampleIndex=$index expectedZoomLevel=${expectedZoom ?: "?"} sampleRatio=${fmt(point.ratio)} " +
            "delayToNextMs=${point.delayMs ?: "?"} listSize=${samples?.size ?: -1} thread=${threadLabel()}"
    }

    fun recordPresenterZoomRequest(value: Any?): String {
        val zoomLevel = (value as? Number)?.toInt()
        val stack = callbackStack.get()
        val context = stack.peekLast()
        if (context == null) {
            callbackStack.remove()
            return "curveCallbackCorrelation=none requestedZoomLevel=$zoomLevel"
        }
        context.presenterZoomLevel = zoomLevel
        if (context.state != null) synchronized(context.state) {
            context.state.presenterRequests++
            if (context.afterTerminal) context.state.presenterRequestsAfterTerminal++
        }
        return "observerTransitionId=${context.state?.observerId ?: "unmatched"} " +
            "candidateObserverTransitionId=${context.candidateObserverId ?: "none"} " +
            "observerStateMatchesSamsungId=${context.observerStateMatches ?: "unknown"} " +
            "callbackAfterTerminal=${context.afterTerminal} sampleIndex=${context.index} " +
            "expectedZoomLevel=${context.expectedZoomLevel ?: "?"} requestedZoomLevel=$zoomLevel " +
            "sampleMatches=${context.expectedZoomLevel == zoomLevel}"
    }

    fun endCallback(): String {
        val stack = callbackStack.get()
        if (stack.isEmpty()) {
            callbackStack.remove()
            return "callbackContext=missing"
        }
        val context = stack.removeLast()
        if (stack.isEmpty()) callbackStack.remove()
        val state = context.state
        if (state != null) synchronized(state) { state.callbacksReturned++ }
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "candidateObserverTransitionId=${context.candidateObserverId ?: "none"} " +
            "observerStateMatchesSamsungId=${context.observerStateMatches ?: "unknown"} " +
            "callbackAfterTerminal=${context.afterTerminal} sampleIndex=${context.index} " +
            "presenterRequestObserved=${context.presenterZoomLevel != null} " +
            "presenterZoomLevel=${context.presenterZoomLevel ?: "none"} " +
            "transitionIdMatches=${context.idMatches} animationRunning=${context.animationRunning} callbackReturned=true"
    }

    fun recordSimpleAnimation(view: Any?, args: List<Any?>): String {
        val state = stateFor(view)
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "simpleAnimationFrom=${args.getOrNull(0)} simpleAnimationTo=${args.getOrNull(1)} " +
            "reason=custom_smooth_path_not_selected"
    }

    fun recordDirectSet(view: Any?, args: List<Any?>): String {
        val state = stateFor(view)
        return "observerTransitionId=${state?.observerId ?: "unmatched"} " +
            "directZoomValue=${args.firstOrNull()} reason=no_zoom_curve_animation_path"
    }

    fun recordAnimationEnd(view: Any?): String = markTerminal(view, "animation_end")

    fun recordCancel(view: Any?): String = markTerminal(view, "cancel")

    fun recordClear(view: Any?): String {
        val state = stateFor(view) ?: return "observerTransitionId=unmatched viewCleared=true"
        synchronized(state) {
            if (state.terminalReason == "active") {
                state.cancelled = true
                state.terminalReason = "view_clear"
            }
        }
        val detail = stateSummary(state)
        return "$detail viewCleared=true pendingCallbackEstimate=${pendingEstimate(state)}"
    }

    fun handlerState(view: Any?, phase: String): String {
        val thread = readField(view, "mZoomCurveHandlerThread") as? Thread
        val handler = readField(view, "mZoomCurveHandler")
        val handlerLooperThread = runCatching {
            val looper = handler?.javaClass?.getMethod("getLooper")?.invoke(handler)
            looper?.javaClass?.getMethod("getThread")?.invoke(looper) as? Thread
        }.getOrNull()
        return "phase=$phase handlerThread=${thread?.name ?: "null"} " +
            "threadAlive=${thread?.isAlive ?: false} threadState=${thread?.state ?: "null"} " +
            "handler=${handler?.javaClass?.name ?: "null"} " +
            "handlerLooperThread=${handlerLooperThread?.name ?: "null"} " +
            "handlerLooperAlive=${handlerLooperThread?.isAlive ?: false}"
    }

    fun activeTransitionSummary(view: Any?): String {
        val state = stateFor(view) ?: return "observerTransitionId=unmatched"
        return stateSummary(state)
    }

    fun transitionHistorySummary(view: Any?): String {
        if (view == null) return "transitionHistory=unavailable"
        val history = synchronized(lock) { states[view]?.toList().orEmpty() }
        return "transitionHistorySize=${history.size} transitions=" +
            history.joinToString(prefix = "[", postfix = "]") { stateSummary(it) }
    }

    fun runtimeTransitionState(view: Any?, phase: String): String {
        val activeId = (readField(view, "mActivatedSmoothZoomTransitionId") as? Number)?.toLong()
        val running = readField(view, "mIsTransitionAnimationRunning") as? Boolean
        val observer = stateFor(view)
        return "phase=$phase activeSamsungTransitionId=${activeId ?: "?"} " +
            "animationRunning=${running ?: "?"} observer={${observer?.let(::stateSummary) ?: "unmatched"}} " +
            "thread=${threadLabel()}"
    }

    internal fun resetForTests() {
        synchronized(lock) { states.clear() }
        requestStack.remove()
        callbackStack.remove()
        scheduleStack.remove()
        sequence.set(0L)
    }

    private fun markTerminal(view: Any?, reason: String): String {
        val state = stateFor(view) ?: return "observerTransitionId=unmatched terminal=$reason"
        synchronized(state) {
            if (state.terminalReason == "active") {
                state.completed = reason == "animation_end"
                state.cancelled = reason != "animation_end"
                state.terminalReason = reason
            }
        }
        val actualTerminalReason = synchronized(state) { state.terminalReason }
        return "${stateSummary(state)} terminal=$actualTerminalReason terminalEvent=$reason"
    }

    private fun stateFor(view: Any?): TransitionState? = if (view == null) null else synchronized(lock) {
        states[view]?.peekLast()
    }

    private fun stateForSamsungId(view: Any?, samsungId: Long?): TransitionState? {
        if (view == null || samsungId == null) return null
        return synchronized(lock) {
            val history = states[view] ?: return@synchronized null
            history.descendingIterator().asSequence().firstOrNull { state ->
                synchronized(state) { state.samsungTransitionId == samsungId }
            }
        }
    }

    private fun pendingEstimate(state: TransitionState): Int = synchronized(state) {
        (state.scheduleMethodReturns - state.callbacksEntered).coerceAtLeast(0)
    }

    private fun stateSummary(state: TransitionState): String = synchronized(state) {
        val elapsedMs = ((System.nanoTime() - state.startedMonoNs).coerceAtLeast(0L)) / 1_000_000L
        "observerTransitionId=${state.observerId} fromZoom=${state.fromZoom} toZoom=${state.toZoom} " +
            "direction=${direction(state.fromZoom, state.toZoom)} nativeCurveSize=${state.curveSize} " +
            "nativeExpectedDurationMs=${state.expectedDurationMs} effectiveCurveSize=${state.effectiveCurveSize} " +
            "effectiveDurationMs=${state.effectiveDurationMs} customCurveApplied=${state.customCurveApplied} " +
            "readableSamples=${state.readableSamples} " +
            "smoothAvailable=${state.smoothAvailable ?: "unknown"} smoothStarted=${state.smoothStarted} " +
            "samsungTransitionId=${state.samsungTransitionId ?: "?"} " +
            "scheduleCallsEntered=${state.scheduledCallbacks} scheduleMethodReturns=${state.scheduleMethodReturns} " +
            "scheduleMethodThrows=${state.scheduleMethodThrows} scheduledDelaySumMs=${state.scheduledDelaySumMs} " +
            "callbacksEntered=${state.callbacksEntered} callbacksReturned=${state.callbacksReturned} " +
            "callbacksAfterTerminal=${state.callbacksAfterTerminal} presenterRequests=${state.presenterRequests} " +
            "presenterRequestsAfterTerminal=${state.presenterRequestsAfterTerminal} " +
            "scheduleAttemptsAfterTerminal=${state.scheduleAttemptsAfterTerminal} " +
            "scheduleReturnsAfterTerminal=${state.scheduleReturnsAfterTerminal} " +
            "completed=${state.completed} cancelled=${state.cancelled} superseded=${state.superseded} " +
            "pendingCallbackEstimate=${(state.scheduleMethodReturns - state.callbacksEntered).coerceAtLeast(0)} " +
            "elapsedMs=$elapsedMs terminalReason=${state.terminalReason}"
    }

    private data class SampleValue(val ratio: Float?, val delayMs: Int?)

    private data class SampleSummary(
        val count: Int,
        val readable: Int,
        val durationMs: Long,
        val firstRatio: Float?,
        val lastRatio: Float?,
        val firstDelayMs: Int?,
        val lastDelayMs: Int?
    )

    private fun sampleSummary(value: Any?): SampleSummary {
        val list = value as? List<*> ?: return SampleSummary(-1, 0, -1L, null, null, null, null)
        if (list.isEmpty()) return SampleSummary(0, 0, 0L, null, null, null, null)
        var readable = 0
        var totalDelay = 0L
        var first: Float? = null
        var last: Float? = null
        var firstDelay: Int? = null
        var lastDelay: Int? = null
        list.forEachIndexed { index, sample ->
            val point = readSample(sample)
            if (point.ratio != null && point.delayMs != null) {
                if (first == null) first = point.ratio
                last = point.ratio
                if (firstDelay == null) firstDelay = point.delayMs
                lastDelay = point.delayMs
                if (index < list.lastIndex) totalDelay += point.delayMs.toLong()
                readable++
            }
        }
        return SampleSummary(list.size, readable, totalDelay, first, last, firstDelay, lastDelay)
    }

    private fun formatSampleSummary(summary: SampleSummary): String =
        "curveSamples=${summary.count} readable=${summary.readable} sumDelayToNextMs=${summary.durationMs} " +
            "first=${fmt(summary.firstRatio)} firstDelayMs=${summary.firstDelayMs ?: "?"} " +
            "last=${fmt(summary.lastRatio)} lastDelayMs=${summary.lastDelayMs ?: "?"}"

    private fun readSample(sample: Any?): SampleValue {
        if (sample == null) return SampleValue(null, null)
        return runCatching {
            val ratio = sample.javaClass.getField("a").getFloat(sample)
            val delay = sample.javaClass.getField("b").getInt(sample)
            SampleValue(ratio, delay)
        }.getOrDefault(SampleValue(null, null))
    }

    private fun readField(receiver: Any?, name: String): Any? {
        if (receiver == null) return null
        var current: Class<*>? = receiver.javaClass
        while (current != null) {
            val currentClass = current
            val field: Field? = runCatching { currentClass.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    private fun direction(from: Int, to: Int): String = when {
        to > from -> "IN"
        to < from -> "OUT"
        else -> "HOLD"
    }

    private fun fmt(value: Float?): String = value?.let { String.format(Locale.US, "%.4f", it) } ?: "?"

    private fun identity(value: Any): String = "${value.javaClass.simpleName}@${Integer.toHexString(System.identityHashCode(value))}"

    private fun threadLabel(): String = "${Thread.currentThread().name}#${Integer.toHexString(System.identityHashCode(Thread.currentThread()))}"
}
