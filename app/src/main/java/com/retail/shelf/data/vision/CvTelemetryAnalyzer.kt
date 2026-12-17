package com.retail.shelf.data.vision

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.tan

/**
 * Pure-Kotlin lightweight CV telemetry:
 * - Pinhole camera depth estimation (`DIST: X.XM`) from canonical retail object heights
 * - Real-world ground velocity (`m/s`) from frame-to-frame track displacement
 * - Biometric stature estimate for person tracks
 */
object CvTelemetryAnalyzer {

    fun canonicalHeightMeters(label: String): Float {
        val norm = label.trim().lowercase()
        return when {
            OutfitScanner.isPersonLabel(norm) -> 1.70f
            norm.contains("бутыл") || norm.contains("bottle") || norm.contains("вода") || norm.contains("напит") -> 0.24f
            norm.contains("молок") || norm.contains("кефир") || norm.contains("сок") || norm.contains("пакет") || norm.contains("короб") -> 0.21f
            norm.contains("яблок") || norm.contains("апельсин") || norm.contains("фрукт") || norm.contains("яйц") || norm.contains("apple") || norm.contains("orange") -> 0.09f
            norm.contains("хлеб") || norm.contains("батон") || norm.contains("торт") || norm.contains("сыр") -> 0.14f
            else -> 0.18f
        }
    }

    fun focalLengthPx(frameHeightPx: Int, verticalFovDeg: Float = 46f): Float {
        if (frameHeightPx <= 0) return 600f
        val halfFovRad = (verticalFovDeg * 0.5f) * (PI.toFloat() / 180f)
        val t = tan(halfFovRad).coerceAtLeast(0.1f)
        return (frameHeightPx * 0.5f) / t
    }

    fun estimateDistanceMeters(
        label: String,
        boxHeightPx: Float,
        frameHeightPx: Int,
        verticalFovDeg: Float = 46f,
    ): Float? {
        if (boxHeightPx <= 8f || frameHeightPx <= 0) return null
        val refHeightM = canonicalHeightMeters(label)
        val focal = focalLengthPx(frameHeightPx, verticalFovDeg)
        val dist = (refHeightM * focal) / boxHeightPx
        return dist.coerceIn(0.25f, 12.0f)
    }

    fun estimateSpeedMetersPerSec(
        vxPxPerSec: Float,
        vyPxPerSec: Float,
        distanceMeters: Float?,
        frameHeightPx: Int,
        verticalFovDeg: Float = 46f,
    ): Float {
        val pxSpeed = hypot(vxPxPerSec, vyPxPerSec)
        if (pxSpeed < 8f || frameHeightPx <= 0) return 0f
        val depth = distanceMeters ?: 1.5f
        val focal = focalLengthPx(frameHeightPx, verticalFovDeg)
        val mps = (pxSpeed * depth) / focal
        return if (mps < 0.18f) 0f else mps.coerceAtMost(8.0f)
    }

    fun estimatePersonHeightMeters(
        boxHeightPx: Float,
        distanceMeters: Float?,
        frameHeightPx: Int,
        verticalFovDeg: Float = 46f,
    ): Float {
        if (boxHeightPx <= 10f || distanceMeters == null || frameHeightPx <= 0) return 1.74f
        val focal = focalLengthPx(frameHeightPx, verticalFovDeg)
        val raw = (boxHeightPx * distanceMeters) / focal
        return raw.coerceIn(1.45f, 2.05f)
    }
}
