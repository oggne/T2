package com.retail.shelf.domain.model

import android.graphics.Rect

/**
 * Represents a raw detected object from ML Kit Object Detection.
 */
data class DetectedObjectRaw(
    val trackingId: Int?,
    val boundingBox: Rect,
    val labels: List<String> = emptyList()
)

/**
 * Represents a text block found via OCR.
 */
data class DetectedText(
    val text: String,
    val boundingBox: Rect?,
    val language: String?
)

/**
 * Aggregated result of a single frame analysis.
 */
data class VisionFrameResult(
    val objects: List<DetectedObjectRaw>,
    val textBlocks: List<DetectedText>,
    val frameWidth: Int,
    val frameHeight: Int,
    val timestamp: Long
)
