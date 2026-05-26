package com.retail.shelf.data.vision

import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.model.DetectedText
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VisionEngine @Inject constructor(
    private val detectorFactory: Yolo26DetectorFactory,
    private val textRecognizer: TextRecognizer,
) {
    private val preprocessor = FramePreprocessor()
    private var detector: Yolo26Detector = detectorFactory.create()
    private var activeMode: VisionMode? = null

    suspend fun processFrame(
        imageProxy: ImageProxy,
        mode: VisionMode,
        runOcr: Boolean = true,
    ): VisionFrameResult {
        val timestamp = System.currentTimeMillis()
        ensureDetector(mode)

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            return emptyResult(mode, 0, 0, timestamp, modelReady = false)
        }

        if (!detector.isReady) {
            return emptyResult(mode, mediaImage.width, mediaImage.height, timestamp, modelReady = false)
        }

        val prepared = preprocessor.prepare(imageProxy)
            ?: return emptyResult(mode, mediaImage.width, mediaImage.height, timestamp, modelReady = true)

        val detection = detector.detect(prepared, mode)
        val textBlocks = if (runOcr) runOcrOnFrame(imageProxy) else emptyList()

        // Use rotated dimensions — must match letterbox / box mapping
        val frameW = prepared.meta.srcWidth
        val frameH = prepared.meta.srcHeight

        return VisionFrameResult(
            objects = detection.objects,
            textBlocks = textBlocks,
            frameWidth = frameW,
            frameHeight = frameH,
            timestamp = timestamp,
            mode = mode,
            inferenceMs = detection.inferenceMs,
            modelReady = true,
        )
    }

    @Synchronized
    private fun ensureDetector(mode: VisionMode) {
        if (activeMode != mode) {
            detector.close()
            detector = detectorFactory.create()
            activeMode = mode
        }
        detector.load(mode)
    }

    private suspend fun runOcrOnFrame(imageProxy: ImageProxy): List<DetectedText> {
        val mediaImage = imageProxy.image ?: return emptyList()
        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        val ocrResult = textRecognizer.process(inputImage).await()
        return ocrResult.textBlocks.map { block ->
            DetectedText(
                text = block.text,
                boundingBox = block.boundingBox,
                language = block.recognizedLanguage,
            )
        }
    }

    private fun emptyResult(
        mode: VisionMode,
        width: Int,
        height: Int,
        timestamp: Long,
        modelReady: Boolean,
    ) = VisionFrameResult(
        objects = emptyList(),
        textBlocks = emptyList(),
        frameWidth = width,
        frameHeight = height,
        timestamp = timestamp,
        mode = mode,
        modelReady = modelReady,
    )

    fun currentMode(): VisionMode = SettingsManager.visionMode
}
