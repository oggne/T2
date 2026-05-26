package com.retail.shelf.data.vision

import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage

/**
 * Bridges CameraX/Bitmap frames to MediaPipe [MPImage] for Tasks Vision APIs.
 * YOLO26 inference uses TFLite directly; MPImage is available for custom MediaPipe pipelines.
 */
object MediaPipeImageBridge {

    fun fromBitmap(bitmap: Bitmap): MPImage = BitmapImageBuilder(bitmap).build()
}
