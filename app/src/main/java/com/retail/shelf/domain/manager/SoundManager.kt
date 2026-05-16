package com.retail.shelf.domain.manager

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SoundManager @Inject constructor() {
    private val toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 80) // 80% volume
    private val scope = CoroutineScope(Dispatchers.Default)
    private var scanLoopJob: Job? = null

    enum class SoundType {
        SCAN_BEEP,
        LOCK_ON,
        SUCCESS,
        ERROR,
        TYPING,
        UI_CLICK
    }

    fun playSound(type: SoundType) {
        if (!SettingsManager.isBudgetEnabled) { 
             // Using Budget Enabled as a proxy for settings check, or add isSoundEnabled to SettingsManager
             // For now, assuming sound is always potentially wanted if enabled
        }
        
        // Simple check to avoid crash if called rapidly
        try {
            when (type) {
                SoundType.SCAN_BEEP -> toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 50)
                SoundType.LOCK_ON -> {
                    scope.launch {
                        toneGenerator.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 100)
                        delay(100)
                        toneGenerator.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 100)
                    }
                }
                SoundType.SUCCESS -> {
                    scope.launch {
                        toneGenerator.startTone(ToneGenerator.TONE_CDMA_CONFIRM, 150)
                        delay(150)
                        toneGenerator.startTone(ToneGenerator.TONE_CDMA_PRESSHOLDKEY_LITE, 300)
                    }
                }
                SoundType.ERROR -> toneGenerator.startTone(ToneGenerator.TONE_CDMA_SOFT_ERROR_LITE, 300)
                SoundType.TYPING -> toneGenerator.startTone(ToneGenerator.TONE_DTMF_0, 20)
                SoundType.UI_CLICK -> toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 50)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun release() {
        toneGenerator.release()
    }
}
