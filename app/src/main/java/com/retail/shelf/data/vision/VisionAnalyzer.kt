package com.retail.shelf.data.vision

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VisionAnalyzer @Inject constructor(
    private val visionEngine: VisionEngine,
) : ImageAnalysis.Analyzer {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var lastAnalysisTime = 0L

    private val _visionResult = MutableStateFlow<VisionFrameResult?>(null)
    val visionResult: StateFlow<VisionFrameResult?> = _visionResult.asStateFlow()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mode = SettingsManager.visionMode
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastAnalysisTime < mode.throttleMs) {
            imageProxy.close()
            return
        }
        lastAnalysisTime = currentTime

        if (imageProxy.image == null) {
            imageProxy.close()
            return
        }

        scope.launch {
            try {
                val result = visionEngine.processFrame(imageProxy, mode, runOcr = true)
                _visionResult.emit(result)
            } catch (e: Exception) {
                android.util.Log.e("VisionAnalyzer", "Frame failed", e)
            } finally {
                imageProxy.close()
            }
        }
    }

    fun setMode(mode: VisionMode) {
        SettingsManager.visionMode = mode
        lastAnalysisTime = 0L
    }
}
