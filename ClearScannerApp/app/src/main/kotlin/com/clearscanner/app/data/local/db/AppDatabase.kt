package com.clearscanner.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.clearscanner.app.data.local.db.dao.DocumentDao
import com.clearscanner.app.data.local.db.dao.FolderDao
import com.clearscanner.app.data.local.db.dao.PageDao
import com.clearscanner.app.data.local.db.dao.SignatureDao
import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.FolderEntity
import com.clearscanner.app.data.local.db.entity.PageEntity
import com.clearscanner.app.data.local.db.entity.SignatureEntity

@Database(
    entities = [DocumentEntity::class, PageEntity::class, FolderEntity::class, SignatureEntity::class],
    version = 2,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun pageDao(): PageDao
    abstract fun folderDao(): FolderDao
    abstract fun signatureDao(): SignatureDao

    companion object {
        const val DATABASE_NAME = "clearscanner.db"
    }
}
