package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin retail-specific detector post-filter & class-agnostic NMS + Bitmap sharpness estimator.
 * Strips non-retail background furniture/appliances/vehicles (e.g. refrigerator, dining table),
 * suppresses huge background boxes and micro noise, and collapses duplicate multi-class boxes on the
 * same package (e.g. "бутылка" + "ваза") into the single highest-confidence box.
 */
object RetailShelfFilter {

    val ALLOWED_RETAIL_COCO_IDS: Set<Int> = setOf(
        0,  // person (kept only when includePersons = true)
        24, // backpack
        25, // umbrella
        26, // handbag
        28, // suitcase
        32, // sports ball
        39, 40, 41, 42, 43, 44, 45, // bottle, wine glass, cup, fork, knife, spoon, bowl
        46, 47, 48, 49, 50, 51, 52, 53, 54, 55, // banana, apple, sandwich, orange, broccoli, carrot, hot dog, pizza, donut, cake
        58, // potted plant
        64, 65, 66, 67, // mouse, remote, keyboard, cell phone
        73, 75, 76, 77, 78, 79, // book (cartons/boxes), vase (jars/bottles), scissors, teddy bear, hair drier, toothbrush
    )

    data class RawBoxCandidate(
        val index: Int,
        val classId: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val confidence: Float,
    )

    fun filterAndDeduplicate(
        candidates: List<RawBoxCandidate>,
        frameW: Int,
        frameH: Int,
        includePersons: Boolean,
        nmsIouThreshold: Float = 0.62f,
    ): List<Int> {
        if (candidates.isEmpty() || frameW <= 0 || frameH <= 0) return emptyList()
        val frameArea = frameW.toFloat() * frameH.toFloat()

        val eligible = candidates.filter { c ->
            if (c.classId !in ALLOWED_RETAIL_COCO_IDS) return@filter false
            if (c.classId == 0 && !includePersons) return@filter false
            val w = (c.right - c.left).toFloat()
            val h = (c.bottom - c.top).toFloat()
            if (w <= 2f || h <= 2f) return@filter false
            val areaRatio = (w * h) / frameArea
            if (areaRatio < 0.0025f) return@filter false
            if (c.classId != 0 && areaRatio > 0.72f) return@filter false
            true
        }.sortedByDescending { it.confidence }

        val kept = ArrayList<RawBoxCandidate>(eligible.size)
        for (cand in eligible) {
            var overlaps = false
            for (prev in kept) {
                if (computeIoU(cand, prev) > nmsIouThreshold) {
                    overlaps = true
                    break
                }
            }
            if (!overlaps) {
                kept.add(cand)
            }
        }
        return kept.map { it.index }
    }

    fun estimateSharpness(bitmap: Bitmap): Float {
        if (bitmap.isRecycled) return 0f
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return 0f

        val startX = (w * 0.15f).toInt().coerceIn(1, w - 2)
        val endX = (w * 0.85f).toInt().coerceIn(startX + 1, w - 1)
        val startY = (h * 0.15f).toInt().coerceIn(1, h - 2)
        val endY = (h * 0.85f).toInt().coerceIn(startY + 1, h - 1)

        val stepX = max(1, (endX - startX) / 24)
        val stepY = max(1, (endY - startY) / 24)

        var energy = 0f
        var samples = 0
        var y = startY
        while (y < endY) {
            var x = startX
            while (x < endX) {
                val c = luma(bitmap.getPixel(x, y))
                val r = luma(bitmap.getPixel(min(w - 1, x + stepX), y))
                val d = luma(bitmap.getPixel(x, min(h - 1, y + stepY)))
                energy += abs(c - r) + abs(c - d)
                samples++
                x += stepX
            }
            y += stepY
        }
        return if (samples > 0) energy / samples.toFloat() else 0f
    }

    private fun luma(pixel: Int): Float =
        Color.red(pixel) * 0.299f + Color.green(pixel) * 0.587f + Color.blue(pixel) * 0.114f

    private fun computeIoU(a: RawBoxCandidate, b: RawBoxCandidate): Float {
        val il = max(a.left, b.left)
        val it = max(a.top, b.top)
        val ir = min(a.right, b.right)
        val ib = min(a.bottom, b.bottom)
        if (ir <= il || ib <= it) return 0f
        val inter = (ir - il).toFloat() * (ib - it).toFloat()
        val areaA = max(1f, (a.right - a.left).toFloat() * (a.bottom - a.top).toFloat())
        val areaB = max(1f, (b.right - b.left).toFloat() * (b.bottom - b.top).toFloat())
        return inter / (areaA + areaB - inter)
    }
}
