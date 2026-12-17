package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.YuvImage
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * Zero-JPEG letterbox preprocessor for camera frames -> YOLO26 input (640x640).
 * Reuses internal letterbox bitmap, pixel buffer, and ByteBuffer to avoid GC pauses.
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
        val sourceBitmap: Bitmap? = null,
        val nchwBuffer: FloatBuffer? = null,
    )

    @Volatile
    var produceNchw: Boolean = false

    private val letterboxedBitmap: Bitmap =
        Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
    private val letterboxCanvas = Canvas(letterboxedBitmap)
    private val pixels = IntArray(inputSize * inputSize)
    private val inputBuffer: ByteBuffer =
        ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3).order(ByteOrder.nativeOrder())
    private val nchwBuffer: FloatBuffer by lazy {
        ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }
    private val nchwFloats: FloatArray by lazy { FloatArray(3 * inputSize * inputSize) }

    @Synchronized
    fun prepare(imageProxy: ImageProxy): PreparedFrame? {
        val rawBitmap = imageProxyToBitmap(imageProxy) ?: return null
        val rotation = imageProxy.imageInfo.rotationDegrees
        val rotated = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val r = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, false)
            if (r !== rawBitmap) rawBitmap.recycle()
            r
        } else {
            rawBitmap
        }

        val prepared = prepareInternal(rotated, keepSourceBitmap = true)
        return prepared
    }

    @Synchronized
    fun prepare(bitmap: Bitmap, rotationDegrees: Int): PreparedFrame {
        val rotated = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } else {
            bitmap
        }

        val prepared = prepareInternal(rotated, keepSourceBitmap = false)
        if (rotated !== bitmap) {
            rotated.recycle()
        }
        return prepared
    }

    private fun prepareInternal(rotated: Bitmap, keepSourceBitmap: Boolean): PreparedFrame {
        val meta = computeLetterboxMeta(rotated.width, rotated.height)
        letterboxCanvas.drawColor(Color.BLACK)
        val dst = RectF(
            meta.padX,
            meta.padY,
            meta.padX + rotated.width * meta.scale,
            meta.padY + rotated.height * meta.scale,
        )
        letterboxCanvas.drawBitmap(rotated, null, dst, null)
        val wantNchw = produceNchw
        fillRgbBufferFromLetterbox(fillNchw = wantNchw)

        return PreparedFrame(
            buffer = inputBuffer,
            meta = meta,
            isQuantizedInput = false,
            sourceBitmap = if (keepSourceBitmap) rotated else null,
            nchwBuffer = if (wantNchw) nchwBuffer else null,
        )
    }

    fun mapBoxToImage(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        meta: LetterboxMeta,
    ): Rect {
        val b = mapBoxToBounds(x1, y1, x2, y2, meta, inputSize)
        return Rect(b[0], b[1], b[2], b[3])
    }

    private fun computeLetterboxMeta(srcW: Int, srcH: Int): LetterboxMeta {
        val scale = min(inputSize.toFloat() / srcW, inputSize.toFloat() / srcH)
        val newW = srcW * scale
        val newH = srcH * scale
        val padX = (inputSize - newW) / 2f
        val padY = (inputSize - newH) / 2f
        return LetterboxMeta(scale, padX, padY, srcW, srcH)
    }

    private fun fillRgbBufferFromLetterbox(fillNchw: Boolean = false) {
        letterboxedBitmap.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        inputBuffer.clear()
        val inv255 = 1f / 255f
        if (fillNchw) {
            val plane = inputSize * inputSize
            val plane2 = plane * 2
            val arr = nchwFloats
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val r = ((pixel shr 16) and 0xFF) * inv255
                val g = ((pixel shr 8) and 0xFF) * inv255
                val b = (pixel and 0xFF) * inv255
                inputBuffer.putFloat(r)
                inputBuffer.putFloat(g)
                inputBuffer.putFloat(b)
                arr[i] = r
                arr[plane + i] = g
                arr[plane2 + i] = b
            }
            nchwBuffer.clear()
            nchwBuffer.put(arr)
            nchwBuffer.rewind()
        } else {
            for (i in pixels.indices) {
                val pixel = pixels[i]
                inputBuffer.putFloat(((pixel shr 16) and 0xFF) * inv255)
                inputBuffer.putFloat(((pixel shr 8) and 0xFF) * inv255)
                inputBuffer.putFloat((pixel and 0xFF) * inv255)
            }
        }
        inputBuffer.rewind()
    }

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        if (imageProxy.format == PixelFormat.RGBA_8888) {
            return runCatching { imageProxy.toBitmap() }.getOrNull()
        }
        val image = imageProxy.image ?: return null
        if (imageProxy.format == ImageFormat.YUV_420_888) {
            return runCatching { imageProxy.toBitmap() }.getOrElse {
                yuvImageToBitmapFallback(image.width, image.height, image)
            }
        }
        return runCatching { imageProxy.toBitmap() }.getOrNull()
    }

    private fun yuvImageToBitmapFallback(
        width: Int,
        height: Int,
        image: android.media.Image,
    ): Bitmap? {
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
        return BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
    }

    companion object {
        /**
         * Maps either normalized [0, 1] YOLO26 end-to-end coordinates or pixel [0, inputSize] coordinates
         * back into source frame pixel bounds [left, top, right, bottom].
         */
        fun mapBoxToBounds(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            meta: LetterboxMeta,
            inputSize: Int = 640,
        ): IntArray {
            val maxAbs = maxOf(
                kotlin.math.abs(x1),
                kotlin.math.abs(y1),
                kotlin.math.abs(x2),
                kotlin.math.abs(y2),
            )
            val scaleInput = if (maxAbs <= 2.0f) inputSize.toFloat() else 1f
            val sx1 = minOf(x1, x2) * scaleInput
            val sy1 = minOf(y1, y2) * scaleInput
            val sx2 = maxOf(x1, x2) * scaleInput
            val sy2 = maxOf(y1, y2) * scaleInput

            val left = ((sx1 - meta.padX) / meta.scale).toInt().coerceIn(0, meta.srcWidth)
            val top = ((sy1 - meta.padY) / meta.scale).toInt().coerceIn(0, meta.srcHeight)
            val right = ((sx2 - meta.padX) / meta.scale).toInt().coerceIn(0, meta.srcWidth)
            val bottom = ((sy2 - meta.padY) / meta.scale).toInt().coerceIn(0, meta.srcHeight)
            return intArrayOf(left, top, right, bottom)
        }
    }
}
