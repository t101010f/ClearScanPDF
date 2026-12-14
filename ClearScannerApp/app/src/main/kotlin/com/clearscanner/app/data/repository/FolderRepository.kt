package com.clearscanner.app.data.repository

import com.clearscanner.app.data.local.db.dao.FolderDao
import com.clearscanner.app.data.local.db.entity.FolderEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderRepository @Inject constructor(
    private val folderDao: FolderDao
) {
    fun observeFolders(): Flow<List<FolderEntity>> = folderDao.observeFolders()

    fun observeFolder(folderId: Long): Flow<FolderEntity?> = folderDao.observeFolder(folderId)

    suspend fun createFolder(name: String): Long =
        folderDao.insert(FolderEntity(name = name, createdAt = System.currentTimeMillis()))

    suspend fun rename(folder: FolderEntity, name: String) = folderDao.update(folder.copy(name = name))

    /** Documents inside move back to the main list (foreign key ON DELETE SET NULL). */
    suspend fun delete(folder: FolderEntity) = folderDao.delete(folder)
}
