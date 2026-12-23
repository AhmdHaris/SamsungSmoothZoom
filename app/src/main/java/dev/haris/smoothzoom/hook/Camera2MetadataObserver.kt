package dev.haris.smoothzoom.hook

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.util.concurrent.ConcurrentHashMap

/**
 * Read-only observer for the public Camera2 logical/physical camera topology and timestamp clock.
 * It hooks only CameraManager calls already made by Samsung Camera; it never opens a camera or
 * requests additional characteristics from the framework.
 */
internal object Camera2MetadataObserver {
    private data class CameraInfo(
        val physicalIds: Set<String>,
        val timestampSource: Int?
    )

    private val cameraInfoById = ConcurrentHashMap<String, CameraInfo>()
    private val loggedLogicalIds = ConcurrentHashMap.newKeySet<String>()

    /** Returns the number of observer hook registrations that failed (0..2). */
    fun install(module: XposedModule): Int {
        var installed = 0
        try {
            val managerClass = CameraManager::class.java
            val idsMethod = managerClass.getDeclaredMethod("getCameraIdList")
            module.hook(idsMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val ids = result as? Array<*>
                    TraceLog.i("CAMERA2_TOPOLOGY", "getCameraIdList result=${ids?.filterIsInstance<String>() ?: "unavailable"}")
                    result
                }
            installed++
            TraceLog.i("HOOK", "registered camera2.camera.id.list -> ${idsMethod.declaringClass.name}#${idsMethod.name}()")
        } catch (t: Throwable) {
            TraceLog.e("HOOK", "failed camera2.camera.id.list: ${t.javaClass.simpleName}: ${t.message}", t)
        }

        try {
            val managerClass = CameraManager::class.java
            val characteristicsMethod = managerClass.getDeclaredMethod("getCameraCharacteristics", String::class.java)
            module.hook(characteristicsMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val cameraId = chain.args.firstOrNull() as? String
                    val characteristics = result as? CameraCharacteristics
                    if (cameraId != null && characteristics != null && loggedLogicalIds.add(cameraId)) {
                        describeCharacteristics(cameraId, characteristics)
                    }
                    result
                }
            installed++
            TraceLog.i("HOOK", "registered camera2.camera.characteristics -> ${characteristicsMethod.declaringClass.name}#${characteristicsMethod.name}(String)")
        } catch (t: Throwable) {
            TraceLog.e("HOOK", "failed camera2.camera.characteristics: ${t.javaClass.simpleName}: ${t.message}", t)
        }
        val failures = 2 - installed
        TraceLog.i("HOOK", "Camera2 metadata observer installed=$installed/2 failures=$failures")
        return failures
    }

    fun matchPhysicalId(physicalId: String?): String {
        if (physicalId.isNullOrBlank()) return "camera2Match=not-available"
        val matches = cameraInfoById.entries
            .filter { (_, info) -> physicalId in info.physicalIds }
            .map { it.key }
            .sorted()
        return when {
            matches.isNotEmpty() -> "camera2Match=physical:$physicalId belongsToLogical=${matches.joinToString(",")}"
            cameraInfoById.isNotEmpty() -> "camera2Match=no-exact-match:$physicalId"
            else -> "camera2Match=topology-not-captured"
        }
    }

    /** Timestamp-source metadata for a camera ID already queried by Samsung Camera. */
    fun timestampSourceForCameraId(cameraId: String?): String {
        if (cameraId.isNullOrBlank()) return "unavailable:no-camera-id"
        val source = cameraInfoById[cameraId]?.timestampSource
            ?: return "unavailable:not-captured"
        return describeTimestampSource(source)
    }

    private fun describeCharacteristics(cameraId: String, characteristics: CameraCharacteristics) {
        val facing = runCatching { characteristics.get(CameraCharacteristics.LENS_FACING) }.getOrNull()
        val focalLengths = runCatching {
            characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString(prefix = "[", postfix = "]")
        }.getOrNull() ?: "unavailable"
        val capabilities = runCatching {
            characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList()
        }.getOrNull()
        val logicalMultiCamera = if (Build.VERSION.SDK_INT >= 28) {
            capabilities?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        } else null
        val physicalIds = if (Build.VERSION.SDK_INT >= 28) {
            runCatching { characteristics.physicalCameraIds.toSet() }.getOrNull().orEmpty()
        } else emptySet()
        val timestampSource = runCatching {
            characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)
        }.getOrNull()
        cameraInfoById[cameraId] = CameraInfo(physicalIds, timestampSource)
        TraceLog.i(
            "CAMERA2_TOPOLOGY",
            "cameraId=$cameraId lensFacing=${describeFacing(facing)} focalLengthsMm=$focalLengths " +
                "logicalMultiCamera=$logicalMultiCamera physicalCameraIds=${physicalIds.sorted()} " +
                "sensorTimestampSource=${timestampSource?.let(::describeTimestampSource) ?: "unavailable"} " +
                "capabilities=${capabilities ?: "unavailable"}"
        )
    }

    private fun describeFacing(value: Int?): String = when (value) {
        CameraCharacteristics.LENS_FACING_BACK -> "BACK(1)"
        CameraCharacteristics.LENS_FACING_FRONT -> "FRONT(0)"
        CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL(2)"
        null -> "unavailable"
        else -> "UNKNOWN($value)"
    }

    private fun describeTimestampSource(value: Int): String = when (value) {
        CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN -> "UNKNOWN(0)"
        CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME -> "REALTIME(1)"
        else -> "UNRECOGNIZED($value)"
    }
}
