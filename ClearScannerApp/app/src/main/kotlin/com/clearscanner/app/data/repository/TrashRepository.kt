package com.clearscanner.app.data.repository

import com.clearscanner.app.data.local.db.dao.DocumentDao
import com.clearscanner.app.data.local.db.dao.PageDao
import com.clearscanner.app.data.local.db.entity.DocumentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TrashRepository @Inject constructor(
    private val documentDao: DocumentDao,
    private val pageDao: PageDao
) {
    fun observeTrashedDocuments(): Flow<List<DocumentEntity>> = documentDao.observeTrashedDocuments()

    fun observeTrashedCount(): Flow<Int> = documentDao.observeTrashedCount()

    suspend fun moveToTrash(documentId: Long) =
        documentDao.moveToTrash(documentId, deletedAt = System.currentTimeMillis())

    suspend fun restoreFromTrash(documentId: Long) = documentDao.restoreFromTrash(documentId)

    /** Removes the document row (pages cascade) and its image/PDF files from storage. */
    suspend fun deletePermanently(document: DocumentEntity) = withContext(Dispatchers.IO) {
        pageDao.getPages(document.id).forEach { File(it.imagePath).delete() }
        document.pdfPath?.let { File(it).delete() }
        documentDao.delete(document)
    }

    suspend fun emptyTrash() {
        documentDao.observeTrashedDocuments().first().forEach { deletePermanently(it) }
    }

    /** Permanently deletes documents soft-deleted more than [retentionDays] ago. */
    suspend fun purgeExpired(retentionDays: Long = 30) {
        val threshold = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(retentionDays)
        documentDao.getExpiredTrash(threshold).forEach { deletePermanently(it) }
    }
}
