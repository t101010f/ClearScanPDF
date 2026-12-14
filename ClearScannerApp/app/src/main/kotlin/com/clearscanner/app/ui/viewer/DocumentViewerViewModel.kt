package com.clearscanner.app.ui.viewer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.local.db.entity.DocumentWithPages
import com.clearscanner.app.data.local.db.entity.PdfPageSize
import com.clearscanner.app.data.local.files.FileStorageManager
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.repository.TrashRepository
import com.clearscanner.app.domain.usecase.RunOcrForDocument
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.domain.usecase.ExportDocumentPdf
import com.clearscanner.app.share.GallerySaver
import com.clearscanner.app.domain.usecase.CreateDocumentFromScan
import com.clearscanner.app.imaging.BitmapDownsampler
import com.clearscanner.app.translate.ModelDownloadState
import com.clearscanner.app.translate.NoEnglishTextException
import com.clearscanner.app.translate.PageTranslator
import com.clearscanner.app.translate.TranslationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class TranslateScope { PAGE, ALL }

/** Progress of "ترجمة" from the viewer. */
sealed class TranslateUiState {
    data object Idle : TranslateUiState()
    class NeedsModel(val scope: TranslateScope, val pageIndex: Int) : TranslateUiState()
    data object DownloadingModel : TranslateUiState()
    class Running(val done: Int, val total: Int) : TranslateUiState()
    class Done(val documentId: Long, val translatedPages: Int, val skippedPages: Int) : TranslateUiState()
}

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val trashRepository: TrashRepository,
    private val fileStorageManager: FileStorageManager,
    private val exportDocumentPdf: ExportDocumentPdf,
    private val runOcrForDocument: RunOcrForDocument,
    private val settingsRepository: SettingsRepository,
    private val pageTranslator: PageTranslator,
    private val createDocumentFromScan: CreateDocumentFromScan
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val documentId: Long = checkNotNull(savedStateHandle["documentId"])

    val document: StateFlow<DocumentWithPages?> = documentRepository.observeDocumentWithPages(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Set by the capture screen after pages are inserted; the viewer scrolls there once. */
    val scrollToPage: StateFlow<Int> = savedStateHandle.getStateFlow("scrollToPage", -1)
    fun consumeScrollToPage() { savedStateHandle["scrollToPage"] = -1 }

    private val _ocrRunning = MutableStateFlow(false)
    val ocrRunning: StateFlow<Boolean> = _ocrRunning.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeMessage() { _message.value = null }

    fun rename(newTitle: String) {
        val current = document.value?.document ?: return
        viewModelScope.launch {
            documentRepository.updateDocument(current.copy(title = newTitle, pdfPath = null, updatedAt = System.currentTimeMillis()))
        }
    }

    fun updateNote(note: String) {
        val current = document.value?.document ?: return
        viewModelScope.launch {
            documentRepository.updateDocument(current.copy(note = note.ifBlank { null }, updatedAt = System.currentTimeMillis()))
        }
    }

    fun updatePdfSettings(pageSize: PdfPageSize, quality: Int) {
        val current = document.value?.document ?: return
        viewModelScope.launch {
            documentRepository.updateDocument(
                current.copy(pdfPageSize = pageSize, pdfQuality = quality, pdfPath = null, updatedAt = System.currentTimeMillis())
            )
        }
    }

    fun deletePage(pageIndex: Int) {
        val pages = sortedPages()
        val page = pages.getOrNull(pageIndex) ?: return
        viewModelScope.launch {
            documentRepository.deletePage(page)
            File(page.imagePath).delete()
        }
    }

    fun moveToTrash(onDone: () -> Unit) {
        viewModelScope.launch {
            trashRepository.moveToTrash(documentId)
            onDone()
        }
    }

    /** "متحسس النص": recognize text on all pages (cached per page afterwards). */
    fun runOcr() {
        if (_ocrRunning.value) return
        _ocrRunning.value = true
        viewModelScope.launch {
            runCatching { runOcrForDocument(documentId) }
                .onFailure { _message.value = "تعذر التعرف على النص" }
            _ocrRunning.value = false
        }
    }

    // ---- Translation (English → Arabic) into a new document ----

    private val _translate = MutableStateFlow<TranslateUiState>(TranslateUiState.Idle)
    val translateState: StateFlow<TranslateUiState> = _translate.asStateFlow()
    private var translateJob: Job? = null

    /** Progress of the model download, shared with Settings. */
    val modelState: StateFlow<ModelDownloadState> = pageTranslator.modelState

    fun requestTranslate(scope: TranslateScope, pageIndex: Int) {
        if (translateJob?.isActive == true) return
        viewModelScope.launch {
            if (pageTranslator.isModelDownloaded()) startTranslation(scope, pageIndex)
            else _translate.value = TranslateUiState.NeedsModel(scope, pageIndex)
        }
    }

    fun confirmDownloadAndTranslate() {
        val pending = _translate.value as? TranslateUiState.NeedsModel ?: return
        _translate.value = TranslateUiState.DownloadingModel
        translateJob = viewModelScope.launch {
            try {
                pageTranslator.ensureModel()
            } catch (e: TranslationException) {
                _message.value = e.message
                _translate.value = TranslateUiState.Idle
                return@launch
            }
            startTranslation(pending.scope, pending.pageIndex)
        }
    }

    fun cancelTranslation() {
        if (_translate.value is TranslateUiState.DownloadingModel) pageTranslator.cancelModelDownload()
        translateJob?.cancel()
        _translate.value = TranslateUiState.Idle
    }

    fun dismissTranslate() { _translate.value = TranslateUiState.Idle }

    private fun startTranslation(scope: TranslateScope, pageIndex: Int) {
        val source = document.value?.document ?: return
        val pages = sortedPages()
        val targets = if (scope == TranslateScope.PAGE) listOfNotNull(pages.getOrNull(pageIndex)) else pages
        if (targets.isEmpty()) return

        translateJob = viewModelScope.launch {
            val created = mutableListOf<File>()
            var completed = false
            try {
                val texts = HashMap<String, String>()
                var skipped = 0
                targets.forEachIndexed { i, page ->
                    _translate.value = TranslateUiState.Running(i, targets.size)
                    val out = fileStorageManager.newPageFile().also { created += it }
                    val bitmap = withContext(Dispatchers.IO) { BitmapDownsampler.decodeFile(page.imagePath, 3508) }
                        ?: throw TranslationException("تعذّر فتح الصفحة ${i + 1}")
                    val result = try {
                        withContext(Dispatchers.Default) { pageTranslator.translate(bitmap) }
                    } catch (e: NoEnglishTextException) {
                        if (scope == TranslateScope.PAGE) throw e
                        null
                    } finally {
                        bitmap.recycle()
                    }
                    if (result == null) {
                        // Keep the page numbering: a page with no English is copied unchanged.
                        withContext(Dispatchers.IO) { File(page.imagePath).copyTo(out, overwrite = true) }
                        skipped++
                    } else {
                        withContext(Dispatchers.IO) { out.outputStream().use { result.bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
                        result.bitmap.recycle()
                        texts[out.absolutePath] = result.text
                    }
                }
                if (skipped == targets.size) throw NoEnglishTextException("لم يُعثر على نص إنجليزي في المستند")

                val newId = createDocumentFromScan(created.map { it.absolutePath }, title = "${source.title} (مترجم)", folderId = source.folderId)
                documentRepository.getPages(newId).forEach { entity ->
                    texts[entity.imagePath]?.let { documentRepository.updatePageOcr(entity.copy(ocrText = it)) }
                }
                completed = true
                _translate.value = TranslateUiState.Done(newId, targets.size - skipped, skipped)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                _message.value = if (e is NoEnglishTextException && scope == TranslateScope.PAGE) "لم يُعثر على نص إنجليزي في هذه الصفحة" else e.message
                _translate.value = TranslateUiState.Idle
            } catch (e: Exception) {
                _message.value = "تعذّرت الترجمة"
                _translate.value = TranslateUiState.Idle
            } finally {
                if (!completed) withContext(NonCancellable) { created.forEach { it.delete() } }
            }
        }
    }

    fun sortedPages() = document.value?.pages?.sortedBy { it.orderIndex }.orEmpty()

    /** Builds the PDF (reusing the cached one if the document hasn't changed since). */
    suspend fun exportPdf(): File? = exportDocumentPdf(documentId)

    fun saveToGallery() {
        val pages = sortedPages()
        val title = document.value?.document?.title ?: "T Scanner"
        viewModelScope.launch {
            val format = settingsRepository.current().galleryFileName
            val saved = withContext(Dispatchers.IO) { GallerySaver.save(context, pages.map { it.imagePath }, title, format) }
            _message.value = if (saved > 0) "تم حفظ $saved صورة في المعرض" else "تعذر الحفظ في المعرض"
        }
    }

    fun saveToDevice(target: Uri) {
        viewModelScope.launch {
            val ok = runCatching {
                val pdf = exportPdf() ?: error("no pdf")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(target)?.use { out -> pdf.inputStream().use { it.copyTo(out) } }
                }
            }.isSuccess
            _message.value = if (ok) "تم حفظ ملف PDF" else "تعذر حفظ الملف"
        }
    }
}
