package com.clearscanner.app.imaging

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Estimates the paper (background) colour across a page, shared by the document filters and the
 * signature scanner. Behaviour matches the reference app's scanner: per-block colour modes, a
 * block-connectivity pass that keeps only the dominant light "paper" region, neighbour filling,
 * then a blurred, upscaled background map.
 */
object BackgroundEstimator {

    class Result(
        /** Full-size background map, packed ARGB like [Bitmap.getPixels]. */
        val background: IntArray,
        /** Paper colour targets: 255/255/255 when the page looks like ordinary light paper. */
        val targetR: Int,
        val targetG: Int,
        val targetB: Int
    ) {
        val paperIsWhite get() = targetR == 255 && targetG == 255 && targetB == 255
    }

    private class Block(
        val x: Int, val y: Int,
        val r: Int, val g: Int, val b: Int,
        var label: Int,
        val paper: Boolean
    )

    fun estimate(pixels: IntArray, width: Int, height: Int): Result {
        var blockSize = sqrt(((height * width) / 8000).toDouble()).toInt()
        if (blockSize <= 14) blockSize = 14
        val step = blockSize + 1
        val gx = width / step + 1
        val gy = height / step + 1
        val grid = IntArray(gx * gy) { -1 }

        val histR = IntArray(256); val histG = IntArray(256); val histB = IntArray(256)
        for (by in 0 until gy) for (bx in 0 until gx) {
            histR.fill(0); histG.fill(0); histB.fill(0)
            var count = 0
            val y0 = by * step; val x0 = bx * step
            for (y in y0..min(y0 + blockSize, height - 1)) {
                val row = y * width
                for (x in x0..min(x0 + blockSize, width - 1)) {
                    val p = pixels[row + x]
                    histR[(p shr 16) and 0xFF]++; histG[(p shr 8) and 0xFF]++; histB[p and 0xFF]++
                    count++
                }
            }
            if (count > 0) grid[by * gx + bx] = (mode(histR) shl 16) or (mode(histG) shl 8) or mode(histB)
        }

        val blocks = Array(gx * gy) { i ->
            val v = grid[i]
            if (v < 0) Block(i % gx, i / gx, 0, 0, 0, -1, false)
            else {
                val r = (v shr 16) and 0xFF; val g = (v shr 8) and 0xFF; val b = v and 0xFF
                Block(i % gx, i / gx, r, g, b, 0, isPaperLike(r, g, b))
            }
        }

        keepDominantPaper(grid, blocks, gx, gy)

        // Average of the remaining (paper) blocks decides whether the paper is "white" or tinted.
        var sumR = 0; var sumG = 0; var sumB = 0; var n = 0
        for (v in grid) if (v >= 0) { sumR += (v shr 16) and 0xFF; sumG += (v shr 8) and 0xFF; sumB += v and 0xFF; n++ }
        val avgR = if (n != 0) sumR / n else 0
        val avgG = if (n != 0) sumG / n else 0
        val avgB = if (n != 0) sumB / n else 0
        val lightPaper = (avgR >= 80 && avgG >= 80 && avgB > 69) || (avgR >= 60 && avgG >= 100 && avgB > 119)
        val tR = if (lightPaper) 255 else avgR
        val tG = if (lightPaper) 255 else avgG
        val tB = if (lightPaper) 255 else avgB

        // Fill non-paper blocks from the nearest ring of paper blocks (in place, row-major).
        for (y in 0 until gy) for (x in 0 until gx) {
            if (grid[y * gx + x] < 0) grid[y * gx + x] = nearestRingAverage(grid, gx, gy, x, y)
        }

        val background = renderBackground(grid, gx, gy, width, height)
        return Result(background, tR, tG, tB)
    }

    private fun mode(hist: IntArray): Int {
        var best = 0
        for (i in 255 downTo 0) if (hist[i] > hist[best]) best = i
        return best
    }

    private fun isPaperLike(r: Int, g: Int, b: Int): Boolean {
        val close = abs(r - g) < 61 && abs(r - b) < 61 && abs(g - b) < 61
        return if (r < 80) r >= 60 && g >= 100 && b > 119 && close
        else g >= 80 && b > 69 && close
    }

