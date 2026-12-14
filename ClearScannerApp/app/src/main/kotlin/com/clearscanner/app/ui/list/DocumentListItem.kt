package com.clearscanner.app.ui.list

data class DocumentListItem(
    val id: Long,
    val title: String,
    val pageCount: Int,
    val fileSizeLabel: String,
    val dateLabel: String,
    val thumbnailPath: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val sizeBytes: Long = 0,
    /** All recognized page text, for search. */
    val searchText: String = ""
)

data class FolderListItem(
    val id: Long,
    val name: String,
    val documentCount: Int
)
