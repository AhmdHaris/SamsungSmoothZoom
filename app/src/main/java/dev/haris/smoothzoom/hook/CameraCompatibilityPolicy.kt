package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.SmoothZoomEntry

/**
 * Samsung Camera family policy.
 *
 * Policy is intentionally family/minor based, not exact-version whitelisting:
 *  - every 15.x build is LOCKED (bootstrap identity capture only; no camera observers/hooks),
 *  - every 16.x build enters Universal Cubic TESTING + the combined observer suite,
 *  - every 17.x build except 17.5.x enters the same TESTING lane,
 *  - 17.5.x is explicitly excluded from Cubic and receives generic Android observers only,
 *  - newer unknown major families receive generic observers only; older/unknown versions fail closed.
 *
 * The family rule authorizes an experiment, not a compatibility claim. Samsung's obfuscated DEX
 * contract is checked independently at runtime before the reference adapter can hook anything.
 */
internal object CameraCompatibilityPolicy {
    enum class Mode {
        CAMERA15_LOCKED,
        CUBIC_SUPPORTED,
        UNIVERSAL_CUBIC_TESTING,
        OBSERVER_ONLY,
        UNSUPPORTED
    }

    data class Decision(
        val packageName: String,
        val versionName: String?,
        val majorVersion: Int?,
        val minorVersion: Int?,
        val mode: Mode,
        val profile: CameraVersionProfile?,
        val reason: String
    ) {
        val runtimeProfile: String
            get() = when (mode) {
                Mode.CAMERA15_LOCKED -> "CAMERA15_LOCKED"
                Mode.CUBIC_SUPPORTED -> profile?.runtimeMode ?: "UNSUPPORTED"
                Mode.UNIVERSAL_CUBIC_TESTING -> "UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER"
                Mode.OBSERVER_ONLY -> "OBSERVER_ONLY"
                Mode.UNSUPPORTED -> "UNSUPPORTED"
            }
    }

    private data class ParsedVersion(val major: Int, val minor: Int)

    // Samsung's public versionName examples use four numeric segments (17.0.00.85),
    // sometimes followed by a firmware/build suffix. Only major/minor choose the policy.
    private val versionRegex = Regex(
        "^\\s*(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:\\.(\\d+))?(?:[-+_\\s(].*)?\\s*$"
    )

    private fun parseVersion(versionName: String?): ParsedVersion? {
        val raw = versionName?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val match = versionRegex.matchEntire(raw) ?: return null
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return null
        val minor = match.groupValues.getOrNull(2)?.takeIf(String::isNotEmpty)?.toIntOrNull() ?: 0
        if (major < 0 || minor < 0) return null
        return ParsedVersion(major, minor)
    }

    fun classify(
        packageName: String?,
        versionName: String?
    ): Decision {
        val normalizedPackage = packageName?.trim().orEmpty()
        val normalizedVersion = versionName?.trim()?.takeIf(String::isNotEmpty)
        val parsed = parseVersion(normalizedVersion)
        val major = parsed?.major
        val minor = parsed?.minor
        val exactProfile = CameraVersionProfile.fromVersionName(normalizedVersion)

        fun decision(mode: Mode, reason: String, profile: CameraVersionProfile? = null) = Decision(
            packageName = normalizedPackage,
            versionName = normalizedVersion,
            majorVersion = major,
            minorVersion = minor,
            mode = mode,
            profile = profile,
            reason = reason
        )

        if (normalizedPackage != SmoothZoomEntry.TARGET_PACKAGE) {
            return decision(Mode.UNSUPPORTED, "target_package_mismatch")
        }

        // The Camera 15 lock is absolute across every 15.x revision.
        if (major == 15) {
            return decision(Mode.CAMERA15_LOCKED, "camera15_all_versions_locked_no_camera_hooks_or_observers")
        }

        // All Camera 16 versions are test candidates. Camera 17 is the same except the complete
        // 17.5 minor family, which is explicitly excluded by project policy.
        if (major == 16) {
            return decision(
                Mode.UNIVERSAL_CUBIC_TESTING,
                "camera16_all_minors_universal_cubic_testing_full_observer",
                exactProfile
            )
        }
        if (major == 17 && minor != null && minor != 5) {
            return decision(
                Mode.UNIVERSAL_CUBIC_TESTING,
                "camera17_all_minors_except_17_5_universal_cubic_testing_full_observer",
                exactProfile
            )
        }
        if (major == 17 && minor == 5) {
            return decision(
                Mode.OBSERVER_ONLY,
                "camera17_5_explicitly_excluded_from_cubic_generic_observers_only"
            )
        }

        if (major != null && major >= 18) {
            return decision(Mode.OBSERVER_ONLY, "newer_unverified_major_generic_observers_only")
        }

        return decision(Mode.UNSUPPORTED, "unsupported_or_unreadable_camera_version")
    }
}
