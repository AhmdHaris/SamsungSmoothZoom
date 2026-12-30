package dev.haris.smoothzoom.lens.android

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import dev.haris.smoothzoom.lens.CropCoordinateDomain
import dev.haris.smoothzoom.lens.LensFrameObservation
import dev.haris.smoothzoom.lens.RectI

/**
 * Read-only CaptureResult adapter. Values are copied into platform-neutral snapshots; no request,
 * result, callback, session, or physical-camera selection is modified.
 */
object Camera2LensResultAdapter {
    fun adapt(
        request: CaptureRequest,
        result: TotalCaptureResult,
        logicalCharacteristics: CameraCharacteristics
    ): LensFrameObservation {
        val resultKeyNames = runCatching { result.keys.mapNotNull(::readName).toSet() }.getOrDefault(emptySet())
        val activeIdKeyName = keyName(CaptureResult::class.java, "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID")
        val activeId = readValue<String>(CaptureResult::class.java, "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID", result)
            ?.takeIf(String::isNotBlank)

        val focalLength = readValue<Float>(CaptureResult::class.java, "LENS_FOCAL_LENGTH", result)
            ?.toDouble()
            ?.takeIf { it.isFinite() && it > 0.0 }

        val cropFieldName = "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_SENSOR_CROP_REGION"
        val cropKeyName = keyName(CaptureResult::class.java, cropFieldName)
        val activePhysicalCrop = if (Build.VERSION.SDK_INT >= 35 && cropKeyName != null && cropKeyName in resultKeyNames) {
            readValue<Rect>(CaptureResult::class.java, cropFieldName, result)?.toCoreRect()
        } else null

        val cropDomain = if (activePhysicalCrop == null) null else determineCropDomain(
            request = request,
            result = result,
            logicalCharacteristics = logicalCharacteristics
        )

        return LensFrameObservation(
            frameNumber = runCatching { result.frameNumber }.getOrDefault(-1L),
            activePhysicalCameraId = activeId,
            activePhysicalIdKeyAdvertised = activeIdKeyName?.let { expected ->
                runCatching {
                    logicalCharacteristics.availableCaptureResultKeys.any { it.name == expected }
                }.getOrNull()
            },
            resultFocalLengthMm = focalLength,
            activePhysicalSensorCrop = activePhysicalCrop,
            activePhysicalCropDomain = cropDomain,
            physicalResultMetadataIds = readPhysicalResultIds(result)
        )
    }

    /**
     * API 35 active-physical crop coordinates depend on distortion-correction mode. Maximum-
     * resolution pixel mode is deliberately rejected because this adapter does not yet model its
     * separate maximum-resolution array geometry.
     */
    private fun determineCropDomain(
        request: CaptureRequest,
        result: CaptureResult,
        logicalCharacteristics: CameraCharacteristics
    ): CropCoordinateDomain? {
        val pixelModeName = keyName(CaptureRequest::class.java, "SENSOR_PIXEL_MODE")
        val pixelModeSupported = pixelModeName?.let { name ->
            runCatching { logicalCharacteristics.availableCaptureRequestKeys.any { it.name == name } }.getOrNull()
        }
        when (pixelModeSupported) {
            true -> {
                // Camera2 specifies SENSOR_PIXEL_MODE_DEFAULT as the default when the key is omitted.
                val pixelMode = readValue<Int>(CaptureRequest::class.java, "SENSOR_PIXEL_MODE", request)
                    ?: staticInt(CameraMetadata::class.java, "SENSOR_PIXEL_MODE_DEFAULT")
                    ?: return null
                val maximumMode = staticInt(CameraMetadata::class.java, "SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION")
                    ?: return null
                if (pixelMode == maximumMode) return null
            }
            false -> Unit // Key not advertised: maximum-resolution pixel mode is not selectable.
            null -> return null
        }

        val distortionField = "DISTORTION_CORRECTION_MODE"
        val distortionKeyName = keyName(CaptureRequest::class.java, distortionField)
        val distortionSupported = distortionKeyName?.let { name ->
            runCatching { logicalCharacteristics.availableCaptureRequestKeys.any { it.name == name } }.getOrNull()
        }
        when (distortionSupported) {
            false -> return CropCoordinateDomain.ACTIVE_ARRAY
            true -> Unit
            null -> return null
        }

        val mode = readValue<Int>(CaptureResult::class.java, distortionField, result)
            ?: readValue<Int>(CaptureRequest::class.java, distortionField, request)
            // Camera2 specifies distortion correction ON by default when this control is supported.
            ?: staticInt(CameraMetadata::class.java, "DISTORTION_CORRECTION_MODE_FAST")
            ?: return null
        val off = staticInt(CameraMetadata::class.java, "DISTORTION_CORRECTION_MODE_OFF")
            ?: return null
        return if (mode == off) CropCoordinateDomain.PRE_CORRECTION_ACTIVE_ARRAY
        else CropCoordinateDomain.ACTIVE_ARRAY
    }

    private fun readPhysicalResultIds(result: TotalCaptureResult): Set<String> {
        val methodName = when {
            Build.VERSION.SDK_INT >= 31 -> "getPhysicalCameraTotalResults"
            Build.VERSION.SDK_INT >= 28 -> "getPhysicalCameraResults"
            else -> return emptySet()
        }
        return runCatching {
            val map = result.javaClass.getMethod(methodName).invoke(result) as? Map<*, *>
            map?.keys?.mapNotNull { it as? String }?.toSet().orEmpty()
        }.getOrDefault(emptySet())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> readValue(owner: Class<*>, fieldName: String, metadata: Any): T? = runCatching {
        val key = owner.getField(fieldName).get(null)
        val method = metadata.javaClass.methods.first { it.name == "get" && it.parameterCount == 1 }
        method.invoke(metadata, key) as? T
    }.getOrNull()

    private fun staticInt(owner: Class<*>, fieldName: String): Int? = runCatching {
        owner.getField(fieldName).getInt(null)
    }.getOrNull()

    private fun keyName(owner: Class<*>, fieldName: String): String? = runCatching {
        val key = owner.getField(fieldName).get(null)
        key.javaClass.getMethod("getName").invoke(key) as? String
    }.getOrNull()

    private fun readName(value: Any?): String? = runCatching {
        value?.javaClass?.getMethod("getName")?.invoke(value) as? String
    }.getOrNull()

    private fun Rect.toCoreRect() = RectI(left, top, right, bottom)
}
