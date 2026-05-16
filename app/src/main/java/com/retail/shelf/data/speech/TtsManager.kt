package com.retail.shelf.data.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isReady = false

    init {
        tts = TextToSpeech(context, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("ru", "RU"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e("TTS", "Language not supported")
            } else {
                // Configure Voice (Slightly deeper/authoritative)
                val voices = tts?.voices
                if (voices != null) {
                    val ruVoices = voices.filter { it.locale.language == "ru" }
                    // Try to find a male voice if possible
                    var bestVoice = ruVoices.find { 
                        it.name.contains("male", ignoreCase = true) || 
                        it.name.contains("man", ignoreCase = true)
                    }
                    if (bestVoice == null) {
                         bestVoice = ruVoices.find { !it.name.contains("network", ignoreCase = true) }
                    }
                    
                    if (bestVoice != null) {
                        tts?.voice = bestVoice
                    }
                }
                
                // Slight pitch reduction for distinct "Assistant" feel (not too robotic)
                tts?.setPitch(0.8f) 
                tts?.setSpeechRate(0.9f) // Slightly slower for clarity
                
                isReady = true
                Log.d("TTS", "TTS Initialized")
            }
        } else {
            Log.e("TTS", "Initialization failed")
        }
    }

    fun speak(text: String) {
        if (isReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
