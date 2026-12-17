package com.retail.shelf.data.vision

import com.retail.shelf.domain.manager.TargetManager

/**
 * Pure Kotlin utility for extracting retail prices from OCR text
 * and fuzzy-matching candidate labels/OCR/barcodes against shopping list targets.
 */
object PriceTagParser {

    // Matches price numbers with optional decimal part and optional currency marker,
    // while avoiding weights/volumes/percentages/barcodes.
    private val CURRENCY_PRICE_REGEX = Regex(
        """(?<!\d)(\d{1,4}(?:[ \u00A0]\d{3})*(?:[.,]\d{1,2})?)\s*(?:₽|(?:руб|rub|р)\.?(?![а-яa-z]))""",
        RegexOption.IGNORE_CASE,
    )

    private val DECIMAL_PRICE_REGEX = Regex(
        """(?<!\d)(\d{2,4})[.,](\d{2})(?!\d)""",
    )

    private val FULL_DATE_REGEX = Regex(
        """(?<!\d)\d{1,2}[./-]\d{1,2}[./-]\d{2,4}(?!\d)""",
    )

    private val MONTH_YEAR_REGEX = Regex(
        """(?<!\d)\d{1,2}[./-]20\d{2}(?!\d)""",
    )

    private val LABELED_DATE_REGEX = Regex(
        """(?:годен|до|изг|дата|срок|от|exp|best)\s*[:.]?\s*\d{1,2}[.,/]\d{1,2}(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    private val RETAIL_KOPECK_ENDINGS = setOf("00", "49", "50", "89", "90", "95", "98", "99")

    private val UNIT_IGNORE_REGEX = Regex(
        """(?<!\d)(\d+(?:[.,]\d+)?)\s*(?:%|(?:мл|ml|гр|г|g|кг|kg|л|l|шт)\.?(?![а-яa-z]))""",
        RegexOption.IGNORE_CASE,
    )

    private val CLEAN_CHARS_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    // Retail synonym clusters mapping common shopping targets to packaging/COCO/OCR terms
    private val SYNONYM_CLUSTERS: List<Set<String>> = listOf(
        setOf("молоко", "milk", "простоквашино", "домик", "пармалат", "эконива"),
        setOf("кефир", "kefir", "ряженка", "йогурт", "yogurt"),
        setOf("хлеб", "bread", "батон", "нарезной", "булка", "багет"),
        setOf("яблоки", "яблоко", "apple", "apples", "гренни", "гала", "голден"),
        setOf("бананы", "банан", "banana", "bananas"),
        setOf("апельсины", "апельсин", "orange", "мандарин"),
        setOf("сыр", "cheese", "российский", "гауда", "моцарелла", "пармезан"),
        setOf("масло", "butter", "сливочное"),
        setOf("вода", "water", "святой источник", "бон аква", "аква"),
        setOf("кола", "cola", "coca", "pepsi", "пепси", "лимонад", "сок", "juice"),
        setOf("кофе", "coffee", "нескафе", "jacobs", "lavazza"),
        setOf("чай", "tea", "lipton", "greenfield", "ahmad"),
        setOf("торт", "cake", "пирожное", "пончик", "donut", "выпечка"),
        setOf("яйца", "яйцо", "eggs"),
        setOf("морковь", "carrot", "брокколи", "broccoli"),
        setOf("свекла", "свёкла", "beet", "beetroot"),
        setOf("капуста", "cabbage", "белокочанная"),
        setOf("картофель", "картошка", "potato"),
        setOf("говядина", "мясо", "beef", "meat"),
        setOf("сметана", "sour cream"),
        setOf("чеснок", "специи", "приправы", "garlic", "spices"),
        setOf("шоколад", "chocolate", "alpen", "milka", "ritter"),
        setOf("печенье", "cookie", "cookies", "орео", "oreo"),
    )

    fun extractPrice(
        rawText: String,
        requireExplicitCurrency: Boolean = false,
    ): Float? {
        if (rawText.isBlank()) return null

        val unitFixed = CyrillicOcrNormalizer.normalizeUnitsAndCurrency(rawText)
        // Strip dates, month/year stamps, and explicit weights/volumes/percentages before scanning prices.
        val datesScrubbed = LABELED_DATE_REGEX.replace(
            MONTH_YEAR_REGEX.replace(
                FULL_DATE_REGEX.replace(unitFixed, " "),
                " ",
            ),
            " ",
        )
        val scrubbed = UNIT_IGNORE_REGEX.replace(datesScrubbed, " ")

        CURRENCY_PRICE_REGEX.find(scrubbed)?.let { match ->
            parsePriceNumber(match.groupValues[1])?.let { return it }
        }

        if (requireExplicitCurrency) return null

        DECIMAL_PRICE_REGEX.findAll(scrubbed).forEach { match ->
            val whole = match.groupValues[1].toIntOrNull() ?: return@forEach
            val fracStr = match.groupValues[2]
            val frac = fracStr.toIntOrNull() ?: return@forEach
            // Ignore DD.MM calendar-style numbers and non-retail decimal fragments when no ₽ sign exists.
            if (whole in 1..31 && frac in 1..12) return@forEach
            if (fracStr !in RETAIL_KOPECK_ENDINGS) return@forEach
            parsePriceNumber("${match.groupValues[1]}.${fracStr}")?.let { return it }
        }

        return null
    }

    private fun parsePriceNumber(raw: String): Float? {
        val normalized = raw
            .replace(" ", "")
            .replace("\u00A0", "")
            .replace(",", ".")
        val value = normalized.toFloatOrNull() ?: return null
        return if (value in 1f..99999f) value else null
    }

    fun normalizeForMatch(text: String): String {
        return CLEAN_CHARS_REGEX
            .replace(text.lowercase().replace('ё', 'е'), " ")
            .let { MULTI_SPACE_REGEX.replace(it, " ") }
            .trim()
    }

    fun matchTarget(
        candidateTexts: List<String>,
        targets: List<TargetManager.TargetItem>,
        barcode: String? = null,
    ): TargetManager.TargetItem? {
        if (targets.isEmpty()) return null

        if (!barcode.isNullOrBlank()) {
            targets.firstOrNull { it.barcode == barcode }?.let { return it }
        }

        val normalizedCandidates = candidateTexts
            .flatMap { CyrillicOcrNormalizer.expandCandidates(it) }
            .map { normalizeForMatch(it) }
            .filter { it.length >= 2 }
            .distinct()
        if (normalizedCandidates.isEmpty()) return null

        val candidateTokens = normalizedCandidates
            .flatMap { it.split(" ") }
            .filter { it.length >= 3 }
            .toSet()

        var bestTarget: TargetManager.TargetItem? = null
        var bestScore = 0

        for (target in targets) {
            val score = scoreTarget(target, normalizedCandidates, candidateTokens)
            if (score > bestScore) {
                bestScore = score
                bestTarget = target
            }
        }

        return if (bestScore >= 70) bestTarget else null
    }

    /**
     * Direct target match by identified product name/keywords only (without broad synonym-cluster
     * cross-matching), used when an AI model identifies a product name but leaves `matched_target` null.
     */
    fun matchDirectNameOnly(
        productName: String,
        targets: List<TargetManager.TargetItem>,
    ): TargetManager.TargetItem? {
        if (targets.isEmpty()) return null
        val candNorm = normalizeForMatch(productName)
        if (candNorm.length < 2) return null

        val candTokens = candNorm.split(" ").filter { it.length >= 3 }.toSet()
        var bestTarget: TargetManager.TargetItem? = null
        var bestScore = 0

        for (target in targets) {
            val targetTerms = buildList {
                add(normalizeForMatch(target.name))
                target.searchKeywords.forEach { add(normalizeForMatch(it)) }
            }.filter { it.length >= 2 }

            var targetMax = 0
            for (term in targetTerms) {
                if (candNorm == term) {
                    targetMax = 100
                    break
                }
                if (term.length >= 4 && (candNorm.contains(term) || (candNorm.length >= 4 && term.contains(candNorm)))) {
                    targetMax = maxOf(targetMax, 85)
                }
                val termTokens = term.split(" ").filter { it.length >= 4 }
                for (tok in termTokens) {
                    if (tok in candTokens) {
                        targetMax = maxOf(targetMax, 80)
                    } else if (tok.length >= 5) {
                        val stem = tok.take(5)
                        if (candTokens.any { it.startsWith(stem) }) {
                            targetMax = maxOf(targetMax, 74)
                        }
                    }
                }
            }
            if (targetMax > bestScore) {
                bestScore = targetMax
                bestTarget = target
            }
        }
        return if (bestScore >= 72) bestTarget else null
    }

    private fun scoreTarget(
        target: TargetManager.TargetItem,
        normalizedCandidates: List<String>,
        candidateTokens: Set<String>,
    ): Int {
        val targetTerms = buildList {
            add(normalizeForMatch(target.name))
            target.searchKeywords.forEach { add(normalizeForMatch(it)) }
        }.filter { it.length >= 2 }

        var maxScore = 0
        for (term in targetTerms) {
            for (cand in normalizedCandidates) {
                if (cand == term) return 100
                if ((term.length >= 4 && cand.contains(term)) || (term.length >= 4 && term.contains(cand) && cand.length >= 4)) {
                    maxScore = maxOf(maxScore, 85)
                }
            }

            val termTokens = term.split(" ").filter { it.length >= 3 }
            for (tok in termTokens) {
                if (tok in candidateTokens) {
                    maxScore = maxOf(maxScore, 80)
                } else if (tok.length >= 5) {
                    val stem = tok.take(5)
                    if (candidateTokens.any { it.startsWith(stem) }) {
                        maxScore = maxOf(maxScore, 72)
                    }
                }
            }

            // Synonym cluster match
            for (cluster in SYNONYM_CLUSTERS) {
                val targetInCluster = termTokens.any { tok ->
                    cluster.any { syn -> tok == syn || (tok.length >= 4 && syn.startsWith(tok.take(4))) }
                }
                if (targetInCluster) {
                    val candInCluster = candidateTokens.any { tok ->
                        cluster.any { syn -> tok == syn || (tok.length >= 4 && syn.startsWith(tok.take(4))) }
                    } || normalizedCandidates.any { cand -> cluster.any { syn -> cand.contains(syn) } }
                    if (candInCluster) {
                        maxScore = maxOf(maxScore, 75)
                    }
                }
            }
        }
        return maxScore
    }
}