    private fun similar(a: Block, b: Block): Boolean {
        val tol = if (a.paper && b.paper) 10 else 4
        return abs(a.r - b.r) <= tol && abs(a.g - b.g) <= tol && abs(a.b - b.b) <= tol
    }

    /** Marks every block that isn't part of the dominant paper region as -1. */
    private fun keepDominantPaper(grid: IntArray, blocks: Array<Block>, gx: Int, gy: Int) {
        val n = blocks.size
        // Pairs of touching-but-different components (min label -> set of max labels).
        val touching = HashMap<Int, MutableSet<Int>>()
        fun relabel(from: Int, to: Int) { for (b in blocks) if (b.label == from) b.label = to }

        // Pass 1: seeded 8-neighbour component labelling.
        var nextLabel = 1
        for (i in 0 until n) {
            val seed = blocks[i]
            if (seed.label != 0) continue
            seed.label = nextLabel++
            for (ny in max(seed.y - 1, 0)..min(seed.y + 1, gy - 1)) for (nx in max(seed.x - 1, 0)..min(seed.x + 1, gx - 1)) {
                val j = ny * gx + nx
                if (j == i) continue
                val other = blocks[j]
                val li = seed.label; val lj = other.label
                if (lj == -1 || li == lj) continue
                if (!similar(seed, other)) {
                    if (lj >= 1) touching.getOrPut(min(li, lj)) { mutableSetOf() }.add(max(li, lj))
                } else if (lj == 0) {
                    other.label = li
                } else {
                    val lo = min(li, lj); val hi = max(li, lj)
                    relabel(hi, lo)
                    touching[lo]?.remove(hi)
                }
            }
        }

        // Pass 2: along each column, then each row, merge similar label groups that are separated
        // by other content, unless they were recorded as directly touching.
        fun mergeAlong(line: List<Block>, endIsLast: (Int) -> Boolean) {
            val flat = ArrayList<Block>()
            var prev: Block? = null
            line.forEachIndexed { idx, cur ->
                val last = endIsLast(idx)
                if (prev == null) {
                    if (cur.label != -1) { flat.add(cur); if (last) flat.add(cur) }
                } else {
                    val p = prev!!
                    if (cur.label == -1 || cur.label != p.label) {
                        flat.add(p)
                        if (cur.label != -1 && cur.label != p.label) { flat.add(cur); if (last) flat.add(cur) }
                    } else if (last) {
                        flat.add(p)
                    }
                }
                prev = if (cur.label != -1) cur else null
            }
            val groups = compressRuns(flat)
            if (groups.size < 2) return
            var k = 1
            while (k < groups.size) {
                val end = groups[k]
                val distinct = ArrayList<Block>()
                var m = k + 3
                while (m < groups.size) {
                    val start = groups[m]
                    if (distinct.none { it.label == start.label }) distinct.add(start)
                    m += 2
                }
                for (d in distinct) {
                    if (end.label == d.label || !similar(end, d)) continue
                    val lo = min(end.label, d.label); val hi = max(end.label, d.label)
                    if (touching[lo]?.contains(hi) == true) break
                    relabel(hi, lo)
                }
                k += 2
            }
        }
        for (x in 0 until gx) {
            val column = (0 until gy).map { blocks[it * gx + x] }
            mergeAlong(column) { idx -> idx == gy - 1 }
        }
        for (y in 0 until gy) {
            val row = (0 until gx).map { blocks[y * gx + it] }
            // The reference only closes a trailing run on the final row; kept for identical output.
            mergeAlong(row) { _ -> y == gy - 1 }
        }

        // Pass 3: pick the largest sufficiently large and light component as the paper.
        val labelCount = nextLabel
        val counts = IntArray(labelCount + 1)
        for (b in blocks) if (b.label >= 0) counts[b.label]++
        var chosen = 0
        var bestCount = 0
        for (l in 0 until labelCount) if (counts[l] > bestCount) { bestCount = counts[l]; chosen = l }

        val means = IntArray(labelCount + 1)
        val candidates = ArrayList<Int>()
        val minBlocks = (n * 0.05).toInt()
        val sumR = IntArray(labelCount + 1); val sumG = IntArray(labelCount + 1); val sumB = IntArray(labelCount + 1)
        for (b in blocks) if (b.label >= 0) { sumR[b.label] += b.r; sumG[b.label] += b.g; sumB[b.label] += b.b }
        for (l in 0 until labelCount) {
            if (counts[l] == 0) continue
            val c = counts[l]
            val mr = (sumR[l].toFloat() / c).toInt(); val mg = (sumG[l].toFloat() / c).toInt(); val mb = (sumB[l].toFloat() / c).toInt()
            means[l] = (mr shl 16) or (mg shl 8) or mb
            val light = if (mr < 80 || mg < 80 || mb < 70) mr > 59 && mg > 99 && mb > 119 else true
            if (counts[l] >= minBlocks && light) candidates.add(l)
        }
        if (candidates.isNotEmpty()) {
            var maxCount = 0
            for (l in candidates) if (counts[l] > maxCount) { maxCount = counts[l]; chosen = l }
            val c = means[chosen]
            for (l in 0 until labelCount) {
                if (counts[l] == 0) continue
                val m = means[l]
                if ((c and 0xFF) < (m and 0xFF) && ((c shr 8) and 0xFF) < ((m shr 8) and 0xFF) &&
                    ((c shr 16) and 0xFF) < ((m shr 16) and 0xFF)
                ) relabel(l, chosen)
            }
        }
        for (i in 0 until n) if (blocks[i].label != chosen) grid[i] = -1
    }

