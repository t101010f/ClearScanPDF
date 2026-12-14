package com.clearscanner.app.domain.usecase

import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.ocr.TextRecognitionManager
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Runs offline OCR, in the language chosen in Settings, on every page without cached text. */
class RunOcrForDocument @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val textRecognitionManager: TextRecognitionManager,
    private val settingsRepository: SettingsRepository
) {
    suspend operator fun invoke(documentId: Long) {
        val language = settingsRepository.current().ocrLanguage.tesseractCode
        val pages = documentRepository.observeDocumentWithPages(documentId).first()?.pages ?: return
        pages.filter { it.ocrText == null }.forEach { page ->
            val text = runCatching { textRecognitionManager.recognize(page.imagePath, language) }.getOrDefault("")
            documentRepository.updatePageOcr(page.copy(ocrText = text.trim()))
        }
    }
}
