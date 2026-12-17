package com.retail.shelf.domain.model

/**
 * Vision inference profile for on-device shelf scanning.
 *
 * - [LIGHT]: YOLO26n — fast detection, best for maximum FPS.
 * - [FULL]: YOLO26n-seg — detection + silhouette contours & 3D scan mask.
 */
enum class VisionMode {
    LIGHT,
    FULL;

    val displayName: String
        get() = when (this) {
            LIGHT -> "Лёгкий"
            FULL -> "3D Контур"
        }

    val modelAssetPath: String
        get() = when (this) {
            LIGHT -> "models/yolo26n_float32.tflite"
            FULL -> "models/yolo26n_seg_float32.tflite"
        }

    val throttleMs: Long
        get() = when (this) {
            LIGHT -> 50L
            FULL -> 80L
        }

    val supportsSegmentation: Boolean
        get() = this == FULL
}
