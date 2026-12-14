package com.clearscanner.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Sizes in PostScript points (1/72 inch), portrait. */
enum class PdfPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4", 595, 842),
    LETTER("Letter", 612, 792),
    LEGAL("Legal", 612, 1008),
    A3("A3", 842, 1191),
    A5("A5", 420, 595),
    FIT_CONTENT("حسب حجم الصورة", 0, 0)
}

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("folderId"), Index("isDeleted")]
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val folderId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int = 0,
    val fileSizeBytes: Long = 0,
    val pdfPath: String? = null,
    val pdfPageSize: PdfPageSize = PdfPageSize.A4,
    val pdfQuality: Int = 100,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val sortIndex: Long = 0,
    val note: String? = null
)
