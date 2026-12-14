package com.clearscanner.app.ui.list

import com.clearscanner.app.data.local.db.entity.DocumentEntity
import com.clearscanner.app.data.local.db.entity.DocumentWithPages
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

fun DocumentEntity.toListItem(): DocumentListItem = DocumentListItem(
    id = id,
    title = title,
    pageCount = pageCount,
    fileSizeLabel = formatFileSize(fileSizeBytes),
    dateLabel = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(updatedAt)),
    createdAt = createdAt,
    updatedAt = updatedAt,
    sizeBytes = fileSizeBytes
)

fun DocumentWithPages.toListItem(): DocumentListItem {
    val ordered = pages.sortedBy { it.orderIndex }
    return document.toListItem().copy(
        thumbnailPath = ordered.firstOrNull()?.imagePath,
        searchText = ordered.mapNotNull { it.ocrText }.joinToString(" ")
    )
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "${(bytes / 1_000_000.0).roundToOneDecimal()} MB"
    bytes >= 1_000 -> "${(bytes / 1_000.0).roundToOneDecimal()} KB"
    else -> "$bytes B"
}

private fun Double.roundToOneDecimal(): Double = (this * 10).roundToInt() / 10.0
