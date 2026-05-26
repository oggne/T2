package com.retail.shelf.data.ar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.io.ByteArrayOutputStream

/**
 * Извлекает Bitmap из кадра ARCore для последующего YOLO-инференса.
 * Использует acquireCameraImage() → YUV → NV21 → JPEG → Bitmap.
 */
class ArFrameExtractor {

    companion object {
        private const val TAG = "ArFrameExtractor"
    }

    private var lastProcessTime = 0L

    /**
     * Проверяет, прошло ли достаточно времени с последней обработки.
     */
    fun shouldProcess(throttleMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastProcessTime < throttleMs) return false
        lastProcessTime = now
        return true
    }

    /**
     * Извлекает Bitmap из текущего ARCore Frame.
     * @param frame ARCore frame
     * @param rotationDegrees поворот изображения (0, 90, 180, 270)
     * @return Bitmap или null при ошибке
     */
    fun extractBitmap(frame: Frame, rotationDegrees: Int = 0): Bitmap? {
        var image: android.media.Image? = null
        return try {
            image = frame.acquireCameraImage()
            val width = image.width
            val height = image.height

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

            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val out = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 85, out)
            val jpegBytes = out.toByteArray()
            var bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)

            if (rotationDegrees != 0 && bitmap != null) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated !== bitmap) bitmap.recycle()
                bitmap = rotated
            }

            bitmap
        } catch (e: NotYetAvailableException) {
            // Камера ещё не готова — нормальная ситуация при старте
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract bitmap from AR frame", e)
            null
        } finally {
            image?.close()
        }
    }
}
