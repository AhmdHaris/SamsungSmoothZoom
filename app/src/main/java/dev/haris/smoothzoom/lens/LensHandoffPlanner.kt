package dev.haris.smoothzoom.lens

/**
 * Geometric feasibility planner only. It calculates crop-equivalent values for two sensors but
 * does not select a physical camera, change a Camera2 request, or alter Samsung Camera's zoom.
 */
object LensHandoffPlanner {
    data class Plan(
        val sourcePhysicalCameraId: String,
        val targetPhysicalCameraId: String,
        val continuityGeometricallyPossible: Boolean,
        val selectedSourceFovRad: Double,
        val selectedTargetFovRad: Double,
        val sourceDigitalCropFactor: Double,
        val targetDigitalCropFactor: Double,
        val unavoidableFovDeltaRad: Double,
        /** Pre-handoff source-lens trajectory; it never interpolates through an unachievable sensor FOV. */
        val sourceApproachTrajectoryInLogHalfAngleTangent: QuinticHermite,
        val sourceApproachRequired: Boolean,
        val note: String
    )

    fun plan(
        source: LensOpticalMode,
        target: LensOpticalMode,
        currentSourceFovRad: Double? = null,
        durationMs: Int = 420,
        currentLogHalfAngleTangentVelocityPerSecond: Double = 0.0,
        currentLogHalfAngleTangentAccelerationPerSecond2: Double = 0.0,
        handoffLogHalfAngleTangentVelocityPerSecond: Double = 0.0,
        handoffLogHalfAngleTangentAccelerationPerSecond2: Double = 0.0
    ): Plan {
        require(source.physicalCameraId != target.physicalCameraId) { "Source and target lenses must differ" }
        require(source.logicalCameraId == target.logicalCameraId) {
            "Both physical sensors must belong to the same discovered logical camera"
        }
        require(source.facing == target.facing) { "Front/back/external facing groups cannot be cross-matched" }
        require(durationMs in 1..10_000)
        require(currentLogHalfAngleTangentVelocityPerSecond.isFinite())
        require(currentLogHalfAngleTangentAccelerationPerSecond2.isFinite())
        require(handoffLogHalfAngleTangentVelocityPerSecond.isFinite())
        require(handoffLogHalfAngleTangentAccelerationPerSecond2.isFinite())
        currentSourceFovRad?.let(LensSwitchMath::requireFov)

        // Each sensor's achievable FOV interval is [minimumFov, nativeFov].
        val sourceMin = source.minimumHorizontalFovRad
        val sourceMax = source.nativeHorizontalFovRad
        val targetMin = target.minimumHorizontalFovRad
        val targetMax = target.nativeHorizontalFovRad
        val overlapMin = maxOf(sourceMin, targetMin)
        val overlapMax = minOf(sourceMax, targetMax)
        val overlap = overlapMin <= overlapMax
        val sourceStartFov = currentSourceFovRad ?: sourceMax
        require(sourceStartFov >= sourceMin - 1e-12 && sourceStartFov <= sourceMax + 1e-12) {
            "currentSourceFovRad is outside the source lens' advertised digital-zoom FOV range"
        }

        val sourceFov: Double
        val targetFov: Double
        if (overlap) {
            val preferred = currentSourceFovRad ?: geometricMidpointFov(overlapMin, overlapMax)
            val matched = preferred.coerceIn(overlapMin, overlapMax)
            sourceFov = matched
            targetFov = matched
        } else if (sourceMax < targetMin) {
            // Source is always narrower. Match the widest source FOV to the narrowest target FOV.
            sourceFov = sourceMax
            targetFov = targetMin
        } else {
            // Target is always narrower.
            sourceFov = sourceMin
            targetFov = targetMax
        }

        val sourceCrop = LensSwitchMath.digitalCropForFov(sourceMax, sourceFov)
        val targetCrop = LensSwitchMath.digitalCropForFov(targetMax, targetFov)
        // First move the source lens to its nearest handoff-ready FOV. When an approach is needed,
        // boundary rates/accelerations are supplied in log(tan(FOV/2)) units so the quintic can
        // join the current zoom trajectory without a velocity/acceleration discontinuity. If the
        // two lenses overlap, sourceFov == targetFov and the physical handoff can preserve framing.
        // Without overlap, the discrete switch still has an unavoidable FOV jump; never animate
        // through FOV values that the source sensor cannot produce.
        val sourceStartX = LensSwitchMath.logHalfAngleTangent(sourceStartFov)
        val sourceHandoffX = LensSwitchMath.logHalfAngleTangent(sourceFov)
        val approachRequired = kotlin.math.abs(sourceStartFov - sourceFov) > 1e-9
        val sourceApproach = if (approachRequired) {
            QuinticHermite.create(
                start = sourceStartX,
                end = sourceHandoffX,
                durationMs = durationMs,
                startVelocityPerSecond = currentLogHalfAngleTangentVelocityPerSecond,
                endVelocityPerSecond = handoffLogHalfAngleTangentVelocityPerSecond,
                startAccelerationPerSecond2 = currentLogHalfAngleTangentAccelerationPerSecond2,
                endAccelerationPerSecond2 = handoffLogHalfAngleTangentAccelerationPerSecond2,
                requireMonotone = true
            )
        } else {
            QuinticHermite.smoothStep(sourceStartX, sourceHandoffX, durationMs)
        }
        val delta = kotlin.math.abs(sourceFov - targetFov)

        return Plan(
            sourcePhysicalCameraId = source.physicalCameraId,
            targetPhysicalCameraId = target.physicalCameraId,
            continuityGeometricallyPossible = overlap,
            selectedSourceFovRad = sourceFov,
            selectedTargetFovRad = targetFov,
            sourceDigitalCropFactor = sourceCrop,
            targetDigitalCropFactor = targetCrop,
            unavoidableFovDeltaRad = delta,
            sourceApproachTrajectoryInLogHalfAngleTangent = sourceApproach,
            sourceApproachRequired = approachRequired,
            note = if (overlap) {
                "A common geometric FOV exists. The source may need to approach that FOV before handoff; target crop is advisory and requires a verified camera-control mapping."
            } else {
                "The sensors' digital-crop FOV ranges do not overlap. The source approach is smooth, but the discrete handoff retains an unavoidable framing discontinuity."
            }
        )
    }

    private fun geometricMidpointFov(minFov: Double, maxFov: Double): Double {
        val minX = LensSwitchMath.logHalfAngleTangent(minFov)
        val maxX = LensSwitchMath.logHalfAngleTangent(maxFov)
        return LensSwitchMath.fovFromLogHalfAngleTangent((minX + maxX) / 2.0)
    }
}
