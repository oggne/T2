package com.retail.shelf.presentation.camera

import android.app.Activity
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retail.shelf.data.ai.GeminiManager
import com.retail.shelf.data.ar.ArAvailability
import com.retail.shelf.data.ar.ArManager
import com.retail.shelf.data.ar.ArSceneRenderer
import com.retail.shelf.data.vision.VisionAnalyzer
import com.retail.shelf.data.vision.Yolo26DetectorFactory
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import com.retail.shelf.domain.manager.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val ttsManager: TtsManager,
    private val arManager: ArManager,
    private val detectorFactory: Yolo26DetectorFactory,
) : ViewModel() {

    val visionResult: StateFlow<VisionFrameResult?> = visionAnalyzer.visionResult
    val visionMode get() = SettingsManager.visionMode

    fun setVisionMode(mode: VisionMode) {
        SettingsManager.visionMode = mode
        visionAnalyzer.setMode(mode)
    }
    
    // AI Scan State
    private val _scanResult = MutableStateFlow<String?>(null)
    val scanResult = _scanResult.asStateFlow()
    
    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    // AR State
    private val _arAvailability = MutableStateFlow(ArAvailability.NOT_SUPPORTED)
    val arAvailability = _arAvailability.asStateFlow()
    
    val arStatus = arManager.arStatus

    var arRenderer: ArSceneRenderer? = null
        private set

    /**
     * Переключает AR-режим.
     */
    fun toggleAr(activity: Activity) {
        if (SettingsManager.isArEnabled) {
            // Выключаем AR, возвращаемся к CameraX
            arManager.onPause()
            SettingsManager.isArEnabled = false
            arRenderer = null
        } else {
            // Включаем AR
            val availability = arManager.checkAvailability(activity)
            _arAvailability.value = availability
            if (availability == ArAvailability.SUPPORTED) {
                if (arManager.createSession(activity)) {
                    arRenderer = ArSceneRenderer(activity, arManager, detectorFactory)
                    arManager.onResume(activity)
                    SettingsManager.isArEnabled = true
                }
            }
        }
    }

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
