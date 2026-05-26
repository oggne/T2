package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Letterbox-resize camera frames to YOLO26 input (640×640) and map boxes back to image space.
 */
class FramePreprocessor(
    val inputSize: Int = 640,
) {
    data class LetterboxMeta(
        val scale: Float,
        val padX: Float,
        val padY: Float,
        val srcWidth: Int,
        val srcHeight: Int,
    )

    data class PreparedFrame(
        val buffer: ByteBuffer,
        val meta: LetterboxMeta,
        val isQuantizedInput: Boolean,
    )

    fun prepare(imageProxy: ImageProxy): PreparedFrame? {
        val bitmap = imageProxyToBitmap(imageProxy) ?: return null
        return prepare(bitmap, imageProxy.imageInfo.rotationDegrees)
    }

    fun prepare(bitmap: Bitmap, rotationDegrees: Int): PreparedFrame {
        val rotated = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } else {
            bitmap
        }

        val meta = computeLetterboxMeta(rotated.width, rotated.height)
        val letterboxed = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(letterboxed)
        canvas.drawColor(android.graphics.Color.BLACK)
        val dst = RectF(
            meta.padX,
            meta.padY,
            meta.padX + rotated.width * meta.scale,
            meta.padY + rotated.height * meta.scale,
        )
        canvas.drawBitmap(rotated, null, dst, null)
        if (rotated !== bitmap) rotated.recycle()

        val buffer = bitmapToRgbBuffer(letterboxed)
        letterboxed.recycle()
        return PreparedFrame(buffer, meta, isQuantizedInput = false)
    }

    fun mapBoxToImage(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        meta: LetterboxMeta,
    ): android.graphics.Rect {
        val left = ((x1 - meta.padX) / meta.scale).toInt().coerceIn(0, meta.srcWidth)
        val top = ((y1 - meta.padY) / meta.scale).toInt().coerceIn(0, meta.srcHeight)
        val right = ((x2 - meta.padX) / meta.scale).toInt().coerceIn(0, meta.srcWidth)
        val bottom = ((y2 - meta.padY) / meta.scale).toInt().coerceIn(0, meta.srcHeight)
        return android.graphics.Rect(left, top, right, bottom)
    }

    private fun computeLetterboxMeta(srcW: Int, srcH: Int): LetterboxMeta {
        val scale = min(inputSize.toFloat() / srcW, inputSize.toFloat() / srcH)
        val newW = srcW * scale
        val newH = srcH * scale
        val padX = (inputSize - newW) / 2f
        val padY = (inputSize - newH) / 2f
        return LetterboxMeta(scale, padX, padY, srcW, srcH)
    }

    private fun bitmapToRgbBuffer(bitmap: Bitmap): ByteBuffer {
        val pixels = IntArray(inputSize * inputSize)
        bitmap.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        val buffer = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3).order(ByteOrder.nativeOrder())
        for (pixel in pixels) {
            buffer.putFloat(((pixel shr 16) and 0xFF) / 255f)
            buffer.putFloat(((pixel shr 8) and 0xFF) / 255f)
            buffer.putFloat((pixel and 0xFF) / 255f)
        }
        buffer.rewind()
        return buffer
    }

  private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        val image = imageProxy.image ?: return null
        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer
        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()
        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)
        val yuvImage = android.graphics.YuvImage(
            nv21,
            android.graphics.ImageFormat.NV21,
            image.width,
            image.height,
            null,
        )
        val out = java.io.ByteArrayOutputStream()
        yuvImage.compressToJpeg(android.graphics.Rect(0, 0, image.width, image.height), 90, out)
        val jpegBytes = out.toByteArray()
        return android.graphics.BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
    }
}
