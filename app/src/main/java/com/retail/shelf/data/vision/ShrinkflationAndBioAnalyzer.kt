package com.retail.shelf.data.vision

import kotlin.math.roundToInt

/**
 * Pure-Kotlin analyzer for:
 * 1) "Anti-Shrinkflation" unit price calculation (₽/л, ₽/кг) & best-value comparison.
 * 2) "Bio-Scan" nutrition / additives verdict from Open Food Facts metadata.
 */
object ShrinkflationAndBioAnalyzer {

    enum class BaseUnit(val suffixRu: String) {
        LITER("₽/л"),
        KILOGRAM("₽/кг"),
    }

    data class PackageMeasure(
        val rawLabel: String,
        val baseUnit: BaseUnit,
        val amountInBaseUnit: Float,
        val isShrinkflated: Boolean,
    )

    data class UnitPriceInfo(
        val pricePerBaseUnit: Float,
        val formatted: String,
        val measure: PackageMeasure,
        val bestValueSavingsPct: Int? = null,
    )

    enum class BioSeverity { GOOD, CAUTION, WARN }

    data class BioBadge(
        val label: String,
        val severity: BioSeverity,
    )

    private val MEASURE_REGEX = Regex(
        """(?<!\d)(\d{1,4}(?:[.,]\d{1,3})?)\s*(мл|ml|л|l|кг|kg|гр|г|g)(?![а-яa-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    fun extractPackageMeasure(text: String): PackageMeasure? {
        val normalized = CyrillicOcrNormalizer.normalizeUnitsAndCurrency(text)
        val match = MEASURE_REGEX.find(normalized) ?: return null
        val numStr = match.groupValues[1].replace(',', '.')
        val rawNum = numStr.toFloatOrNull() ?: return null
        if (rawNum <= 0f) return null

        val unit = match.groupValues[2].lowercase()
        val (baseUnit, amount) = when (unit) {
            "мл", "ml" -> BaseUnit.LITER to (rawNum / 1000f)
            "л", "l" -> BaseUnit.LITER to rawNum
            "г", "гр", "g" -> BaseUnit.KILOGRAM to (rawNum / 1000f)
            "кг", "kg" -> BaseUnit.KILOGRAM to rawNum
            else -> return null
        }

        if (amount <= 0.01f || amount > 50f) return null

        // Classic retail shrinkflation brackets:
        // 720..950 ml/g instead of 1.0 L/kg, 360..470 ml/g instead of 0.5 L/kg, 150..190 g instead of 200 g
        val isShrinkflated =
            (amount in 0.72f..0.95f) ||
                (amount in 0.36f..0.47f) ||
                (amount in 0.15f..0.19f)

        return PackageMeasure(
            rawLabel = match.value.trim(),
            baseUnit = baseUnit,
            amountInBaseUnit = amount,
            isShrinkflated = isShrinkflated,
        )
    }

    fun computeUnitPrice(price: Float, measure: PackageMeasure): UnitPriceInfo {
        val unitPrice = price / measure.amountInBaseUnit.coerceAtLeast(0.01f)
        val rounded = unitPrice.roundToInt()
        return UnitPriceInfo(
            pricePerBaseUnit = unitPrice,
            formatted = "$rounded ${measure.baseUnit.suffixRu}",
            measure = measure,
        )
    }

    fun annotateBestValue(items: Map<Int, UnitPriceInfo>): Map<Int, UnitPriceInfo> {
        if (items.size < 2) return items
        val result = items.toMutableMap()

        BaseUnit.entries.forEach { unit ->
            val group = items.entries.filter { it.value.measure.baseUnit == unit }
            if (group.size >= 2) {
                val sorted = group.sortedBy { it.value.pricePerBaseUnit }
                val cheapest = sorted.first()
                val second = sorted[1]
                val basePrice = second.value.pricePerBaseUnit
                if (basePrice > 0f) {
                    val savingsPct = (((basePrice - cheapest.value.pricePerBaseUnit) / basePrice) * 100f).roundToInt()
                    if (savingsPct >= 5) {
                        result[cheapest.key] = cheapest.value.copy(bestValueSavingsPct = savingsPct)
                    }
                }
            }
        }
        return result
    }

    fun analyzeBioProfile(
        nutriScore: String?,
        sugarPer100g: Float?,
        proteinPer100g: Float?,
        additivesCount: Int?,
    ): BioBadge? {
        val score = nutriScore?.trim()?.uppercase()?.takeIf { it.length == 1 && it[0] in 'A'..'E' }

        if (sugarPer100g != null && sugarPer100g >= 18f) {
            return BioBadge("САХАР ${sugarPer100g.roundToInt()}Г/100Г", BioSeverity.WARN)
        }
        if (additivesCount != null && additivesCount >= 5) {
            return BioBadge("Е-ДОБАВКИ: $additivesCount", BioSeverity.WARN)
        }
        if (proteinPer100g != null && proteinPer100g >= 12f) {
            return BioBadge("БЕЛОК ${proteinPer100g.roundToInt()}Г · ОК", BioSeverity.GOOD)
        }
        if (score != null) {
            val severity = when (score) {
                "A", "B" -> BioSeverity.GOOD
                "C" -> BioSeverity.CAUTION
                else -> BioSeverity.WARN
            }
            return BioBadge("NUTRI-SCORE $score", severity)
        }
        if (sugarPer100g != null && sugarPer100g <= 5f) {
            return BioBadge("МАЛО САХАРА · ОК", BioSeverity.GOOD)
        }
        return null
    }
}
