package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.retail.shelf.domain.model.DetectedText
import com.retail.shelf.domain.model.PromoTagDetection
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin classical CV detector for bright retail yellow & red discount/promo price tags
 * using a fast stride-4 HSV grid + connected cluster merging (< 2ms per frame, zero native libs).
 */
object PromoTagDetector {

    data class PromoTagBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val isRedPromo: Boolean,
    ) {
        val width: Int get() = max(0, right - left)
        val height: Int get() = max(0, bottom - top)
    }

    private const val CELL_SIZE = 16
    private const val SAMPLE_STRIDE = 4

    fun detectFromBitmap(
        bitmap: Bitmap,
        ocrBlocks: List<DetectedText>,
    ): List<PromoTagDetection> {
        if (bitmap.isRecycled || bitmap.width < 64 || bitmap.height < 64) return emptyList()
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val boxes = detectFromArgbPixels(pixels, w, h)
        if (boxes.isEmpty()) return emptyList()

        return boxes.map { box ->
            val rect = Rect(box.left, box.top, box.right, box.bottom)
            val expanded = Rect(
                (rect.left - rect.width() / 4).coerceAtLeast(0),
                (rect.top - rect.height() / 4).coerceAtLeast(0),
                (rect.right + rect.width() / 4).coerceAtMost(w),
                (rect.bottom + rect.height() / 4).coerceAtMost(h),
            )
            val price = ocrBlocks
                .asSequence()
                .filter { tb -> tb.boundingBox != null && Rect.intersects(expanded, tb.boundingBox) }
                .mapNotNull { tb -> PriceTagParser.extractPrice(tb.text) }
                .firstOrNull()

            PromoTagDetection(
                boundingBox = rect,
                label = if (box.isRedPromo) "СКИДКА" else "АКЦИЯ",
                detectedPrice = price,
                isRedPromo = box.isRedPromo,
            )
        }
    }

    fun detectFromArgbPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): List<PromoTagBox> {
        if (width < 64 || height < 64 || pixels.size < width * height) return emptyList()

        val cols = (width + CELL_SIZE - 1) / CELL_SIZE
        val rows = (height + CELL_SIZE - 1) / CELL_SIZE
        val yellowGrid = IntArray(cols * rows)
        val redGrid = IntArray(cols * rows)

        var y = 0
        while (y < height) {
            val cy = y / CELL_SIZE
            val rowOffset = y * width
            var x = 0
            while (x < width) {
                val argb = pixels[rowOffset + x]
                val kind = classifyPromoPixel(argb)
                if (kind != 0) {
                    val idx = cy * cols + (x / CELL_SIZE)
                    if (kind == 1) yellowGrid[idx]++ else redGrid[idx]++
                }
                x += SAMPLE_STRIDE
            }
            y += SAMPLE_STRIDE
        }

        // A cell of 16x16 sampled at stride 4 has up to 16 samples; require >= 5 promo pixels
        val yellowMask = BooleanArray(cols * rows) { yellowGrid[it] >= 5 }
        val redMask = BooleanArray(cols * rows) { redGrid[it] >= 6 && yellowGrid[it] < 5 }

        val candidates = ArrayList<Pair<PromoTagBox, Int>>()
        extractClusters(yellowMask, cols, rows, width, height, isRed = false, out = candidates)
        extractClusters(redMask, cols, rows, width, height, isRed = true, out = candidates)

        return candidates
            .sortedByDescending { it.second }
            .take(4)
            .map { it.first }
    }

    private fun extractClusters(
        mask: BooleanArray,
        cols: Int,
        rows: Int,
        imgW: Int,
        imgH: Int,
        isRed: Boolean,
        out: MutableList<Pair<PromoTagBox, Int>>,
    ) {
        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val frameArea = imgW * imgH

        for (i in mask.indices) {
            if (!mask[i] || visited[i]) continue
            var qHead = 0
            var qTail = 0
            queue[qTail++] = i
            visited[i] = true

            var minC = cols
            var maxC = -1
            var minR = rows
            var maxR = -1
            var cellCount = 0

            while (qHead < qTail) {
                val cur = queue[qHead++]
                val r = cur / cols
                val c = cur % cols
                minC = min(minC, c)
                maxC = max(maxC, c)
                minR = min(minR, r)
                maxR = max(maxR, r)
                cellCount++

                for (dr in -1..1) {
                    for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr
                        val nc = c + dc
                        if (nr in 0 until rows && nc in 0 until cols) {
                            val ni = nr * cols + nc
                            if (mask[ni] && !visited[ni]) {
                                visited[ni] = true
                                queue[qTail++] = ni
                            }
                        }
                    }
                }
            }

            if (cellCount < 2) continue
            val left = (minC * CELL_SIZE).coerceIn(0, imgW)
            val top = (minR * CELL_SIZE).coerceIn(0, imgH)
            val right = ((maxC + 1) * CELL_SIZE).coerceIn(0, imgW)
            val bottom = ((maxR + 1) * CELL_SIZE).coerceIn(0, imgH)
            val bw = right - left
            val bh = bottom - top
            if (bw < 24 || bh < 16) continue

            val aspect = bw.toFloat() / bh.toFloat()
            val areaRatio = (bw * bh).toFloat() / frameArea.toFloat()
            if (aspect in 0.55f..4.8f && areaRatio in 0.0025f..0.14f) {
                out.add(PromoTagBox(left, top, right, bottom, isRed) to cellCount)
            }
        }
    }

    /**
     * Returns 1 for bright retail yellow promo tag, 2 for vivid promo red, 0 otherwise.
     */
    private fun classifyPromoPixel(argb: Int): Int {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        if (maxC < 0.45f || delta < 0.15f) return 0
        val sat = delta / maxC
        if (sat < 0.45f) return 0

        var hue = when (maxC) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (hue < 0f) hue += 360f

        return when {
            hue in 38f..68f && maxC >= 0.55f -> 1
            (hue <= 14f || hue >= 346f) && sat >= 0.58f -> 2
            else -> 0
        }
    }
}
