package com.clearscanner.app.signature

import android.graphics.Bitmap
import com.clearscanner.app.data.local.db.dao.SignatureDao
import com.clearscanner.app.data.local.db.entity.SignatureEntity
import com.clearscanner.app.data.local.files.FileStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SignatureRepository @Inject constructor(
    private val signatureDao: SignatureDao,
    private val fileStorageManager: FileStorageManager
) {
    fun observeAll(): Flow<List<SignatureEntity>> = signatureDao.observeAll()

    suspend fun save(bitmap: Bitmap): SignatureEntity = withContext(Dispatchers.IO) {
        val file = fileStorageManager.newSignatureFile()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val entity = SignatureEntity(
            imagePath = file.absolutePath,
            createdAt = System.currentTimeMillis(),
            widthPx = bitmap.width,
            heightPx = bitmap.height
        )
        entity.copy(id = signatureDao.insert(entity))
    }

    suspend fun delete(signature: SignatureEntity) = withContext(Dispatchers.IO) {
        signatureDao.delete(signature)
        File(signature.imagePath).delete()
    }
}
