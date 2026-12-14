package com.clearscanner.app.signature

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.capture.boundary.QuadGeometry
import com.clearscanner.app.data.local.db.entity.PageEntity
import com.clearscanner.app.data.local.db.entity.SignatureEntity
import com.clearscanner.app.data.local.files.FileStorageManager
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.imaging.BitmapDownsampler
import com.clearscanner.app.imaging.EdgeDetector
import com.clearscanner.app.imaging.PerspectiveWarper
import com.clearscanner.app.imaging.ImageFilterEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.hypot

/** Longest edge for scanned signature photos (same bound the reference app uses). */
private const val SIGNATURE_SCAN_LONG_EDGE = 1200

@HiltViewModel
class AnnotationViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val signatureRepository: SignatureRepository,
    private val fileStorageManager: FileStorageManager
) : ViewModel() {

    private val pageId: Long = checkNotNull(savedStateHandle["pageId"])
    private var pageEntity: PageEntity? = null

    private val _state = MutableStateFlow(AnnotationUiState())
    val state: StateFlow<AnnotationUiState> = _state.asStateFlow()

    val savedSignatures: StateFlow<List<SignatureEntity>> = signatureRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val undoStack = ArrayDeque<AnnotationLayers>()
    private val redoStack = ArrayDeque<AnnotationLayers>()
    private var activeStroke: InkStroke? = null

    init {
        viewModelScope.launch {
            val page = documentRepository.getPage(pageId)
            if (page == null) {
                _state.update { it.copy(done = true) }
                return@launch
            }
            pageEntity = page
            val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(page.imagePath) }
            _state.update { it.copy(page = bitmap) }
        }
    }

    // ---- History ----

    private fun commit(newLayers: AnnotationLayers) {
        undoStack.addLast(_state.value.layers)
        redoStack.clear()
        _state.update { it.copy(layers = newLayers, canUndo = true, canRedo = false) }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_state.value.layers)
        _state.update { it.copy(layers = previous, canUndo = undoStack.isNotEmpty(), canRedo = true) }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_state.value.layers)
        _state.update { it.copy(layers = next, canUndo = true, canRedo = redoStack.isNotEmpty()) }
    }

    // ---- Tools ----

    fun setMode(mode: ToolMode) = _state.update { it.copy(mode = mode, selectedSignatureId = null) }

    fun setBrushSize(size: Float) = _state.update { it.copy(brushSize = size.coerceIn(BRUSH_SIZE_MIN, BRUSH_SIZE_MAX)) }

    fun setBrushOpacity(opacity: Int) = _state.update { it.copy(brushOpacity = opacity.coerceIn(0, 100)) }

    fun setBrushColor(color: Int) = _state.update { it.copy(brushColor = color) }

    /** Custom colours are kept at the front of the palette, as in the reference app. */
    fun addCustomColor(color: Int) = _state.update { s ->
        s.copy(brushColor = color, palette = listOf(color) + s.palette.filterNot { it == color })
    }

    fun beginStroke(point: PointF) {
        val s = _state.value
        activeStroke = InkStroke(listOf(point), s.brushColor, brushWidthFraction(s.brushSize), s.brushOpacity)
        _state.update { it.copy(layers = it.layers.copy(strokes = it.layers.strokes + activeStroke!!)) }
    }

    fun extendStroke(point: PointF) {
        val stroke = activeStroke ?: return
        val extended = stroke.copy(points = stroke.points + point)
        activeStroke = extended
        _state.update { s -> s.copy(layers = s.layers.copy(strokes = s.layers.strokes.dropLast(1) + extended)) }
    }

    fun endStroke() {
        val stroke = activeStroke ?: return
        activeStroke = null
        val withoutActive = _state.value.layers.copy(strokes = _state.value.layers.strokes.dropLast(1))
        undoStack.addLast(withoutActive)
        redoStack.clear()
        _state.update { it.copy(layers = withoutActive.copy(strokes = withoutActive.strokes + stroke), canUndo = true, canRedo = false) }
    }

    /** Removes every stroke passing within [radiusFraction] of [point] (both in page fractions). */
    fun eraseAt(point: PointF, radiusFraction: Float, aspect: Float) {
        val layers = _state.value.layers
        val kept = layers.strokes.filterNot { stroke ->
            stroke.points.any { p -> hypot(p.x - point.x, (p.y - point.y) / aspect) <= radiusFraction + stroke.widthFraction / 2 }
        }
        if (kept.size != layers.strokes.size) commit(layers.copy(strokes = kept))
    }

    fun sampleColor(point: PointF) {
        val page = _state.value.page ?: return
        val x = (point.x * page.width).toInt().coerceIn(0, page.width - 1)
        val y = (point.y * page.height).toInt().coerceIn(0, page.height - 1)
        addCustomColor(page.getPixel(x, y) or 0xFF000000.toInt())
        _state.update { it.copy(mode = ToolMode.PEN) }
    }

    // ---- Signatures on the page ----

    fun openSheet(sheet: SignatureSheet) = _state.update { it.copy(sheet = sheet) }

    fun placeSignature(signature: SignatureEntity) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(signature.imagePath) } ?: return@launch
            val placed = PlacedSignature(signatureId = signature.id, bitmap = bitmap)
            commit(_state.value.layers.copy(signatures = _state.value.layers.signatures + placed))
            _state.update { it.copy(selectedSignatureId = placed.id, mode = ToolMode.SELECT, sheet = SignatureSheet.NONE) }
        }
    }

    fun selectSignature(id: String?) = _state.update { it.copy(selectedSignatureId = id) }

    private var gestureStart: AnnotationLayers? = null

    /** Start of a move/resize gesture: remember the state so the whole drag is one undo step. */
    fun beginSignatureGesture() { gestureStart = _state.value.layers }

    fun endSignatureGesture() {
        val start = gestureStart ?: return
        gestureStart = null
        if (start != _state.value.layers) {
            undoStack.addLast(start)
            redoStack.clear()
            _state.update { it.copy(canUndo = true, canRedo = false) }
        }
    }

    fun moveSignature(id: String, dx: Float, dy: Float) = updateSignature(id) {
        it.copy(centerX = (it.centerX + dx).coerceIn(0f, 1f), centerY = (it.centerY + dy).coerceIn(0f, 1f))
    }

    fun resizeSignature(id: String, delta: Float) = updateSignature(id) {
        it.copy(widthFraction = (it.widthFraction + delta).coerceIn(0.04f, 1f))
    }

    private fun updateSignature(id: String, change: (PlacedSignature) -> PlacedSignature) = _state.update { s ->
        s.copy(layers = s.layers.copy(signatures = s.layers.signatures.map { if (it.id == id) change(it) else it }))
    }

    fun removeSelectedSignature() {
        val id = _state.value.selectedSignatureId ?: return
        commit(_state.value.layers.copy(signatures = _state.value.layers.signatures.filterNot { it.id == id }))
        _state.update { it.copy(selectedSignatureId = null) }
    }

    fun deleteSavedSignature(signature: SignatureEntity) {
        viewModelScope.launch { signatureRepository.delete(signature) }
    }

    // ---- Creating signatures ----

    fun saveDrawnSignature(strokes: List<List<androidx.compose.ui.geometry.Offset>>, strokeWidthPx: Float, color: Int) {
        val bitmap = SignatureRenderer.render(strokes, strokeWidthPx, color) ?: return
        viewModelScope.launch {
            val saved = signatureRepository.save(bitmap)
            placeSignature(saved)
        }
    }

    fun loadScanSource(uri: Uri) {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            // Full resolution here: the 1200px limit applies to the cropped signature, not the photo.
            val bitmap = withContext(Dispatchers.IO) { BitmapDownsampler.decode(context, uri) }
            if (bitmap == null) {
                _state.update { it.copy(busy = false, message = "تعذر فتح الصورة") }
                return@launch
            }
            val corners = withContext(Dispatchers.Default) {
                runCatching { EdgeDetector.detect(bitmap) }.getOrNull()?.let { QuadGeometry.orderCorners(it) }
                    ?: QuadGeometry.fullQuad(bitmap.width, bitmap.height)
            }
            _state.update { it.copy(busy = false, scanSource = bitmap, scanCorners = corners, sheet = SignatureSheet.SCAN_CROP) }
        }
    }

    fun updateScanCorners(corners: List<PointF>) = _state.update { it.copy(scanCorners = corners) }

    fun confirmScan() {
        val s = _state.value
        val source = s.scanSource ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val signature = withContext(Dispatchers.Default) {
                val cropped = PerspectiveWarper.warp(source, QuadGeometry.orderCorners(s.scanCorners))
                val bounded = BitmapDownsampler.scaleToLongEdge(cropped, SIGNATURE_SCAN_LONG_EDGE)
                val ink = ImageFilterEngine.enhanceSignature(bounded)
                bounded.recycle()
                ImageFilterEngine.trimTransparent(ink)
            }
            val saved = signatureRepository.save(signature)
            _state.update { it.copy(busy = false, scanSource = null, scanCorners = emptyList()) }
            placeSignature(saved)
        }
    }

    fun cancelScan() = _state.update { it.copy(scanSource = null, scanCorners = emptyList(), sheet = SignatureSheet.NONE) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun newCameraUri(): Uri = fileStorageManager.newCameraCaptureUri()

    // ---- Save ----

    /** Burns strokes and signatures into the page image and replaces the page file. */
    fun confirm() {
        val layers = _state.value.layers
        val page = pageEntity
        if (page == null || (layers.strokes.isEmpty() && layers.signatures.isEmpty())) {
            _state.update { it.copy(done = true) }
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val newPath = withContext(Dispatchers.Default) {
                val base = BitmapFactory.decodeFile(page.imagePath, BitmapFactory.Options().apply { inMutable = true })
                    ?: return@withContext null
                renderLayers(Canvas(base), base.width, base.height, layers)
                val file = fileStorageManager.newPageFile()
                file.outputStream().use { base.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                base.recycle()
                file.absolutePath
            }
            if (newPath != null) {
                documentRepository.updatePage(page.copy(imagePath = newPath))
                File(page.imagePath).delete()
            }
            _state.update { it.copy(busy = false, done = true) }
        }
    }

    companion object {
        fun renderLayers(canvas: Canvas, width: Int, height: Int, layers: AnnotationLayers) {
            layers.strokes.forEach { stroke ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.color
                    alpha = stroke.opacity * 255 / 100
                    style = Paint.Style.STROKE
                    strokeWidth = stroke.widthFraction * width
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val path = Path()
                stroke.points.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(p.x * width, p.y * height) else path.lineTo(p.x * width, p.y * height)
                }
                if (stroke.points.size == 1) path.lineTo(stroke.points[0].x * width + 0.1f, stroke.points[0].y * height)
                canvas.drawPath(path, paint)
            }
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            layers.signatures.forEach { sig ->
                val w = width * sig.widthFraction
                val h = w * sig.bitmap.height / sig.bitmap.width
                val left = width * sig.centerX - w / 2f
                val top = height * sig.centerY - h / 2f
                canvas.drawBitmap(sig.bitmap, null, RectF(left, top, left + w, top + h), bitmapPaint)
            }
        }
    }
}
