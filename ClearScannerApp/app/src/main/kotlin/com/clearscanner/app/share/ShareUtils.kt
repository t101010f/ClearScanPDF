package com.clearscanner.app.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File

/** Email / share / print for exported PDFs, via FileProvider + standard intents. */
object ShareUtils {

    /** Copies the PDF to a cache file named after the document so receiving apps show a sensible name. */
    private fun namedCopy(context: Context, pdfFile: File, title: String): Uri {
        val safeName = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "T Scanner" }
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val copy = File(dir, "$safeName.pdf")
        pdfFile.copyTo(copy, overwrite = true)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
    }

    fun sharePdf(context: Context, pdfFile: File, title: String) {
        val uri = namedCopy(context, pdfFile, title)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun sharePdfs(context: Context, files: List<Pair<File, String>>) {
        if (files.size == 1) return sharePdf(context, files[0].first, files[0].second)
        val uris = ArrayList(files.map { (file, title) -> namedCopy(context, file, title) })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    /** Uses the default recipient/subject from Settings ("البريد الافتراضي") when set. */
    fun emailPdf(context: Context, pdfFile: File, title: String, to: String = "", subject: String = "") {
        val uri = namedCopy(context, pdfFile, title)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject.ifBlank { title })
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Restrict the chooser to email apps.
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }
        runCatching { context.startActivity(intent) }
            .onFailure { context.startActivity(Intent.createChooser(intent.apply { selector = null }, title)) }
    }

    /** "معاينة PDF": opens the PDF in the phone's PDF viewer; false when none is installed. */
    fun viewPdf(context: Context, pdfFile: File, title: String): Boolean {
        val uri = namedCopy(context, pdfFile, title)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun print(context: Context, pdfFile: File, documentName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        printManager.print(documentName, PdfPrintDocumentAdapter(context, pdfFile), PrintAttributes.Builder().build())
    }
}
