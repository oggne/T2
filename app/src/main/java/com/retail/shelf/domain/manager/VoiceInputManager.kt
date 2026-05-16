package com.retail.shelf.domain.manager

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VoiceInputManager @Inject constructor(@ApplicationContext private val context: Context) : RecognitionListener {

    private var speechService: SpeechService? = null
    private var model: Model? = null
    
    private val _recognitionState = MutableStateFlow<String?>(null)
    val recognitionState: StateFlow<String?> = _recognitionState.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    fun init() {
        if (_isReady.value) return
        scope.launch {
            try {
                // Vosk requires model sync
                val modelPath = StorageService.sync(context, "model-ru", "model")
                model = Model(modelPath)
                Log.d("VoiceInputManager", "Vosk model loaded from $modelPath")
                _isReady.value = true
            } catch (e: IOException) {
                Log.e("VoiceInputManager", "Failed to load Vosk model: ${e.message}")
                _recognitionState.value = "ERROR: Model load failed"
            }
        }
    }

    fun startListening() {
        if (!_isReady.value || model == null) {
            Log.e("VoiceInputManager", "Model not ready yet")
            return
        }
        
        if (_isListening.value) return

        try {
            val recognizer = Recognizer(model, 16000.0f)
            speechService = SpeechService(recognizer, 16000.0f)
            speechService?.startListening(this)
            _isListening.value = true
            Log.d("VoiceInputManager", "Started listening")
        } catch (e: Exception) {
            Log.e("VoiceInputManager", "Failed to start listening: ${e.message}")
            _recognitionState.value = "ERROR: Mic init failed"
        }
    }

    fun stopListening() {
        speechService?.stop()
        speechService = null
        _isListening.value = false
        Log.d("VoiceInputManager", "Stopped listening")
    }

    fun destroy() {
        speechService?.shutdown()
        speechService = null
        model?.close()
    }
    
    fun clearState() {
        _recognitionState.value = null
    }

    // Vosk Listeners
    override fun onPartialResult(hypothesis: String?) {}

    override fun onResult(hypothesis: String?) {
        hypothesis?.let {
            try {
                val json = JSONObject(it)
                val text = json.optString("text", "")
                if (text.isNotEmpty()) {
                    _recognitionState.value = text
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        hypothesis?.let {
            try {
                val json = JSONObject(it)
                val text = json.optString("text", "")
                if (text.isNotEmpty()) {
                    _recognitionState.value = text
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onError(exception: Exception?) {
        _recognitionState.value = "ERROR: ${exception?.message}"
        _isListening.value = false
    }

    override fun onTimeout() {
        stopListening()
    }
}
