package dev.haris.smoothzoom.hook

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import java.util.LinkedHashMap
import java.util.Locale

/**
 * Read-only observations of Samsung Camera's own preview surfaces.
 * SurfaceView callbacks report lifecycle/size only; TextureView updates report consumed texture
 * updates when that backend is selected. Neither path proves SurfaceFlinger presentation.
 */
internal object PreviewSurfaceObserver {
    private const val TEXTURE_SAMPLE_EVERY = 30L
    private const val TEXTURE_GAP_CANDIDATE_NS = 100_000_000L
    private const val MAX_TEXTURES = 4

    private data class TextureState(
        var updates: Long = 0L,
        var lastTimestampNs: Long? = null,
        var lastArrivalElapsedRealtimeNs: Long? = null
    )

    private val textureStates = LinkedHashMap<Int, TextureState>(8, 0.75f, true)
    @Volatile private var lastSurfaceHolderSurface: Surface? = null

    fun describeSurfaceHolderEvent(event: String, args: List<Any?>): String {
        val holder = args.firstOrNull() as? SurfaceHolder
        val surface = runCatching { holder?.surface }.getOrNull()
        val frame = runCatching { holder?.surfaceFrame }.getOrNull()
        val dimensions = frame?.let { "${it.width()}x${it.height()}" } ?: "unavailable"
        val surfaceId = surface?.let { Integer.toHexString(System.identityHashCode(it)) }
        if (event == "surfaceDestroyed") lastSurfaceHolderSurface = null
        else if (surface != null) lastSurfaceHolderSurface = surface
        val format = if (event == "surfaceChanged") args.getOrNull(1)?.toString() ?: "unavailable" else "n/a"
        val width = if (event == "surfaceChanged") args.getOrNull(2)?.toString() ?: "unavailable" else "n/a"
        val height = if (event == "surfaceChanged") args.getOrNull(3)?.toString() ?: "unavailable" else "n/a"
        return "event=$event holderId=${holder?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "unavailable"} " +
            "surfaceId=${surfaceId ?: "unavailable"} " +
            "surfaceValid=${runCatching { surface?.isValid }.getOrNull() ?: "unavailable"} " +
            "holderFrame=${dimensions} format=$format width=$width height=$height"
    }

    fun describeCurrentPreviewSurface(cameraId: Any?, result: Any?): String {
        val surface = result as? Surface
        val cameraName = when (cameraId) {
            is Enum<*> -> cameraId.name
            null -> "null"
            else -> cameraId.toString()
        }
        val surfaceId = surface?.let { Integer.toHexString(System.identityHashCode(it)) }
        val lastHolderSurface = lastSurfaceHolderSurface
        val holderMatch = when {
            surface == null -> "unknown:no-surface"
            lastHolderSurface == null -> "unknown:holder-not-seen"
            surface === lastHolderSurface -> "true"
            else -> "false"
        }
        return "requestedCameraId=$cameraName resultSurfaceId=${surfaceId ?: "unavailable"} " +
            "surfaceValid=${runCatching { surface?.isValid }.getOrNull() ?: "unavailable"} " +
            "sameJavaSurfaceObjectAsLastHolder=$holderMatch resultType=${result?.javaClass?.name ?: "null"}"
    }

    /** Raw SurfaceTexture timestamp from a callback already invoked by Samsung Camera.
     * Its clock domain is intentionally not compared with System.nanoTime here.
     */
    fun readTextureTimestampNs(args: List<Any?>): Long? {
        val texture = args.firstOrNull() as? SurfaceTexture ?: return null
        return runCatching { texture.timestamp }.getOrNull()
    }

    /** Returns null for sampled-out texture updates to prevent one log line per preview frame. */
    fun observeTextureEvent(event: String, args: List<Any?>): String? {
        val texture = args.firstOrNull() as? SurfaceTexture ?: return "event=$event texture=unavailable"
        val textureKey = System.identityHashCode(texture)
        val arrivalElapsedRealtimeNs = SystemClock.elapsedRealtimeNanos()
        val timestampNs = runCatching { texture.timestamp }.getOrNull()
        val width = when (event) {
            "onSurfaceTextureAvailable", "onSurfaceTextureSizeChanged" -> args.getOrNull(1)?.toString() ?: "?"
            else -> "n/a"
        }
        val height = when (event) {
            "onSurfaceTextureAvailable", "onSurfaceTextureSizeChanged" -> args.getOrNull(2)?.toString() ?: "?"
            else -> "n/a"
        }

        var message: String? = null
        synchronized(textureStates) {
            val state = textureStates.getOrPut(textureKey) { TextureState() }
            if (event == "onSurfaceTextureUpdated") {
                val previousTimestamp = state.lastTimestampNs
                val timestampDelta = if (timestampNs != null && previousTimestamp != null) timestampNs - previousTimestamp else null
                val arrivalDelta = state.lastArrivalElapsedRealtimeNs?.let { arrivalElapsedRealtimeNs - it }
                state.updates++
                val regression = timestampDelta?.let { it <= 0L } ?: false
                val gapCandidate = timestampDelta?.let { it > TEXTURE_GAP_CANDIDATE_NS } ?: false
                val shouldLog = state.updates == 1L || regression || gapCandidate || state.updates % TEXTURE_SAMPLE_EVERY == 0L
                if (shouldLog) {
                    message = "event=$event backend=TextureView textureId=${Integer.toHexString(textureKey)} " +
                        "update=${state.updates} surfaceTimestampNs=${timestampNs ?: "unavailable"} " +
                        "surfaceTimestampDeltaMs=${timestampDelta?.let(::formatMs) ?: "first"} " +
                        "callbackArrivalElapsedRealtimeNs=$arrivalElapsedRealtimeNs " +
                        "callbackArrivalDeltaMs=${arrivalDelta?.let(::formatMs) ?: "first"} " +
                        "timestampRegression=$regression timestampGapCandidate=$gapCandidate"
                }
                if (timestampNs != null && timestampNs > 0L) state.lastTimestampNs = timestampNs
                state.lastArrivalElapsedRealtimeNs = arrivalElapsedRealtimeNs
            } else {
                message = "event=$event backend=TextureView textureId=${Integer.toHexString(textureKey)} " +
                    "surfaceTimestampNs=${timestampNs ?: "unavailable"} width=$width height=$height " +
                    "callbackArrivalElapsedRealtimeNs=$arrivalElapsedRealtimeNs"
                if (event == "onSurfaceTextureDestroyed") textureStates.remove(textureKey)
            }

            while (textureStates.size > MAX_TEXTURES) {
                val iterator = textureStates.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                } else break
            }
        }
        return message
    }

    private fun formatMs(nanos: Long): String = String.format(Locale.US, "%.3f", nanos / 1_000_000.0)
}
