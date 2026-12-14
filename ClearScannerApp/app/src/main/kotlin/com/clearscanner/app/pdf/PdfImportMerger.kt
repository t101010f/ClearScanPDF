package com.clearscanner.app.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min

/**
 * Imports an existing PDF by rendering each page to an image (≈300 dpi, long edge ≤ 3508px), so
 * imported pages become normal pages that can be filtered, signed and re-exported.
 * The source PDF's selectable text is not kept, as with any scanned page.
 */
class PdfImportMerger @Inject constructor() {

    fun rasterizePages(pdfFile: File, newPageFile: () -> File): List<File> {
        val results = mutableListOf<File>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { page ->
                        val scale = min(300f / 72f, 3508f / max(page.width, page.height))
                        val bitmap = Bitmap.createBitmap(
                            (page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val out = newPageFile()
                        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                        bitmap.recycle()
                        results.add(out)
                    }
                }
            }
        }
        return results
    }
}
