package dev.haris.smoothzoom.hook

import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionLatencyAnalyzerTest {
    @Test
    fun physicalCallbackIsReportedAsEntryExitWindow() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "1000", 1_000_000_000L)

        val event = TransitionLatencyAnalyzer.recordPhysicalTransition(
            transitionId = 7L,
            previousPhysicalId = "0",
            newPhysicalId = "2",
            callbackEntryMonoNs = 1_100_000_000L,
            callbackExitMonoNs = 1_120_000_000L,
            frameNumber = 42L,
            sensorTimestampNs = 9_000_000_000L
        ).joinToString("\n")

        assertTrue(event.contains("requestToDetectionWindowMs=[100.000,120.000]"))
        assertTrue(event.contains("captureResultFrameNumber=42"))
        assertTrue(event.contains("sensorTimestampNs=9000000000"))

        val summary = TransitionLatencyAnalyzer.finish("test_complete").joinToString("\n")
        assertTrue(summary.contains("requestToPhysicalCallbackWindowMs=[100.000,120.000]"))
        assertTrue(summary.contains("surfaceFlingerFullFrameTimeline=not_directly_traced"))
    }

    @Test
    fun physicalChangeWithoutAppRequestIsExplicitlyOrphaned() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.recordPhysicalTransition(
            transitionId = 1L,
            previousPhysicalId = "0",
            newPhysicalId = "52",
            callbackEntryMonoNs = 2_000_000_000L,
            callbackExitMonoNs = 2_010_000_000L,
            frameNumber = 5L,
            sensorTimestampNs = 8_000_000_000L
        )
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("origin=PHYSICAL_CHANGE_WITHOUT_REQUEST"))
        assertTrue(summary.contains("not-measurable:no-app-zoom-request"))
    }

    @Test
    fun hideMilestoneDefersSessionFinalizationAndIncludesZoomSampleSpan() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "500", 3_000_000_000L)
        TransitionLatencyAnalyzer.recordZoomSample("500", 3_010_000_000L)
        TransitionLatencyAnalyzer.recordZoomSample("1000", 3_110_000_000L)

        val output = TransitionLatencyAnalyzer.recordMilestone(
            "PREVIEW_ANIMATION_HIDE",
            3_500_000_000L,
            "test"
        ).joinToString("\n")
        assertTrue(output.contains("event=terminal_milestone"))
        assertTrue(output.contains("summary=deferred_until_idle_or_next_request"))
        assertTrue(output.contains("zoomSamples=") == false)
        assertTrue(TransitionLatencyAnalyzer.isTracking())
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("zoomSamples=2"))
        assertTrue(summary.contains("zoomSampleSpanMs=100.000"))
    }
    @Test
    fun uiVsyncGapIsMeasuredSeparatelyFromCameraFrameNumber() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "1000", 4_000_000_000L)
        val times = listOf(4_016_666_667L, 4_033_333_334L, 4_050_000_001L, 4_083_333_335L)
        times.forEachIndexed { index, time ->
            TransitionLatencyAnalyzer.recordUiFrame(
                frameTimeNs = time,
                callbackEntryMonoNs = time + 500_000L,
                choreographerFrameNumber = index,
                threadId = 1L,
                threadName = "main"
            )
        }
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("uiChoreographerFrames=4"))
        assertTrue(summary.contains("uiVsyncGapCandidates=1"))
        assertTrue(summary.contains("firstUiFrameAfterRequestMs=16.667"))
    }

    @Test
    fun lensSwitchRequestCanAnchorTransitionWhenPresenterRequestWasNotObserved() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("LENS_SWITCH_REQUEST", "3000", 5_000_000_000L)
        TransitionLatencyAnalyzer.recordPhysicalTransition(
            transitionId = 9L,
            previousPhysicalId = "0",
            newPhysicalId = "2",
            callbackEntryMonoNs = 5_100_000_000L,
            callbackExitMonoNs = 5_110_000_000L,
            frameNumber = 88L,
            sensorTimestampNs = 12_000_000_000L
        )
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("origin=LENS_SWITCH_REQUEST"))
        assertTrue(summary.contains("requestToPhysicalCallbackWindowMs=[100.000,110.000]"))
    }

    @Test
    fun orphanPhysicalTransitionDoesNotPretendToHaveRequestMarkers() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.recordPhysicalTransition(
            transitionId = 12L,
            previousPhysicalId = "2",
            newPhysicalId = "0",
            callbackEntryMonoNs = 6_000_000_000L,
            callbackExitMonoNs = 6_010_000_000L,
            frameNumber = 90L,
            sensorTimestampNs = 15_000_000_000L
        )
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("requestMarkerCount=0"))
        assertTrue(summary.contains("requestToPhysicalCallbackWindowMs=not-measurable:no-app-zoom-request"))
    }

    @Test
    fun nearbyPresenterAndLensSwitchMarkersShareOneSession() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("LENS_SWITCH_REQUEST", "3000", 7_000_000_000L)
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "1000", 7_100_000_000L)
        TransitionLatencyAnalyzer.recordPhysicalTransition(
            transitionId = 14L,
            previousPhysicalId = "0",
            newPhysicalId = "2",
            callbackEntryMonoNs = 7_200_000_000L,
            callbackExitMonoNs = 7_210_000_000L,
            frameNumber = 120L,
            sensorTimestampNs = 20_000_000_000L
        )
        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("origin=LENS_SWITCH_REQUEST"))
        assertTrue(summary.contains("requestMarkerCount=2"))
        assertTrue(summary.contains("requestedZoom=1000"))
        assertTrue(summary.contains("requestToPhysicalCallbackWindowMs=[200.000,210.000]"))
    }

    @Test
    fun idleUiSessionEmitsSummaryAndStopsTracking() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "1000", 8_000_000_000L)
        val output = TransitionLatencyAnalyzer.recordUiFrame(
            frameTimeNs = 10_100_000_000L,
            callbackEntryMonoNs = 10_100_500_000L,
            choreographerFrameNumber = 201,
            threadId = 1L,
            threadName = "main"
        ).joinToString("\n")
        assertTrue(output.contains("event=summary"))
        assertTrue(output.contains("endReason=IDLE_TIMEOUT"))
        assertTrue(!TransitionLatencyAnalyzer.isTracking())
    }


    @Test
    fun delayedSurfaceJankAfterAnimationHideIsCorrelatedToSameSession() {
        TransitionLatencyAnalyzer.finish("test_reset")
        TransitionLatencyAnalyzer.beginRequest("PRESENTER_ZOOM_REQUEST", "3000", 9_000_000_000L)
        TransitionLatencyAnalyzer.recordMilestone("PREVIEW_ANIMATION_HIDE", 9_300_000_000L, "test")

        val event = TransitionLatencyAnalyzer.recordSurfaceJank(
            SurfaceJankSample(
                vsyncId = 77L,
                jankType = 2L,
                actualAppFrameTimeNs = 9_301_000_000L,
                scheduledAppFrameTimeNs = 9_300_000_000L,
                desiredPresentTimeNs = 9_316_000_000L,
                presentTimeNs = 9_350_000_000L
            ),
            callbackMonoNs = 9_360_000_000L
        ).single()

        assertTrue(event.contains("sessionId=") && event.contains("sampleIndex=1"))
        assertTrue(event.contains("presentation=measured"))
        assertTrue(event.contains("presentMinusDesiredMs=34.000"))
        assertTrue(TransitionLatencyAnalyzer.isTracking())

        val summary = TransitionLatencyAnalyzer.finish("test_complete").single()
        assertTrue(summary.contains("surfaceJankSamples=1"))
        assertTrue(summary.contains("surfaceJankNonZeroTypeSamples=1"))
        assertTrue(summary.contains("surfacePresentationSamples=1"))
        assertTrue(summary.contains("maxSurfacePresentationLatenessMs=34.000"))
    }

    @Test
    fun surfaceJankMissingOrUnsetPresentationTimesAreNotMeasured() {
        assertTrue(SurfaceJankSample(1L, 0L, null, null, null, null).presentationStatus == "not_exposed")
        assertTrue(SurfaceJankSample(2L, 0L, null, null, 0L, 0L).presentationStatus == "unset")
        assertTrue(SurfaceJankSample(3L, 0L, null, null, 10L, -1L).presentationStatus == "unknown")
        assertTrue(SurfaceJankSample(4L, 0L, null, null, 10L, 20L).presentationDeltaNs == 10L)
        assertTrue(SurfaceJankSample(5L, 0L, null, null, -5L, 20L).presentationStatus == "invalid")
    }

}
