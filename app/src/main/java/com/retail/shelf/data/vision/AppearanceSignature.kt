package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight 3x3 spatial RGB color-grid descriptor (27 floats in 0f..1f) used to
 * anchor AI-verified tracks to their physical package appearance and block cross-object
 * contour hijacking when the camera pans.
 */
object AppearanceSignature {

    const val GRID_DIM = 3
    const val VECTOR_SIZE = GRID_DIM * GRID_DIM * 3 // 27

    fun similarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var sumSq = 0f
        for (i in a.indices) {
            val d = a[i] - b[i]
            sumSq += d * d
        }
        val rmsd = sqrt(sumSq / a.size.toFloat())
        return (1f - rmsd).coerceIn(0f, 1f)
    }

    fun blend(old: FloatArray, current: FloatArray, alpha: Float = 0.25f): FloatArray {
        if (old.size != current.size) return current.copyOf()
        val a = alpha.coerceIn(0f, 1f)
        val out = FloatArray(old.size)
        for (i in out.indices) {
            out[i] = old[i] + (current[i] - old[i]) * a
        }
        return out
    }

    fun uniformColor(r: Float, g: Float, b: Float): FloatArray {
        val nr = r.coerceIn(0f, 1f)
        val ng = g.coerceIn(0f, 1f)
        val nb = b.coerceIn(0f, 1f)
        return FloatArray(VECTOR_SIZE).also { arr ->
            var idx = 0
            for (cell in 0 until GRID_DIM * GRID_DIM) {
                arr[idx++] = nr
                arr[idx++] = ng
                arr[idx++] = nb
            }
        }
    }

    fun extractFromWholeBitmap(bitmap: Bitmap): FloatArray? {
        if (bitmap.isRecycled) return null
        return extractFromBitmap(bitmap, 0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
    }

    fun extractFromBitmap(
        bitmap: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ): FloatArray? {
        if (bitmap.isRecycled) return null
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 4 || bh < 4) return null

        val cl = left.coerceIn(0f, (bw - 1).toFloat())
        val ct = top.coerceIn(0f, (bh - 1).toFloat())
        val cr = right.coerceIn(cl, bw.toFloat())
        val cb = bottom.coerceIn(ct, bh.toFloat())
        val w = cr - cl
        val h = cb - ct
        if (w < 4f || h < 4f) return null

        // Sample 6x6 grid inside the inner 80% of the box, 2x2 sub-samples per 3x3 cell
        val innerL = cl + w * 0.10f
        val innerT = ct + h * 0.10f
        val innerW = w * 0.80f
        val innerH = h * 0.80f

        val out = FloatArray(VECTOR_SIZE)
        var outIdx = 0
        for (cy in 0 until GRID_DIM) {
            for (cx in 0 until GRID_DIM) {
                var rAcc = 0f
                var gAcc = 0f
                var bAcc = 0f
                var count = 0
                for (sy in 0 until 2) {
                    val fy = (cy * 2 + sy + 0.5f) / 6f
                    val py = (innerT + fy * innerH).roundToInt().coerceIn(0, bh - 1)
                    for (sx in 0 until 2) {
                        val fx = (cx * 2 + sx + 0.5f) / 6f
                        val px = (innerL + fx * innerW).roundToInt().coerceIn(0, bw - 1)
                        val pixel = bitmap.getPixel(px, py)
                        rAcc += Color.red(pixel) / 255f
                        gAcc += Color.green(pixel) / 255f
                        bAcc += Color.blue(pixel) / 255f
                        count++
                    }
                }
                val denom = count.coerceAtLeast(1).toFloat()
                out[outIdx++] = rAcc / denom
                out[outIdx++] = gAcc / denom
                out[outIdx++] = bAcc / denom
            }
        }
        return out
    }
}
