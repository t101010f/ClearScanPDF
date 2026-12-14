package com.clearscanner.app.imaging

import android.graphics.Bitmap
import android.graphics.PointF
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Finds the most likely document outline: the largest convex 4-sided contour covering
 * at least [minAreaFraction] of the image. Works on a small copy for speed and maps the
 * result back to [bitmap] coordinates. Returns null when nothing convincing is found.
 */
object EdgeDetector {
    private const val WORK_LONG_EDGE = 640

    fun detect(bitmap: Bitmap, minAreaFraction: Double = 0.2): List<PointF>? {
        OpenCvInitializer.ensureInitialized()
        val scale = WORK_LONG_EDGE.toDouble() / maxOf(bitmap.width, bitmap.height)
        val small = if (scale < 1) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else bitmap
        val factor = if (scale < 1) 1.0 / scale else 1.0

        val src = Mat().also { Utils.bitmapToMat(small, it) }
        val gray = Mat()
        Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
        val edges = Mat()
        Imgproc.Canny(gray, edges, 50.0, 150.0)
        Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))

        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)

        val imageArea = small.width.toDouble() * small.height
        var best: List<PointF>? = null
        var bestArea = imageArea * minAreaFraction
        for (contour in contours) {
            val curve = MatOfPoint2f(*contour.toArray())
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true)
            val points = approx.toArray()
            if (points.size == 4) {
                val asInt = MatOfPoint(*points)
                val area = Imgproc.contourArea(approx)
                if (area > bestArea && Imgproc.isContourConvex(asInt)) {
                    bestArea = area
                    best = points.map { PointF((it.x * factor).toFloat(), (it.y * factor).toFloat()) }
                }
                asInt.release()
            }
            curve.release(); approx.release(); contour.release()
        }

        src.release(); gray.release(); edges.release()
        if (small !== bitmap) small.recycle()
        return best
    }
}
