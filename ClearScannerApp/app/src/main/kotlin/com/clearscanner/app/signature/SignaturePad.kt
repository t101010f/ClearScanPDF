package com.clearscanner.app.signature

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.ceil
import kotlin.math.floor

/** Free-hand drawing surface. Strokes are raw point lists so they can be re-rendered for export. */
@Composable
fun SignaturePadCanvas(
    strokes: List<List<Offset>>,
    onStrokesChange: (List<List<Offset>>) -> Unit,
    strokeWidthPx: Float,
    modifier: Modifier = Modifier,
    inkColor: Color = Color.Black
) {
    val latestStrokes by rememberUpdatedState(strokes)
    val onChange by rememberUpdatedState(onStrokesChange)
    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { point -> onChange(latestStrokes + listOf(listOf(point, point + Offset(0.5f, 0.5f)))) }
            }
            .pointerInput(Unit) {
                var base = emptyList<List<Offset>>()
                var current = emptyList<Offset>()
                detectDragGestures(
                    onDragStart = {
                        base = latestStrokes
                        current = listOf(it)
                        onChange(base + listOf(current))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        current = current + change.position
                        onChange(base + listOf(current))
                    }
                )
            }
    ) {
        strokes.forEach { points ->
            if (points.isEmpty()) return@forEach
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(path, inkColor, style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

object SignatureRenderer {
    /** Renders strokes onto a transparent bitmap cropped to the ink's bounding box. */
    fun render(strokes: List<List<Offset>>, strokeWidthPx: Float, inkColor: Int = android.graphics.Color.BLACK): Bitmap? {
        val points = strokes.flatten()
        if (points.isEmpty()) return null
        val pad = strokeWidthPx
        val minX = floor(points.minOf { it.x } - pad)
        val minY = floor(points.minOf { it.y } - pad)
        val maxX = ceil(points.maxOf { it.x } + pad)
        val maxY = ceil(points.maxOf { it.y } + pad)
        val width = (maxX - minX).toInt().coerceAtLeast(1)
        val height = (maxY - minY).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply {
            color = inkColor
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
        strokes.forEach { stroke ->
            if (stroke.isEmpty()) return@forEach
            val path = android.graphics.Path().apply {
                moveTo(stroke.first().x - minX, stroke.first().y - minY)
                stroke.drop(1).forEach { lineTo(it.x - minX, it.y - minY) }
            }
            canvas.drawPath(path, paint)
        }
        return bitmap
    }
}
