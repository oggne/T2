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
    @ApplicationContext private val context: Context,
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isReady = false
    private val ruLocale = Locale("ru", "RU")
    private var preferredRuVoice: android.speech.tts.Voice? = null

    init {
        tts = TextToSpeech(context, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(ruLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e("TTS", "Russian language not supported")
            } else {
                val voices = tts?.voices
                if (voices != null) {
                    val ruVoices = voices.filter { it.locale.language == "ru" }
                    preferredRuVoice = ruVoices.find {
                        it.name.contains("male", ignoreCase = true) ||
                            it.name.contains("man", ignoreCase = true)
                    } ?: ruVoices.find { !it.name.contains("network", ignoreCase = true) }
                    preferredRuVoice?.let { tts?.voice = it }
                }
                applyDefaultRussianCadence()
                isReady = true
                Log.d("TTS", "TTS Initialized")
            }
        } else {
            Log.e("TTS", "Initialization failed")
        }
    }

    private fun applyDefaultRussianCadence() {
        tts?.setLanguage(ruLocale)
        preferredRuVoice?.let { tts?.voice = it }
        tts?.setPitch(0.8f)
        tts?.setSpeechRate(0.9f)
    }

    fun speak(text: String) {
        if (!isReady) return
        applyDefaultRussianCadence()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    /**
     * Iconic Terminator 2 catchphrase for mission victory finale ("I'll be back.").
     */
    fun speakTerminatorCatchphrase() {
        if (!isReady) return
        val engine = tts ?: return
        engine.setLanguage(ruLocale)
        engine.setPitch(0.65f)
        engine.setSpeechRate(0.84f)
        engine.speak("Миссия выполнена. Я вернусь за сдачей.", TextToSpeech.QUEUE_FLUSH, null, "t2_catchphrase")
        if (false) {
            engine.setLanguage(Locale.US)
            engine.speak("Mission complete.", TextToSpeech.QUEUE_FLUSH, null, "t2_catchphrase")
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
