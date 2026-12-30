package dev.haris.smoothzoom.lens

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class LensSwitchCoreTest {
    private fun candidate(id: String, focal: Double, maxZoom: Double = 8.0) = PhysicalLensCandidate(
        physicalCameraId = id,
        logicalCameraId = "logical-A",
        facing = LensFacing.BACK,
        geometry = SensorGeometry(
            physicalWidthMm = 7.2,
            pixelArrayWidthPx = 4000,
            pixelArrayHeightPx = 3000,
            activeArray = RectI(0, 0, 4000, 3000)
        ),
        focalLengthsMm = listOf(focal),
        maxDigitalZoom = maxZoom
    )

    private fun topology(vararg values: PhysicalLensCandidate) = LensDiscovery.buildTopology(
        logicalCameraId = "logical-A",
        advertisedPhysicalCameraIds = values.map { it.physicalCameraId }.toSet(),
        observedCandidates = values.toList(),
        activePhysicalIdResultKeyAdvertised = false
    )

    @Test fun `horizontal FOV uses pinhole geometry`() {
        val fov = LensSwitchMath.horizontalFovRad(36.0, 50.0)
        assertEquals(Math.toRadians(39.59775), fov, 1e-5)
    }

    @Test fun `active array width is scaled against full pixel array`() {
        val geometry = SensorGeometry(
            physicalWidthMm = 7.2,
            pixelArrayWidthPx = 4000,
            pixelArrayHeightPx = 3000,
            activeArray = RectI(100, 50, 3900, 2950)
        )
        val actual = LensSwitchMath.horizontalFovRad(geometry, 5.4)
        val expected = LensSwitchMath.horizontalFovRad(7.2 * 3800.0 / 4000.0, 5.4)
        assertEquals(expected, actual, 1e-12)
    }

    @Test fun `Camera2 active physical crop uses local array origin not full-array origin`() {
        val geometry = SensorGeometry(
            physicalWidthMm = 8.0,
            pixelArrayWidthPx = 4000,
            pixelArrayHeightPx = 3000,
            activeArray = RectI(100, 100, 3900, 2900),
            preCorrectionActiveArray = RectI(50, 20, 3950, 2980)
        )
        val crop = RectI(250, 100, 3250, 2500)
        val active = LensSwitchMath.horizontalFovRad(
            geometry, 5.0, crop, CropCoordinateDomain.ACTIVE_ARRAY
        )
        val pre = LensSwitchMath.horizontalFovRad(
            geometry, 5.0, crop, CropCoordinateDomain.PRE_CORRECTION_ACTIVE_ARRAY
        )
        assertEquals(active, pre, 1e-12)
        val expected = LensSwitchMath.horizontalFovRad(8.0 * 3000.0 / 4000.0, 5.0)
        assertEquals(expected, active, 1e-12)
        try {
            LensSwitchMath.horizontalFovRad(
                geometry, 5.0, RectI(0, 0, 3801, 2800), CropCoordinateDomain.ACTIVE_ARRAY
            )
            fail("Crop wider than local active array must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test fun `optical roles are relative and do not use numeric ID order`() {
        val topo = topology(candidate("camera-z", 2.0), candidate("camera-a", 5.0), candidate("camera-m", 8.0))
        val assigned = LensDiscovery.classify(topo)
        assertEquals("camera-z", assigned.first { it.role == LensRole.WIDEST_IN_GROUP }.mode.physicalCameraId)
        assertEquals("camera-m", assigned.first { it.role == LensRole.NARROWEST_IN_GROUP }.mode.physicalCameraId)
        assertEquals(3, assigned.size)
    }

    @Test fun `focal fallback resolves only one physical ID`() {
        val topo = topology(candidate("wide", 2.0), candidate("standard", 5.0), candidate("tele", 8.0))
        val resolution = LensObservationResolver(topo).resolve(
            LensFrameObservation(12, null, false, 5.0)
        )
        assertEquals("standard", resolution.physicalCameraId)
        assertEquals(LensEvidenceSource.UNIQUE_FOCAL_LENGTH_MATCH, resolution.source)
        assertTrue(resolution.confidence >= 0.65)
    }

    @Test fun `active physical ID is authoritative over focal estimate`() {
        val topo = topology(candidate("wide", 2.0), candidate("standard", 5.0))
        val resolution = LensObservationResolver(topo).resolve(
            LensFrameObservation(2, "wide", true, 5.0)
        )
        assertEquals("wide", resolution.physicalCameraId)
        assertEquals(LensEvidenceSource.ACTIVE_PHYSICAL_ID, resolution.source)
        assertEquals(1.0, resolution.confidence, 0.0)
    }

    @Test fun `explicit but undiscovered active ID fails closed`() {
        val topo = topology(candidate("wide", 2.0), candidate("standard", 5.0))
        val resolution = LensObservationResolver(topo).resolve(
            LensFrameObservation(2, "unknown-id", true, 5.0)
        )
        assertFalse(resolution.isResolved)
        assertEquals("active_physical_id_not_in_discovered_topology", resolution.reason)
    }

    @Test fun `duplicate focal lengths across physical IDs are ambiguous`() {
        val topo = topology(candidate("sensor-A", 5.0), candidate("sensor-B", 5.04))
        val resolution = LensObservationResolver(topo).resolve(
            LensFrameObservation(3, null, false, 5.02)
        )
        assertFalse(resolution.isResolved)
        assertEquals(setOf("sensor-A", "sensor-B"), resolution.ambiguousCandidateIds)
    }

    @Test fun `missing observation never guesses active lens`() {
        val topo = topology(candidate("wide", 2.0), candidate("standard", 5.0))
        val resolution = LensObservationResolver(topo).resolve(LensFrameObservation(7, null, false, null))
        assertFalse(resolution.isResolved)
        assertEquals(0.0, resolution.confidence, 0.0)
    }

    @Test fun `frame analyzer applies API35 crop using resolved physical geometry`() {
        val physical = PhysicalLensCandidate(
            physicalCameraId = "opaque-physical-id",
            logicalCameraId = "logical-A",
            facing = LensFacing.BACK,
            geometry = SensorGeometry(
                physicalWidthMm = 8.0,
                pixelArrayWidthPx = 4000,
                pixelArrayHeightPx = 3000,
                activeArray = RectI(100, 100, 3900, 2900),
                preCorrectionActiveArray = RectI(50, 20, 3950, 2980)
            ),
            focalLengthsMm = listOf(5.0),
            maxDigitalZoom = 6.0
        )
        val topo = topology(physical)
        val analyzer = LensFrameAnalyzer(topo)
        val analyzed = analyzer.analyze(
            LensFrameObservation(
                frameNumber = 44,
                activePhysicalCameraId = "opaque-physical-id",
                activePhysicalIdKeyAdvertised = true,
                resultFocalLengthMm = 5.0,
                activePhysicalSensorCrop = RectI(0, 0, 3000, 2400),
                activePhysicalCropDomain = CropCoordinateDomain.ACTIVE_ARRAY
            )
        )
        assertTrue(analyzed.hasUsableFov)
        assertTrue(analyzed.cropApplied)
        assertEquals(44L, analyzed.frameNumber)
        assertEquals(
            LensSwitchMath.horizontalFovRad(6.0, 5.0),
            analyzed.horizontalFovRad!!,
            1e-12
        )
    }

    @Test fun `frame analyzer refuses crop when coordinate domain is unknown`() {
        val topo = topology(candidate("wide", 2.0))
        val analyzed = LensFrameAnalyzer(topo).analyze(
            LensFrameObservation(45, "wide", true, 2.0, RectI(0, 0, 2000, 1500), null)
        )
        assertFalse(analyzed.hasUsableFov)
        assertEquals("active_physical_crop_present_but_coordinate_domain_unknown", analyzed.reason)
    }

    @Test fun `quintic smoothstep has exact endpoints and C2 rest conditions`() {
        val curve = QuinticHermite.smoothStep(-1.2, 0.8, 500)
        val start = curve.evaluate(0.0)
        val middle = curve.evaluate(0.5)
        val end = curve.evaluate(1.0)
        assertEquals(-1.2, start.value, 1e-12)
        assertEquals(0.8, end.value, 1e-12)
        assertEquals(0.0, start.velocityPerSecond, 1e-10)
        assertEquals(0.0, end.velocityPerSecond, 1e-10)
        assertEquals(0.0, start.accelerationPerSecond2, 1e-8)
        assertEquals(0.0, end.accelerationPerSecond2, 1e-8)
        assertEquals(-0.2, middle.value, 1e-12)
    }

    @Test fun `quintic Hermite enforces supplied endpoint derivatives`() {
        val curve = QuinticHermite.create(
            start = 0.0,
            end = 1.0,
            durationMs = 1000,
            startVelocityPerSecond = 0.0,
            endVelocityPerSecond = 0.0,
            startAccelerationPerSecond2 = 0.0,
            endAccelerationPerSecond2 = 0.0
        )
        val samples = curve.samples(16)
        assertEquals(0, samples.first().first)
        assertEquals(1000, samples.last().first)
        assertTrue(samples.zipWithNext().all { (a, b) -> b.second.value + 1e-10 >= a.second.value })
    }

    @Test fun `tracker requires three contiguous frames before publishing switch`() {
        val tracker = LensSwitchTracker(stableFrameThreshold = 3)
        val resolver = LensResolution("sensor-A", LensEvidenceSource.UNIQUE_FOCAL_LENGTH_MATCH, 0.72, "test")
        assertNull(tracker.observe(10, resolver))
        assertNull(tracker.observe(11, resolver))
        val event = tracker.observe(12, resolver)
        assertNotNull(event)
        assertEquals("sensor-A", event!!.newPhysicalCameraId)
        assertEquals(3, event.consecutiveFrames)
    }

    @Test fun `frame gap restarts candidate debounce`() {
        val tracker = LensSwitchTracker(stableFrameThreshold = 3)
        val resolver = LensResolution("sensor-A", LensEvidenceSource.ACTIVE_PHYSICAL_ID, 1.0, "test")
        assertNull(tracker.observe(1, resolver))
        assertNull(tracker.observe(2, resolver))
        assertNull(tracker.observe(4, resolver)) // gap: this is candidate frame one
        assertNull(tracker.observe(5, resolver))
        assertNotNull(tracker.observe(6, resolver))
    }

    @Test fun `low confidence observation does not change stable lens`() {
        val tracker = LensSwitchTracker(stableFrameThreshold = 2)
        val confirmed = LensResolution("sensor-A", LensEvidenceSource.ACTIVE_PHYSICAL_ID, 1.0, "test")
        tracker.observe(1, confirmed)
        tracker.observe(2, confirmed)
        val weak = LensResolution("sensor-B", LensEvidenceSource.UNIQUE_FOCAL_LENGTH_MATCH, 0.2, "weak")
        assertNull(tracker.observe(3, weak))
        assertEquals("sensor-A", tracker.snapshot().stablePhysicalCameraId)
    }

    @Test fun `planner finds common FOV and equalizes output framing`() {
        val wide = LensDiscovery.classify(topology(candidate("wide", 2.0, 6.0))).single().mode
        val tele = LensDiscovery.classify(topology(candidate("tele", 8.0, 8.0))).single().mode.copy(logicalCameraId = "logical-A")
        val plan = LensHandoffPlanner.plan(wide, tele, durationMs = 420)
        assertTrue(plan.continuityGeometricallyPossible)
        assertEquals(plan.selectedSourceFovRad, plan.selectedTargetFovRad, 1e-12)
        assertEquals(0.0, plan.unavoidableFovDeltaRad, 1e-12)
        assertTrue(plan.sourceDigitalCropFactor >= 1.0)
        assertTrue(plan.targetDigitalCropFactor >= 1.0)
        assertTrue(plan.sourceApproachRequired)
        assertEquals(
            LensSwitchMath.logHalfAngleTangent(plan.selectedSourceFovRad),
            plan.sourceApproachTrajectoryInLogHalfAngleTangent.evaluate(1.0).value,
            1e-12
        )
    }

    @Test fun `planner does not interpolate through unattainable FOV during non-overlap`() {
        val narrowA = candidate("a", 12.0, 1.1)
        val wideB = candidate("b", 1.0, 1.1)
        val a = LensDiscovery.classify(topology(narrowA)).single().mode
        val b = LensDiscovery.classify(topology(wideB)).single().mode
        val plan = LensHandoffPlanner.plan(a, b)
        assertFalse(plan.continuityGeometricallyPossible)
        assertTrue(plan.unavoidableFovDeltaRad > 0.0)
        assertEquals(
            LensSwitchMath.logHalfAngleTangent(plan.selectedSourceFovRad),
            plan.sourceApproachTrajectoryInLogHalfAngleTangent.evaluate(1.0).value,
            1e-12
        )
        assertTrue(abs(plan.selectedSourceFovRad - plan.selectedTargetFovRad) > 1e-9)
    }

    @Test fun `source approach preserves supplied start velocity in log FOV space`() {
        val wide = LensDiscovery.classify(topology(candidate("wide", 2.0, 6.0))).single().mode
        val tele = LensDiscovery.classify(topology(candidate("tele", 8.0, 8.0))).single().mode
        val currentFov = wide.nativeHorizontalFovRad
        val plan = LensHandoffPlanner.plan(
            source = wide,
            target = tele,
            currentSourceFovRad = currentFov,
            durationMs = 600,
            currentLogHalfAngleTangentVelocityPerSecond = -0.02,
            currentLogHalfAngleTangentAccelerationPerSecond2 = 0.0,
            handoffLogHalfAngleTangentVelocityPerSecond = 0.0,
            handoffLogHalfAngleTangentAccelerationPerSecond2 = 0.0
        )
        assertTrue(plan.sourceApproachRequired)
        assertEquals(
            -0.02,
            plan.sourceApproachTrajectoryInLogHalfAngleTangent.evaluate(0.0).velocityPerSecond,
            1e-10
        )
        assertEquals(
            0.0,
            plan.sourceApproachTrajectoryInLogHalfAngleTangent.evaluate(1.0).velocityPerSecond,
            1e-10
        )
    }

    @Test fun `log half-angle tangent round trips FOV`() {
        val input = Math.toRadians(72.0)
        val roundTrip = LensSwitchMath.fovFromLogHalfAngleTangent(
            LensSwitchMath.logHalfAngleTangent(input)
        )
        assertTrue(abs(input - roundTrip) < 1e-12)
    }
}
