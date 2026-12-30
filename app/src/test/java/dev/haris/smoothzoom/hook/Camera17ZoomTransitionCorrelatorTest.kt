package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Camera17ZoomTransitionCorrelatorTest {
    private fun frame(
        number: Long,
        timeNs: Long,
        requestZoom: String = "1.0000",
        resultZoom: String = requestZoom,
        requestCrop: String = "[0,0][4000,3000]",
        resultCrop: String = requestCrop
    ) = Camera17ZoomTransitionCorrelator.FrameEvidence(
        frameNumber = number,
        callbackMonotonicNs = timeNs,
        sensorTimestampNs = timeNs,
        captureStartedTimestampNs = timeNs,
        captureStartedObservedMonotonicNs = timeNs - 100_000L,
        startToResultCallbackUs = 100L,
        startToResultSensorDeltaNs = 0L,
        requestZoom = requestZoom,
        resultZoom = resultZoom,
        requestCrop = requestCrop,
        resultCrop = resultCrop,
        resultCameraId = "20",
        activePhysicalId = null,
        activePhysicalIdSupported = false,
        activePhysicalIdPresentInResult = false,
        physicalCameraIds = "21,22,23",
        physicalResultMetadataIds = "none",
        resultFocalLengthMm = "4.25",
        resultSensorFrameDurationNs = 33_333_333L,
        sensorTimestampSource = "REALTIME"
    )

    @Test
    fun retainsPreFramesAndCorrelatesPostFramesWithMetadataPlateau() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.recordFrame(frame(2, 1_033_000_000L))
        val transitionId = correlator.armZoomTarget("3.0000", 77L, 1_040_000_000L)
        correlator.noteMakerZoomRatioStaged("3.0000", 78L)
        correlator.recordFrame(frame(3, 1_066_000_000L, requestZoom = "3.0000", resultZoom = "3.0000", requestCrop = "[500,300][3500,2700]", resultCrop = "[500,300][3500,2700]"))
        correlator.recordFrame(frame(4, 1_099_000_000L, requestZoom = "3.0000", resultZoom = "3.0000", requestCrop = "[500,300][3500,2700]", resultCrop = "[500,300][3500,2700]"))
        correlator.recordFrame(frame(5, 1_132_000_000L, requestZoom = "3.0000", resultZoom = "3.0000", requestCrop = "[500,300][3500,2700]", resultCrop = "[500,300][3500,2700]"))

        val armed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Armed>().single()
        assertEquals(transitionId, armed.transitionId)
        assertEquals(2, armed.preFrames.size)
        val staged = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.MakerZoomRatioStaged>().single()
        assertEquals(transitionId, staged.temporallyMatchedTransitionId)
        val posts = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.PostFrame>()
        assertEquals(3, posts.size)
        assertEquals("3.0000", posts.last().stagedMakerZoomRatio)
        assertEquals(3, posts.last().consecutiveSignatureFrames)
        assertNotNull(posts.last().metadataStableSinceUs)
        assertNotNull(posts.last().metadataStableConfirmedAtUs)
    }

    @Test
    fun unchangedMetadataIsNotReportedAsSettled() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 3, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.armZoomTarget("3.0000", 10L, 1_010_000_000L)
        correlator.recordFrame(frame(2, 1_043_000_000L))
        correlator.recordFrame(frame(3, 1_076_000_000L))
        correlator.recordFrame(frame(4, 1_109_000_000L))
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals("no_observed_metadata_change", closed.status)
        assertNull(closed.metadataStableSinceUs)
    }

    @Test
    fun transitionWithNoPreMetadataIsReportedAsInsufficient() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 2, stableFrameThreshold = 2, onEvent = { events += it })
        correlator.armZoomTarget("1.0000", 11L, 1_000_000_000L)
        correlator.recordFrame(frame(1, 1_033_000_000L))
        correlator.recordFrame(frame(2, 1_066_000_000L))
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals("insufficient_pre_transition_metadata", closed.status)
    }

    @Test
    fun newerMarkerSupersedesOlderWindowInsteadOfSharingFutureFrames() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.armZoomTarget("1.0", 1L, 1_010_000_000L)
        correlator.armZoomTarget("3.0", 2L, 1_020_000_000L)
        val superseded = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals(1L, superseded.zoomEventId)
        assertEquals("superseded_by_new_zoom_marker", superseded.reason)
        assertEquals("superseded_unmeasured", superseded.status)
        correlator.recordFrame(frame(2, 1_033_000_000L, resultZoom = "3.0"))
        val posts = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.PostFrame>()
        assertEquals(1, posts.size)
        assertEquals(2L, posts.single().zoomEventId)
    }

    @Test
    fun duplicateFrameIdentityIsConsumedOnlyOnce() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 2, stableFrameThreshold = 2, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.armZoomTarget("3.0", 1L, 1_010_000_000L)
        val sample = frame(2, 1_033_000_000L, resultZoom = "3.0")
        correlator.recordFrame(sample)
        correlator.recordFrame(sample.copy(callbackMonotonicNs = sample.callbackMonotonicNs + 1_000L))
        correlator.recordFrame(frame(3, 1_066_000_000L, resultZoom = "3.0"))
        val posts = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.PostFrame>()
        assertEquals(2, posts.size)
        assertEquals(1, events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.DuplicateFrame>().size)
    }

    @Test
    fun postWindowClosesAfterConfiguredFrameLimit() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 2, stableFrameThreshold = 2, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.armZoomTarget("3.0", 1L, 1_001_000_000L)
        correlator.recordFrame(frame(2, 1_033_000_000L, requestZoom = "3.0", resultZoom = "3.0"))
        assertEquals(1, correlator.pendingCount())
        correlator.recordFrame(frame(3, 1_066_000_000L, requestZoom = "3.0", resultZoom = "3.0"))
        assertEquals(0, correlator.pendingCount())
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals(2, closed.postFrameCount)
    }
    @Test
    fun requestEchoAloneDoesNotCountAsOutputMetadataTransition() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 3, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L, requestZoom = "1.0", resultZoom = "1.0"))
        correlator.armZoomTarget("3.0", 20L, 1_010_000_000L)
        repeat(3) { index ->
            correlator.recordFrame(
                frame(
                    number = index + 2L,
                    timeNs = 1_043_000_000L + index * 33_000_000L,
                    requestZoom = "3.0",
                    resultZoom = "1.0"
                )
            )
        }
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals("no_observed_metadata_change", closed.status)
        assertNull(closed.metadataStableSinceUs)
    }

    @Test
    fun inFlightResultEnteredBeforeMarkerIsNotCountedAsPostTransition() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 2, stableFrameThreshold = 2, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L))
        correlator.armZoomTarget("3.0", 21L, 1_010_000_000L)
        // The result callback entered before the marker, but finishes/gets recorded after it.
        correlator.recordFrame(frame(2, 1_005_000_000L, resultZoom = "4.0"))
        assertEquals(1, correlator.pendingCount())
        assertTrue(events.none { it is Camera17ZoomTransitionCorrelator.Event.PostFrame && it.frame.frameNumber == 2L })
        correlator.recordFrame(frame(3, 1_033_000_000L, resultZoom = "3.0"))
        correlator.recordFrame(frame(4, 1_066_000_000L, resultZoom = "3.0"))
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals(2, closed.postFrameCount)
    }

    @Test
    fun resultCallbackAfterMarkerIsExcludedWhenCaptureStartedCallbackWasObservedBeforeMarker() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(
            postFrameLimit = 2,
            stableFrameThreshold = 2,
            onEvent = { events += it }
        )
        correlator.recordFrame(frame(10, 1_000_000_000L))
        correlator.armZoomTarget("3.0", 50L, 1_010_000_000L)
        val inFlight = frame(11, 1_020_000_000L, resultZoom = "3.0").copy(
            captureStartedObservedMonotonicNs = 1_005_000_000L,
            callbackMonotonicNs = 1_020_000_000L
        )
        correlator.recordFrame(inFlight)
        assertEquals(1, correlator.pendingCount())
        assertTrue(events.none {
            it is Camera17ZoomTransitionCorrelator.Event.PostFrame && it.frame.frameNumber == 11L
        })
    }

    @Test
    fun stagedMakerRatioAssociatesWithOnlyActiveTransitionAfterSupersession() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(onEvent = { events += it })
        correlator.armZoomTarget("1.0", 30L, 100L)
        correlator.armZoomTarget("3.0", 31L, 200L)
        correlator.noteMakerZoomRatioStaged("3.0000", 32L)
        val stage = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.MakerZoomRatioStaged>().single()
        assertEquals(2L, stage.temporallyMatchedTransitionId)
        assertEquals(1, stage.pendingTransitionCount)
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals("superseded_unmeasured", closed.status)
    }

    @Test
    fun frameNumberGapResetsOutputMetadataPlateauRun() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(postFrameLimit = 3, onEvent = { events += it })
        correlator.recordFrame(frame(1, 1_000_000_000L, resultZoom = "1.0"))
        correlator.armZoomTarget("3.0", 40L, 1_010_000_000L)
        correlator.recordFrame(frame(2, 1_043_000_000L, resultZoom = "3.0"))
        correlator.recordFrame(frame(4, 1_076_000_000L, resultZoom = "3.0"))
        correlator.recordFrame(frame(5, 1_109_000_000L, resultZoom = "3.0"))
        val posts = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.PostFrame>()
        assertEquals(false, posts[1].frameNumberConsecutiveWithPrevious)
        assertEquals(2, posts.last().consecutiveSignatureFrames)
        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>().single()
        assertEquals("metadata_changed_without_plateau", closed.status)
        assertNull(closed.metadataStableSinceUs)
    }


    @Test
    fun maxZoomLensHandoffThenZoomOutKeepsOnlyNewestTransitionWindow() {
        val events = mutableListOf<Camera17ZoomTransitionCorrelator.Event>()
        val correlator = Camera17ZoomTransitionCorrelator(onEvent = { events += it })
        correlator.recordFrame(frame(100, 5_000_000_000L, resultZoom = "30.0", resultCrop = "[900,650][3100,2350]"))

        // Synthetic observer event order for the critical user regression scenario:
        // max zoom -> lens-handoff-associated marker -> zoom-out to 0.5x.
        // This verifies only correlator supersession, not that a physical lens switch occurred.
        correlator.armZoomTarget("30.0", 700L, 5_010_000_000L)
        correlator.armZoomTarget("12.0", 701L, 5_020_000_000L)
        correlator.armZoomTarget("0.5", 702L, 5_030_000_000L)
        correlator.recordFrame(frame(101, 5_043_000_000L, requestZoom = "0.5", resultZoom = "0.5", requestCrop = "[0,0][4000,3000]", resultCrop = "[0,0][4000,3000]"))

        val closed = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.Closed>()
        assertEquals(2, closed.size)
        assertEquals("superseded_by_new_zoom_marker", closed[0].reason)
        assertEquals("superseded_by_new_zoom_marker", closed[1].reason)
        val posts = events.filterIsInstance<Camera17ZoomTransitionCorrelator.Event.PostFrame>()
        assertEquals(1, posts.size)
        assertEquals(702L, posts.single().zoomEventId)
        assertEquals("0.5", posts.single().jumpTargetRatio)
    }

}
