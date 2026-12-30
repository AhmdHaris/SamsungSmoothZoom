package dev.haris.smoothzoom.lens

/**
 * Resolves the active physical lens conservatively. Active physical ID is authoritative when it
 * is present and maps to the discovered topology. Focal-length matching is a fallback, never a
 * forced answer: it must identify exactly one physical camera ID.
 */
class LensObservationResolver(
    private val topology: LensTopology,
    private val absoluteFocalToleranceMm: Double = 0.12,
    private val relativeFocalTolerance: Double = 0.02
) {
    init {
        require(absoluteFocalToleranceMm.isFinite() && absoluteFocalToleranceMm > 0.0)
        require(relativeFocalTolerance.isFinite() && relativeFocalTolerance > 0.0)
    }

    private val modes by lazy(LazyThreadSafetyMode.PUBLICATION) { LensDiscovery.classify(topology).map { it.mode } }
    private val knownIds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        topology.observedPhysicalCandidates.map { it.physicalCameraId }.toSet()
    }

    fun resolve(observation: LensFrameObservation): LensResolution {
        val activeId = observation.activePhysicalCameraId?.takeIf(String::isNotBlank)
        if (activeId != null) {
            return if (activeId in knownIds) {
                LensResolution(
                    physicalCameraId = activeId,
                    source = LensEvidenceSource.ACTIVE_PHYSICAL_ID,
                    confidence = 1.0,
                    reason = "active_physical_id_matches_discovered_topology"
                )
            } else {
                LensResolution(
                    physicalCameraId = null,
                    source = LensEvidenceSource.NONE,
                    confidence = 0.0,
                    reason = "active_physical_id_not_in_discovered_topology"
                )
            }
        }

        val focal = observation.resultFocalLengthMm
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: return LensResolution(null, LensEvidenceSource.NONE, 0.0, "no_active_id_or_valid_focal_length")

        val matchingModes = modes.filter { mode ->
            val tolerance = maxOf(absoluteFocalToleranceMm, mode.focalLengthMm * relativeFocalTolerance)
            kotlin.math.abs(mode.focalLengthMm - focal) <= tolerance
        }
        val matchingIds = matchingModes.map { it.physicalCameraId }.toSet()
        return when (matchingIds.size) {
            1 -> LensResolution(
                physicalCameraId = matchingIds.single(),
                source = LensEvidenceSource.UNIQUE_FOCAL_LENGTH_MATCH,
                confidence = 0.72,
                reason = "focal_length_matches_one_physical_camera_id"
            )
            0 -> LensResolution(null, LensEvidenceSource.NONE, 0.0, "focal_length_matches_no_discovered_physical_camera")
            else -> LensResolution(
                physicalCameraId = null,
                source = LensEvidenceSource.NONE,
                confidence = 0.0,
                reason = "focal_length_is_ambiguous_across_physical_cameras",
                ambiguousCandidateIds = matchingIds
            )
        }
    }
}