    /** Collapses consecutive entries sharing a label into [first, last] pairs. */
    private fun compressRuns(flat: List<Block>): List<Block> {
        val out = ArrayList<Block>()
        val size = flat.size
        var prevLabel = -1
        var i = 0
        while (i < size) {
            val label = flat[i].label
            if (label != prevLabel) {
                out.add(flat[i])
                var j = i
                while (true) {
                    j++
                    if (j >= size) break
                    if (j == size - 1) { out.add(flat[size - 1]); i = size; break }
                    if (flat[j].label != label) { out.add(flat[j - 1]); i = j - 1; break }
                }
                prevLabel = label
            }
            i++
        }
        return out
    }

    private fun nearestRingAverage(grid: IntArray, gx: Int, gy: Int, cx: Int, cy: Int): Int {
        val maxRadius = max(gx, gy)
        for (r in 1..maxRadius) {
            var sr = 0; var sg = 0; var sb = 0; var n = 0
            fun take(x: Int, y: Int) {
                if (x < 0 || x >= gx || y < 0 || y >= gy) return
                val v = grid[y * gx + x]
                if (v < 0) return
                sr += (v shr 16) and 0xFF; sg += (v shr 8) and 0xFF; sb += v and 0xFF; n++
            }
            for (x in cx - r..cx + r) { take(x, cy - r); take(x, cy + r) }
            for (y in cy - r + 1..cy + r - 1) { take(cx - r, y); take(cx + r, y) }
            if (n > 0) return ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
        }
        return -1
    }

    private fun renderBackground(grid: IntArray, gx: Int, gy: Int, width: Int, height: Int): IntArray {
        OpenCvInitializer.ensureInitialized()
        val small = Mat(gy, gx, CvType.CV_8UC4)
        val bytes = ByteArray(gx * gy * 4)
        for (i in grid.indices) {
            val v = grid[i]
            bytes[i * 4] = (v shr 16).toByte()
            bytes[i * 4 + 1] = (v shr 8).toByte()
            bytes[i * 4 + 2] = v.toByte()
            bytes[i * 4 + 3] = 0xFF.toByte()
        }
        small.put(0, 0, bytes)
        val blurred = Mat()
        Imgproc.GaussianBlur(small, blurred, Size(9.0, 9.0), 0.0, 0.0, Core.BORDER_DEFAULT)
        val full = Mat()
        Imgproc.resize(blurred, full, Size(width.toDouble(), height.toDouble()), 0.0, 0.0, Imgproc.INTER_CUBIC)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(full, bitmap)
        val out = IntArray(width * height)
        bitmap.getPixels(out, 0, width, 0, 0, width, height)
        bitmap.recycle()
        small.release(); blurred.release(); full.release()
        return out
    }
}
