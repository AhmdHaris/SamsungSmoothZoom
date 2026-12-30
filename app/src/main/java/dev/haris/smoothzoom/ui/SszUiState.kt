package dev.haris.smoothzoom.ui

import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.status.CameraProcessStatusSnapshot

/** Immutable presentation snapshot. Large log collections change only on explicit refresh/actions. */
data class SszUiState(
    val config: AppConfig = AppConfig(),
    val configRevision: Long = 0L,
    val cameraStatus: CameraProcessStatusSnapshot = CameraProcessStatusSnapshot(),
    val cameraInstalled: Boolean = false,
    val cameraVersionName: String = "",
    val cameraVersionCode: Long = 0L,
    val compatibilityMode: String = "UNSUPPORTED",
    val compatibilityReason: String = "camera_version_not_read",
    val runtimeProfile: String = "UNSUPPORTED",
    val fingerprintStatus: String = "PENDING",
    val fingerprintDetail: String = "",
    val fingerprintDexSha256: String? = null,
    val fingerprintSignerSha256: List<String> = emptyList(),
    val lsposedLoading: Boolean = false,
    val lsposedStatus: String = "NOT_READ",
    val lsposedSource: String? = null,
    val lsposedMatchedRecords: Int = 0,
    val lsposedInputLines: Int = 0,
    val lsposedTruncated: Boolean = false,
    val lsposedDetail: String = "",
    val lsposedLines: List<String> = emptyList(),
    val appLogs: List<String> = emptyList(),
    val profiles: List<String> = emptyList(),
    val restartBusy: Boolean = false,
    val restartMessage: String? = null
)
