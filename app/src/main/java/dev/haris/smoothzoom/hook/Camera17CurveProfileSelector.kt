package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.config.Camera17ZoomProfile

/** Pure profile routing for Camera 17 H2 transitions. */
internal object Camera17CurveProfileSelector {
    const val KIND_LENS_SWITCH = "lens_switch"
    const val KIND_ZOOM_IN = "zoom_in"
    const val KIND_ZOOM_OUT = "zoom_out"

    data class Selection(val kind: String, val profile: Camera17ZoomProfile)

    fun select(
        fromLevel: Int,
        toLevel: Int,
        lensSelectionCommand: String?,
        config: AppConfig
    ): Selection {
        require(fromLevel > 0 && toLevel > 0 && fromLevel != toLevel)
        if (lensSelectionCommand != null && config.camera17.lensTransitionCurveEnabled) {
            return Selection(
                KIND_LENS_SWITCH,
                Camera17ZoomProfile(
                    durationMs = config.lensSwitchDurationMs.coerceIn(
                        AppConfig.MIN_LENS_DURATION_MS, AppConfig.MAX_LENS_DURATION_MS
                    ),
                    curve = config.lensSwitchCurve,
                    bezier = BezierPoints(config.lensX1, config.lensY1, config.lensX2, config.lensY2)
                )
            )
        }
        return if (toLevel > fromLevel) {
            Selection(KIND_ZOOM_IN, config.camera17.zoomIn)
        } else {
            Selection(KIND_ZOOM_OUT, config.camera17.zoomOut)
        }
    }
}
