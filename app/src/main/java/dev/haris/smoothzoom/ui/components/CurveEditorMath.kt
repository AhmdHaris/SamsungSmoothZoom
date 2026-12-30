package dev.haris.smoothzoom.ui.components

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.util.UniversalCubicBezier
import kotlin.math.abs
import kotlin.math.hypot

/** Pure geometry and validation shared by the editor UI and its unit tests. */
internal object CurveEditorMath {
    enum class Handle { FIRST, SECOND }

    data class NormalizedPoint(val x: Float, val y: Float)

    fun graphPoint(positionX: Float, positionY: Float, width: Float, height: Float): NormalizedPoint? {
        if (!positionX.isFinite() || !positionY.isFinite() || !width.isFinite() || !height.isFinite() ||
            width <= 0f || height <= 0f
        ) return null
        return NormalizedPoint(
            x = (positionX / width).coerceIn(0f, 1f),
            y = (1f - positionY / height).coerceIn(0f, 1f)
        )
    }

    fun screenPoint(point: NormalizedPoint, width: Float, height: Float): NormalizedPoint =
        NormalizedPoint(point.x * width, (1f - point.y) * height)

    fun nearestHandle(
        points: BezierPoints,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        thresholdPx: Float
    ): Handle? {
        if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite() ||
            width <= 0f || height <= 0f || !thresholdPx.isFinite() || thresholdPx < 0f
        ) return null
        val p1 = screenPoint(NormalizedPoint(points.x1, points.y1), width, height)
        val p2 = screenPoint(NormalizedPoint(points.x2, points.y2), width, height)
        val d1 = hypot((x - p1.x).toDouble(), (y - p1.y).toDouble()).toFloat()
        val d2 = hypot((x - p2.x).toDouble(), (y - p2.y).toDouble()).toFloat()
        val nearest = minOf(d1, d2)
        if (!nearest.isFinite() || nearest > thresholdPx) return null
        return if (d1 <= d2) Handle.FIRST else Handle.SECOND
    }

    /**
     * Move one control handle while preserving the runtime's exact monotonicity contract.
     * Invalid candidates are rejected rather than written and later silently ignored by the hook.
     */
    fun moveHandle(
        points: BezierPoints,
        handle: Handle,
        normalized: NormalizedPoint
    ): BezierPoints? {
        if (!normalized.x.isFinite() || !normalized.y.isFinite()) return null
        val candidate = when (handle) {
            Handle.FIRST -> points.copy(x1 = normalized.x.coerceIn(0f, 1f), y1 = normalized.y.coerceIn(0f, 1f))
            Handle.SECOND -> points.copy(x2 = normalized.x.coerceIn(0f, 1f), y2 = normalized.y.coerceIn(0f, 1f))
        }
        return candidate.takeIf { isValid(it) }
    }

    fun isValid(points: BezierPoints): Boolean = runCatching {
        UniversalCubicBezier.validate(points)
    }.isSuccess

    fun evaluate(points: BezierPoints, elapsedFraction: Float): Float =
        UniversalCubicBezier.transform(elapsedFraction, points)

    fun almostEqual(a: Float, b: Float, tolerance: Float = 1e-5f): Boolean = abs(a - b) <= tolerance
}

