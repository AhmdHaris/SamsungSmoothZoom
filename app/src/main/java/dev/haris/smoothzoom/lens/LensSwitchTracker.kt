package dev.haris.smoothzoom.lens

/**
 * Debounces metadata identity changes. A physical lens is considered switched only after N
 * consecutive frame numbers resolve to the same physical camera with sufficient confidence.
 * This is metadata stability, not proof that a preview frame has been displayed or looks stable.
 */
class LensSwitchTracker(
    private val stableFrameThreshold: Int = 3,
    private val minimumConfidence: Double = 0.65
) {
    init {
        require(stableFrameThreshold in 2..30)
        require(minimumConfidence.isFinite() && minimumConfidence in 0.0..1.0)
    }

    private var stableId: String? = null
    private var candidateId: String? = null
    private var candidateCount = 0
    private var lastFrameNumber: Long? = null
    private var status = LensTrackingStatus.UNKNOWN

    @Synchronized
    fun observe(frameNumber: Long, resolution: LensResolution): LensSwitchEvent? {
        require(frameNumber >= 0)
        val id = resolution.physicalCameraId
        if (id == null || resolution.confidence < minimumConfidence) {
            candidateId = null
            candidateCount = 0
            lastFrameNumber = frameNumber
            status = LensTrackingStatus.UNRESOLVED
            return null
        }

        val isConsecutive = lastFrameNumber == null || frameNumber == lastFrameNumber!! + 1L
        if (!isConsecutive || candidateId != id) {
            candidateId = id
            candidateCount = 1
        } else {
            candidateCount++
        }
        lastFrameNumber = frameNumber
        status = if (candidateCount >= stableFrameThreshold) LensTrackingStatus.STABLE else LensTrackingStatus.CANDIDATE

        if (candidateCount < stableFrameThreshold) return null
        if (stableId == id) {
            candidateCount = stableFrameThreshold
            return null
        }
        val previous = stableId
        stableId = id
        return LensSwitchEvent(
            previousPhysicalCameraId = previous,
            newPhysicalCameraId = id,
            confidence = resolution.confidence,
            confirmedAtFrameNumber = frameNumber,
            consecutiveFrames = candidateCount
        )
    }

    @Synchronized
    fun snapshot(): LensTrackerSnapshot = LensTrackerSnapshot(
        status = status,
        stablePhysicalCameraId = stableId,
        candidatePhysicalCameraId = candidateId,
        candidateConsecutiveFrames = candidateCount,
        lastFrameNumber = lastFrameNumber
    )

    @Synchronized
    fun reset() {
        stableId = null
        candidateId = null
        candidateCount = 0
        lastFrameNumber = null
        status = LensTrackingStatus.UNKNOWN
    }
}
