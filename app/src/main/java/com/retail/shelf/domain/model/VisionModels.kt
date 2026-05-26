package com.retail.shelf.domain.model

import android.graphics.Bitmap
import android.graphics.Rect

data class DetectedObjectRaw(
    val trackingId: Int? = null,
    val boundingBox: Rect,
    val labels: List<String> = emptyList(),
    val confidence: Float = 0f,
    val classIndex: Int = -1,
    val instanceMask: Bitmap? = null,
)

data class DetectedText(
    val text: String,
    val boundingBox: Rect?,
    val language: String?,
)

data class VisionFrameResult(
    val objects: List<DetectedObjectRaw>,
    val textBlocks: List<DetectedText>,
    val frameWidth: Int,
    val frameHeight: Int,
    val timestamp: Long,
    val mode: VisionMode = VisionMode.LIGHT,
    val inferenceMs: Long = 0L,
    val modelReady: Boolean = true,
)
