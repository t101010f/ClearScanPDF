package com.clearscanner.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.DocumentWithPages
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY sortIndex DESC")
    fun observeActiveDocuments(): Flow<List<DocumentEntity>>

    @Transaction
    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY sortIndex DESC")
    fun observeActiveDocumentsWithPages(): Flow<List<DocumentWithPages>>

    @Query("SELECT * FROM documents WHERE isDeleted = 1 ORDER BY deletedAt DESC")
    fun observeTrashedDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT COUNT(*) FROM documents WHERE isDeleted = 1")
    fun observeTrashedCount(): Flow<Int>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?>

    @Query("SELECT * FROM documents WHERE id = :documentId")
    suspend fun getById(documentId: Long): DocumentEntity?

    @Query("UPDATE documents SET folderId = :folderId, updatedAt = :now WHERE id IN (:ids)")
    suspend fun moveToFolder(ids: List<Long>, folderId: Long?, now: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(document: DocumentEntity): Long

    @Update
    suspend fun update(document: DocumentEntity)

    @Query("UPDATE documents SET isDeleted = 1, deletedAt = :deletedAt WHERE id = :documentId")
    suspend fun moveToTrash(documentId: Long, deletedAt: Long)

    @Query("UPDATE documents SET isDeleted = 0, deletedAt = NULL WHERE id = :documentId")
    suspend fun restoreFromTrash(documentId: Long)

    @Query("SELECT * FROM documents WHERE isDeleted = 1 AND deletedAt <= :expiryThreshold")
    suspend fun getExpiredTrash(expiryThreshold: Long): List<DocumentEntity>

    @Delete
    suspend fun delete(document: DocumentEntity)
}
