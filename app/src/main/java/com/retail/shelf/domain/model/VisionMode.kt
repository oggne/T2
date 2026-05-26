package com.retail.shelf.domain.model

/**
 * Vision inference profile for on-device shelf scanning.
 *
 * - [LIGHT]: YOLO26n-int8 — fast detection, best for mid-range phones.
 * - [FULL]: YOLO26n-seg-int8 — detection + instance masks.
 */
enum class VisionMode {
    LIGHT,
    FULL;

    val displayName: String
        get() = when (this) {
            LIGHT -> "Лёгкий"
            FULL -> "Полный"
        }

    val modelAssetPath: String
        get() = when (this) {
            LIGHT -> "models/yolo26n_float32.tflite"
            FULL -> "models/yolo26n_seg_float32.tflite"
        }

    val throttleMs: Long
        get() = when (this) {
            LIGHT -> 500L
            FULL -> 800L
        }

    val supportsSegmentation: Boolean
        get() = this == FULL
}
