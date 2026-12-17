package com.retail.shelf.data.vision

import kotlin.math.max
import kotlin.math.min

/**
 * In-memory session Visual Re-ID cache of AI-verified products.
 * Lets the tracker re-recognize a previously scanned package in ~0 ms when looking back at a shelf
 * without waiting for another cloud VLM call.
 */
object LocalVisualProductCache {

    private const val MAX_ENTRIES = 40
    private const val TTL_MS = 10L * 60L * 1000L
    private const val MIN_APPEARANCE_SIM = 0.87f
    private const val MIN_ASPECT_RATIO_SIM = 0.80f

    data class VisualProductEntry(
        val productName: String,
        val brand: String?,
        val sizeText: String?,
        val appearance: FloatArray,
        val aspectRatio: Float,
        val timestampMs: Long,
    )

    private val entries = ArrayList<VisualProductEntry>(MAX_ENTRIES)

    @Synchronized
    fun remember(
        productName: String,
        brand: String?,
        sizeText: String?,
        appearance: FloatArray?,
        aspectRatio: Float,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cleanName = productName.trim()
        if (cleanName.length < 2 || appearance == null || appearance.size != AppearanceSignature.VECTOR_SIZE) return
        if (aspectRatio <= 0.05f || cleanName.equals("Товар", ignoreCase = true)) return

        entries.removeAll {
            nowMs - it.timestampMs > TTL_MS ||
                (it.productName.equals(cleanName, ignoreCase = true) &&
                    AppearanceSignature.similarity(appearance, it.appearance) >= 0.90f)
        }
        entries.add(
            0,
            VisualProductEntry(
                productName = cleanName,
                brand = brand?.takeIf { it.isNotBlank() },
                sizeText = sizeText?.takeIf { it.isNotBlank() },
                appearance = appearance.copyOf(),
                aspectRatio = aspectRatio,
                timestampMs = nowMs,
            ),
        )
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(entries.lastIndex)
        }
    }

    @Synchronized
    fun findMatch(
        appearance: FloatArray,
        aspectRatio: Float,
        nowMs: Long = System.currentTimeMillis(),
    ): VisualProductEntry? {
        if (appearance.size != AppearanceSignature.VECTOR_SIZE || aspectRatio <= 0.05f) return null
        entries.removeAll { nowMs - it.timestampMs > TTL_MS }

        var best: VisualProductEntry? = null
        var bestScore = MIN_APPEARANCE_SIM
        for (entry in entries) {
            val arSim = min(aspectRatio, entry.aspectRatio) / max(aspectRatio, entry.aspectRatio)
            if (arSim < MIN_ASPECT_RATIO_SIM) continue
            val sim = AppearanceSignature.similarity(appearance, entry.appearance)
            if (sim >= bestScore) {
                bestScore = sim
                best = entry
            }
        }
        return best
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
