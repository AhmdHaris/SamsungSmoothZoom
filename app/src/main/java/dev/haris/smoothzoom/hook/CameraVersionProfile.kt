package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.status.CameraProcessStatusContract

/** Exact Samsung Camera builds for which this module has source-level hook mappings. */
internal enum class CameraVersionProfile(
    val versionName: String,
    val runtimeMode: String
) {
    CAMERA_16("16.0.00.74", CameraProcessStatusContract.RUNTIME_MODE_CAMERA16_ENGINE),
    CAMERA_17("17.0.00.43", CameraProcessStatusContract.RUNTIME_MODE_CAMERA17_ADAPTIVE);

    companion object {
        fun fromVersionName(versionName: String?): CameraVersionProfile? =
            values().firstOrNull { it.versionName == versionName }
    }
}
