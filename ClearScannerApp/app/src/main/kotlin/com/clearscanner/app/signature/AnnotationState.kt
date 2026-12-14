package com.clearscanner.app.signature

import android.graphics.Bitmap
import android.graphics.PointF
import java.util.UUID

/** Default pen palette (same 20 colours, same order, as the reference app's markup panel). */
val MarkupPalette: List<Int> = listOf(
    0xFF000000, 0xFF2A2A2A, 0xFF808080, 0xFFB3B3B3, 0xFFE6E6E6,
    0xFFFFFFFF, 0xFF6B5E00, 0xFF6B0100, 0xFFAD0200, 0xFFF44336,
    0xFFE91E63, 0xFFFF2C93, 0xFFFFEB3B, 0xFF007A22, 0xFF4CAF50,
    0xFF00E53F, 0xFF000884, 0xFF000FFF, 0xFF3F51B5, 0xFF2196F3
).map { it.toInt() }

const val BRUSH_SIZE_MIN = 1f
const val BRUSH_SIZE_MAX = 200f

/** Brush width in page pixels per slider unit, relative to a 1000px-wide page. */
fun brushWidthFraction(size: Float): Float = size / 1000f

/** Points are page fractions (0..1) so strokes survive any display size. */
data class InkStroke(
    val points: List<PointF>,
    val color: Int,
    val widthFraction: Float,
    val opacity: Int
)

data class PlacedSignature(
    val id: String = UUID.randomUUID().toString(),
    val signatureId: Long,
    val bitmap: Bitmap,
    val centerX: Float = 0.72f,
    val centerY: Float = 0.82f,
    val widthFraction: Float = 0.3f
)

data class AnnotationLayers(
    val strokes: List<InkStroke> = emptyList(),
    val signatures: List<PlacedSignature> = emptyList()
)

enum class ToolMode { SELECT, PEN, ERASER, EYEDROPPER }

enum class SignatureSheet { NONE, PICKER, DRAW, SCAN_CROP }

data class AnnotationUiState(
    val page: Bitmap? = null,
    val layers: AnnotationLayers = AnnotationLayers(),
    val selectedSignatureId: String? = null,
    val mode: ToolMode = ToolMode.SELECT,
    val brushSize: Float = 10f,
    val brushColor: Int = 0xFFAD0200.toInt(),
    val brushOpacity: Int = 100,
    val palette: List<Int> = MarkupPalette,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val sheet: SignatureSheet = SignatureSheet.NONE,
    val scanSource: Bitmap? = null,
    val scanCorners: List<PointF> = emptyList(),
    val busy: Boolean = false,
    val done: Boolean = false,
    val message: String? = null
)
