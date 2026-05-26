package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes YOLO26-seg mask coefficients + prototype tensor into a small instance mask bitmap.
 */
class Yolo26SegmentationDecoder {

    fun decodeMask(
        coefficients: FloatArray,
        proto: Array<Array<FloatArray>>,
        box: Rect,
        meta: FramePreprocessor.LetterboxMeta,
        maskSize: Int = 160,
    ): Bitmap? {
        if (coefficients.isEmpty() || proto.isEmpty()) return null

        val nm = min(coefficients.size, proto.size)
        val mask = Array(maskSize) { FloatArray(maskSize) }

        for (c in 0 until nm) {
            val plane = proto[c]
            for (y in 0 until maskSize) {
                for (x in 0 until maskSize) {
                    mask[y][x] += coefficients[c] * plane[y][x]
                }
            }
        }

        val boxW = max(1, box.width())
        val boxH = max(1, box.height())
        val bitmap = Bitmap.createBitmap(boxW, boxH, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(boxW * boxH)

        val scaleX = maskSize.toFloat() / meta.srcWidth
        val scaleY = maskSize.toFloat() / meta.srcHeight
        val padXModel = meta.padX * scaleX
        val padYModel = meta.padY * scaleY

        for (by in 0 until boxH) {
            for (bx in 0 until boxW) {
                val imgX = box.left + bx
                val imgY = box.top + by
                val mx = ((imgX * meta.scale + meta.padX) * scaleX - padXModel).toInt()
                    .coerceIn(0, maskSize - 1)
                val my = ((imgY * meta.scale + meta.padY) * scaleY - padYModel).toInt()
                    .coerceIn(0, maskSize - 1)
                val activated = sigmoid(mask[my][mx])
                if (activated > 0.5f) {
                    pixels[by * boxW + bx] = 0x6600FFFF.toInt() // semi-transparent cyan
                }
            }
        }
        bitmap.setPixels(pixels, 0, boxW, 0, 0, boxW, boxH)
        return bitmap
    }

    private fun sigmoid(x: Float): Float = 1f / (1f + kotlin.math.exp(-x))
}
