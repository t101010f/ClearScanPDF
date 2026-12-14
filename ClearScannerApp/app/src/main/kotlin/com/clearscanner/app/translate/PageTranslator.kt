package com.clearscanner.app.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.clearscanner.app.R
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A failure with a message that can be shown to the user as is. */
open class TranslationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The page was read fine but holds no English text worth translating. */
class NoEnglishTextException(message: String) : TranslationException(message)

/** One translated paragraph ready to draw: its [area] in image pixels, background colour and Arabic [layout]. */
class LiveBlock(val area: Rect, val layout: StaticLayout, val bg: Int, val flat: Boolean)

/** [bitmap] is the page with the Arabic text drawn over the English; [text] is the Arabic text alone. */
class TranslationResult(val bitmap: Bitmap, val text: String)

/**
 * Translates a scanned English page into Arabic while keeping its layout: reads the text blocks with
 * ML Kit (on-device Latin recognition), translates each paragraph with ML Kit Translate (on-device
 * after a one-time ~30 MB Arabic model download) and draws the Arabic over the erased English.
 */
@Singleton
class PageTranslator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: TranslationModelManager,
    private val detector: TextDetector
) {

    private val translator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.ARABIC)
                .build()
        )
    }

    private val typeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.cairo) ?: Typeface.DEFAULT
    }

    val modelState get() = modelManager.state

    suspend fun isModelDownloaded(): Boolean = modelManager.isDownloaded()

    fun cancelModelDownload() = modelManager.cancel()

    /** Frees the ~30 MB the Arabic model occupies; it can be downloaded again later. */
    suspend fun deleteModel() = modelManager.delete()

    /** Downloads the Arabic model if it is missing; needs internet only the first time. */
    suspend fun ensureModel() = modelManager.downloadAndAwait()

    suspend fun translate(page: Bitmap): TranslationResult {
        ensureModel()

        val candidates = try {
            detector.thorough(page)
        } catch (e: Exception) {
            throw TranslationException("تعذّرت قراءة النص من الصورة", e)
        }

        val items = ArrayList<Pair<Candidate, String>>()
        for (block in candidates) {
            val source = block.text
            if (!worthTranslating(source)) continue
            val arabic = try {
                translator.translate(source).awaitResult().trim()
            } catch (e: Exception) {
                throw TranslationException("تعذّرت الترجمة، حاول مرة أخرى", e)
            }
            if (arabic.isNotEmpty() && arabic != source) items += block to arabic
        }
        if (items.isEmpty()) throw NoEnglishTextException("لم يُعثر على نص إنجليزي في الصفحة")

        return TranslationResult(render(page, items), items.joinToString("\n\n") { it.second })
    }

    /** At least two Latin letters; numbers and symbols alone are left untouched. */
    private fun worthTranslating(text: String): Boolean = text.count { it in 'A'..'Z' || it in 'a'..'z' } >= 2

    private fun render(source: Bitmap, items: List<Pair<Candidate, String>>): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        for ((block, arabic) in items) {
            buildBlock(source, block, arabic)?.let { drawBlock(canvas, it) }
        }
        return out
    }

    /** Erases the English under [block] and writes the Arabic into [LiveBlock.layout]; null for tiny blocks. */
    private fun buildBlock(source: Bitmap, block: Candidate, arabic: String): LiveBlock? {
        val box = block.box
        if (box.width() < 24 || box.height() < 12) return null
        val bounds = Rect(0, 0, source.width, source.height)
        val lines = block.lineCount.coerceAtLeast(1)
        val pad = max(2, (box.height() / lines) / 8)
        val area = Rect(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad)
        if (!area.intersect(bounds)) return null

        val (bg, flat) = sampleBackground(source, area)
        val lineHeight = box.height().toFloat() / lines
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@PageTranslator.typeface
            color = if (luminance(bg) > 140) Color.rgb(20, 20, 20) else Color.WHITE
        }
        val layout = fit(arabic, paint, area.width(), area.height(), max(10f, lineHeight * 0.45f), max(12f, lineHeight * 1.05f))
        return LiveBlock(area, layout, bg, flat)
    }

    /** Draws [block] on [canvas] in the coordinates of the bitmap it was built from. */
    fun drawBlock(canvas: Canvas, block: LiveBlock) {
        val fill = Paint().apply { color = block.bg; alpha = if (block.flat) 255 else 235 }
        canvas.drawRect(block.area, fill)
        canvas.save()
        canvas.translate(block.area.left.toFloat(), block.area.top.toFloat())
        block.layout.draw(canvas)
        canvas.restore()
    }

    // ---- Live translation (camera preview) ----

    /** Source text → Arabic, so a paragraph seen in several frames is translated once. */
    private val liveCache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 300
    }

    /** Translated paragraphs of one camera frame, in the frame's own pixel coordinates; saves nothing. */
    suspend fun liveBlocks(frame: Bitmap): List<LiveBlock> {
        if (modelManager.state.value !is ModelDownloadState.Ready && !modelManager.isDownloaded()) {
            throw TranslationException("نموذج الترجمة غير منزَّل — نزّله من الإعدادات ثم الترجمة")
        }
        val candidates = try {
            detector.quick(frame)
        } catch (e: Exception) {
            throw TranslationException("تعذّرت قراءة النص", e)
        }
        val result = ArrayList<LiveBlock>()
        for (block in candidates) {
            val source = block.text
            if (!worthTranslating(source)) continue
            val arabic = synchronized(liveCache) { liveCache[source] } ?: try {
                translator.translate(source).awaitResult().trim().also { synchronized(liveCache) { liveCache[source] = it } }
            } catch (e: Exception) {
                throw TranslationException("تعذّرت الترجمة", e)
            }
            if (arabic.isEmpty() || arabic == source) continue
            buildBlock(frame, block, arabic)?.let { result += it }
        }
        return result
    }

    /** The largest text size (between [minSize] and [maxSize]) whose layout fits [height]. */
    private fun fit(text: String, paint: TextPaint, width: Int, height: Int, minSize: Float, maxSize: Float): StaticLayout {
        fun layoutAt(size: Float): StaticLayout {
            paint.textSize = size
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
                .setIncludePad(false)
                .build()
        }
        var best = layoutAt(minSize)
        var low = minSize
        var high = max(minSize, maxSize)
        repeat(8) {
            val mid = (low + high) / 2
            val candidate = layoutAt(mid)
            if (candidate.height <= height) { best = candidate; low = mid } else high = mid
        }
        return best
    }

    /** Average colour just outside [area]; `flat` is false when the surroundings vary a lot (a photo). */
    private fun sampleBackground(bitmap: Bitmap, area: Rect): Pair<Int, Boolean> {
        val points = ArrayList<IntArray>()
        val step = max(1, max(area.width(), area.height()) / 24)
        fun add(x: Int, y: Int) {
            points += intArrayOf(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1))
        }
        var x = area.left
        while (x <= area.right) { add(x, area.top - 2); add(x, area.bottom + 2); x += step }
        var y = area.top
        while (y <= area.bottom) { add(area.left - 2, y); add(area.right + 2, y); y += step }

        var r = 0L; var g = 0L; var b = 0L
        val lums = IntArray(points.size)
        points.forEachIndexed { i, p ->
            val c = bitmap.getPixel(p[0], p[1])
            r += Color.red(c); g += Color.green(c); b += Color.blue(c)
            lums[i] = luminance(c)
        }
        val n = max(1, points.size)
        val mean = Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        val meanLum = lums.average()
        val std = sqrt(lums.sumOf { (it - meanLum) * (it - meanLum) } / n)
        return mean to (std < 28.0)
    }

    private fun luminance(c: Int): Int = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)).toInt()
}

internal suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
