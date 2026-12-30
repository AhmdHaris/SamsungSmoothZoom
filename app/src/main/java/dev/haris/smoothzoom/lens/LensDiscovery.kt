package dev.haris.smoothzoom.lens

/**
 * Turns observed Camera2 characteristics into optical modes. IDs are only joined against the
 * logical camera's advertised physical-ID set; no numeric ordering or Samsung model table exists.
 */
object LensDiscovery {
    fun buildTopology(
        logicalCameraId: String,
        advertisedPhysicalCameraIds: Set<String>,
        observedCandidates: List<PhysicalLensCandidate>,
        activePhysicalIdResultKeyAdvertised: Boolean?,
        additionalPhysicalResultsRequestKeyAdvertised: Boolean? = null
    ): LensTopology {
        require(logicalCameraId.isNotBlank())
        val advertised = advertisedPhysicalCameraIds.filter(String::isNotBlank).toSet()
        val accepted = observedCandidates
            .filter { it.logicalCameraId == logicalCameraId && it.physicalCameraId in advertised }
            .distinctBy { it.physicalCameraId }
        val missing = advertised - accepted.map { it.physicalCameraId }.toSet()
        return LensTopology(
            logicalCameraId = logicalCameraId,
            advertisedPhysicalCameraIds = advertised,
            observedPhysicalCandidates = accepted,
            missingPhysicalCameraIds = missing,
            activePhysicalIdResultKeyAdvertised = activePhysicalIdResultKeyAdvertised,
            additionalPhysicalResultsRequestKeyAdvertised = additionalPhysicalResultsRequestKeyAdvertised
        )
    }

    /**
     * Expands zoom-capable physical devices into their advertised focal-length modes, computes
     * active-array native FOV, and assigns relative roles within each facing group.
     *
     * Role labels are intentionally relative. Three sensors do not automatically mean UW/Main/Tele:
     * macro, periscope, crop modes, and OEM fusion can violate that semantic naming.
     */
    fun classify(topology: LensTopology): List<LensRoleAssignment> {
        val modes = topology.observedPhysicalCandidates.flatMap { candidate ->
            candidate.focalLengthsMm.mapNotNull { focal ->
                val fov = runCatching {
                    LensSwitchMath.horizontalFovRad(candidate.geometry, focal)
                }.getOrNull() ?: return@mapNotNull null
                LensOpticalMode(
                    physicalCameraId = candidate.physicalCameraId,
                    logicalCameraId = candidate.logicalCameraId,
                    facing = candidate.facing,
                    focalLengthMm = focal,
                    nativeHorizontalFovRad = fov,
                    maxDigitalZoom = candidate.maxDigitalZoom
                )
            }
        }

        return modes.groupBy { it.facing }.values.flatMap { group ->
            val sorted = group.sortedByDescending { it.nativeHorizontalFovRad }
            when (sorted.size) {
                0 -> emptyList()
                1 -> listOf(LensRoleAssignment(sorted.single(), LensRole.ONLY_MODE_IN_GROUP))
                2 -> listOf(
                    LensRoleAssignment(sorted[0], LensRole.WIDEST_IN_GROUP),
                    LensRoleAssignment(sorted[1], LensRole.NARROWEST_IN_GROUP)
                )
                else -> sorted.mapIndexed { index, mode ->
                    val role = when (index) {
                        0 -> LensRole.WIDEST_IN_GROUP
                        sorted.lastIndex -> LensRole.NARROWEST_IN_GROUP
                        else -> LensRole.INTERMEDIATE_IN_GROUP
                    }
                    LensRoleAssignment(mode, role)
                }
            }
        }.sortedWith(compareBy({ it.mode.facing.ordinal }, { -it.mode.nativeHorizontalFovRad }))
    }
}
