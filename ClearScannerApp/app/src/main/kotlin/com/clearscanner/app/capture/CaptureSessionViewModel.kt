package com.clearscanner.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.capture.boundary.QuadGeometry
import com.clearscanner.app.data.local.files.FileStorageManager
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.domain.usecase.CreateDocumentFromScan
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.imaging.BitmapDownsampler
import com.clearscanner.app.share.GallerySaver
import com.clearscanner.app.translate.PageTranslator
import com.clearscanner.app.translate.TranslationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import com.clearscanner.app.imaging.EdgeDetector
import com.clearscanner.app.imaging.ImageFilterEngine
import com.clearscanner.app.imaging.PerspectiveWarper
import com.clearscanner.app.imaging.ScanMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

private const val PREVIEW_LONG_EDGE = 1200

@HiltViewModel
class CaptureSessionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val fileStorageManager: FileStorageManager,
    private val documentRepository: DocumentRepository,
    private val createDocumentFromScan: CreateDocumentFromScan,
    private val settingsRepository: SettingsRepository,
    val pageTranslator: PageTranslator
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val source: CaptureSource = CaptureSource.valueOf(savedStateHandle["source"] ?: CaptureSource.CAMERA.name)
    private val appendToDocumentId: Long? = (savedStateHandle.get<Long>("appendTo") ?: -1L).takeIf { it > 0 }
    /** Viewer page (0-based) after which new pages go; -1 appends at the end. */
    val insertAfter: Int = savedStateHandle.get<Int>("insertAfter") ?: -1
    private val editPageId: Long? = (savedStateHandle.get<Long>("pageId") ?: -1L).takeIf { it > 0 }
    private val folderId: Long? = (savedStateHandle.get<Long>("folderId") ?: -1L).takeIf { it > 0 }

    private val _state = MutableStateFlow(CaptureSessionState())
    val state: StateFlow<CaptureSessionState> = _state.asStateFlow()

    private val pendingUris = ArrayDeque<Uri>()
    private var warped: Bitmap? = null
    private var previewBase: Bitmap? = null
    private var editingPageIndex: Int? = null
    private var previewJob: Job? = null

    init {
        if (source == CaptureSource.EDIT_PAGE && editPageId != null) {
            viewModelScope.launch {
                val page = documentRepository.getPage(editPageId)
                if (page == null) _state.update { it.copy(cancelled = true) }
                else addSources(listOf(Uri.fromFile(File(page.imagePath))), fullFrame = true)
            }
        }
    }

    /** Camera toggle: saves the choice and, when turned on, downloads the Arabic model right away. */
    fun onTranslateToggled(on: Boolean) {
        viewModelScope.launch {
            settingsRepository.setTranslateOnCapture(on)
            if (!on) return@launch
            if (pageTranslator.isModelDownloaded()) return@launch
            _state.update { it.copy(error = "جارٍ تنزيل نموذج الترجمة العربية (نحو 30 ميجابايت). تابع التقدّم من الإعدادات ثم الترجمة") }
            try {
                pageTranslator.ensureModel()
                _state.update { it.copy(error = "تم تنزيل نموذج الترجمة، الترجمة جاهزة") }
            } catch (e: TranslationException) {
                settingsRepository.setTranslateOnCapture(false)
                _state.update { it.copy(error = (e.message ?: "تعذّر تنزيل نموذج الترجمة") + " — التفاصيل في الإعدادات ثم الترجمة") }
            }
        }
    }

    fun addSources(uris: List<Uri>, fullFrame: Boolean = false) {
        if (uris.isEmpty()) {
            if (_state.value.pages.isEmpty() && _state.value.source == null) {
                _state.update { it.copy(cancelled = true) }
            }
            return
        }
        pendingUris.addAll(uris)
        loadNext(fullFrame)
    }

    private fun loadNext(fullFrame: Boolean = false) {
        val uri = pendingUris.removeFirstOrNull()
        if (uri == null) {
            _state.update { it.copy(step = CaptureStep.ADD_MORE, source = null, busy = false) }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { BitmapDownsampler.decode(context, uri, settingsRepository.current().imageQuality.longEdge) }
            if (bitmap == null) {
                _state.update { it.copy(busy = false, error = "تعذر فتح الصورة") }
                loadNext(fullFrame)
                return@launch
            }
            val corners = if (fullFrame) QuadGeometry.fullQuad(bitmap.width, bitmap.height)
            else withContext(Dispatchers.Default) { autoQuad(bitmap) }
            _state.update {
                it.copy(step = CaptureStep.BOUNDARY, source = bitmap, sourceUri = uri, corners = corners, busy = false)
            }
        }
    }

    // ---- Boundary step ----

    fun updateCorners(corners: List<PointF>) = _state.update { it.copy(corners = corners) }

    fun resetCornersToFullFrame() {
        val src = _state.value.source ?: return
        _state.update { it.copy(corners = QuadGeometry.fullQuad(src.width, src.height)) }
    }

    fun resetCornersToDefault() {
        val src = _state.value.source ?: return
        viewModelScope.launch {
            val corners = withContext(Dispatchers.Default) { autoQuad(src) }
            _state.update { it.copy(corners = corners) }
        }
    }

    /** Detected document outline, or the whole image (never a lossy guess like an inset). */
    private fun autoQuad(bitmap: Bitmap): List<PointF> =
        runCatching { EdgeDetector.detect(bitmap) }.getOrNull()?.let { QuadGeometry.orderCorners(it) }
            ?: QuadGeometry.fullQuad(bitmap.width, bitmap.height)

    /** Eraser: drop the filter and brightness/contrast tweaks for this page. */
    fun resetFilterEdits() {
        _state.update { it.copy(mode = ScanMode.ORIGINAL, colored = true, brightness = 0f, contrast = 1f) }
        refreshPreview()
    }

    fun rotateSource(clockwise: Boolean) {
        val current = _state.value
        val src = current.source ?: return
        viewModelScope.launch {
            val rotated = withContext(Dispatchers.Default) {
                BitmapDownsampler.rotate(src.copy(Bitmap.Config.ARGB_8888, false), if (clockwise) 90f else -90f)
            }
            val corners = if (clockwise) QuadGeometry.rotateClockwise(current.corners, src.height)
            else QuadGeometry.rotateCounterClockwise(current.corners, src.width)
            _state.update { it.copy(source = rotated, corners = corners) }
        }
    }

    fun confirmBoundary() {
        val current = _state.value
        val src = current.source ?: return
        if (!current.cornersUsable) {
            _state.update { it.copy(error = "حدد منطقة أكبر داخل الصورة") }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                PerspectiveWarper.warp(src, QuadGeometry.orderCorners(current.corners))
            }
            setWarped(result)
            _state.update {
                it.copy(step = CaptureStep.FILTER, mode = ScanMode.ORIGINAL, colored = true, brightness = 0f, contrast = 1f, busy = false)
            }
            refreshPreview()
        }
    }

    // ---- Filter step ----

    private suspend fun setWarped(bitmap: Bitmap) {
        warped = bitmap
        previewBase = withContext(Dispatchers.Default) { scaleTo(bitmap, PREVIEW_LONG_EDGE) }
    }

    fun toggleColor() {
        _state.update { it.copy(colored = !it.colored) }
        refreshPreview()
    }

    fun selectMode(mode: ScanMode) {
        _state.update { it.copy(mode = mode) }
        refreshPreview()
    }

    fun setAdjustments(brightness: Float, contrast: Float) {
        _state.update { it.copy(brightness = brightness, contrast = contrast) }
        refreshPreview()
    }

    fun rotateWarped(clockwise: Boolean) {
        val bitmap = warped ?: return
        viewModelScope.launch {
            val rotated = withContext(Dispatchers.Default) {
                BitmapDownsampler.rotate(bitmap, if (clockwise) 90f else -90f)
            }
            setWarped(rotated)
            refreshPreview()
        }
    }

    /** "Eraser" in the reference toolbar: discard the crop and drag the handles again. */
    fun backToBoundary() {
        _state.update { it.copy(step = CaptureStep.BOUNDARY, filterPreview = null) }
    }

    private fun refreshPreview() {
        val base = previewBase ?: return
        val s = _state.value
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                ImageFilterEngine.apply(base, s.mode, s.colored, s.brightness, s.contrast)
            }
            _state.update { it.copy(filterPreview = preview) }
        }
    }

    fun confirmFilter() {
        val bitmap = warped ?: return
        val s = _state.value
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val path = withContext(Dispatchers.Default) {
                val finalBitmap = ImageFilterEngine.apply(bitmap, s.mode, s.colored, s.brightness, s.contrast)
                val file = fileStorageManager.newPageFile()
                file.outputStream().use { finalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                finalBitmap.recycle()
                file.absolutePath
            }
            val page = CapturedPage(
                sourceUri = s.sourceUri ?: Uri.EMPTY,
                corners = s.corners,
                mode = s.mode,
                colored = s.colored,
                finalPath = path
            )

            if (source == CaptureSource.EDIT_PAGE && editPageId != null) {
                saveEditedPage(path)
                return@launch
            }

            val index = editingPageIndex
            _state.update {
                val pages = if (index != null) it.pages.toMutableList().apply { set(index, page) } else it.pages + page
                it.copy(pages = pages, filterPreview = null, busy = false)
            }
            warped = null
            previewBase = null
            if (index != null) {
                editingPageIndex = null
                _state.update { it.copy(step = CaptureStep.REVIEW, source = null) }
            } else {
                loadNext()
            }
        }
    }

    /**
     * "حفظ الترجمة" from the camera's frozen translation: the already-translated image becomes a page
     * (with its Arabic text as OCR text). [extraShots] are normal photos taken earlier in batch mode.
     */
    fun addTranslatedPage(file: File, text: String, extraShots: List<Uri>) {
        viewModelScope.launch {
            val target = fileStorageManager.newPageFile()
            val size = withContext(Dispatchers.IO) {
                file.copyTo(target, overwrite = true)
                file.delete()
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(target.path, bounds)
                bounds.outWidth to bounds.outHeight
            }
            val page = CapturedPage(
                sourceUri = Uri.fromFile(target),
                corners = QuadGeometry.fullQuad(size.first.coerceAtLeast(1), size.second.coerceAtLeast(1)),
                mode = ScanMode.ORIGINAL,
                colored = true,
                finalPath = target.absolutePath,
                translatedText = text
            )
            _state.update { it.copy(pages = it.pages + page, step = CaptureStep.REVIEW) }
            if (extraShots.isNotEmpty()) addSources(extraShots)
        }
    }

    private suspend fun saveEditedPage(path: String) {
        val page = documentRepository.getPage(editPageId ?: return) ?: return
        val oldPath = page.imagePath
        documentRepository.updatePage(page.copy(imagePath = path, ocrText = null))
        File(oldPath).delete()
        _state.update { it.copy(step = CaptureStep.SAVING, finishedDocumentId = page.documentId) }
    }

    // ---- Add more / review ----

    fun goToReview() = _state.update { it.copy(step = CaptureStep.REVIEW) }

    fun movePage(id: String, up: Boolean) {
        _state.update { s ->
            val i = s.pages.indexOfFirst { it.id == id }
            val j = if (up) i - 1 else i + 1
            if (i < 0 || j !in s.pages.indices) return@update s
            val list = s.pages.toMutableList()
            list[i] = list[j].also { list[j] = list[i] }
            s.copy(pages = list)
        }
    }

    fun deletePage(id: String) {
        _state.update { s ->
            s.pages.find { it.id == id }?.let { File(it.finalPath).delete() }
            s.copy(pages = s.pages.filterNot { it.id == id })
        }
    }

    fun redoPage(id: String) {
        val index = _state.value.pages.indexOfFirst { it.id == id }
        if (index < 0) return
        val page = _state.value.pages[index]
        editingPageIndex = index
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { BitmapDownsampler.decode(context, page.sourceUri, settingsRepository.current().imageQuality.longEdge) }
            if (bitmap == null) {
                editingPageIndex = null
                _state.update { it.copy(busy = false, error = "تعذر فتح الصورة الأصلية") }
                return@launch
            }
            _state.update {
                it.copy(step = CaptureStep.BOUNDARY, source = bitmap, sourceUri = page.sourceUri, corners = page.corners, busy = false)
            }
        }
    }

    fun finish() {
        val pages = _state.value.pages
        if (pages.isEmpty()) {
            _state.update { it.copy(cancelled = true) }
            return
        }
        _state.update { it.copy(step = CaptureStep.SAVING, busy = true) }
        viewModelScope.launch {
            val documentId = if (appendToDocumentId != null) {
                val paths = pages.map { it.finalPath }
                if (insertAfter >= 0) documentRepository.insertPages(appendToDocumentId, paths, insertAfter)
                else documentRepository.appendPages(appendToDocumentId, paths)
                appendToDocumentId
            } else {
                createDocumentFromScan(pages.map { it.finalPath }, folderId = folderId)
            }
            val translations = pages.filter { it.translatedText != null }.associate { it.finalPath to it.translatedText!! }
            if (translations.isNotEmpty()) {
                documentRepository.getPages(documentId).forEach { entity ->
                    translations[entity.imagePath]?.let { documentRepository.updatePageOcr(entity.copy(ocrText = it)) }
                }
            }
            val s = settingsRepository.current()
            if (s.autoSaveToGallery) {
                val title = documentRepository.observeDocumentWithPages(documentId).first()?.document?.title ?: "T Scanner"
                withContext(Dispatchers.IO) { GallerySaver.save(context, pages.map { it.finalPath }, title, s.galleryFileName) }
            }
            _state.update { it.copy(finishedDocumentId = documentId, busy = false) }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun newCameraUri(): Uri = fileStorageManager.newCameraCaptureUri()

    suspend fun currentSettings(): AppSettings = settingsRepository.current()

    /** Leaving the flow without saving: drop the page files written so far. */
    override fun onCleared() {
        if (_state.value.finishedDocumentId == null) {
            _state.value.pages.forEach { File(it.finalPath).delete() }
        }
    }

    private fun scaleTo(bitmap: Bitmap, longEdge: Int): Bitmap {
        val current = maxOf(bitmap.width, bitmap.height)
        if (current <= longEdge) return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val scale = longEdge.toFloat() / current
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
    }
}
