package dev.haris.smoothzoom.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.ui.SszPalette

/** Direct-manipulation G2 curve editor. The plotted path is the actual parametric cubic. */
@Composable
internal fun BezierCurveEditor(
    points: BezierPoints,
    previewElapsed: Float? = null,
    modifier: Modifier = Modifier,
    onPointsChange: (BezierPoints) -> Unit,
    onEditFinished: () -> Unit
) {
    val latestPoints by rememberUpdatedState(points)
    val latestChange by rememberUpdatedState(onPointsChange)
    val latestFinished by rememberUpdatedState(onEditFinished)
    val valid = remember(points) { CurveEditorMath.isValid(points) }
    val primary = SszPalette.current.accent
    val foreground = SszPalette.current.primaryText
    val subtle = SszPalette.current.secondaryText
    val outline = SszPalette.current.separator

    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(196.dp)
                .pointerInput(Unit) {
                    var activeHandle: CurveEditorMath.Handle? = null
                    val threshold = 32.dp.toPx()
                    detectDragGestures(
                        onDragStart = { position ->
                            activeHandle = CurveEditorMath.nearestHandle(
                                latestPoints, position.x, position.y,
                                size.width.toFloat(), size.height.toFloat(), threshold
                            )
                        },
                        onDrag = { change, _ ->
                            val handle = activeHandle ?: return@detectDragGestures
                            val normalized = CurveEditorMath.graphPoint(
                                change.position.x, change.position.y,
                                size.width.toFloat(), size.height.toFloat()
                            ) ?: return@detectDragGestures
                            val candidate = CurveEditorMath.moveHandle(latestPoints, handle, normalized)
                            if (candidate != null) {
                                change.consume()
                                latestChange(candidate)
                            }
                        },
                        onDragEnd = {
                            if (activeHandle != null) latestFinished()
                            activeHandle = null
                        },
                        onDragCancel = {
                            if (activeHandle != null) latestFinished()
                            activeHandle = null
                        }
                    )
                }
        ) {
            val width = size.width
            val height = size.height
            val p0 = Offset(0f, height)
            val p1 = Offset(points.x1 * width, (1f - points.y1) * height)
            val p2 = Offset(points.x2 * width, (1f - points.y2) * height)
            val p3 = Offset(width, 0f)

            // Four-by-four normalized grid, sharing exact graph bounds with pointer mapping.
            for (step in 0..4) {
                val x = width * step / 4f
                val y = height * step / 4f
                drawLine(outline.copy(alpha = 0.30f), Offset(x, 0f), Offset(x, height), 1.dp.toPx())
                drawLine(outline.copy(alpha = 0.30f), Offset(0f, y), Offset(width, y), 1.dp.toPx())
            }

            drawLine(subtle.copy(alpha = 0.72f), p0, p1, 1.4.dp.toPx(), StrokeCap.Round)
            drawLine(subtle.copy(alpha = 0.72f), p3, p2, 1.4.dp.toPx(), StrokeCap.Round)

            val curve = Path().apply {
                moveTo(p0.x, p0.y)
                cubicTo(p1.x, p1.y, p2.x, p2.y, p3.x, p3.y)
            }
            drawPath(curve, primary.copy(alpha = 0.13f), style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round))
            drawPath(curve, primary, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

            // Endpoints and control handles have separate visual weights and hit targets.
            drawCircle(foreground.copy(alpha = 0.7f), 5.dp.toPx(), p0)
            drawCircle(foreground.copy(alpha = 0.7f), 5.dp.toPx(), p3)
            drawCircle(primary.copy(alpha = 0.18f), 17.dp.toPx(), p1)
            drawCircle(primary, 8.dp.toPx(), p1)
            drawCircle(primary.copy(alpha = 0.18f), 17.dp.toPx(), p2)
            drawCircle(primary, 8.dp.toPx(), p2)

            previewElapsed?.takeIf { valid && it.isFinite() }?.let { elapsed ->
                val normalizedX = elapsed.coerceIn(0f, 1f)
                val normalizedY = CurveEditorMath.evaluate(points, normalizedX)
                val previewPoint = Offset(normalizedX * width, (1f - normalizedY) * height)
                drawCircle(primary.copy(alpha = 0.18f), 13.dp.toPx(), previewPoint)
                drawCircle(foreground, 5.dp.toPx(), previewPoint)
            }
        }
    }
}
