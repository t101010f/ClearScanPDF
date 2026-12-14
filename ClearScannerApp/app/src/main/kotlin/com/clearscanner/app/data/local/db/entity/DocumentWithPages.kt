package com.clearscanner.app.data.local.db.entity

import androidx.room.Embedded
import androidx.room.Relation

data class DocumentWithPages(
    @Embedded val document: DocumentEntity,
    @Relation(parentColumn = "id", entityColumn = "documentId")
    val pages: List<PageEntity>
)

data class FolderWithDocuments(
    @Embedded val folder: FolderEntity,
    @Relation(parentColumn = "id", entityColumn = "folderId")
    val documents: List<DocumentEntity>
)
