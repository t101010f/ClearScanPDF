package com.clearscanner.app.data.local.db

import androidx.room.TypeConverter
import com.clearscanner.app.data.local.db.entity.PdfPageSize

class Converters {
    @TypeConverter
    fun fromPdfPageSize(value: PdfPageSize): String = value.name

    @TypeConverter
    fun toPdfPageSize(value: String): PdfPageSize = PdfPageSize.valueOf(value)
}
