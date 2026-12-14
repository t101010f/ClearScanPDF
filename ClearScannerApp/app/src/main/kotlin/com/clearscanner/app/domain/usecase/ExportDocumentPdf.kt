package com.clearscanner.app.domain.usecase

import com.clearscanner.app.data.local.files.FileStorageManager
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.pdf.PdfBuilder
import com.clearscanner.app.pdf.PdfLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** Builds a document's PDF, reusing the cached file while the document is unchanged. */
class ExportDocumentPdf @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val fileStorageManager: FileStorageManager,
    private val settingsRepository: SettingsRepository,
    private val pdfBuilder: PdfBuilder
) {
    suspend operator fun invoke(documentId: Long): File? = withContext(Dispatchers.IO) {
        val document = documentRepository.getDocument(documentId) ?: return@withContext null
        document.pdfPath?.let { cached -> File(cached).takeIf { it.exists() }?.let { return@withContext it } }
        val pages = documentRepository.getPages(documentId)
        if (pages.isEmpty()) return@withContext null
        val s = settingsRepository.current()
        val output = fileStorageManager.newPdfFile(documentId)
        pdfBuilder.build(
            pageImagePaths = pages.map { it.imagePath },
            layout = PdfLayout(document.pdfPageSize, document.pdfQuality, s.pdfOrientation, s.pdfContentMode, s.pdfResolution.dpi),
            outputFile = output
        )
        documentRepository.updateDocument(document.copy(pdfPath = output.absolutePath))
        output
    }
}
