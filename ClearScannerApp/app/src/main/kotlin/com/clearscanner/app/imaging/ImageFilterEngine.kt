package com.clearscanner.app.imaging

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/** The four exclusive enhancement modes, in the reference chip order (RTL: الأصلي is rightmost). */
enum class ScanMode(val label: String) {
    ORIGINAL("الأصلي"),
    LIGHTEN("صورة"),
    DOCUMENT("وثيقة"),
    DOCUMENT_STRONG("واضح")
}

/**
 * Page filters matching the reference scanner's behaviour. Each mode combines independently with
 * the colour toggle (ملوّن / رمادي), exactly as in the reference app.
 */
object ImageFilterEngine {

    // Smooth "S" response curves: (1 - cos(pi * (i/255)^gamma)) / 2 * 255.
    private val curve0625 = IntArray(256) { sCurve(it, 0.625) }
    private val curve08 = IntArray(256) { i -> ((1 - cos((i / 255.0).pow(0.8) * PI)) * 0.5 * 255.0).toInt() }
    private val curve07 = IntArray(256) { sCurve(it, 0.7) }
    private val ratioCurve = IntArray(2001) { j ->
        if (j == 2000) 2000 else ((1 - cos((j / 2000.0).pow(0.7) * PI)) * 0.5 * 2000.0).toInt()
    }

    /** darkness (0..255) relative to background (0..255) -> output level. */
    private val darkOnBackground = IntArray(256 * 256).also { t ->
        for (r in 0 until 256) for (c in 0 until 256) {
            val idx = if (c == 0) 0 else min(2000, (r * 2000) / c)
            t[r * 256 + c] = 255 - ratioCurve[idx] * 255 / 2000
        }
    }

    private fun sCurve(i: Int, gamma: Double): Int {
        val v = (1 - cos((i / 255.0).pow(gamma) * PI)) * 0.5 * 255.0
        return if (i < 128) v.toInt() else Math.round(v).toInt()
    }

    fun apply(source: Bitmap, mode: ScanMode, colored: Boolean, brightness: Float = 0f, contrast: Float = 1f): Bitmap {
        OpenCvInitializer.ensureInitialized()
        val filtered = when (mode) {
            ScanMode.ORIGINAL -> original(source, colored)
            ScanMode.LIGHTEN -> lighten(source, colored)
            ScanMode.DOCUMENT -> enhanceDocument(source, strong = false, colored = colored)
            ScanMode.DOCUMENT_STRONG -> enhanceDocument(source, strong = true, colored = colored)
        }
        return if (brightness == 0f && contrast == 1f) filtered else adjust(filtered, brightness, contrast)
    }

    // ---- الأصلي ----

