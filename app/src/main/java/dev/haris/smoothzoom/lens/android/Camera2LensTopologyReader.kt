package dev.haris.smoothzoom.lens.android

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import dev.haris.smoothzoom.lens.LensDiscovery
import dev.haris.smoothzoom.lens.LensFacing
import dev.haris.smoothzoom.lens.LensTopology
import dev.haris.smoothzoom.lens.PhysicalLensCandidate
import dev.haris.smoothzoom.lens.RectI
import dev.haris.smoothzoom.lens.SensorGeometry

/**
 * Parses characteristics objects already observed from Samsung Camera's Camera2/Core2 path.
 * This class intentionally does not call CameraManager, open a camera, or request extra metadata.
 */
object Camera2LensTopologyReader {
    fun fromObservedCharacteristics(
        logicalCameraId: String,
        logicalCharacteristics: CameraCharacteristics,
        observedPhysicalCharacteristics: Map<String, CameraCharacteristics>
    ): LensTopology {
        val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { logicalCharacteristics.physicalCameraIds.toSet() }.getOrDefault(emptySet())
        } else {
            emptySet()
        }

        val candidates = physicalIds.mapNotNull { physicalId ->
            val characteristics = observedPhysicalCharacteristics[physicalId] ?: return@mapNotNull null
            parseCandidate(logicalCameraId, physicalId, characteristics)
        }

        val activeIdKeyAdvertised = hasKey(
            logicalCharacteristics.availableCaptureResultKeys,
            CaptureResult::class.java,
            "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID"
        )
        val additionalResultsAdvertised = hasKey(
            logicalCharacteristics.availableCaptureRequestKeys,
            CaptureRequest::class.java,
            "LOGICAL_MULTI_CAMERA_ADDITIONAL_RESULTS"
        )

        return LensDiscovery.buildTopology(
            logicalCameraId = logicalCameraId,
            advertisedPhysicalCameraIds = physicalIds,
            observedCandidates = candidates,
            activePhysicalIdResultKeyAdvertised = activeIdKeyAdvertised,
            additionalPhysicalResultsRequestKeyAdvertised = additionalResultsAdvertised
        )
    }

    private fun parseCandidate(
        logicalId: String,
        physicalId: String,
        characteristics: CameraCharacteristics
    ): PhysicalLensCandidate? = runCatching {
        val physicalSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            ?: return null
        val pixelArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            ?: return null
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?: return null
        val focalLengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.map(Float::toDouble)
            ?.filter { it.isFinite() && it > 0.0 }
            .orEmpty()
        val maxZoom = characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
            ?.toDouble()
            ?.takeIf { it.isFinite() && it >= 1.0 }
            ?: 1.0
        if (focalLengths.isEmpty()) return null

        val geometry = SensorGeometry(
            physicalWidthMm = physicalSize.width.toDouble(),
            pixelArrayWidthPx = pixelArray.width,
            pixelArrayHeightPx = pixelArray.height,
            activeArray = activeArray.toCoreRect(),
            preCorrectionActiveArray = characteristics
                .get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
                ?.toCoreRect()
        )
        val facing = when (characteristics.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> LensFacing.BACK
            CameraCharacteristics.LENS_FACING_FRONT -> LensFacing.FRONT
            CameraCharacteristics.LENS_FACING_EXTERNAL -> LensFacing.EXTERNAL
            else -> LensFacing.UNKNOWN
        }

        PhysicalLensCandidate(
            physicalCameraId = physicalId,
            logicalCameraId = logicalId,
            facing = facing,
            geometry = geometry,
            focalLengthsMm = focalLengths,
            maxDigitalZoom = maxZoom
        )
    }.getOrNull()

    private fun Rect.toCoreRect() = RectI(left, top, right, bottom)

    private fun hasKey(keys: List<*>?, owner: Class<*>, fieldName: String): Boolean? {
        keys ?: return null
        val expectedName = keyName(owner, fieldName) ?: return null
        return keys.any { key -> runCatching { key?.javaClass?.getMethod("getName")?.invoke(key) as? String }.getOrNull() == expectedName }
    }

    private fun keyName(owner: Class<*>, fieldName: String): String? = runCatching {
        val key = owner.getField(fieldName).get(null)
        key.javaClass.getMethod("getName").invoke(key) as? String
    }.getOrNull()
}
