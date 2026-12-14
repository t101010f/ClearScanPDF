package com.clearscanner.app.capture.boundary

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

private val HandleGreen = Color(0xFF2ECC40)
private val HandleFill = Color(0x662ECC40)

/**
 * Shows [bitmap] fitted to the available space with a draggable crop quadrilateral.
 * Handles 0..3 are corners (TL, TR, BR, BL); 4..7 are edge midpoints, which move both
 * adjacent corners together. [corners] are in bitmap pixel coordinates.
 */
@Composable
fun QuadOverlay(
    bitmap: Bitmap,
    corners: List<PointF>,
    onCornersChange: (List<PointF>) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentCorners by rememberUpdatedState(corners)
    val currentOnChange by rememberUpdatedState(onCornersChange)
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val touchSlopPx = with(density) { 40.dp.toPx() }
    val cornerRadiusPx = with(density) { 13.dp.toPx() }
    val edgeHalfPx = with(density) { 11.dp.toPx() }

    // Pixel math below assumes x grows to the right; the app itself is RTL.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    BoxWithConstraints(modifier = modifier) {
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()
        val scale = minOf(containerW / bitmap.width, containerH / bitmap.height)
        val drawnW = bitmap.width * scale
        val drawnH = bitmap.height * scale
        val left = (containerW - drawnW) / 2f
        val top = (containerH - drawnH) / 2f

        fun toScreen(p: PointF) = Offset(left + p.x * scale, top + p.y * scale)

        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .offset(x = with(density) { left.toDp() }, y = with(density) { top.toDp() })
                .size(with(density) { drawnW.toDp() }, with(density) { drawnH.toDp() })
        )

        var activeHandle by remember { mutableIntStateOf(-1) }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap, scale, left, top) {
                    detectDragGestures(
                        onDragStart = { touch ->
                            val c = currentCorners
                            val handles = c.map { toScreen(it) } + (0 until 4).map { i ->
                                val a = toScreen(c[i]); val b = toScreen(c[(i + 1) % 4])
                                Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                            }
                            val nearest = handles.indices.minBy { i ->
                                hypot(handles[i].x - touch.x, handles[i].y - touch.y)
                            }
                            val dist = hypot(handles[nearest].x - touch.x, handles[nearest].y - touch.y)
                            activeHandle = if (dist <= touchSlopPx) nearest else -1
                        },
                        onDragEnd = { activeHandle = -1 },
                        onDragCancel = { activeHandle = -1 },
                        onDrag = { change, drag ->
                            val handle = activeHandle
                            if (handle < 0) return@detectDragGestures
                            change.consume()
                            val dx = drag.x / scale
                            val dy = drag.y / scale
                            val moved = currentCorners.toMutableList()
                            val affected = if (handle < 4) listOf(handle) else listOf(handle - 4, (handle - 3) % 4)
                            affected.forEach { i ->
                                moved[i] = QuadGeometry.clamp(
                                    PointF(moved[i].x + dx, moved[i].y + dy), bitmap.width, bitmap.height
                                )
                            }
                            currentOnChange(moved)
                        }
                    )
                }
        ) {
            val pts = corners.map { toScreen(it) }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1..3) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, HandleGreen, style = Stroke(width = 3.dp.toPx()))

            pts.forEachIndexed { i, p ->
                val r = if (i == activeHandle) cornerRadiusPx * 1.3f else cornerRadiusPx
                drawCircle(HandleFill, r, p)
                drawCircle(HandleGreen, r, p, style = Stroke(width = 2.5.dp.toPx()))
            }
            for (i in 0 until 4) {
                val a = pts[i]; val b = pts[(i + 1) % 4]
                val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                val half = if (i + 4 == activeHandle) edgeHalfPx * 1.3f else edgeHalfPx
                val topLeft = Offset(mid.x - half, mid.y - half)
                drawRect(HandleFill, topLeft, Size(half * 2, half * 2))
                drawRect(HandleGreen, topLeft, Size(half * 2, half * 2), style = Stroke(width = 2.5.dp.toPx()))
            }
        }
    }
    }
}
