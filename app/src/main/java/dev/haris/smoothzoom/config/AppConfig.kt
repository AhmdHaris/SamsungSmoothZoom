package dev.haris.smoothzoom.config

import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ZoomCurve { LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, SMOOTH, CUSTOM }

data class Camera17ZoomProfile(
    val durationMs: Int = 650,
    val curve: ZoomCurve = ZoomCurve.EASE_IN_OUT,
    val bezier: BezierPoints = BezierPoints(0.42f, 0f, 0.58f, 1f)
)

data class Camera17ZoomSettings(
    val enabled: Boolean = false,
    val zoomIn: Camera17ZoomProfile = Camera17ZoomProfile(),
    val zoomOut: Camera17ZoomProfile = Camera17ZoomProfile(durationMs = 500),
    val sampleIntervalMs: Int = 16,
    /** Apply the separate Lens Switch profile only to ZoomView.H2 transitions correlated with onLensSelect. */
    val lensTransitionCurveEnabled: Boolean = false
)

data class AppConfig(
    // Legacy v0.3.x fields are retained as the zoom-in profile for import compatibility.
    val durationMs: Int = 650,
    val curve: ZoomCurve = ZoomCurve.EASE_IN_OUT,
    val x1: Float = 0.42f,
    val y1: Float = 0.00f,
    val x2: Float = 0.58f,
    val y2: Float = 1.00f,
    // Lens selection uses a profile separate from Zoom In and Zoom Out; it is not FOV compensation.
    val lensSwitchDurationMs: Int = 300,
    val lensSwitchCurve: ZoomCurve = ZoomCurve.EASE_IN_OUT,
    val lensX1: Float = 0.42f,
    val lensY1: Float = 0.00f,
    val lensX2: Float = 0.58f,
    val lensY2: Float = 1.00f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val profileName: String = "Default",
    // Camera16 custom zoom engine is opt-in. Native Samsung curve remains the default.
    val customEngineEnabled: Boolean = false,
    val sampleIntervalMs: Int = 16,
    // Independent zoom-out profile. Missing fields in v0.3.x JSON receive these defaults.
    val zoomOutDurationMs: Int = 500,
    val zoomOutCurve: ZoomCurve = ZoomCurve.EASE_IN_OUT,
    val zoomOutX1: Float = 0.42f,
    val zoomOutY1: Float = 0.00f,
    val zoomOutX2: Float = 0.58f,
    val zoomOutY2: Float = 1.00f,
    // Camera17 has its own opt-in and curves. Never reuse Camera16 settings for this adapter.
    val camera17: Camera17ZoomSettings = Camera17ZoomSettings()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", CURRENT_SCHEMA_VERSION)
        put("app", "Samsung Smooth Zoom")
        put("durationMs", durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS))
        put("curve", curve.name)
        put("bezier", bezierJson(x1, y1, x2, y2))
        put("zoomOut", JSONObject().apply {
            put("durationMs", zoomOutDurationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS))
            put("curve", zoomOutCurve.name)
            put("bezier", bezierJson(zoomOutX1, zoomOutY1, zoomOutX2, zoomOutY2))
        })
        put("customEngineEnabled", customEngineEnabled)
        put("sampleIntervalMs", sampleIntervalMs.coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS))
        put("lensSwitch", JSONObject().apply {
            put("durationMs", lensSwitchDurationMs.coerceIn(MIN_LENS_DURATION_MS, MAX_LENS_DURATION_MS))
            put("curve", lensSwitchCurve.name)
            put("bezier", bezierJson(lensX1, lensY1, lensX2, lensY2))
        })
        put("camera17", JSONObject().apply {
            put("enabled", camera17.enabled)
            put("sampleIntervalMs", camera17.sampleIntervalMs.coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS))
            put("zoomIn", zoomProfileJson(camera17.zoomIn))
            put("zoomOut", zoomProfileJson(camera17.zoomOut))
            put("lensTransitionCurveEnabled", camera17.lensTransitionCurveEnabled)
        })
        put("themeMode", themeMode.name)
        put("profileName", profileName.take(40))
    }

    /**
     * Restore all zoom/lens tuning to the shipped defaults while keeping the user's
     * appearance preferences intact. Saved named profiles are stored separately and untouched.
     */
    fun resetTuningToDefaults(): AppConfig = AppConfig(
        themeMode = themeMode,
        profileName = "Default"
    )

    fun withPreset(preset: ZoomCurve): AppConfig {
        val points = pointsForPreset(preset, x1, y1, x2, y2)
        return copy(curve = preset, x1 = points.x1, y1 = points.y1, x2 = points.x2, y2 = points.y2)
    }

    fun withControlPoints(points: BezierPoints): AppConfig = copy(
        curve = ZoomCurve.CUSTOM,
        x1 = safeCoordinate(points.x1, 0.42f),
        y1 = safeCoordinate(points.y1, 0.00f),
        x2 = safeCoordinate(points.x2, 0.58f),
        y2 = safeCoordinate(points.y2, 1.00f)
    )

    fun withZoomOutPreset(preset: ZoomCurve): AppConfig {
        val points = pointsForPreset(preset, zoomOutX1, zoomOutY1, zoomOutX2, zoomOutY2)
        return copy(zoomOutCurve = preset, zoomOutX1 = points.x1, zoomOutY1 = points.y1,
            zoomOutX2 = points.x2, zoomOutY2 = points.y2)
    }

    fun withZoomOutControlPoints(points: BezierPoints): AppConfig = copy(
        zoomOutCurve = ZoomCurve.CUSTOM,
        zoomOutX1 = safeCoordinate(points.x1, 0.42f),
        zoomOutY1 = safeCoordinate(points.y1, 0.00f),
        zoomOutX2 = safeCoordinate(points.x2, 0.58f),
        zoomOutY2 = safeCoordinate(points.y2, 1.00f)
    )

    fun withLensSwitchPreset(preset: ZoomCurve): AppConfig {
        val points = pointsForPreset(preset, lensX1, lensY1, lensX2, lensY2)
        return copy(lensSwitchCurve = preset, lensX1 = points.x1, lensY1 = points.y1,
            lensX2 = points.x2, lensY2 = points.y2)
    }

    fun withLensSwitchControlPoints(points: BezierPoints): AppConfig = copy(
        lensSwitchCurve = ZoomCurve.CUSTOM,
        lensX1 = safeCoordinate(points.x1, 0.42f),
        lensY1 = safeCoordinate(points.y1, 0.00f),
        lensX2 = safeCoordinate(points.x2, 0.58f),
        lensY2 = safeCoordinate(points.y2, 1.00f)
    )

    companion object {
        const val MIN_DURATION_MS = 100
        const val MAX_DURATION_MS = 5000
        const val MIN_LENS_DURATION_MS = 100
        const val MAX_LENS_DURATION_MS = 1500
        const val MIN_SAMPLE_INTERVAL_MS = 4
        const val MAX_SAMPLE_INTERVAL_MS = 100
        private const val CURRENT_SCHEMA_VERSION = 5

        private fun bezierJson(x1: Float, y1: Float, x2: Float, y2: Float) = JSONObject().apply {
            put("x1", safeCoordinate(x1, 0.42f).toDouble())
            put("y1", safeCoordinate(y1, 0.00f).toDouble())
            put("x2", safeCoordinate(x2, 0.58f).toDouble())
            put("y2", safeCoordinate(y2, 1.00f).toDouble())
        }

        private fun zoomProfileJson(profile: Camera17ZoomProfile) = JSONObject().apply {
            put("durationMs", profile.durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS))
            put("curve", profile.curve.name)
            put("bezier", bezierJson(profile.bezier.x1, profile.bezier.y1, profile.bezier.x2, profile.bezier.y2))
        }

        private fun pointsForPreset(preset: ZoomCurve, x1: Float, y1: Float, x2: Float, y2: Float) = when (preset) {
            ZoomCurve.LINEAR -> BezierPoints(0f, 0f, 1f, 1f)
            ZoomCurve.EASE_IN -> BezierPoints(0.42f, 0f, 1f, 1f)
            ZoomCurve.EASE_OUT -> BezierPoints(0f, 0f, 0.58f, 1f)
            ZoomCurve.EASE_IN_OUT -> BezierPoints(0.42f, 0f, 0.58f, 1f)
            ZoomCurve.SMOOTH -> BezierPoints(0.42f, 0f, 0.20f, 1f)
            ZoomCurve.CUSTOM -> BezierPoints(x1, y1, x2, y2)
        }

        private fun safeCoordinate(value: Double, fallback: Float): Float =
            if (!value.isFinite()) fallback else value.toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: fallback
        private fun safeCoordinate(value: Float, fallback: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else fallback

        fun fromJson(json: JSONObject): AppConfig {
            val schemaVersion = json.optInt("schemaVersion", -1)
            require(schemaVersion in 1..CURRENT_SCHEMA_VERSION) { "Unsupported config schema: $schemaVersion" }
            val bezier = json.optJSONObject("bezier") ?: JSONObject()
            val zoomOut = json.optJSONObject("zoomOut") ?: JSONObject()
            val zoomOutBezier = zoomOut.optJSONObject("bezier") ?: JSONObject()
            val lensSwitch = json.optJSONObject("lensSwitch") ?: JSONObject()
            val lensBezier = lensSwitch.optJSONObject("bezier") ?: JSONObject()
            val camera17Json = json.optJSONObject("camera17") ?: JSONObject()
            fun parseCurve(raw: String, fallback: ZoomCurve) = runCatching { ZoomCurve.valueOf(raw) }.getOrDefault(fallback)
            fun parseCamera17Profile(raw: JSONObject?, fallback: Camera17ZoomProfile): Camera17ZoomProfile {
                val profile = raw ?: JSONObject()
                val points = profile.optJSONObject("bezier") ?: JSONObject()
                return Camera17ZoomProfile(
                    durationMs = profile.optInt("durationMs", fallback.durationMs).coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                    curve = parseCurve(profile.optString("curve", fallback.curve.name), fallback.curve),
                    bezier = BezierPoints(
                        safeCoordinate(points.optDouble("x1", fallback.bezier.x1.toDouble()), fallback.bezier.x1),
                        safeCoordinate(points.optDouble("y1", fallback.bezier.y1.toDouble()), fallback.bezier.y1),
                        safeCoordinate(points.optDouble("x2", fallback.bezier.x2.toDouble()), fallback.bezier.x2),
                        safeCoordinate(points.optDouble("y2", fallback.bezier.y2.toDouble()), fallback.bezier.y2)
                    )
                )
            }
            val defaultCamera17 = Camera17ZoomSettings()
            return AppConfig(
                durationMs = json.optInt("durationMs", 650).coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                curve = parseCurve(json.optString("curve", ZoomCurve.EASE_IN_OUT.name), ZoomCurve.EASE_IN_OUT),
                x1 = safeCoordinate(bezier.optDouble("x1", 0.42), 0.42f),
                y1 = safeCoordinate(bezier.optDouble("y1", 0.0), 0.00f),
                x2 = safeCoordinate(bezier.optDouble("x2", 0.58), 0.58f),
                y2 = safeCoordinate(bezier.optDouble("y2", 1.0), 1.00f),
                lensSwitchDurationMs = lensSwitch.optInt("durationMs", 300).coerceIn(MIN_LENS_DURATION_MS, MAX_LENS_DURATION_MS),
                lensSwitchCurve = parseCurve(lensSwitch.optString("curve", ZoomCurve.EASE_IN_OUT.name), ZoomCurve.EASE_IN_OUT),
                lensX1 = safeCoordinate(lensBezier.optDouble("x1", 0.42), 0.42f),
                lensY1 = safeCoordinate(lensBezier.optDouble("y1", 0.0), 0.00f),
                lensX2 = safeCoordinate(lensBezier.optDouble("x2", 0.58), 0.58f),
                lensY2 = safeCoordinate(lensBezier.optDouble("y2", 1.0), 1.00f),
                themeMode = runCatching { ThemeMode.valueOf(json.optString("themeMode", ThemeMode.SYSTEM.name)) }.getOrDefault(ThemeMode.SYSTEM),
                profileName = json.optString("profileName", "Default").take(40).ifBlank { "Default" },
                customEngineEnabled = json.optBoolean("customEngineEnabled", false),
                sampleIntervalMs = json.optInt("sampleIntervalMs", 16).coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS),
                zoomOutDurationMs = zoomOut.optInt("durationMs", 500).coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
                zoomOutCurve = parseCurve(zoomOut.optString("curve", ZoomCurve.EASE_IN_OUT.name), ZoomCurve.EASE_IN_OUT),
                zoomOutX1 = safeCoordinate(zoomOutBezier.optDouble("x1", 0.42), 0.42f),
                zoomOutY1 = safeCoordinate(zoomOutBezier.optDouble("y1", 0.0), 0.00f),
                zoomOutX2 = safeCoordinate(zoomOutBezier.optDouble("x2", 0.58), 0.58f),
                zoomOutY2 = safeCoordinate(zoomOutBezier.optDouble("y2", 1.0), 1.00f),
                camera17 = Camera17ZoomSettings(
                    enabled = camera17Json.optBoolean("enabled", false),
                    zoomIn = parseCamera17Profile(camera17Json.optJSONObject("zoomIn"), defaultCamera17.zoomIn),
                    zoomOut = parseCamera17Profile(camera17Json.optJSONObject("zoomOut"), defaultCamera17.zoomOut),
                    sampleIntervalMs = camera17Json.optInt("sampleIntervalMs", defaultCamera17.sampleIntervalMs)
                        .coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS),
                    lensTransitionCurveEnabled = camera17Json.optBoolean("lensTransitionCurveEnabled", false)
                )
            )
        }
    }
}

data class BezierPoints(val x1: Float, val y1: Float, val x2: Float, val y2: Float)
