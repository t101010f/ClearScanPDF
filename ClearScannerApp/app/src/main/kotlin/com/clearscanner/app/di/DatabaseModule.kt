package com.clearscanner.app.di

import android.content.Context
import androidx.room.Room
import com.clearscanner.app.data.local.db.ALL_MIGRATIONS
import com.clearscanner.app.data.local.db.AppDatabase
import com.clearscanner.app.data.local.db.dao.DocumentDao
import com.clearscanner.app.data.local.db.dao.FolderDao
import com.clearscanner.app.data.local.db.dao.PageDao
import com.clearscanner.app.data.local.db.dao.SignatureDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .build()

    @Provides
    fun provideDocumentDao(db: AppDatabase): DocumentDao = db.documentDao()

    @Provides
    fun providePageDao(db: AppDatabase): PageDao = db.pageDao()

    @Provides
    fun provideFolderDao(db: AppDatabase): FolderDao = db.folderDao()

    @Provides
    fun provideSignatureDao(db: AppDatabase): SignatureDao = db.signatureDao()
}
