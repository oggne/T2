package com.retail.shelf.data.vision

import kotlin.math.max
import kotlin.math.min

/**
 * Чистый Kotlin-декодер выхода `[1, 5, numAnchors]` для SKU-110K YOLOv11n.
 * Каналы в row-major порядке: [cx, cy, w, h, confidence] в координатах входа `inputSize`.
 */
object ShelfDetectionDecoder {

    data class DecodedShelfBox(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val confidence: Float,
    )

    const val DEFAULT_CONFIDENCE_THRESHOLD = 0.20f
    const val DEFAULT_IOU_THRESHOLD = 0.50f
    const val DEFAULT_MAX_DETECTIONS = 120
    const val MIN_AREA_RATIO = 0.0012f
    const val MAX_AREA_RATIO = 0.78f
    const val MIN_SIDE_PX = 6f

    fun decode(
        flatOutput: FloatArray,
        numChannels: Int,
        numAnchors: Int,
        meta: FramePreprocessor.LetterboxMeta,
        confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
        iouThreshold: Float = DEFAULT_IOU_THRESHOLD,
        maxDetections: Int = DEFAULT_MAX_DETECTIONS,
    ): List<DecodedShelfBox> {
        if (numChannels < 5 || numAnchors <= 0) return emptyList()
        if (flatOutput.size < 5 * numAnchors) return emptyList()
        if (meta.scale <= 0f || meta.srcWidth <= 0 || meta.srcHeight <= 0) return emptyList()

        val frameArea = meta.srcWidth.toFloat() * meta.srcHeight.toFloat()
        if (frameArea <= 0f) return emptyList()

        val candidates = ArrayList<DecodedShelfBox>(64)
        val cxOff = 0
        val cyOff = numAnchors
        val wOff = 2 * numAnchors
        val hOff = 3 * numAnchors
        val scoreOff = 4 * numAnchors

        val srcW = meta.srcWidth.toFloat()
        val srcH = meta.srcHeight.toFloat()

        for (a in 0 until numAnchors) {
            val score = flatOutput[scoreOff + a]
            if (!score.isFinite() || score < confidenceThreshold) continue

            val cx = flatOutput[cxOff + a]
            val cy = flatOutput[cyOff + a]
            val w = flatOutput[wOff + a]
            val h = flatOutput[hOff + a]
            if (!cx.isFinite() || !cy.isFinite() || !w.isFinite() || !h.isFinite()) continue
            if (w <= 0f || h <= 0f) continue

            val halfW = w * 0.5f
            val halfH = h * 0.5f
            val lbLeft = cx - halfW
            val lbTop = cy - halfH
            val lbRight = cx + halfW
            val lbBottom = cy + halfH

            val origLeft = ((lbLeft - meta.padX) / meta.scale).coerceIn(0f, srcW)
            val origTop = ((lbTop - meta.padY) / meta.scale).coerceIn(0f, srcH)
            val origRight = ((lbRight - meta.padX) / meta.scale).coerceIn(0f, srcW)
            val origBottom = ((lbBottom - meta.padY) / meta.scale).coerceIn(0f, srcH)

            val boxW = origRight - origLeft
            val boxH = origBottom - origTop
            if (boxW < MIN_SIDE_PX || boxH < MIN_SIDE_PX) continue

            val areaRatio = (boxW * boxH) / frameArea
            if (areaRatio < MIN_AREA_RATIO || areaRatio > MAX_AREA_RATIO) continue

            candidates.add(
                DecodedShelfBox(
                    left = origLeft,
                    top = origTop,
                    right = origRight,
                    bottom = origBottom,
                    confidence = score,
                ),
            )
        }

        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.confidence }

        val kept = ArrayList<DecodedShelfBox>(min(candidates.size, maxDetections))
        for (cand in candidates) {
            var suppressed = false
            for (k in kept) {
                if (computeIoU(cand, k) >= iouThreshold) {
                    suppressed = true
                    break
                }
            }
            if (!suppressed) {
                kept.add(cand)
                if (kept.size >= maxDetections) break
            }
        }
        return kept
    }

    internal fun computeIoU(a: DecodedShelfBox, b: DecodedShelfBox): Float {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        if (ix2 <= ix1 || iy2 <= iy1) return 0f
        val inter = (ix2 - ix1) * (iy2 - iy1)
        val areaA = (a.right - a.left) * (a.bottom - a.top)
        val areaB = (b.right - b.left) * (b.bottom - b.top)
        val union = areaA + areaB - inter
        return if (union > 0f) inter / union else 0f
    }
}