    private fun original(bitmap: Bitmap, colored: Boolean): Bitmap {
        if (colored) return bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val mat = toMat(bitmap)
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGB2GRAY)
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_GRAY2BGRA, 4)
        return toBitmap(mat)
    }

    // ---- صورة: auto levels from the 2% darkest/brightest pixels ----

    private fun lighten(bitmap: Bitmap, colored: Boolean): Bitmap {
        val (black, white) = estimateLevels(bitmap)
        val range = white - black
        val lut = ByteArray(256) { x ->
            val v = when {
                range < 0 -> x
                x <= black -> 0
                x >= white -> 255
                else -> floor(((x - black).toFloat() / range.toFloat() * 255f).toDouble() + 0.5).toInt().coerceIn(0, 255)
            }
            v.toByte()
        }
        val src = toMat(bitmap)
        val table = Mat(1, 256, CvType.CV_8UC1).also { it.put(0, 0, lut) }
        val dst = Mat()
        Core.LUT(src, table, dst)
        if (!colored) Imgproc.cvtColor(dst, dst, Imgproc.COLOR_BGR2GRAY)
        src.release(); table.release()
        return toBitmap(dst)
    }

    private fun estimateLevels(bitmap: Bitmap): Pair<Int, Int> {
        val thumb = Bitmap.createScaledBitmap(bitmap, 100, 100, true)
        val hist = IntArray(256)
        for (x in 0 until 100) for (y in 0 until 100) {
            val p = thumb.getPixel(x, y)
            hist[(((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)) / 3]++
        }
        if (thumb !== bitmap) thumb.recycle()
        var acc = 0
        var black = 0
        while (acc < 200 && black < 256) { acc += hist[black]; black++ }
        acc = 0
        var white = 255
        while (acc < 200 && white > 0) { acc += hist[white]; white-- }
        return black to white
    }

    // ---- وثيقة / واضح ----

    private fun enhanceDocument(bitmap: Bitmap, strong: Boolean, colored: Boolean): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val bg = BackgroundEstimator.estimate(src, w, h)
        val back = bg.background

        // Edge strength for the normal document mode: median-filtered gray + Laplacian.
        val edges: ByteArray? = if (!strong) {
            val mat = toMat(bitmap)
            val gray = Mat()
            Imgproc.cvtColor(mat, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.medianBlur(gray, gray, 3)
            Imgproc.Laplacian(gray, gray, CvType.CV_8U, 3, 1.0, 0.0, Core.BORDER_DEFAULT)
            ByteArray(w * h).also { gray.get(0, 0, it); mat.release(); gray.release() }
        } else null

        val curve = if (strong) curve0625 else curve08
        val out = IntArray(w * h)
        if (bg.paperIsWhite) {
            for (i in 0 until w * h) {
                val s = src[i]; val b = back[i]
                val bR = (b shr 16) and 0xFF; val bG = (b shr 8) and 0xFF; val bB = b and 0xFF
                val lap = edges?.let { it[i].toInt() and 0xFF } ?: 0
                val r = whiteChannel(((s shr 16) and 0xFF) - bR, bR, strong, lap)
                val g = whiteChannel(((s shr 8) and 0xFF) - bG, bG, strong, lap)
                val bl = whiteChannel((s and 0xFF) - bB, bB, strong, lap)
                out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        } else {
            for (i in 0 until w * h) {
                val s = src[i]; val b = back[i]
                val r = tintedChannel(((s shr 16) and 0xFF), (b shr 16) and 0xFF, bg.targetR, curve, strong)
                val g = tintedChannel(((s shr 8) and 0xFF), (b shr 8) and 0xFF, bg.targetG, curve, strong)
                val bl = tintedChannel(s and 0xFF, b and 0xFF, bg.targetB, curve, strong)
                out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        if (colored) return result
        val mat = toMat(result)
        result.recycle()
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_BGR2GRAY)
        return toBitmap(mat)
    }

    private fun signed(curve: IntArray, d: Int) = if (d < 0) -curve[-d] else curve[d]

    /** White paper: anything at least as light as the background becomes pure white. */
    private fun whiteChannel(d: Int, background: Int, strong: Boolean, lap: Int): Int {
        val v = if (strong) {
            signed(curve0625, d)
        } else if (lap == 0) {
            signed(curve08, d)
        } else {
            // Blend toward the stronger curve on edges (text strokes) for crisper characters.
            val f = min(lap / 50f, 1f)
            val a = signed(curve08, d)
            val c = signed(curve0625, d)
            (if (c - a != 0 && a <= c) a + (c - a) * f else a - (a - c) * f).toInt()
        }
        return if (v >= 0) 255 else darkOnBackground[(-v) * 256 + background]
    }

    /** Tinted paper: map the background to the paper colour and stretch around it. */
    private fun tintedChannel(src: Int, background: Int, target: Int, curve: IntArray, strong: Boolean): Int {
        val d = src - background
        val curved = signed(curve, d)
        var out = target
        if (curved != 0) {
            val x = if (strong) curved else d
            out = if (x >= 0) {
                val idx = if (255 - background == 0) 0 else min(2000, (x * 2000) / (255 - background))
                ratioCurve[idx] * (255 - target) / 2000 + target
            } else {
                val idx = if (background == 0) 0 else min(2000, (-x * 2000) / background)
                ratioCurve[idx] * target / -2000 + target
            }
        }
        if (out > 254) out = 255
        return out.coerceAtLeast(0)
    }

    // ---- Signature from a photo ----

    /** Black ink on a transparent background, alpha = curved difference from the paper. */
    fun enhanceSignature(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val back = BackgroundEstimator.estimate(src, w, h).background

        fun diff(i: Int): Triple<Int, Int, Int> {
            val s = src[i]; val b = back[i]
            return Triple(
                abs(((s shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
                abs(((s shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
                abs((s and 0xFF) - (b and 0xFF))
            )
        }

        var maxDiff = 0
        for (i in 0 until w * h) { val (r, g, b) = diff(i); maxDiff = maxOf(maxDiff, r, g, b) }

        // Apply the curve repeatedly until the strongest ink reaches near-opaque (max 10 passes).
        var v = maxDiff
        var passes = 0
        do { v = curve07[v]; passes++ } while (v < 250 && passes < 10)
        val lut = IntArray(256) { it }
        repeat(passes) { for (i in 0 until 256) lut[i] = curve07[lut[i]] }

        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val (r, g, b) = diff(i)
            val alpha = min(255, maxOf(lut[r], lut[g], lut[b]))
            out[i] = alpha shl 24
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(out, 0, w, 0, 0, w, h) }
    }

    /** Crops away fully transparent margins (keeps a small pad) so a placed signature is sized by its ink. */
    fun trimTransparent(bitmap: Bitmap, pad: Int = 4): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 8) {
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return bitmap
        val left = (minX - pad).coerceAtLeast(0)
        val top = (minY - pad).coerceAtLeast(0)
        val right = (maxX + pad + 1).coerceAtMost(w)
        val bottom = (maxY + pad + 1).coerceAtMost(h)
        if (left == 0 && top == 0 && right == w && bottom == h) return bitmap
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top).also { bitmap.recycle() }
    }

    // ---- Helpers ----

    /** brightness in -80..80, contrast in 0.5..2.0 */
    private fun adjust(bitmap: Bitmap, brightness: Float, contrast: Float): Bitmap {
        val src = toMat(bitmap)
        val out = Mat()
        src.convertTo(out, -1, contrast.toDouble(), brightness.toDouble())
        bitmap.recycle()
        src.release()
        return toBitmap(out)
    }

    private fun toMat(bitmap: Bitmap): Mat = Mat().also { Utils.bitmapToMat(bitmap, it) }

    private fun toBitmap(mat: Mat): Bitmap {
        val out = Bitmap.createBitmap(mat.cols(), mat.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(mat, out)
        mat.release()
        return out
    }
}
