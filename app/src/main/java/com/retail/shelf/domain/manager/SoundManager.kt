package com.retail.shelf.domain.manager

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin procedural sci-fi sound synthesizer + haptic choreography engine.
 * Synthesizes 16-bit 22.05 kHz PCM waveforms with zero external audio assets or native libs.
 */
@Singleton
class SoundManager @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val cachedClips = ConcurrentHashMap<SoundType, ShortArray>()

    enum class SoundType {
        BOOT_OPTICS,
        SCAN_BEEP,
        LOCK_ON,
        LASER_SWEEP,
        SUCCESS,
        MOLTEN_FINALE,
        OUTFIT_SCAN,
        ERROR,
        TYPING,
        UI_CLICK,
    }

    enum class HapticPattern {
        TAP,
        LOCK_ON,
        ACQUIRE,
        OUTFIT_SCAN,
        ERROR,
        EXTRACTION,
    }

    fun playSound(type: SoundType) {
        if (!SettingsManager.isSoundEnabled) return
        scope.launch {
            runCatching {
                val samples = cachedClips.getOrPut(type) { synthesizeClip(type) }
                playPcmSamples(samples)
            }
        }
    }

    fun playHaptic(pattern: HapticPattern) {
        if (!SettingsManager.isVibrationEnabled) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return

            val effect = when (pattern) {
                HapticPattern.TAP -> VibrationEffect.createOneShot(18L, 110)
                HapticPattern.LOCK_ON -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 28L, 45L, 42L),
                    intArrayOf(0, 180, 0, 230),
                    -1,
                )
                HapticPattern.ACQUIRE -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 35L, 30L, 75L),
                    intArrayOf(0, 170, 0, 255),
                    -1,
                )
                HapticPattern.OUTFIT_SCAN -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 25L, 35L, 25L, 35L, 65L),
                    intArrayOf(0, 150, 0, 190, 0, 255),
                    -1,
                )
                HapticPattern.ERROR -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 85L, 45L, 85L),
                    intArrayOf(0, 240, 0, 240),
                    -1,
                )
                HapticPattern.EXTRACTION -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 50L, 55L, 50L, 55L, 140L),
                    intArrayOf(0, 200, 0, 220, 0, 255),
                    -1,
                )
            }
            vibrator.vibrate(effect)
        }
    }

    private suspend fun playPcmSamples(samples: ShortArray) {
        val byteCount = samples.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(byteCount)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        try {
            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = (samples.size * 1000L) / SAMPLE_RATE
            delay(durationMs + 90L)
        } finally {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
                track.release()
            }
        }
    }

    private fun synthesizeClip(type: SoundType): ShortArray = when (type) {
        SoundType.BOOT_OPTICS -> synthesizeSweep(
            durationMs = 460,
            startHz = 95f,
            endHz = 620f,
            harmonicGain = 0.35f,
            attackMs = 40f,
            decayRate = 2.4f,
            amplitude = 0.45f,
        )
        SoundType.SCAN_BEEP -> synthesizeDualTone(
            durationMs = 95,
            freqA = 1480f,
            freqB = 1960f,
            gapMs = 0,
            amplitude = 0.36f,
        )
        SoundType.LOCK_ON -> synthesizeMultiBeep(
            beeps = listOf(ToneSpec(980f, 55, 0.38f), ToneSpec(1560f, 85, 0.44f)),
            gapMs = 36,
        )
        SoundType.LASER_SWEEP -> synthesizeSweep(
            durationMs = 240,
            startHz = 720f,
            endHz = 1320f,
            harmonicGain = 0.25f,
            attackMs = 20f,
            decayRate = 4.2f,
            amplitude = 0.30f,
        )
        SoundType.SUCCESS -> synthesizeMultiBeep(
            beeps = listOf(
                ToneSpec(520f, 65, 0.35f),
                ToneSpec(780f, 75, 0.40f),
                ToneSpec(1180f, 150, 0.46f),
            ),
            gapMs = 28,
        )
        SoundType.MOLTEN_FINALE -> synthesizeMoltenRumble()
        SoundType.OUTFIT_SCAN -> synthesizeMultiBeep(
            beeps = listOf(
                ToneSpec(880f, 45, 0.32f),
                ToneSpec(1175f, 45, 0.36f),
                ToneSpec(1568f, 45, 0.40f),
                ToneSpec(2093f, 110, 0.42f),
            ),
            gapMs = 24,
        )
        SoundType.ERROR -> synthesizeMultiBeep(
            beeps = listOf(ToneSpec(260f, 120, 0.45f), ToneSpec(195f, 160, 0.48f)),
            gapMs = 45,
        )
        SoundType.TYPING -> synthesizeDualTone(
            durationMs = 22,
            freqA = 2200f,
            freqB = 1100f,
            gapMs = 0,
            amplitude = 0.18f,
        )
        SoundType.UI_CLICK -> synthesizeDualTone(
            durationMs = 38,
            freqA = 1120f,
            freqB = 1680f,
            gapMs = 0,
            amplitude = 0.24f,
        )
    }

    private data class ToneSpec(val hz: Float, val ms: Int, val amp: Float)

    private fun synthesizeSweep(
        durationMs: Int,
        startHz: Float,
        endHz: Float,
        harmonicGain: Float,
        attackMs: Float,
        decayRate: Float,
        amplitude: Float,
    ): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / count.coerceAtLeast(1)
            val freq = startHz + (endHz - startHz) * t
            phase += (2.0 * PI * freq) / SAMPLE_RATE
            val timeMs = (i * 1000f) / SAMPLE_RATE
            val attack = (timeMs / attackMs).coerceIn(0f, 1f)
            val env = attack * exp((-decayRate * t).toDouble()).toFloat()
            val sample = (sin(phase) + harmonicGain * sin(phase * 2.0)).toFloat() * env * amplitude
            out[i] = (sample.coerceIn(-0.95f, 0.95f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeDualTone(
        durationMs: Int,
        freqA: Float,
        freqB: Float,
        gapMs: Int,
        amplitude: Float,
    ): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        val fadeSamples = ((SAMPLE_RATE * 6) / 1000).coerceAtLeast(1)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val wave = 0.65 * sin(2.0 * PI * freqA * t) + 0.35 * sin(2.0 * PI * freqB * t)
            val envIn = (i.toFloat() / fadeSamples).coerceIn(0f, 1f)
            val envOut = ((count - 1 - i).toFloat() / fadeSamples).coerceIn(0f, 1f)
            val sample = (wave * envIn * envOut * amplitude).toFloat()
            out[i] = (sample.coerceIn(-0.95f, 0.95f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeMultiBeep(beeps: List<ToneSpec>, gapMs: Int): ShortArray {
        val gapSamples = (SAMPLE_RATE * gapMs) / 1000
        val parts = beeps.map { spec ->
            synthesizeDualTone(spec.ms, spec.hz, spec.hz * 1.5f, 0, spec.amp)
        }
        val totalSize = parts.sumOf { it.size } + gapSamples * (parts.size - 1).coerceAtLeast(0)
        val out = ShortArray(totalSize)
        var cursor = 0
        parts.forEachIndexed { index, arr ->
            arr.copyInto(out, destinationOffset = cursor)
            cursor += arr.size
            if (index < parts.lastIndex) cursor += gapSamples
        }
        return out
    }

    private fun synthesizeMoltenRumble(): ShortArray {
        val durationMs = 780
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / count.coerceAtLeast(1)
            val freq = 145f - 85f * t // deep sub-bass drop 145 Hz -> 60 Hz
            phase += (2.0 * PI * freq) / SAMPLE_RATE
            val envIn = (t * 8f).coerceIn(0f, 1f)
            val envOut = ((1f - t) * 2.2f).coerceIn(0f, 1f)
            val shimmer = 0.25 * sin(phase * 3.0)
            val wave = (sin(phase) + shimmer) * envIn * envOut * 0.55f
            out[i] = (wave.toFloat().coerceIn(-0.95f, 0.95f) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    fun release() {
        cachedClips.clear()
    }

    companion object {
        private const val SAMPLE_RATE = 22050
    }
}
