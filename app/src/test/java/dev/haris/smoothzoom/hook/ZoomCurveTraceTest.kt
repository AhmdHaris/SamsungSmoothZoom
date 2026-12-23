package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ZoomCurveTraceTest {
    private class FakeZoomView {
        @JvmField var mActivatedSmoothZoomTransitionId: Int = 7
        @JvmField var mIsTransitionAnimationRunning: Boolean = true
        @JvmField var mCurrentZoomCategory: FakeCategory = FakeCategory.NORMAL
    }

    private enum class FakeCategory { NORMAL }

    private class FakeSample(@JvmField val a: Float, @JvmField val b: Int)

    @Before
    fun resetTrace() {
        ZoomCurveTrace.resetForTests()
    }

    @Test
    fun correlatesNativeCurveLookupScheduleCallbackAndPresenterRequest() {
        val view = FakeZoomView()
        val samples = arrayListOf(
            FakeSample(1.0f, 10),
            FakeSample(1.5f, 20),
            FakeSample(2.0f, 0)
        )

        val begin = ZoomCurveTrace.beginTransition(view, 1000, 2000)
        assertTrue(begin.contains("direction=IN"))

        val lookup = ZoomCurveTrace.recordCurveLookup(1000, 2000, samples)
        assertTrue(lookup.contains("lookupMatches=true"))
        assertTrue(lookup.contains("curveSamples=3"))
        assertTrue(lookup.contains("sumDelayToNextMs=30"))
        val requestExit = ZoomCurveTrace.endSynchronousRequest()
        assertTrue(requestExit.contains("curveLookup=true"))

        val decision = ZoomCurveTrace.recordSmoothDecision(view, true, samples)
        assertTrue(decision.contains("smoothAvailable=true"))

        val start = ZoomCurveTrace.recordSmoothStart(view, samples)
        assertTrue(start.contains("smoothStarted") || start.contains("activatedTransitionId=7"))

        val scheduled = ZoomCurveTrace.recordScheduledSample(
            view,
            listOf(7L, samples, samples[0], 1)
        )
        assertTrue(scheduled.contains("nextIndex=1"))
        assertTrue(scheduled.contains("delayToNextMs=10"))
        assertTrue(scheduled.contains("scheduleCallEnteredCount=1"))
        val scheduleExit = ZoomCurveTrace.endScheduledSample(methodReturned = true)
        assertTrue(scheduleExit.contains("scheduleMethodReturnCount=1"))

        val callback = ZoomCurveTrace.beginCallback(view, listOf(7L, samples, 1))
        assertTrue(callback.contains("transitionIdMatches=true"))
        assertTrue(callback.contains("expectedZoomLevel=1500"))

        val presenter = ZoomCurveTrace.recordPresenterZoomRequest(1500)
        assertTrue(presenter.contains("sampleMatches=true"))

        val callbackEnd = ZoomCurveTrace.endCallback()
        assertTrue(callbackEnd.contains("presenterRequestObserved=true"))
        assertTrue(callbackEnd.contains("presenterZoomLevel=1500"))

        val terminal = ZoomCurveTrace.recordAnimationEnd(view)
        assertTrue(terminal.contains("scheduleCallsEntered=1"))
        assertTrue(terminal.contains("scheduleMethodReturns=1"))
        assertTrue(terminal.contains("callbacksReturned=1"))
        assertTrue(terminal.contains("presenterRequests=1"))
        assertTrue(terminal.contains("terminal=animation_end"))
        assertEquals("requestContext=missing", ZoomCurveTrace.endSynchronousRequest())
    }

    @Test
    fun marksDecreasingTransitionAsZoomOutAndRecordsCancellation() {
        val view = FakeZoomView()
        val begin = ZoomCurveTrace.beginTransition(view, 3000, 1000)
        assertTrue(begin.contains("direction=OUT"))
        ZoomCurveTrace.endSynchronousRequest()

        val terminal = ZoomCurveTrace.recordCancel(view)
        assertTrue(terminal.contains("terminal=cancel"))
        assertTrue(terminal.contains("terminalReason=cancel"))
    }


    @Test
    fun staleCallbackIsAttributedToSupersededTransitionAndRejectedBySamsungIdGate() {
        val view = FakeZoomView()
        val oldSamples = arrayListOf(FakeSample(1.0f, 10), FakeSample(1.5f, 0))
        val newSamples = arrayListOf(FakeSample(1.5f, 10), FakeSample(2.0f, 0))

        ZoomCurveTrace.beginTransition(view, 1000, 1500)
        ZoomCurveTrace.recordCurveLookup(1000, 1500, oldSamples)
        ZoomCurveTrace.endSynchronousRequest()
        ZoomCurveTrace.recordSmoothStart(view, oldSamples)

        val newBegin = ZoomCurveTrace.beginTransition(view, 1500, 2000)
        assertTrue(newBegin.contains("supersededPrevious=observerTransitionId=1:superseded"))
        view.mActivatedSmoothZoomTransitionId = 8
        ZoomCurveTrace.recordSmoothStart(view, newSamples)

        val callback = ZoomCurveTrace.beginCallback(view, listOf(7L, oldSamples, 1))
        assertTrue(callback.contains("observerTransitionId=1"))
        assertTrue(callback.contains("currentObserverTransitionId=2"))
        assertTrue(callback.contains("transitionIdMatches=false"))
        assertTrue(callback.contains("samsungGateAtEntry=reject_transition_id"))
        assertTrue(callback.contains("callbackAfterTerminal=true"))

        val callbackEnd = ZoomCurveTrace.endCallback()
        assertTrue(callbackEnd.contains("observerTransitionId=1"))
        assertTrue(callbackEnd.contains("presenterRequestObserved=false"))

        val current = ZoomCurveTrace.activeTransitionSummary(view)
        assertTrue(current.contains("observerTransitionId=2"))
        assertTrue(current.contains("toZoom=2000"))
        assertTrue(current.contains("callbacksEntered=0"))
        assertTrue(current.contains("presenterRequests=0"))

        val history = ZoomCurveTrace.transitionHistorySummary(view)
        assertTrue(history.contains("observerTransitionId=1"))
        assertTrue(history.contains("superseded=true"))
        assertTrue(history.contains("callbacksAfterTerminal=1"))
    }

    @Test
    fun lateScheduleIsAttributedToOldTransitionAndCountedAfterTerminal() {
        val view = FakeZoomView()
        val oldSamples = arrayListOf(FakeSample(1.0f, 10), FakeSample(1.5f, 0))
        val newSamples = arrayListOf(FakeSample(1.5f, 10), FakeSample(2.0f, 0))

        ZoomCurveTrace.beginTransition(view, 1000, 1500)
        ZoomCurveTrace.recordCurveLookup(1000, 1500, oldSamples)
        ZoomCurveTrace.endSynchronousRequest()
        ZoomCurveTrace.recordSmoothStart(view, oldSamples)

        ZoomCurveTrace.beginTransition(view, 1500, 2000)
        view.mActivatedSmoothZoomTransitionId = 8
        ZoomCurveTrace.recordSmoothStart(view, newSamples)

        val lateSchedule = ZoomCurveTrace.recordScheduledSample(
            view,
            listOf(7L, oldSamples, oldSamples[0], 1)
        )
        assertTrue(lateSchedule.contains("observerTransitionId=1"))
        assertTrue(lateSchedule.contains("currentObserverTransitionId=2"))
        assertTrue(lateSchedule.contains("observerStateMatchesSamsungId=false"))
        assertTrue(lateSchedule.contains("afterTerminal=true"))
        val scheduleExit = ZoomCurveTrace.endScheduledSample(methodReturned = true)
        assertTrue(scheduleExit.contains("observerTransitionId=1"))
        assertTrue(scheduleExit.contains("afterTerminalAtEntry=true"))
        assertTrue(scheduleExit.contains("afterTerminalAtReturn=true"))

        val history = ZoomCurveTrace.transitionHistorySummary(view)
        assertTrue(history.contains("scheduleAttemptsAfterTerminal=1"))
        assertTrue(history.contains("scheduleReturnsAfterTerminal=1"))
        assertTrue(ZoomCurveTrace.activeTransitionSummary(view).contains("observerTransitionId=2"))
    }

    @Test
    fun scheduleThrowIsNotCountedAsPendingCallback() {
        val view = FakeZoomView()
        val samples = arrayListOf(FakeSample(1.0f, 12), FakeSample(2.0f, 0))
        ZoomCurveTrace.beginTransition(view, 1000, 2000)
        ZoomCurveTrace.recordCurveLookup(1000, 2000, samples)
        ZoomCurveTrace.endSynchronousRequest()

        val entered = ZoomCurveTrace.recordScheduledSample(view, listOf(7L, samples, samples[0], 1))
        assertTrue(entered.contains("scheduleCallEnteredCount=1"))
        val failed = ZoomCurveTrace.endScheduledSample(methodReturned = false)
        assertTrue(failed.contains("scheduleMethodThrowCount=1"))

        val cleared = ZoomCurveTrace.recordClear(view)
        assertTrue(cleared.contains("scheduleMethodThrows=1"))
        assertTrue(cleared.contains("pendingCallbackEstimate=0"))
        assertTrue(cleared.contains("terminalReason=view_clear"))
    }


    @Test
    fun scheduleReturningAfterCancellationIsCountedAtReturnTime() {
        val view = FakeZoomView()
        val samples = arrayListOf(FakeSample(1.0f, 16), FakeSample(2.0f, 0))
        ZoomCurveTrace.beginTransition(view, 1000, 2000)
        ZoomCurveTrace.recordCurveLookup(1000, 2000, samples)
        ZoomCurveTrace.endSynchronousRequest()
        ZoomCurveTrace.recordSmoothStart(view, samples)

        val scheduleEntry = ZoomCurveTrace.recordScheduledSample(view, listOf(7L, samples, samples[0], 1))
        assertTrue(scheduleEntry.contains("afterTerminal=false"))

        ZoomCurveTrace.recordCancel(view)
        val scheduleReturn = ZoomCurveTrace.endScheduledSample(methodReturned = true)
        assertTrue(scheduleReturn.contains("afterTerminalAtEntry=false"))
        assertTrue(scheduleReturn.contains("afterTerminalAtReturn=true"))

        val history = ZoomCurveTrace.transitionHistorySummary(view)
        assertTrue(history.contains("scheduleAttemptsAfterTerminal=0"))
        assertTrue(history.contains("scheduleReturnsAfterTerminal=1"))
    }

    @Test
    fun oldTransitionOutsideBoundedHistoryDoesNotAttachToCurrentTransition() {
        val view = FakeZoomView()
        val samples = arrayListOf(FakeSample(1.0f, 10), FakeSample(2.0f, 0))
        var firstId = -1L

        repeat(9) { index ->
            view.mActivatedSmoothZoomTransitionId = 100 + index
            ZoomCurveTrace.beginTransition(view, 1000 + index, 2000 + index)
            if (index == 0) firstId = view.mActivatedSmoothZoomTransitionId.toLong()
            ZoomCurveTrace.recordCurveLookup(1000 + index, 2000 + index, samples)
            ZoomCurveTrace.endSynchronousRequest()
            ZoomCurveTrace.recordSmoothStart(view, samples)
            ZoomCurveTrace.recordAnimationEnd(view)
        }

        val stale = ZoomCurveTrace.beginCallback(view, listOf(firstId, samples, 1))
        assertTrue(stale.contains("observerTransitionId=unmatched"))
        assertTrue(stale.contains("currentObserverTransitionId=9"))
        assertTrue(stale.contains("transitionIdMatches=false"))
        assertTrue(stale.contains("callbackAfterTerminal=true"))
        ZoomCurveTrace.endCallback()

        val current = ZoomCurveTrace.activeTransitionSummary(view)
        assertTrue(current.contains("observerTransitionId=9"))
        assertTrue(current.contains("callbacksEntered=0"))
        val history = ZoomCurveTrace.transitionHistorySummary(view)
        assertTrue(history.contains("transitionHistorySize=8"))
        assertTrue(!history.contains("observerTransitionId=1 "))
    }

    @Test
    fun recordsNativeAndEffectiveCurveSchedulesSeparately() {
        val view = FakeZoomView()
        val nativeSamples = arrayListOf(FakeSample(1.0f, 16), FakeSample(2.0f, 0))
        val customSamples = ArrayList<FakeSample>().apply {
            repeat(41) { index -> add(FakeSample(1.0f + index / 40f, if (index == 40) 0 else 16)) }
        }
        ZoomCurveTrace.beginTransition(view, 1000, 2000)
        ZoomCurveTrace.recordCurveLookup(1000, 2000, nativeSamples)
        val effective = ZoomCurveTrace.recordEffectiveCurve(customSamples, customApplied = true)
        assertTrue(effective.contains("customApplied=true"))
        assertTrue(effective.contains("effectiveCurveSize=41"))
        ZoomCurveTrace.endSynchronousRequest()
        ZoomCurveTrace.recordSmoothStart(view, customSamples)
        val history = ZoomCurveTrace.transitionHistorySummary(view)
        assertTrue(history.contains("nativeCurveSize=2"))
        assertTrue(history.contains("effectiveCurveSize=41"))
        assertTrue(history.contains("customCurveApplied=true"))
    }

    @Test
    fun unmatchedPresenterRequestDoesNotRetainCallbackThreadLocal() {
        val result = ZoomCurveTrace.recordPresenterZoomRequest(2100)
        assertTrue(result.contains("curveCallbackCorrelation=none"))
        assertTrue(result.contains("requestedZoomLevel=2100"))
    }
}
