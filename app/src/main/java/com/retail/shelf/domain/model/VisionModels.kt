package com.retail.shelf.domain.model

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import com.retail.shelf.domain.manager.TargetManager

data class Point2D(
    val x: Float,
    val y: Float,
)

data class DetectedObjectRaw(
    val trackingId: Int? = null,
    val boundingBox: Rect,
    val labels: List<String> = emptyList(),
    val confidence: Float = 0f,
    val classIndex: Int = -1,
    val instanceMask: Bitmap? = null,
    val contourPoints: List<Point2D> = emptyList(),
    val maskBox: Rect? = null,
)

data class DetectedText(
    val text: String,
    val boundingBox: Rect?,
    val language: String?,
)

data class DetectedBarcode(
    val rawValue: String,
    val format: Int,
    val boundingBox: Rect?,
)

data class PromoTagDetection(
    val boundingBox: Rect,
    val label: String,
    val detectedPrice: Float? = null,
    val isRedPromo: Boolean = false,
)

enum class MatchSource {
    BARCODE,
    OCR,
    AI,
    VISION,
}

enum class IdentState {
    UNKNOWN,
    QUEUED,
    IDENTIFIED_TARGET,
    IDENTIFIED_OTHER,
}

data class TrackedShelfItem(
    val trackId: Int,
    val boundingBox: RectF,
    val contourPoints: List<Point2D>,
    val displayName: String,
    val brand: String? = null,
    val detectedPrice: Float? = null,
    val barcode: String? = null,
    val confidence: Float,
    val matchedTarget: TargetManager.TargetItem? = null,
    val matchSource: MatchSource = MatchSource.VISION,
    val firstSeenMs: Long,
    val lastUpdatedMs: Long,
    val aiVerified: Boolean = false,
    val packageSizeText: String? = null,
    val unitPriceText: String? = null,
    val isShrinkflated: Boolean = false,
    val bestValueSavingsPct: Int? = null,
    val bioBadge: String? = null,
    val isPerson: Boolean = false,
    val estimatedDistanceMeters: Float? = null,
    val velocityXPerSec: Float = 0f,
    val velocityYPerSec: Float = 0f,
    val speedMetersPerSec: Float = 0f,
    val identState: IdentState = IdentState.UNKNOWN,
    val ocrLabel: String? = null,
)

data class VisionFrameResult(
    val objects: List<DetectedObjectRaw>,
    val textBlocks: List<DetectedText>,
    val barcodes: List<DetectedBarcode> = emptyList(),
    val trackedItems: List<TrackedShelfItem> = emptyList(),
    val promoTags: List<PromoTagDetection> = emptyList(),
    val frameWidth: Int,
    val frameHeight: Int,
    val timestamp: Long,
    val mode: VisionMode = VisionMode.FULL,
    val inferenceMs: Long = 0L,
    val modelReady: Boolean = true,
)
