package com.clearscanner.app.ui.export

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.PageEntity
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.settings.AppSettings
import com.clearscanner.app.data.settings.ExportFileSize
import com.clearscanner.app.data.settings.ExportFileType
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.pdf.PdfBuilder
import com.clearscanner.app.pdf.PdfLayout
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
import java.io.FileOutputStream
import javax.inject.Inject

enum class ExportMode { SAVE, SHARE }

/** An app from the in-app share list. */
data class ShareTarget(val component: ComponentName, val label: String, val icon: ImageBitmap?)

data class ExportUiState(
    val loading: Boolean = true,
    val documents: List<DocumentEntity> = emptyList(),
    val fileName: String = "",
    val hasOcrText: Boolean = false,
    /** Sum of the stored page images, i.e. the "كبير" size. */
    val totalBytes: Long = 0,
    val passwordEnabled: Boolean = false,
    val password: String = "",
    val targets: List<ShareTarget> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
    val done: Boolean = false
)

/** One generated file plus the name it should carry when saved/shared. */
private data class Output(val file: File, val name: String, val mime: String)

@HiltViewModel
class ExportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    private val pdfBuilder: PdfBuilder
) : ViewModel() {

    val mode: ExportMode = savedStateHandle.get<String>("mode")
        ?.let { m -> ExportMode.entries.firstOrNull { it.name == m } } ?: ExportMode.SHARE
    private val documentIds: List<Long> = savedStateHandle.get<String>("ids").orEmpty()
        .split(',').mapNotNull { it.trim().toLongOrNull() }

    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private var pages: Map<Long, List<PageEntity>> = emptyMap()

    init {
        viewModelScope.launch {
            val docs = withContext(Dispatchers.IO) { documentIds.mapNotNull { documentRepository.getDocument(it) } }
            pages = withContext(Dispatchers.IO) { docs.associate { it.id to documentRepository.getPages(it.id) } }
            val all = pages.values.flatten()
            val total = withContext(Dispatchers.IO) { all.sumOf { File(it.imagePath).length() } }
            _state.update {
                it.copy(
                    loading = false,
                    documents = docs,
                    fileName = docs.singleOrNull()?.title ?: docs.firstOrNull()?.title.orEmpty(),
                    hasOcrText = all.any { p -> !p.ocrText.isNullOrBlank() },
                    totalBytes = total
                )
            }
            if (mode == ExportMode.SHARE) refreshTargets(effectiveType(settingsRepository.current()))
        }
    }

    /** File types the original offers: .txt (and plain text for share) only once OCR text exists. */
    fun availableTypes(): List<ExportFileType> {
        val base = listOf(ExportFileType.PDF, ExportFileType.JPG)
        if (!_state.value.hasOcrText) return base
        return if (mode == ExportMode.SAVE) base + ExportFileType.TXT else base + ExportFileType.TXT + ExportFileType.TEXT
    }

    /** The chosen type, falling back to PDF when the remembered one is not available here. */
    fun effectiveType(s: AppSettings = settings.value): ExportFileType = s.exportFileType.takeIf { it in availableTypes() } ?: ExportFileType.PDF

    fun setFileName(v: String) = _state.update { it.copy(fileName = v) }
    fun setPasswordEnabled(v: Boolean) = _state.update { it.copy(passwordEnabled = v) }
    fun setPassword(v: String) = _state.update { it.copy(password = v) }
    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun setType(v: ExportFileType) {
        viewModelScope.launch {
            settingsRepository.setExportFileType(v)
            if (mode == ExportMode.SHARE) refreshTargets(v)
        }
    }

    fun setSize(v: ExportFileSize) = viewModelScope.launch { settingsRepository.setExportFileSize(v) }
    fun setOverwrite(v: Boolean) = viewModelScope.launch { settingsRepository.setOverwriteExisting(v) }

    /** [thenSave]: the folder was picked from the save button, so continue saving right away. */
    fun setFolder(uri: Uri, thenSave: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment.orEmpty()
            settingsRepository.setSaveFolder(uri.toString(), name)
            if (thenSave) saveToFolder(uri)
        }
    }

    // ---- Share list ----

    private fun outputCount(type: ExportFileType): Int = when (type) {
        ExportFileType.JPG -> pages.values.sumOf { it.size }
        ExportFileType.TEXT -> 0
        else -> _state.value.documents.size
    }

    private fun mimeOf(type: ExportFileType) = when (type) {
        ExportFileType.PDF -> "application/pdf"
        ExportFileType.JPG -> "image/jpeg"
        ExportFileType.TXT, ExportFileType.TEXT -> "text/plain"
    }

    private fun refreshTargets(type: ExportFileType) {
        viewModelScope.launch {
            val recent = settingsRepository.current().recentShareApps
            val targets = withContext(Dispatchers.IO) {
                val action = if (outputCount(type) > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND
                val pm = context.packageManager
                pm.queryIntentActivities(Intent(action).setType(mimeOf(type)), 0)
                    .filter { it.activityInfo.packageName != context.packageName }
                    .map { info ->
                        val component = ComponentName(info.activityInfo.packageName, info.activityInfo.name)
                        val icon = runCatching { info.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }.getOrNull()
                        ShareTarget(component, info.loadLabel(pm).toString(), icon)
                    }
                    .distinctBy { it.component }
                    .sortedWith(compareBy<ShareTarget> { t ->
                        recent.indexOf(t.component.flattenToString()).let { if (it < 0) Int.MAX_VALUE else it }
                    }.thenBy { it.label })
            }
            _state.update { it.copy(targets = targets) }
        }
    }

    fun shareTo(target: ShareTarget) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val type = effectiveType(settingsRepository.current())
            val result = runCatching {
                val intent = if (type == ExportFileType.TEXT) {
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, collectText())
                } else {
                    val uris = buildOutputs(type).map { out ->
                        val named = File(out.file.parentFile, out.name)
                        if (named != out.file) { named.delete(); out.file.renameTo(named) }
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", named)
                    }
                    if (uris.size == 1) {
                        Intent(Intent.ACTION_SEND).setType(mimeOf(type)).putExtra(Intent.EXTRA_STREAM, uris[0])
                    } else {
                        Intent(Intent.ACTION_SEND_MULTIPLE).setType(mimeOf(type))
                            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                intent.putExtra(Intent.EXTRA_SUBJECT, _state.value.fileName)
                    .setComponent(target.component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                settingsRepository.recordShareApp(target.component.flattenToString())
            }
            _state.update { it.copy(busy = false, message = if (result.isFailure) "تعذرت المشاركة" else null) }
            if (result.isSuccess) refreshTargets(type)
        }
    }

    // ---- Save to storage ----

    fun saveToFolder(folder: Uri? = null) {
        val folderUri = folder ?: settings.value.saveFolderUri?.let(Uri::parse) ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val type = effectiveType(settingsRepository.current())
            val overwrite = settingsRepository.current().overwriteExisting
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = DocumentFile.fromTreeUri(context, folderUri) ?: error("no folder")
                    if (!dir.canWrite()) error("folder not writable")
                    buildOutputs(type).forEach { out ->
                        val existing = dir.findFile(out.name)
                        val target = if (existing != null && overwrite) existing
                        else dir.createFile(out.mime, uniqueName(dir, out.name)) ?: error("create failed")
                        context.contentResolver.openOutputStream(target.uri, "wt")!!.use { stream ->
                            out.file.inputStream().use { it.copyTo(stream) }
                        }
                        out.file.delete()
                    }
                }
            }
            _state.update {
                if (result.isSuccess) it.copy(busy = false, message = "تم الحفظ", done = true)
                else it.copy(busy = false, message = "تعذر الحفظ، اختر مجلد التخزين مرة أخرى")
            }
        }
    }

    /** "name.pdf" → "name (1).pdf", "name (2).pdf", … until free. */
    private fun uniqueName(dir: DocumentFile, name: String): String {
        if (dir.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (dir.findFile("$base ($i)$ext") != null) i++
        return "$base ($i)$ext"
    }

    // ---- File generation ----

    private fun safe(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "T Scanner" }

    /** Single document: the edited name; several: each document's own title. */
    private fun nameFor(document: DocumentEntity): String =
        safe(if (_state.value.documents.size == 1) _state.value.fileName else document.title)

    private fun collectText(): String = _state.value.documents.joinToString("\n\n") { doc ->
        pages[doc.id].orEmpty().mapNotNull { it.ocrText?.takeIf(String::isNotBlank) }.joinToString("\n\n")
    }.trim()

    private suspend fun buildOutputs(type: ExportFileType): List<Output> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        val s = settingsRepository.current()
        val size = s.exportFileSize
        val password = _state.value.password.takeIf { _state.value.passwordEnabled && it.isNotEmpty() }
        val outputs = mutableListOf<Output>()
        for (doc in _state.value.documents) {
            val docPages = pages[doc.id].orEmpty()
            val name = nameFor(doc)
            when (type) {
                ExportFileType.PDF -> {
                    val file = File(dir, "${doc.id}.pdf")
                    pdfBuilder.build(
                        pageImagePaths = docPages.map { it.imagePath },
                        layout = PdfLayout(doc.pdfPageSize, size.jpegQuality, s.pdfOrientation, s.pdfContentMode, s.pdfResolution.dpi),
                        outputFile = file,
                        password = password
                    )
                    outputs += Output(file, "$name.pdf", "application/pdf")
                }
                ExportFileType.JPG -> docPages.forEachIndexed { i, page ->
                    val file = File(dir, "${doc.id}_${i + 1}.jpg")
                    writeJpeg(File(page.imagePath), file, size)
                    val pageName = if (docPages.size == 1) "$name.jpg" else "${name}_${i + 1}.jpg"
                    outputs += Output(file, pageName, "image/jpeg")
                }
                ExportFileType.TXT, ExportFileType.TEXT -> {
                    val file = File(dir, "${doc.id}.txt")
                    file.writeText(docPages.mapNotNull { it.ocrText?.takeIf(String::isNotBlank) }.joinToString("\n\n"))
                    outputs += Output(file, "$name.txt", "text/plain")
                }
            }
        }
        outputs
    }

    private fun writeJpeg(source: File, target: File, size: ExportFileSize) {
        if (size == ExportFileSize.LARGE) { source.copyTo(target, overwrite = true); return }
        val bitmap: Bitmap = BitmapFactory.decodeFile(source.absolutePath) ?: run { source.copyTo(target, overwrite = true); return }
        FileOutputStream(target).use { bitmap.compress(Bitmap.CompressFormat.JPEG, size.jpegQuality, it) }
        bitmap.recycle()
    }
}
