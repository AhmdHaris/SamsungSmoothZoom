package dev.haris.smoothzoom.lens

import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.tan
import kotlin.math.exp

/** Pure optical geometry. All angles are radians and all physical dimensions use millimetres. */
object LensSwitchMath {
    private const val HALF_PI = Math.PI / 2.0

    /** Horizontal FOV for a pinhole camera: 2 atan(sensorWidth / (2 focalLength)). */
    fun horizontalFovRad(sensorReadoutWidthMm: Double, focalLengthMm: Double): Double {
        requirePositiveFinite(sensorReadoutWidthMm, "sensorReadoutWidthMm")
        requirePositiveFinite(focalLengthMm, "focalLengthMm")
        return 2.0 * atan(sensorReadoutWidthMm / (2.0 * focalLengthMm))
    }

    /**
     * Horizontal FOV from Camera2 sensor geometry. A missing crop uses the full selected array.
     * A supplied crop must declare its coordinate domain and uses Camera2's local array coordinate
     * system: (0, 0) is the top-left of that active/pre-correction array, not the full pixel array.
     * There is no silent active/pre-correction coordinate-domain guess.
     */
    fun horizontalFovRad(
        geometry: SensorGeometry,
        focalLengthMm: Double,
        crop: RectI? = null,
        cropDomain: CropCoordinateDomain = CropCoordinateDomain.ACTIVE_ARRAY
    ): Double {
        requirePositiveFinite(focalLengthMm, "focalLengthMm")
        val reference = geometry.referenceArray(cropDomain)
            ?: throw IllegalArgumentException("Missing array geometry for crop domain $cropDomain")
        val readout = crop ?: RectI(0, 0, reference.width, reference.height)
        require(readout.isValid()) { "Crop rectangle must be valid" }
        val localArrayBounds = RectI(0, 0, reference.width, reference.height)
        require(localArrayBounds.contains(readout)) {
            "Crop rectangle is outside the local coordinate bounds of $cropDomain"
        }
        // Camera2 crop coordinates are relative to the selected active-array origin. Only the
        // width is needed for horizontal FOV; pixel pitch still comes from the full pixel array.
        val physicalWidth = geometry.physicalWidthMm * readout.width.toDouble() /
            geometry.pixelArrayWidthPx.toDouble()
        return horizontalFovRad(physicalWidth, focalLengthMm)
    }

    /** Digital crop q >= 1 reduces half-FOV tangent by 1/q. */
    fun horizontalFovForDigitalCrop(nativeFovRad: Double, cropFactor: Double): Double {
        requireFov(nativeFovRad)
        require(cropFactor.isFinite() && cropFactor >= 1.0) { "cropFactor must be finite and >= 1" }
        return 2.0 * atan(tan(nativeFovRad / 2.0) / cropFactor)
    }

    /** Crop needed to reach a desired FOV from a sensor's native active-array FOV. */
    fun digitalCropForFov(nativeFovRad: Double, desiredFovRad: Double): Double {
        requireFov(nativeFovRad)
        requireFov(desiredFovRad)
        require(desiredFovRad <= nativeFovRad + 1e-12) {
            "A sensor cannot digitally crop to a wider FOV than its native FOV"
        }
        return tan(nativeFovRad / 2.0) / tan(desiredFovRad / 2.0)
    }

    /** Log of tan(FOV/2) is additive in magnification and numerically well behaved for zoom paths. */
    fun logHalfAngleTangent(fovRad: Double): Double {
        requireFov(fovRad)
        return ln(tan(fovRad / 2.0))
    }

    fun fovFromLogHalfAngleTangent(value: Double): Double {
        require(value.isFinite()) { "log-half-angle tangent must be finite" }
        return 2.0 * atan(exp(value))
    }

    fun requireFov(value: Double) {
        require(value.isFinite() && value > 0.0 && value < Math.PI) {
            "FOV must be finite and strictly between 0 and pi radians"
        }
    }

    private fun requirePositiveFinite(value: Double, name: String) {
        require(value.isFinite() && value > 0.0) { "$name must be finite and > 0" }
    }
}
