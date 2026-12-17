package com.retail.shelf.domain.manager

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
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
class VoiceInputManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private var androidRecognizer: SpeechRecognizer? = null

    private val _recognitionState = MutableStateFlow<String?>(null)
    val recognitionState: StateFlow<String?> = _recognitionState.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    fun init() {
        if (_isReady.value) return
        scope.launch {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                _isReady.value = true
            } else {
                _recognitionState.value = "ERROR: Голосовой ввод недоступен"
            }
        }
    }

    fun startListening() {
        if (_isListening.value) return

        scope.launch {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _recognitionState.value = "ERROR: Микрофон/распознавание недоступно"
                return@launch
            }
            _isReady.value = true
            try {
                androidRecognizer?.destroy()
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                    }

                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        _isListening.value = false
                    }

                    override fun onError(error: Int) {
                        _isListening.value = false
                        if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                            error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ) {
                            _recognitionState.value = "ERROR: Speech code $error"
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        _isListening.value = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            _recognitionState.value = text
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                androidRecognizer = sr

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                sr.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                Log.e(TAG, "SpeechRecognizer failed: ${e.message}")
                _isListening.value = false
                _recognitionState.value = "ERROR: ${e.message}"
            }
        }
    }

    fun stopListening() {
        scope.launch {
            runCatching { androidRecognizer?.stopListening() }
            _isListening.value = false
        }
    }

    fun destroy() {
        scope.launch {
            runCatching { androidRecognizer?.destroy() }
            androidRecognizer = null
            _isListening.value = false
        }
    }

    fun clearState() {
        _recognitionState.value = null
    }

    companion object {
        private const val TAG = "VoiceInputManager"
    }
}
