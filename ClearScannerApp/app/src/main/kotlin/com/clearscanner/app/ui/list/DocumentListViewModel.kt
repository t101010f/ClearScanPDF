package com.clearscanner.app.ui.list

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.local.files.FileStorageManager
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.repository.FolderRepository
import com.clearscanner.app.data.repository.TrashRepository
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.data.settings.SortField
import com.clearscanner.app.domain.usecase.CreateDocumentFromScan
import com.clearscanner.app.domain.usecase.ExportDocumentPdf
import com.clearscanner.app.pdf.PdfImportMerger
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.clearscanner.app.share.GallerySaver
import javax.inject.Inject

@HiltViewModel
class DocumentListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val folderRepository: FolderRepository,
    private val trashRepository: TrashRepository,
    private val settingsRepository: SettingsRepository,
    private val createDocumentFromScan: CreateDocumentFromScan,
    private val exportDocumentPdf: ExportDocumentPdf,
    private val pdfImportMerger: PdfImportMerger,
    private val fileStorageManager: FileStorageManager
) : ViewModel() {

    /** Null on the home screen; set when this screen shows the inside of a folder. */
    val folderId: Long? = (savedStateHandle.get<Long>("folderId") ?: -1L).takeIf { it > 0 }

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _query = MutableStateFlow<String?>(null)
    /** Null = search closed. */
    val query: StateFlow<String?> = _query.asStateFlow()

    private val _selection = MutableStateFlow<Set<Long>?>(null)
    /** Null = not in selection mode. */
    val selection: StateFlow<Set<Long>?> = _selection.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    val folderName: StateFlow<String?> = (folderId?.let { id -> folderRepository.observeFolder(id).map { it?.name } } ?: flowOf(null))
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val allDocuments = documentRepository.observeActiveDocumentsWithPages()

    val documents: StateFlow<List<DocumentListItem>> = combine(allDocuments, settingsRepository.settings, _query) { docs, s, q ->
        val items = docs.filter { it.document.folderId == folderId }.map { it.toListItem() }
        val filtered = if (q.isNullOrBlank()) items else items.filter {
            it.title.contains(q, ignoreCase = true) || it.searchText.contains(q, ignoreCase = true)
        }
        val sorted = when (s.sortField) {
            SortField.MODIFIED -> filtered.sortedBy { it.updatedAt }
            SortField.CREATED -> filtered.sortedBy { it.createdAt }
            SortField.NAME -> filtered.sortedBy { it.title.lowercase() }
            SortField.SIZE -> filtered.sortedBy { it.sizeBytes }
        }
        if (s.sortAscending) sorted else sorted.reversed()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderListItem>> = combine(folderRepository.observeFolders(), allDocuments, _query) { folders, docs, q ->
        if (folderId != null) return@combine emptyList()
        folders.filter { q.isNullOrBlank() || it.name.contains(q, ignoreCase = true) }
            .map { f -> FolderListItem(f.id, f.name, docs.count { it.document.folderId == f.id }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Folder list for the "move to folder" dialog. */
    val allFolders: StateFlow<List<FolderListItem>> = folderRepository.observeFolders()
        .map { list -> list.map { FolderListItem(it.id, it.name, 0) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val trashCount: StateFlow<Int> = trashRepository.observeTrashedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun consumeMessage() { _message.value = null }

    // ---- Search / view / sort ----

    fun openSearch() { _query.value = "" }
    fun closeSearch() { _query.value = null }
    fun setQuery(q: String) { _query.value = q }

    fun toggleGrid() = viewModelScope.launch { settingsRepository.setGridView(!settings.value.gridView) }

    fun setSort(field: SortField, ascending: Boolean) = viewModelScope.launch { settingsRepository.setSort(field, ascending) }

    // ---- Selection ----

    fun startSelection(initial: Long? = null) { _selection.value = setOfNotNull(initial) }
    fun endSelection() { _selection.value = null }

    fun toggleSelected(id: Long) {
        _selection.update { current -> current?.let { if (id in it) it - id else it + id } }
    }

    fun selectAll() {
        val all = documents.value.map { it.id }.toSet()
        _selection.update { if (it == all) emptySet() else all }
    }

    private fun selectedIds() = _selection.value.orEmpty().toList()

    fun trashSelected() {
        val ids = selectedIds()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { trashRepository.moveToTrash(it) }
            _message.value = "نُقل ${ids.size} إلى المهملات"
            endSelection()
        }
    }

    fun moveSelectedToFolder(targetFolderId: Long?) {
        val ids = selectedIds()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.moveToFolder(ids, targetFolderId)
            endSelection()
        }
    }

    /** Builds one document's PDF for the row menu (preview, email, print). */
    fun withPdf(documentId: Long, onReady: (File, String) -> Unit) {
        _busy.value = true
        viewModelScope.launch {
            val title = documentRepository.getDocument(documentId)?.title ?: "T Scanner"
            val file = runCatching { exportDocumentPdf(documentId) }.getOrNull()
            _busy.value = false
            if (file == null) _message.value = "تعذر إنشاء ملف PDF"
            else runCatching { onReady(file, title) }.onFailure { _message.value = "تعذر إتمام العملية" }
        }
    }

    fun saveToGallery(documentId: Long) {
        viewModelScope.launch {
            val document = documentRepository.getDocument(documentId) ?: return@launch
            val pages = documentRepository.getPages(documentId).sortedBy { it.orderIndex }
            val format = settingsRepository.current().galleryFileName
            val saved = withContext(Dispatchers.IO) { GallerySaver.save(context, pages.map { it.imagePath }, document.title, format) }
            _message.value = if (saved > 0) "تم حفظ $saved صورة في المعرض" else "تعذر الحفظ في المعرض"
        }
    }

    fun renameDocument(documentId: Long, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val document = documentRepository.getDocument(documentId) ?: return@launch
            documentRepository.updateDocument(document.copy(title = title.trim(), pdfPath = null, updatedAt = System.currentTimeMillis()))
        }
    }

    /** Combines the selected documents (in the current list order) into a new document. */
    fun mergeSelected() {
        val selected = _selection.value.orEmpty()
        val ordered = documents.value.filter { it.id in selected }
        if (ordered.size < 2) {
            _message.value = "حدد مستندين على الأقل للدمج"
            return
        }
        _busy.value = true
        viewModelScope.launch {
            val copies = withContext(Dispatchers.IO) {
                ordered.flatMap { doc ->
                    documentRepository.getPages(doc.id).map { page ->
                        fileStorageManager.newPageFile().also { File(page.imagePath).copyTo(it, overwrite = true) }.absolutePath
                    }
                }
            }
            createDocumentFromScan(copies, title = "${ordered.first().title} (مدمج)", folderId = folderId)
            _busy.value = false
            _message.value = "تم دمج ${ordered.size} مستندات"
            endSelection()
        }
    }

    // ---- Create ----

    fun importPdf(uri: Uri) {
        _busy.value = true
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val name = displayName(uri)?.substringBeforeLast('.') ?: "PDF"
                    val temp = File(context.cacheDir, "import_${System.nanoTime()}.pdf")
                    context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
                    val pages = pdfImportMerger.rasterizePages(temp) { fileStorageManager.newPageFile() }
                    temp.delete()
                    name to pages.map { it.absolutePath }
                }
            }
            _busy.value = false
            result.onSuccess { (name, pages) ->
                if (pages.isEmpty()) _message.value = "ملف PDF فارغ"
                else {
                    createDocumentFromScan(pages, title = name, folderId = folderId)
                    _message.value = "تم استيراد ${pages.size} صفحة"
                }
            }.onFailure { _message.value = "تعذر فتح ملف PDF (قد يكون محمياً بكلمة مرور)" }
        }
    }

    fun insertBlankPage() {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                val blank = Bitmap.createBitmap(2480, 3508, Bitmap.Config.RGB_565).apply { eraseColor(Color.WHITE) }
                val file = fileStorageManager.newPageFile()
                file.outputStream().use { blank.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                blank.recycle()
                file.absolutePath
            }
            createDocumentFromScan(listOf(path), folderId = folderId)
        }
    }

    fun moveToTrash(documentId: Long) {
        viewModelScope.launch { trashRepository.moveToTrash(documentId) }
    }

    // ---- Folders ----

    fun createFolder(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { folderRepository.createFolder(name.trim()) }
    }

    fun renameFolder(id: Long, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            folderRepository.observeFolders().first().firstOrNull { it.id == id }?.let { folderRepository.rename(it, name.trim()) }
        }
    }

    fun deleteFolder(id: Long) {
        viewModelScope.launch {
            folderRepository.observeFolders().first().firstOrNull { it.id == id }?.let { folderRepository.delete(it) }
        }
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
