package dev.haris.smoothzoom.lens

/**
 * Platform-neutral data model. Camera IDs are opaque strings: they are identifiers only and
 * never encode a lens role, zoom threshold, sensor order, or device model.
 */
enum class LensFacing { BACK, FRONT, EXTERNAL, UNKNOWN }

enum class LensRole {
    /** Relative ordering labels. They deliberately do not claim UW / Main / Tele semantics. */
    WIDEST_IN_GROUP,
    INTERMEDIATE_IN_GROUP,
    NARROWEST_IN_GROUP,
    ONLY_MODE_IN_GROUP
}

enum class CropCoordinateDomain {
    ACTIVE_ARRAY,
    PRE_CORRECTION_ACTIVE_ARRAY
}

data class RectI(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun isValid(): Boolean = right > left && bottom > top

    fun contains(other: RectI): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}

data class SensorGeometry(
    /** Width of the full pixel array, in millimetres. Camera2 SENSOR_INFO_PHYSICAL_SIZE. */
    val physicalWidthMm: Double,
    /** Width of the full pixel array, in pixels. */
    val pixelArrayWidthPx: Int,
    val pixelArrayHeightPx: Int,
    /** Width/height and origin of active pixels, in full-array pixel coordinates. */
    val activeArray: RectI,
    /** Optional pre-distortion-correction active array, in full-array pixel coordinates. */
    val preCorrectionActiveArray: RectI? = null
) {
    init {
        require(physicalWidthMm.isFinite() && physicalWidthMm > 0.0) {
            "physicalWidthMm must be finite and > 0"
        }
        require(pixelArrayWidthPx > 0 && pixelArrayHeightPx > 0) {
            "pixelArray dimensions must be > 0"
        }
        require(activeArray.isValid() && fullArrayContains(activeArray)) {
            "activeArray must be valid and inside the full pixel array"
        }
        require(preCorrectionActiveArray == null ||
            (preCorrectionActiveArray.isValid() && fullArrayContains(preCorrectionActiveArray))) {
            "preCorrectionActiveArray must be valid and inside the full pixel array when provided"
        }
    }

    private fun fullArrayContains(rect: RectI): Boolean =
        rect.left >= 0 && rect.top >= 0 && rect.right <= pixelArrayWidthPx && rect.bottom <= pixelArrayHeightPx

    fun referenceArray(domain: CropCoordinateDomain): RectI? = when (domain) {
        CropCoordinateDomain.ACTIVE_ARRAY -> activeArray
        CropCoordinateDomain.PRE_CORRECTION_ACTIVE_ARRAY -> preCorrectionActiveArray
    }

    /**
     * Physical width represented by a pixel-width measurement. Pixel pitch is calibrated against
     * the full array; the rectangle origin is irrelevant for a horizontal-width calculation. The
     * caller must validate the rectangle against its correct local or full-array coordinate domain.
     * ISP distortion remapping and stream-aspect cropping are intentionally not inferred here.
     */
    fun physicalWidthFor(rect: RectI): Double =
        physicalWidthMm * rect.width.toDouble() / pixelArrayWidthPx.toDouble()
}

data class PhysicalLensCandidate(
    val physicalCameraId: String,
    val logicalCameraId: String,
    val facing: LensFacing,
    val geometry: SensorGeometry,
    /** Camera2 LENS_INFO_AVAILABLE_FOCAL_LENGTHS, in millimetres. */
    val focalLengthsMm: List<Double>,
    /** Camera2 SCALER_AVAILABLE_MAX_DIGITAL_ZOOM. */
    val maxDigitalZoom: Double
) {
    init {
        require(physicalCameraId.isNotBlank())
        require(logicalCameraId.isNotBlank())
        require(focalLengthsMm.isNotEmpty()) { "At least one focal length is required" }
        require(focalLengthsMm.all { it.isFinite() && it > 0.0 })
        require(maxDigitalZoom.isFinite() && maxDigitalZoom >= 1.0)
    }
}

data class LensOpticalMode(
    val physicalCameraId: String,
    val logicalCameraId: String,
    val facing: LensFacing,
    val focalLengthMm: Double,
    val nativeHorizontalFovRad: Double,
    val maxDigitalZoom: Double
) {
    init {
        require(physicalCameraId.isNotBlank())
        require(logicalCameraId.isNotBlank())
        require(focalLengthMm.isFinite() && focalLengthMm > 0.0)
        require(nativeHorizontalFovRad.isFinite() && nativeHorizontalFovRad > 0.0 && nativeHorizontalFovRad < Math.PI)
        require(maxDigitalZoom.isFinite() && maxDigitalZoom >= 1.0)
    }

    val minimumHorizontalFovRad: Double
        get() = LensSwitchMath.horizontalFovForDigitalCrop(nativeHorizontalFovRad, maxDigitalZoom)
}

data class LensTopology(
    val logicalCameraId: String,
    val advertisedPhysicalCameraIds: Set<String>,
    val observedPhysicalCandidates: List<PhysicalLensCandidate>,
    val missingPhysicalCameraIds: Set<String>,
    val activePhysicalIdResultKeyAdvertised: Boolean?,
    val additionalPhysicalResultsRequestKeyAdvertised: Boolean?
)

data class LensRoleAssignment(val mode: LensOpticalMode, val role: LensRole)

enum class LensEvidenceSource { ACTIVE_PHYSICAL_ID, UNIQUE_FOCAL_LENGTH_MATCH, NONE }

data class LensResolution(
    val physicalCameraId: String?,
    val source: LensEvidenceSource,
    val confidence: Double,
    val reason: String,
    val ambiguousCandidateIds: Set<String> = emptySet()
) {
    init {
        require(confidence.isFinite() && confidence in 0.0..1.0)
    }

    val isResolved: Boolean get() = physicalCameraId != null && source != LensEvidenceSource.NONE
}

data class LensFrameObservation(
    val frameNumber: Long,
    val activePhysicalCameraId: String?,
    val activePhysicalIdKeyAdvertised: Boolean?,
    val resultFocalLengthMm: Double?,
    /** API 35 crop rectangle, in local coordinates whose origin is the selected array's top-left. */
    val activePhysicalSensorCrop: RectI? = null,
    val activePhysicalCropDomain: CropCoordinateDomain? = null,
    /** Informational only. Presence does not establish which sensor supplied the logical stream. */
    val physicalResultMetadataIds: Set<String> = emptySet()
)

enum class LensTrackingStatus { UNKNOWN, CANDIDATE, STABLE, UNRESOLVED }

data class LensTrackerSnapshot(
    val status: LensTrackingStatus,
    val stablePhysicalCameraId: String?,
    val candidatePhysicalCameraId: String?,
    val candidateConsecutiveFrames: Int,
    val lastFrameNumber: Long?
)

data class LensSwitchEvent(
    val previousPhysicalCameraId: String?,
    val newPhysicalCameraId: String,
    val confidence: Double,
    val confirmedAtFrameNumber: Long,
    val consecutiveFrames: Int
)
