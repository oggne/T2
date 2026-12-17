package com.retail.shelf.data.vision

import kotlin.math.abs

/**
 * Pure-Kotlin viral easter egg analyzer («Сканер Одежды»):
 * evaluates detected humans with classic T-800 tactical telemetry.
 */
object OutfitScanner {

    data class OutfitScanReport(
        val trackId: Int,
        val threatLevel: String,
        val jacketMatchPct: Int,
        val bootsStatus: String,
        val motorcycleStatus: String,
        val verdict: String,
        val voiceLine: String,
    )

    private val personMarkers = listOf("человек", "person", "human", "покупатель", "pedestrian")

    fun isPersonLabel(label: String): Boolean {
        val norm = label.trim().lowercase()
        if (norm.isEmpty()) return false
        return personMarkers.any { norm.contains(it) }
    }

    fun analyzePerson(trackId: Int, boxAspectRatio: Float = 0.55f): OutfitScanReport {
        val seed = abs(trackId * 37 + (boxAspectRatio * 100f).toInt())
        val jacketMatchPct = 86 + (seed % 14) // 86..99%
        val threat = when {
            jacketMatchPct >= 95 -> "НИЗКАЯ // ДОНОР ОДЕЖДЫ"
            jacketMatchPct >= 90 -> "МИНИМАЛЬНАЯ // ГРАЖДАНСКИЙ"
            else -> "НОРМАЛЬНАЯ // ТРЕБУЕТ ПРОВЕРКИ"
        }
        val boots = when (seed % 3) {
            0 -> "РАЗМЕР 43 — СОВМЕСТИМЫ"
            1 -> "КОЖА / ТАКТИЧЕСКИЕ — ОК"
            else -> "ПОДОШВА ПОДХОДИТ"
        }
        val moto = when (seed % 2) {
            0 -> "НЕ ОБНАРУЖЕН // ИСКАТЬ НА ПАРКОВКЕ"
            else -> "КЛЮЧИ ВОЗМОЖНО В КАРМАНЕ"
        }

        return OutfitScanReport(
            trackId = trackId,
            threatLevel = threat,
            jacketMatchPct = jacketMatchPct,
            bootsStatus = boots,
            motorcycleStatus = moto,
            verdict = "МНЕ НУЖНА ТВОЯ ОДЕЖДА, БОТИНКИ И МОТОЦИКЛ",
            voiceLine = "Объект просканирован. Совпадение одежды $jacketMatchPct процентов. Мне нужна твоя одежда, ботинки и мотоцикл.",
        )
    }
}
