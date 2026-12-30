package dev.haris.smoothzoom.lens

/**
 * Resolves one observed frame against a discovered topology and estimates its horizontal FOV.
 * This is pure analysis: it does not mutate Camera2 metadata or drive a camera request.
 */
class LensFrameAnalyzer(
    private val topology: LensTopology,
    private val resolver: LensObservationResolver = LensObservationResolver(topology)
) {
    data class Analysis(
        val frameNumber: Long,
        val resolution: LensResolution,
        val horizontalFovRad: Double?,
        val focalLengthUsedMm: Double?,
        val cropApplied: Boolean,
        val reason: String
    ) {
        val hasUsableFov: Boolean get() = horizontalFovRad != null
    }

    private val candidatesById = topology.observedPhysicalCandidates.associateBy { it.physicalCameraId }

    fun analyze(observation: LensFrameObservation): Analysis {
        val resolution = resolver.resolve(observation)
        val physicalId = resolution.physicalCameraId
            ?: return Analysis(
                frameNumber = observation.frameNumber,
                resolution = resolution,
                horizontalFovRad = null,
                focalLengthUsedMm = null,
                cropApplied = false,
                reason = "active_lens_unresolved:${resolution.reason}"
            )
        val candidate = candidatesById[physicalId]
            ?: return Analysis(
                observation.frameNumber, resolution, null, null, false,
                "resolved_physical_id_missing_from_candidate_cache"
            )

        val focal = observation.resultFocalLengthMm?.takeIf { it.isFinite() && it > 0.0 }
            ?: candidate.focalLengthsMm.singleOrNull()
            ?: return Analysis(
                observation.frameNumber, resolution, null, null, false,
                "focal_length_missing_and_candidate_has_multiple_optical_modes"
            )

        val crop = observation.activePhysicalSensorCrop
        val cropDomain = observation.activePhysicalCropDomain
        if (crop != null && cropDomain == null) {
            return Analysis(
                observation.frameNumber, resolution, null, focal, false,
                "active_physical_crop_present_but_coordinate_domain_unknown"
            )
        }

        val fov = runCatching {
            LensSwitchMath.horizontalFovRad(
                geometry = candidate.geometry,
                focalLengthMm = focal,
                crop = crop,
                cropDomain = cropDomain ?: CropCoordinateDomain.ACTIVE_ARRAY
            )
        }.getOrElse {
            return Analysis(
                observation.frameNumber, resolution, null, focal, crop != null,
                "fov_geometry_rejected:${it.message ?: it.javaClass.simpleName}"
            )
        }

        return Analysis(
            frameNumber = observation.frameNumber,
            resolution = resolution,
            horizontalFovRad = fov,
            focalLengthUsedMm = focal,
            cropApplied = crop != null,
            reason = if (crop != null) "fov_estimated_from_active_physical_crop"
                else "fov_estimated_from_native_active_array"
        )
    }
}
