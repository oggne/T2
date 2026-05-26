package com.retail.shelf.data.ar

import com.google.ar.core.Anchor

/**
 * Связь между обнаруженным YOLO-объектом и якорем ARCore.
 *
 * @property anchor            ARCore-якорь, привязанный к точке в 3D-пространстве
 * @property label             Метка класса объекта (например, "Coca-Cola 0.5L")
 * @property confidence        Уверенность детекции [0..1]
 * @property classIndex        Индекс класса в модели YOLO
 * @property estimatedWidth    Оценочная ширина объекта в метрах
 * @property estimatedHeight   Оценочная высота объекта в метрах
 * @property estimatedDepth    Оценочная глубина объекта в метрах
 * @property lastSeenFrame     Временная метка последнего кадра, в котором объект был виден
 * @property framesSinceLastSeen Счётчик кадров с момента последнего обнаружения
 */
data class ArDetectionAnchor(
    val anchor: Anchor,
    val label: String,
    val confidence: Float,
    val classIndex: Int,
    val estimatedWidth: Float = 0.15f,   // метры
    val estimatedHeight: Float = 0.15f,  // метры
    val estimatedDepth: Float = 0.10f,   // метры
    var lastSeenFrame: Long = 0L,
    var framesSinceLastSeen: Int = 0,
)
