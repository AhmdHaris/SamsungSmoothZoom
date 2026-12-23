package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.config.AppConfig

/** Centralized fail-open eligibility rules for the v0.4.0 native curve-list replacement. */
internal object CustomZoomEligibility {
    fun skipReason(
        context: CustomZoomEngineContext.Context?,
        config: AppConfig?
    ): String? = when {
        context == null -> "no_transition_context"
        context.category == "FOV" -> "fov_category"
        context.category == "unknown" -> "category_unavailable"
        !context.smoothSupported -> "smooth_zoom_unsupported"
        config == null -> "config_unavailable"
        !config.customEngineEnabled -> "engine_disabled"
        else -> null
    }
}
