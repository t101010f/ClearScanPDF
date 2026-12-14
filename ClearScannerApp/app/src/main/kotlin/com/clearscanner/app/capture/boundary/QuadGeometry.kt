package com.clearscanner.app.capture.boundary

import android.graphics.PointF
import kotlin.math.abs

object QuadGeometry {

    fun fullQuad(width: Int, height: Int): List<PointF> = listOf(
        PointF(0f, 0f), PointF(width.toFloat(), 0f),
        PointF(width.toFloat(), height.toFloat()), PointF(0f, height.toFloat())
    )

    /** Returns corners as TL, TR, BR, BL regardless of how the user dragged them. */
    fun orderCorners(points: List<PointF>): List<PointF> {
        val tl = points.minBy { it.x + it.y }
        val br = points.maxBy { it.x + it.y }
        val tr = points.minBy { it.y - it.x }
        val bl = points.maxBy { it.y - it.x }
        val ordered = listOf(tl, tr, br, bl)
        // Degenerate drags can make the heuristic pick the same point twice; keep the raw order then.
        return if (ordered.toSet().size == 4) ordered else points
    }

    fun clamp(point: PointF, width: Int, height: Int): PointF =
        PointF(point.x.coerceIn(0f, width.toFloat()), point.y.coerceIn(0f, height.toFloat()))

    /** Rejects quads too small or too twisted to warp into a sensible page. */
    fun isUsable(corners: List<PointF>, width: Int, height: Int): Boolean {
        if (corners.size != 4) return false
        val area = abs(shoelace(corners))
        return area > width * height * 0.02f && isConvex(corners)
    }

    /** Rotates a quad expressed in a [width]x[height] image by 90° clockwise into the rotated image's space. */
    fun rotateClockwise(corners: List<PointF>, height: Int): List<PointF> =
        corners.map { PointF(height - it.y, it.x) }

    fun rotateCounterClockwise(corners: List<PointF>, width: Int): List<PointF> =
        corners.map { PointF(it.y, width - it.x) }

    private fun shoelace(p: List<PointF>): Float {
        var sum = 0f
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % p.size]
            sum += a.x * b.y - b.x * a.y
        }
        return sum / 2f
    }

    private fun isConvex(p: List<PointF>): Boolean {
        var sign = 0
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % 4]
            val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s != 0) {
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return true
    }
}
