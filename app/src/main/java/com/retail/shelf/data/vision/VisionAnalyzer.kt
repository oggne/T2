package com.retail.shelf.data.vision

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.ThermalPolicy
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VisionAnalyzer @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val visionEngine: VisionEngine,
) : ImageAnalysis.Analyzer {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val isProcessing = AtomicBoolean(false)

    @Volatile
    private var lastCompletedTime = 0L

    @Volatile
    private var lastThermalPollTime = 0L

    private val _visionResult = MutableStateFlow<VisionFrameResult?>(null)
    val visionResult: StateFlow<VisionFrameResult?> = _visionResult.asStateFlow()

    private val _thermalLevel = MutableStateFlow(ThermalPolicy.ThermalLevel.NORMAL)
    val thermalLevel: StateFlow<ThermalPolicy.ThermalLevel> = _thermalLevel.asStateFlow()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val currentTime = System.currentTimeMillis()
        pollThermalStatusIfNeeded(currentTime)

        val profile = SettingsManager.effectivePowerProfile
        val thermal = _thermalLevel.value
        val cooldownMs = maxOf(
            SettingsManager.visionMode.throttleMs,
            ThermalPolicy.effectiveCooldownMs(profile, thermal),
        )

        if (currentTime - lastCompletedTime < cooldownMs) {
            imageProxy.close()
            return
        }
        if (!isProcessing.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val mode = SettingsManager.visionMode
        scope.launch {
            try {
                val result = visionEngine.processFrame(
                    imageProxy = imageProxy,
                    mode = mode,
                    runOcr = true,
                    thermalLevel = thermal,
                )
                _visionResult.emit(result)
            } catch (e: Exception) {
                android.util.Log.e("VisionAnalyzer", "Frame failed", e)
            } finally {
                lastCompletedTime = System.currentTimeMillis()
                isProcessing.set(false)
                imageProxy.close()
            }
        }
    }

    private fun pollThermalStatusIfNeeded(nowMs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (nowMs - lastThermalPollTime < THERMAL_POLL_INTERVAL_MS) return
        lastThermalPollTime = nowMs
        val status = runCatching { powerManager?.currentThermalStatus }.getOrNull() ?: return
        _thermalLevel.value = ThermalPolicy.mapAndroidThermalStatus(status)
    }

    fun setMode(mode: VisionMode) {
        SettingsManager.updateVisionMode(mode)
        lastCompletedTime = 0L
    }

    companion object {
        private const val THERMAL_POLL_INTERVAL_MS = 3000L
    }
}
