package com.clearscanner.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.clearscanner.app.data.local.db.entity.PdfPageSize
import com.clearscanner.app.data.settings.PdfContentMode
import com.clearscanner.app.data.settings.PdfOrientation
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

data class PdfLayout(
    val pageSize: PdfPageSize,
    val quality: Int,
    val orientation: PdfOrientation = PdfOrientation.AUTO,
    val contentMode: PdfContentMode = PdfContentMode.FIT,
    val dpi: Int = 300
)

/**
 * Writes page images into a PDF with PdfBox, embedding them as JPEG data. (Android's PdfDocument
 * stores bitmaps losslessly, so files were large and the quality setting barely changed their size.)
 */
@Singleton
class PdfBuilder @Inject constructor(@ApplicationContext private val context: Context) {

    @Volatile private var initialized = false

    /** [password], when given, encrypts the file so opening it asks for the password. */
    fun build(pageImagePaths: List<String?>, layout: PdfLayout, outputFile: File, password: String? = null) {
        if (!initialized) {
            PDFBoxResourceLoader.init(context)
            initialized = true
        }
        PDDocument(MemoryUsageSetting.setupMixed(32L * 1024 * 1024)).use { document ->
            for (imagePath in pageImagePaths) {
                val page = imagePath?.let { loadPage(it, layout) }
                val (width, height) = pageDimensions(layout, page?.width, page?.height)
                val pdPage = PDPage(PDRectangle(width.toFloat(), height.toFloat()))
                document.addPage(pdPage)
                if (page != null) {
                    val image = JPEGFactory.createFromByteArray(document, page.jpeg)
                    PDPageContentStream(document, pdPage).use { stream ->
                        draw(stream, image, page.width, page.height, width, height, layout.contentMode)
                    }
                }
            }
            if (!password.isNullOrEmpty()) {
                document.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply { encryptionKeyLength = 128 })
            }
            document.save(outputFile)
        }
    }

    private class PageImage(val jpeg: ByteArray, val width: Int, val height: Int)

    /**
     * Limits pixels to what the chosen dpi needs on the target page and encodes at the layout's
     * quality; a stored JPEG that needs neither change is embedded byte-for-byte.
     */
    private fun loadPage(path: String, layout: PdfLayout): PageImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val (pw, ph) = pageDimensions(layout, bounds.outWidth, bounds.outHeight)
        val maxPx = (max(pw, ph) / 72f * layout.dpi).roundToInt()
        val long = max(bounds.outWidth, bounds.outHeight)
        val needsScale = layout.pageSize != PdfPageSize.FIT_CONTENT && long > maxPx
        val isJpeg = bounds.outMimeType == "image/jpeg"
        if (!needsScale && layout.quality >= 95 && isJpeg) {
            return PageImage(File(path).readBytes(), bounds.outWidth, bounds.outHeight)
        }
        var bitmap = BitmapFactory.decodeFile(path) ?: return null
        if (needsScale) {
            val s = maxPx.toFloat() / long
            val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).roundToInt(), (bitmap.height * s).roundToInt(), true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val buffer = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, layout.quality.coerceIn(10, 95), buffer)
        val result = PageImage(buffer.toByteArray(), bitmap.width, bitmap.height)
        bitmap.recycle()
        return result
    }

    private fun pageDimensions(layout: PdfLayout, imageW: Int?, imageH: Int?): Pair<Int, Int> {
        if (layout.pageSize == PdfPageSize.FIT_CONTENT) {
            if (imageW == null || imageH == null) return PdfPageSize.A4.widthPt to PdfPageSize.A4.heightPt
            return (imageW * 72f / layout.dpi).roundToInt().coerceAtLeast(1) to
                (imageH * 72f / layout.dpi).roundToInt().coerceAtLeast(1)
        }
        val w = layout.pageSize.widthPt
        val h = layout.pageSize.heightPt
        val landscape = when (layout.orientation) {
            PdfOrientation.PORTRAIT -> false
            PdfOrientation.LANDSCAPE -> true
            PdfOrientation.AUTO -> imageW != null && imageH != null && imageW > imageH
        }
        return if (landscape) h to w else w to h
    }

    /** PDF coordinates start at the bottom-left; centring makes that irrelevant except for clipping. */
    private fun draw(
        stream: PDPageContentStream,
        image: com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject,
        imageW: Int, imageH: Int, pageW: Int, pageH: Int,
        mode: PdfContentMode
    ) {
        when (mode) {
            PdfContentMode.STRETCH -> stream.drawImage(image, 0f, 0f, pageW.toFloat(), pageH.toFloat())
            PdfContentMode.FIT, PdfContentMode.FILL -> {
                val sx = pageW / imageW.toFloat()
                val sy = pageH / imageH.toFloat()
                val scale = if (mode == PdfContentMode.FIT) minOf(sx, sy) else maxOf(sx, sy)
                val w = imageW * scale
                val h = imageH * scale
                stream.saveGraphicsState()
                stream.addRect(0f, 0f, pageW.toFloat(), pageH.toFloat())
                stream.clip()
                stream.drawImage(image, (pageW - w) / 2f, (pageH - h) / 2f, w, h)
                stream.restoreGraphicsState()
            }
        }
    }
}
