package com.clearscanner.app.domain.usecase

import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.PageEntity
import com.clearscanner.app.data.repository.DocumentRepository
import com.clearscanner.app.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Combines already cropped/filtered page images (in order) into one new document. */
class CreateDocumentFromScan @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository
) {
    suspend operator fun invoke(pagePaths: List<String>, title: String? = null, folderId: Long? = null): Long =
        withContext(Dispatchers.IO) {
            val settings = settingsRepository.current()
            val now = System.currentTimeMillis()
            val count = documentRepository.observeActiveDocuments().first().size + 1
            val pages = pagePaths.mapIndexed { index, path ->
                PageEntity(documentId = 0, orderIndex = index, imagePath = path)
            }
            val document = DocumentEntity(
                title = title ?: applyTemplate(settings.documentNameTemplate, count, now),
                folderId = folderId,
                createdAt = now,
                updatedAt = now,
                pageCount = pages.size,
                fileSizeBytes = pagePaths.sumOf { File(it).length() },
                pdfPageSize = settings.pdfPageSize,
                sortIndex = now
            )
            documentRepository.createDocument(document, pages)
        }

    companion object {
        /** Tokens: {n} running number, {date} yyyy-MM-dd, {time} HH.mm */
        fun applyTemplate(template: String, number: Int, time: Long): String {
            val date = Date(time)
            return template
                .replace("{n}", number.toString())
                .replace("{date}", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date))
                .replace("{time}", SimpleDateFormat("HH.mm", Locale.US).format(date))
                .ifBlank { "مستند $number" }
        }
    }
}
