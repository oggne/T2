package com.retail.shelf.data.vision

import android.graphics.Rect
import android.media.Image
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.text.TextRecognizer
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.DetectedText
import com.retail.shelf.domain.model.VisionFrameResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.system.measureTimeMillis

@Singleton
class VisionAnalyzer @Inject constructor(
    private val objectDetector: ObjectDetector,
    private val textRecognizer: TextRecognizer
) : ImageAnalysis.Analyzer {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    // Throttling configuration
    private val THROTTLE_INTERVAL_MS = 500L
    private var lastAnalysisTime = 0L

    // Analysis Result Output
    private val _visionResult = MutableStateFlow<VisionFrameResult?>(null)
    val visionResult: StateFlow<VisionFrameResult?> = _visionResult.asStateFlow()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val currentTime = System.currentTimeMillis()
        
        // Phase A: Throttling
        // If we analyzed recently, skip this frame to save CPU/Battery
        if (currentTime - lastAnalysisTime < THROTTLE_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        
        lastAnalysisTime = currentTime

        val mediaImage = imageProxy.image
        if (mediaImage != null) {
            scope.launch {
                try {
                    val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                    processFrame(inputImage, mediaImage.width, mediaImage.height, currentTime)
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    imageProxy.close()
                }
            }
        } else {
            imageProxy.close()
        }
    }

    private suspend fun processFrame(inputImage: InputImage, width: Int, height: Int, timestamp: Long) {
        val analysisTime = measureTimeMillis {
            // Priority 1: Object Detection (Fast)
            // We use this to find "Regions of Interest" (ROI)
            val detectedObjects = objectDetector.process(inputImage).await()
            android.util.Log.d("VisionAnalyzer", "Detected Objects: ${detectedObjects.size}")

            // ROI Strategy:
            // Instead of OCRing the whole image, we could crop to object bounds.
            // For this initial implementation, we will still run full OCR but plan for cropping optimization.
            // In a real shelf scenario, we might only OCR areas where we detect "squared" objects.
            
            // Priority 2: Text Recognition
            // Running on full frame for now, but in future optimization we will crop based on `detectedObjects`
            val ocrResult = textRecognizer.process(inputImage).await()
            android.util.Log.d("VisionAnalyzer", "Detected Text Blocks: ${ocrResult.textBlocks.size}")

            val domainObjects = detectedObjects.map { obj ->
                android.util.Log.d("VisionAnalyzer", "Obj Labels: ${obj.labels.map { it.text }}")
                DetectedObjectRaw(
                    trackingId = obj.trackingId,
                    boundingBox = obj.boundingBox,
                    labels = obj.labels.map { it.text } // Using just text labels for now
                )
            }

            val domainText = ocrResult.textBlocks.map { block ->
                DetectedText(
                    text = block.text,
                    boundingBox = block.boundingBox,
                    language = block.recognizedLanguage
                )
            }

            // Emit Result
            _visionResult.emit(
                VisionFrameResult(
                    objects = domainObjects,
                    textBlocks = domainText,
                    frameWidth = width,
                    frameHeight = height,
                    timestamp = timestamp
                )
            )
        }
        
        // Log telemetry (optional)
        // android.util.Log.d("VisionAnalyzer", "Frame processed in ${analysisTime}ms")
    }
}
