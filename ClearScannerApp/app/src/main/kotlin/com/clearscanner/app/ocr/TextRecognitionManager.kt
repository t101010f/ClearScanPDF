package com.clearscanner.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline OCR via Tesseract4Android, bundling Arabic ("ara") + Latin ("eng") trained data.
 * Chosen because ML Kit's on-device Text Recognition v2 does not cover Arabic script at all,
 * and the reference screenshots are Arabic-first documents (see plan "OCR" section + risk #3:
 * validate Arabic accuracy on real samples before committing further OCR UI work).
 */
/** A Tesseract paragraph: its text, box in image pixels and confidence (0..100). */
class OcrParagraph(val box: android.graphics.Rect, val text: String, val confidence: Float)

@Singleton
class TextRecognitionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val tessDataDir: File by lazy {
        File(context.filesDir, "tessdata").apply { mkdirs() }
    }

    suspend fun recognize(imagePath: String, languages: String = "ara+eng"): String =
        withContext(Dispatchers.Default) {
            ensureTrainedDataExtracted()
            val api = TessBaseAPI()
            try {
                api.init(context.filesDir.absolutePath, languages)
                val bitmap = BitmapFactory.decodeFile(imagePath)
                api.setImage(bitmap)
                api.utF8Text ?: ""
            } finally {
                api.recycle()
            }
        }

    /**
     * Paragraphs with their boxes, read in sparse-text mode (finds scattered text such as posters and
     * covers). Used by translation as a fallback reader; [OcrParagraph.confidence] is 0..100.
     */
    suspend fun recognizeParagraphs(bitmap: Bitmap, languages: String = "eng"): List<OcrParagraph> =
        withContext(Dispatchers.Default) {
            ensureTrainedDataExtracted()
            val api = TessBaseAPI()
            try {
                if (!api.init(context.filesDir.absolutePath, languages)) return@withContext emptyList()
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                api.setImage(bitmap)
                api.utF8Text
                val out = ArrayList<OcrParagraph>()
                val iterator = api.resultIterator ?: return@withContext out
                try {
                    iterator.begin()
                    val level = TessBaseAPI.PageIteratorLevel.RIL_PARA
                    do {
                        val text = iterator.getUTF8Text(level) ?: continue
                        out += OcrParagraph(iterator.getBoundingRect(level), text, iterator.confidence(level))
                    } while (iterator.next(level))
                } finally {
                    iterator.delete()
                }
                out
            } finally {
                api.recycle()
            }
        }

    /** Copies the bundled trained-data assets into Tesseract's expected files-dir layout once. */
    private fun ensureTrainedDataExtracted() {
        listOf("ara.traineddata", "eng.traineddata").forEach { fileName ->
            val target = File(tessDataDir, fileName)
            if (!target.exists()) {
                context.assets.open("tessdata/$fileName").use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }
    }
}
