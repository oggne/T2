package com.retail.shelf.presentation.camera

import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.vision.VisionAnalyzer
import com.retail.shelf.domain.model.VisionFrameResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.retail.shelf.data.speech.TtsManager
import org.json.JSONObject
import javax.inject.Inject

@HiltViewModel
class CameraViewModel @Inject constructor(
    private val cameraManager: CameraManager,
    private val visionAnalyzer: VisionAnalyzer,
    private val geminiManager: GeminiManager,
    private val ttsManager: TtsManager
) : ViewModel() {

    val visionResult: StateFlow<VisionFrameResult?> = visionAnalyzer.visionResult
    
    // AI Scan State
    private val _scanResult = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val scanResult = _scanResult.asStateFlow()
    
    private val _isScanning = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        cameraManager.startCamera(lifecycleOwner, previewView)
    }
    
    fun performAiScan(context: android.content.Context) {
        if (_isScanning.value) return
        
        viewModelScope.launch {
            _isScanning.emit(true)
            cameraManager.takePhoto(
                context,
                onImageCaptured = { bitmap ->
                    analyzeImage(bitmap)
                },
                onError = { e ->
                    e.printStackTrace()
                    _isScanning.tryEmit(false)
                }
            )
        }
    }
    
    private fun analyzeImage(bitmap: android.graphics.Bitmap) {
        viewModelScope.launch {
            try {
                // Send to Grok/Gemini
                val result = geminiManager.analyzeImage(bitmap)
                result.onSuccess { jsonString ->
                    try {
                        // Parse JSON
                        val json = JSONObject(jsonString)
                        val name = json.optString("product_name", "Товар")
                        val brand = json.optString("brand", "")
                        val variant = json.optString("variant", "")
                        val size = json.optString("size", "")
                        
                        // Formatted Text for UI
                        val uiText = """
                            $name
                            Бренд: $brand
                            Тип: $variant
                            Объем: $size
                        """.trimIndent()
                        
                        _scanResult.emit(uiText)
                        
                        // Speak
                        val speakText = "Вижу $name. $brand. $variant. $size."
                        ttsManager.speak(speakText)
                        
                    } catch (e: Exception) {
                        e.printStackTrace()
                        _scanResult.emit(jsonString) // Fallback to raw string
                    }
                }.onFailure {
                   _scanResult.emit("Ошибка анализа: ${it.message}") 
                }
            } catch (e: Exception) {
                _scanResult.emit("Error: ${e.message}")
            } finally {
                _isScanning.emit(false)
            }
        }
    }
    
    fun clearScanResult() {
        _scanResult.value = null
    }
}
