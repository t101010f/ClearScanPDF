package com.clearscanner.app.share

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.clearscanner.app.data.settings.GalleryFileName
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Copies page images into Pictures/T Scanner. Returns how many were saved. */
object GallerySaver {

    fun save(context: Context, pagePaths: List<String>, documentTitle: String, format: GalleryFileName): Int {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return pagePaths.mapIndexed { index, path ->
            val n = index + 1
            val name = when (format) {
                GalleryFileName.DOCUMENT_NAME -> "${documentTitle}_$n"
                GalleryFileName.DATE_TIME -> "${stamp}_$n"
                GalleryFileName.PREFIX_DATE -> "TScanner_${stamp}_$n"
            }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            runCatching { insert(context, File(path), name) }.isSuccess
        }.count { it }
    }

    private fun insert(context: Context, file: File, name: String) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/T Scanner")
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert failed")
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }
}
