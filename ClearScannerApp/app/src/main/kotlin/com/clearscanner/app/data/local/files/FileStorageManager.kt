package com.clearscanner.app.data.local.files

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Centralizes the app-specific files-dir layout for scanned pages, PDFs and signatures. */
@Singleton
class FileStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val pagesDir: File
        get() = File(context.filesDir, "pages").apply { mkdirs() }

    private val pdfDir: File
        get() = File(context.filesDir, "pdf").apply { mkdirs() }

    private val signaturesDir: File
        get() = File(context.filesDir, "signatures").apply { mkdirs() }

    private val captureDir: File
        get() = File(context.cacheDir, "capture").apply { mkdirs() }

    fun newPageFile(extension: String = "jpg"): File =
        File(pagesDir, "${UUID.randomUUID()}.$extension")

    fun newPdfFile(documentId: Long): File =
        File(pdfDir, "document_$documentId.pdf")

    fun newSignatureFile(): File = File(signaturesDir, "${UUID.randomUUID()}.png")

    /** A FileProvider Uri the system camera can write a full-resolution photo into. */
    fun newCameraCaptureUri(): Uri {
        val file = File(captureDir, "${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun filesRootDir(): File = context.filesDir
}
