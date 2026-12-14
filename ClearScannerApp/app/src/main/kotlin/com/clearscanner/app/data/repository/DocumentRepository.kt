package com.clearscanner.app.data.repository

import androidx.room.withTransaction
import com.clearscanner.app.data.local.db.AppDatabase
import com.clearscanner.app.data.local.db.dao.DocumentDao
import com.clearscanner.app.data.local.db.dao.PageDao
import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.DocumentWithPages
import com.clearscanner.app.data.local.db.entity.PageEntity
import kotlinx.coroutines.flow.Flow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DocumentRepository @Inject constructor(
    private val database: AppDatabase,
    private val documentDao: DocumentDao,
    private val pageDao: PageDao
) {
    fun observeActiveDocuments(): Flow<List<DocumentEntity>> = documentDao.observeActiveDocuments()

    fun observeActiveDocumentsWithPages(): Flow<List<DocumentWithPages>> =
        documentDao.observeActiveDocumentsWithPages()

    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?> =
        documentDao.observeDocumentWithPages(documentId)

    /** One transaction, so a document is never visible (or backed up) without its pages. */
    suspend fun createDocument(document: DocumentEntity, pages: List<PageEntity>): Long = database.withTransaction {
        val documentId = documentDao.upsert(document)
        if (pages.isNotEmpty()) {
            pageDao.upsertAll(pages.map { it.copy(documentId = documentId) })
        }
        documentId
    }

    /** Adds already-processed page images to the end of an existing document. */
    suspend fun appendPages(documentId: Long, imagePaths: List<String>) = database.withTransaction {
        val existing = pageDao.getPages(documentId)
        val start = (existing.maxOfOrNull { it.orderIndex } ?: -1) + 1
        pageDao.upsertAll(imagePaths.mapIndexed { i, path ->
            PageEntity(documentId = documentId, orderIndex = start + i, imagePath = path)
        })
        refreshStats(documentId)
    }

    /** Inserts [imagePaths] right after the page at [afterIndex] (0-based) and renumbers the document. */
    suspend fun insertPages(documentId: Long, imagePaths: List<String>, afterIndex: Int) = database.withTransaction {
        val existing = pageDao.getPages(documentId)
        val at = (afterIndex + 1).coerceIn(0, existing.size)
        val added = imagePaths.map { PageEntity(documentId = documentId, orderIndex = 0, imagePath = it) }
        val ordered = existing.take(at) + added + existing.drop(at)
        pageDao.upsertAll(ordered.mapIndexed { i, page -> page.copy(orderIndex = i) })
        refreshStats(documentId)
    }

    suspend fun getPage(pageId: Long): PageEntity? = pageDao.getById(pageId)

    suspend fun getPages(documentId: Long): List<PageEntity> = pageDao.getPages(documentId)

    suspend fun getDocument(documentId: Long): DocumentEntity? = documentDao.getById(documentId)

    suspend fun moveToFolder(ids: List<Long>, folderId: Long?) =
        documentDao.moveToFolder(ids, folderId, System.currentTimeMillis())

    /** Persists an edited page (re-crop, filter, signature, OCR) and invalidates the cached PDF. */
    suspend fun updatePage(page: PageEntity) {
        pageDao.update(page)
        refreshStats(page.documentId)
    }

    /** OCR text doesn't change the page image, so the cached PDF stays valid. */
    suspend fun updatePageOcr(page: PageEntity) = pageDao.update(page)

    suspend fun updateDocument(document: DocumentEntity) = documentDao.update(document)

    suspend fun deletePage(page: PageEntity) = database.withTransaction {
        pageDao.delete(page)
        refreshStats(page.documentId)
    }

    /** Renumbers the document's pages to follow [orderedPageIds]. */
    suspend fun reorderPages(documentId: Long, orderedPageIds: List<Long>) = database.withTransaction {
        val byId = pageDao.getPages(documentId).associateBy { it.id }
        val ordered = orderedPageIds.mapNotNull { byId[it] }
        val missing = byId.values.filter { it.id !in orderedPageIds.toSet() }
        pageDao.upsertAll((ordered + missing).mapIndexed { i, page -> page.copy(orderIndex = i) })
        refreshStats(documentId)
    }

    private suspend fun refreshStats(documentId: Long) {
        val document = documentDao.getById(documentId) ?: return
        val pages = pageDao.getPages(documentId)
        documentDao.update(
            document.copy(
                pageCount = pages.size,
                fileSizeBytes = pages.sumOf { File(it.imagePath).length() },
                pdfPath = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }
}
