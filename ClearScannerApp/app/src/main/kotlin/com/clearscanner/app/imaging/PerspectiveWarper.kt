package com.clearscanner.app.imaging

import android.graphics.Bitmap
import android.graphics.PointF
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PerspectiveWarper {

    /** [corners] must be ordered top-left, top-right, bottom-right, bottom-left, in bitmap pixels. */
    fun warp(source: Bitmap, corners: List<PointF>): Bitmap {
        require(corners.size == 4)
        val (tl, tr, br, bl) = corners

        // An axis-aligned selection needs no resampling: copy the pixels as-is to keep full sharpness.
        val tol = 2f
        if (abs(tl.y - tr.y) <= tol && abs(bl.y - br.y) <= tol && abs(tl.x - bl.x) <= tol && abs(tr.x - br.x) <= tol) {
            val left = min(tl.x, bl.x).roundToInt().coerceIn(0, source.width - 1)
            val top = min(tl.y, tr.y).roundToInt().coerceIn(0, source.height - 1)
            val right = max(tr.x, br.x).roundToInt().coerceIn(left + 1, source.width)
            val bottom = max(bl.y, br.y).roundToInt().coerceIn(top + 1, source.height)
            return Bitmap.createBitmap(source, left, top, right - left, bottom - top).let {
                if (it === source) source.copy(Bitmap.Config.ARGB_8888, true) else it
            }
        }

        OpenCvInitializer.ensureInitialized()
        val width = max(distance(tl, tr), distance(bl, br)).roundToInt().coerceAtLeast(1)
        val height = max(distance(tl, bl), distance(tr, br)).roundToInt().coerceAtLeast(1)

        val src = Mat(4, 1, CvType.CV_32FC2).apply {
            put(0, 0, floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y))
        }
        val dst = Mat(4, 1, CvType.CV_32FC2).apply {
            put(0, 0, floatArrayOf(0f, 0f, width - 1f, 0f, width - 1f, height - 1f, 0f, height - 1f))
        }
        val transform = Imgproc.getPerspectiveTransform(src, dst)

        val input = Mat()
        Utils.bitmapToMat(source, input)
        val output = Mat()
        Imgproc.warpPerspective(input, output, transform, Size(width.toDouble(), height.toDouble()), Imgproc.INTER_CUBIC)

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(output, result)
        listOf(src, dst, transform, input, output).forEach { it.release() }
        return result
    }

    private fun distance(a: PointF, b: PointF): Double =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}
