package dev.haris.smoothzoom.engine

import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.BezierPoints
import java.lang.reflect.Constructor
import java.util.ArrayList
import java.util.Locale
import kotlin.math.abs

/**
 * Builds an ArrayList of the exact Samsung C2.w shape without changing any Camera2 request.
 * The caller must return this list only from ZoomCurveData.getZoomCurveDataList(II).
 */
object CustomZoomCurveInjector {
    data class Outcome(
        val replacement: ArrayList<Any>?,
        val applied: Boolean,
        val reason: String,
        val detail: String
    )

    fun build(
        nativeResult: Any?,
        fromZoomLevel: Int?,
        toZoomLevel: Int?,
        config: AppConfig,
        sampleClass: Class<*>
    ): Outcome {
        fun skip(reason: String, detail: String = "") = Outcome(null, false, reason, detail)
        if (!config.customEngineEnabled) return skip("disabled")
        val nativeList = nativeResult as? ArrayList<*> ?: return skip("native_result_not_arraylist")
        if (nativeList.size < 2) return skip("native_curve_too_short", "nativeCount=${nativeList.size}")
        val from = fromZoomLevel ?: return skip("missing_from_zoom")
        val to = toZoomLevel ?: return skip("missing_to_zoom")
        if (from <= 0 || to <= 0 || from == to) return skip("invalid_zoom_range", "from=$from to=$to")
        if (sampleClass.name != "C2.w") return skip("unexpected_sample_class", sampleClass.name)

        val startRatio = from / 1000f
        val endRatio = to / 1000f
        val zoomIn = to > from
        val duration = if (zoomIn) config.durationMs else config.zoomOutDurationMs
        val points = if (zoomIn) BezierPoints(config.x1, config.y1, config.x2, config.y2)
            else BezierPoints(config.zoomOutX1, config.zoomOutY1, config.zoomOutX2, config.zoomOutY2)
        val interval = config.sampleIntervalMs
        if (duration !in AppConfig.MIN_DURATION_MS..AppConfig.MAX_DURATION_MS) {
            return skip("invalid_duration", "durationMs=$duration")
        }
        if (interval !in AppConfig.MIN_SAMPLE_INTERVAL_MS..AppConfig.MAX_SAMPLE_INTERVAL_MS) {
            return skip("invalid_sample_interval", "intervalMs=$interval")
        }
        val controlPoints = listOf(points.x1, points.y1, points.x2, points.y2)
        if (controlPoints.any { !it.isFinite() || it !in 0f..1f }) {
            return skip("invalid_bezier_control_points", pointsString(points))
        }

        val generated = try {
            ZoomCurveSampleGenerator.generate(startRatio, endRatio, duration, points, interval)
        } catch (t: Throwable) {
            return skip("generator_rejected", "${t.javaClass.simpleName}:${t.message}")
        }
        if (generated.size < 2) return skip("generated_curve_too_short", "count=${generated.size}")
        if (generated.first().zoomRatio != startRatio || generated.last().zoomRatio != endRatio) {
            return skip("endpoint_mismatch", "first=${generated.first().zoomRatio} last=${generated.last().zoomRatio}")
        }
        val monotonic = generated.zipWithNext().all { (a, b) ->
            if (zoomIn) b.zoomRatio + 0.000001f >= a.zoomRatio else b.zoomRatio - 0.000001f <= a.zoomRatio
        }
        if (!monotonic) return skip("non_monotonic_bezier_schedule")
        if (generated.last().delayToNextMs != 0 || generated.dropLast(1).any { it.delayToNextMs <= 0 }) {
            return skip("invalid_delay_sequence")
        }
        val scheduledDuration = generated.dropLast(1).sumOf { it.delayToNextMs }
        if (scheduledDuration != duration) return skip("duration_mismatch", "expected=$duration actual=$scheduledDuration")

        val constructor: Constructor<*> = try {
            sampleClass.getConstructor(Float::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        } catch (t: Throwable) {
            return skip("sample_constructor_unavailable", "${t.javaClass.simpleName}:${t.message}")
        }
        val ratioField = runCatching { sampleClass.getField("a") }.getOrNull()
            ?: return skip("ratio_field_unavailable")
        val delayField = runCatching { sampleClass.getField("b") }.getOrNull()
            ?: return skip("delay_field_unavailable")
        if (ratioField.type != Float::class.javaPrimitiveType || delayField.type != Int::class.javaPrimitiveType) {
            return skip("sample_field_type_mismatch", "a=${ratioField.type.name} b=${delayField.type.name}")
        }

        // ZoomView's callback multiplies C2.w.a by 1000f and then uses float-to-int
        // truncation. Some decimal zoom levels (for example 1.004x) round one integer
        // below their requested endpoint in IEEE-754. Nudge only the final float by the
        // minimum representable ULPs needed to preserve the exact requested integer level.
        var finalRatio = endRatio
        var finalDeliveredLevel = (finalRatio * 1000f).toInt()
        var ulpAdjustments = 0
        while (finalDeliveredLevel < to && ulpAdjustments < 4) {
            finalRatio = Math.nextUp(finalRatio)
            finalDeliveredLevel = (finalRatio * 1000f).toInt()
            ulpAdjustments++
        }
        if (finalDeliveredLevel != to) {
            return skip("final_zoom_level_not_representable", "requested=$to delivered=$finalDeliveredLevel")
        }

        val replacement = ArrayList<Any>(generated.size)
        try {
            generated.forEachIndexed { index, sample ->
                val ratioToWrite = if (index == generated.lastIndex) finalRatio else sample.zoomRatio
                val instance = constructor.newInstance(ratioToWrite, sample.delayToNextMs)
                val ratioReadback = ratioField.getFloat(instance)
                val delayReadback = delayField.getInt(instance)
                if (abs(ratioReadback - ratioToWrite) > 0.000001f || delayReadback != sample.delayToNextMs) {
                    return skip("sample_constructor_readback_mismatch")
                }
                replacement.add(instance)
            }
        } catch (t: Throwable) {
            return skip("sample_construction_failed", "${t.javaClass.simpleName}:${t.message}")
        }
        val direction = if (zoomIn) "IN" else "OUT"
        val preview = generated.take(3).joinToString { String.format(Locale.US, "%.4f@%d", it.zoomRatio, it.delayToNextMs) }
        val tail = generated.takeLast(2).joinToString { String.format(Locale.US, "%.4f@%d", it.zoomRatio, it.delayToNextMs) }
        val detail = "direction=$direction from=$from to=$to start=${fmt(startRatio)} end=${fmt(endRatio)} " +
            "durationMs=$duration intervalMs=$interval curve=${pointsString(points)} nativeCount=${nativeList.size} " +
            "customCount=${replacement.size} scheduledMs=$scheduledDuration finalDeliveredZoomLevel=$finalDeliveredLevel " +
            "finalUlpAdjustments=$ulpAdjustments head=[$preview] tail=[$tail]"
        return Outcome(replacement, true, "applied", detail)
    }

    private fun fmt(value: Float) = String.format(Locale.US, "%.4f", value)
    private fun pointsString(p: BezierPoints) = "${fmt(p.x1)},${fmt(p.y1)},${fmt(p.x2)},${fmt(p.y2)}"
}
