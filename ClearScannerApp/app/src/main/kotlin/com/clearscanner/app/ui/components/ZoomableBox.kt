package com.clearscanner.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Pinch to zoom (1×–5×) around the fingers, drag to pan while zoomed, double tap to zoom in / reset.
 * Gestures are consumed only with two fingers or while zoomed, so at normal size a one-finger swipe
 * still reaches the surrounding pager. [onZoomedChange] tells the caller to lock paging while zoomed.
 */
@Composable
fun ZoomableBox(
    modifier: Modifier = Modifier,
    onZoomedChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val notify by rememberUpdatedState(onZoomedChange)

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    fun apply(newScale: Float, newOffset: Offset) {
        val wasZoomed = scale > 1f
        scale = newScale
        offset = if (newScale <= 1f) Offset.Zero else clamp(newOffset, newScale)
        if (wasZoomed != (scale > 1f)) notify(scale > 1f)
    }

    Box(
        modifier = modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1f) {
                        apply(1f, Offset.Zero)
                    } else {
                        // Keep the tapped point under the finger.
                        val c = tap - Offset(size.width / 2f, size.height / 2f)
                        apply(DOUBLE_TAP_ZOOM, c * (1f - DOUBLE_TAP_ZOOM))
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // The centroid only counts fingers down now and before; it is unspecified on the
                        // event where the last finger lifts, and using it there would crash.
                        val centroid = event.calculateCentroid(useCurrent = false)
                        if (fingers >= 1 && centroid.isSpecified && (fingers >= 2 || scale > 1f)) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            val applied = newScale / scale
                            val c = centroid - Offset(size.width / 2f, size.height / 2f)
                            val newOffset = (offset - c) * applied + c + pan
                            if (!newScale.isNaN() && !newOffset.x.isNaN() && !newOffset.y.isNaN()) apply(newScale, newOffset)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center
    ) { content() }
}
