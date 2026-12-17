package com.retail.shelf.domain.manager

import android.os.PowerManager
import kotlin.math.roundToLong

enum class PowerProfile(
    val titleRu: String,
    val shortRu: String,
    val postInferenceCooldownMs: Long,
    val barcodeIntervalMs: Long,
    val ocrIntervalMs: Long,
    val hudFrameDelayMs: Long,
    val useGpuDelegate: Boolean,
    val cpuThreads: Int,
    val targetFpsMin: Int,
    val targetFpsMax: Int,
    val trackTtlMs: Long,
) {
    ECO_GLASSES(
        titleRu = "ЭКО ОЧКИ",
        shortRu = "ЭКО",
        postInferenceCooldownMs = 380L,
        barcodeIntervalMs = 750L,
        ocrIntervalMs = 1500L,
        hudFrameDelayMs = 40L, // ~25 FPS
        useGpuDelegate = false,
        cpuThreads = 2,
        targetFpsMin = 10,
        targetFpsMax = 15,
        trackTtlMs = 1500L,
    ),
    BALANCED(
        titleRu = "БАЛАНС",
        shortRu = "БАЛАНС",
        postInferenceCooldownMs = 140L,
        barcodeIntervalMs = 320L,
        ocrIntervalMs = 650L,
        hudFrameDelayMs = 20L, // ~50 FPS
        useGpuDelegate = true,
        cpuThreads = 3,
        targetFpsMin = 15,
        targetFpsMax = 24,
        trackTtlMs = 900L,
    ),
    PERFORMANCE(
        titleRu = "МАКСИМУМ",
        shortRu = "МАКС",
        postInferenceCooldownMs = 60L,
        barcodeIntervalMs = 180L,
        ocrIntervalMs = 380L,
        hudFrameDelayMs = 16L, // ~60 FPS
        useGpuDelegate = true,
        cpuThreads = 4,
        targetFpsMin = 24,
        targetFpsMax = 30,
        trackTtlMs = 650L,
    ),
}

/**
 * Pure-Kotlin thermal throttling policy scaling inference cooldown, OCR cadence, and track TTL
 * when Android's PowerManager reports elevated skin/battery temperature.
 */
object ThermalPolicy {

    enum class ThermalLevel {
        NORMAL,
        WARM,
        HOT,
        CRITICAL,
    }

    fun mapAndroidThermalStatus(status: Int): ThermalLevel = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NORMAL
        PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.WARM
        PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.HOT
        PowerManager.THERMAL_STATUS_SEVERE,
        PowerManager.THERMAL_STATUS_CRITICAL,
        PowerManager.THERMAL_STATUS_EMERGENCY,
        PowerManager.THERMAL_STATUS_SHUTDOWN,
        -> ThermalLevel.CRITICAL
        else -> ThermalLevel.NORMAL
    }

    fun cooldownMultiplier(thermal: ThermalLevel): Float = when (thermal) {
        ThermalLevel.NORMAL -> 1.0f
        ThermalLevel.WARM -> 1.6f
        ThermalLevel.HOT -> 2.4f
        ThermalLevel.CRITICAL -> 4.0f
    }

    fun effectiveCooldownMs(profile: PowerProfile, thermal: ThermalLevel): Long {
        return (profile.postInferenceCooldownMs * cooldownMultiplier(thermal)).roundToLong()
    }

    fun effectiveBarcodeIntervalMs(profile: PowerProfile, thermal: ThermalLevel): Long {
        return (profile.barcodeIntervalMs * cooldownMultiplier(thermal)).roundToLong()
    }

    fun effectiveOcrIntervalMs(profile: PowerProfile, thermal: ThermalLevel): Long {
        return (profile.ocrIntervalMs * cooldownMultiplier(thermal)).roundToLong()
    }

    fun effectiveTrackTtlMs(profile: PowerProfile, thermal: ThermalLevel): Long {
        return (profile.trackTtlMs * cooldownMultiplier(thermal)).roundToLong()
    }
}
