package com.clearscanner.app.translate

import android.graphics.Bitmap
import android.graphics.Rect
import com.clearscanner.app.imaging.OpenCvInitializer
import com.clearscanner.app.ocr.TextRecognitionManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A paragraph of English found on a page, in the page's own pixel coordinates. */
class Candidate(val box: Rect, val text: String, val lineCount: Int)

/**
 * Finds the English paragraphs on a page. [thorough] gives hard pages (decorative or handwritten-looking
 * fonts, blurry or small text, text on coloured boxes) several chances: ML Kit on the original, on a
 * contrast-enhanced copy, on an enlarged copy and on a black-and-white copy, then Tesseract's sparse-text
 * mode if little was found. Each pass only adds paragraphs that the earlier ones missed.
 */
@Singleton
class TextDetector @Inject constructor(
    private val tesseract: TextRecognitionManager
) {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** One ML Kit pass: fast enough for the live camera. */
    suspend fun quick(bitmap: Bitmap): List<Candidate> = mlKit(bitmap, 1f, minConfidence = 0f)

    suspend fun thorough(bitmap: Bitmap): List<Candidate> {
        val found = ArrayList<Candidate>()
        fun merge(list: List<Candidate>) {
            for (c in list) if (found.none { overlaps(it.box, c.box) }) found += c
        }

        merge(mlKit(bitmap, 1f, minConfidence = 0f))
        if (!OpenCvInitializer.ensureInitialized()) return found

        val enhanced = runCatching { enhance(bitmap) }.getOrNull() ?: return found
        try {
            merge(extraPass { mlKit(enhanced, 1f) })

            val longEdge = max(bitmap.width, bitmap.height)
            if (longEdge < 1800) {
                val factor = min(2f, 3600f / longEdge)
                val enlarged = Bitmap.createScaledBitmap(
                    enhanced, (enhanced.width * factor).roundToInt(), (enhanced.height * factor).roundToInt(), true
                )
                try { merge(extraPass { mlKit(enlarged, factor) }) } finally { if (enlarged !== enhanced) enlarged.recycle() }
            }

            val binary = runCatching { binarize(enhanced) }.getOrNull()
            if (binary != null) {
                try { merge(extraPass { mlKit(binary, 1f) }) } finally { binary.recycle() }
            }

            if (found.size < 3) merge(extraPass { tesseractParagraphs(enhanced) })
        } finally {
            enhanced.recycle()
        }
        return found
    }

    /** A failing extra pass never spoils what the earlier passes found. */
    private suspend fun extraPass(block: suspend () -> List<Candidate>): List<Candidate> =
        runCatching { block() }.getOrDefault(emptyList())

    /**
     * ML Kit blocks as candidates. Boxes are divided by [scale] to return to the original page size.
     * Extra passes keep only lines ML Kit is reasonably sure about, to avoid reading drawings as text.
     */
    private suspend fun mlKit(bitmap: Bitmap, scale: Float, minConfidence: Float = 0.5f): List<Candidate> {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
        return result.textBlocks.mapNotNull { block ->
            val box = block.boundingBox ?: return@mapNotNull null
            val lines = block.lines.filter { it.confidence >= minConfidence }
            if (lines.isEmpty()) return@mapNotNull null
            Candidate(scaleRect(box, scale), lines.joinToString(" ") { it.text }.trim(), lines.size)
        }
    }

    private suspend fun tesseractParagraphs(bitmap: Bitmap): List<Candidate> =
        tesseract.recognizeParagraphs(bitmap, "eng").mapNotNull { p ->
            val text = p.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val joined = text.joinToString(" ")
            val nonSpace = joined.count { !it.isWhitespace() }
            val letters = joined.count { it in 'A'..'Z' || it in 'a'..'z' }
            val hasWord = joined.split(' ').any { w -> w.count { it in 'A'..'Z' || it in 'a'..'z' } >= 2 }
            if (p.confidence < 60f || nonSpace == 0 || letters < nonSpace * 0.6f || !hasWord) null
            else Candidate(Rect(p.box), joined, text.size.coerceAtLeast(1))
        }

    private fun scaleRect(r: Rect, scale: Float): Rect = if (scale == 1f) Rect(r) else Rect(
        (r.left / scale).roundToInt(), (r.top / scale).roundToInt(),
        (r.right / scale).roundToInt(), (r.bottom / scale).roundToInt()
    )

    /** True when the two boxes share more than 30% of the smaller one. */
    private fun overlaps(a: Rect, b: Rect): Boolean {
        val inter = Rect(a)
        if (!inter.intersect(b)) return false
        val smaller = min(a.width().toLong() * a.height(), b.width().toLong() * b.height()).coerceAtLeast(1)
        return inter.width().toLong() * inter.height() > smaller * 0.3
    }

    /** Grey, local contrast (CLAHE) and an unsharp mask: helps faint and blurry text. */
    private fun enhance(bitmap: Bitmap): Bitmap {
        val src = Mat()
        val gray = Mat()
        val blur = Mat()
        val sharp = Mat()
        val rgba = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.createCLAHE(2.0, Size(8.0, 8.0)).apply(gray, gray)
            Imgproc.GaussianBlur(gray, blur, Size(0.0, 0.0), 3.0)
            org.opencv.core.Core.addWeighted(gray, 1.5, blur, -0.5, 0.0, sharp)
            Imgproc.cvtColor(sharp, rgba, Imgproc.COLOR_GRAY2RGBA)
            val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(rgba, out)
            return out
        } finally {
            src.release(); gray.release(); blur.release(); sharp.release(); rgba.release()
        }
    }

    /** Adaptive black-and-white: separates text from coloured boxes and uneven light. */
    private fun binarize(bitmap: Bitmap): Bitmap {
        val src = Mat()
        val gray = Mat()
        val bin = Mat()
        val rgba = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
            var block = max(15, min(bitmap.width, bitmap.height) / 40)
            if (block % 2 == 0) block++
            Imgproc.adaptiveThreshold(gray, bin, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 10.0)
            Imgproc.cvtColor(bin, rgba, Imgproc.COLOR_GRAY2RGBA)
            val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(rgba, out)
            return out
        } finally {
            src.release(); gray.release(); bin.release(); rgba.release()
        }
    }
}
