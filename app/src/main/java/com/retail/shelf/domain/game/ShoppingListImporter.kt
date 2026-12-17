package com.retail.shelf.domain.game

import com.retail.shelf.data.vision.DepartmentClassifier
import com.retail.shelf.data.vision.PriceTagParser
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.TargetManager.Department

/**
 * Pure-Kotlin parser for raw shopping lists pasted from messengers (Telegram, WhatsApp, Notes).
 * Extracts product name, optional quantity, optional price, and infers supermarket department.
 */
object ShoppingListImporter {

    private val BULLET_PREFIX_REGEX = Regex("""^\s*(?:[-•*✅☑️☐\[\]\d]+[.)]?\s*)+""")
    private val QTY_REGEX = Regex("""(?i)(?:^|\s)(?:[xх×]\s*(\d+(?:[.,]\d+)?)|(\d+(?:[.,]\d+)?)\s*(?:шт|pcs))(?=$|\s)""")
    private val PRICE_IN_TEXT_REGEX = Regex("""(?i)(\d{1,5}(?:[.,]\d{1,2})?)\s*(?:₽|руб\.?|р\.?(?![а-яa-z]))""")
    private val DECIMAL_COMMA_PROTECT = Regex("""(?<=\d),(?=\d)""")

    fun parseRawList(rawText: String): List<TargetManager.TargetItem> {
        if (rawText.isBlank()) return emptyList()

        // Protect decimal commas like "1,5 кг" before splitting on list commas
        val protected = DECIMAL_COMMA_PROTECT.replace(rawText, ".")
        val chunks = protected
            .split('\n', ';', ',')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val items = ArrayList<TargetManager.TargetItem>()
        for (chunk in chunks) {
            var line = BULLET_PREFIX_REGEX.replace(chunk, "").trim()
            if (line.length < 2) continue

            var price = 0f
            PRICE_IN_TEXT_REGEX.find(line)?.let { match ->
                price = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: 0f
                line = line.removeRange(match.range).trim()
            }

            var qty = 1f
            QTY_REGEX.find(line)?.let { match ->
                val rawNum = match.groupValues[1].ifBlank { match.groupValues[2] }.replace(',', '.')
                qty = (rawNum.toFloatOrNull() ?: 1f).coerceIn(1f, 99f)
                line = line.removeRange(match.range).trim()
            }

            val cleanName = line
                .trim(' ', '-', '—', ':', '.')
                .replace(Regex("""\s+"""), " ")
            if (cleanName.length < 2) continue

            val dept = inferDepartment(cleanName)
            items.add(
                TargetManager.TargetItem(
                    name = cleanName.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                    },
                    quantity = qty,
                    estimatedPrice = price,
                    department = dept,
                ),
            )
        }
        return items
    }

    fun inferDepartment(name: String): Department {
        val norm = PriceTagParser.normalizeForMatch(name)
        DepartmentClassifier.classifyScene(listOf(name), emptyList())?.let {
            if (it.department != Department.UNKNOWN) return it.department
        }
        return when {
            listOf("молоко", "сметан", "сыр", "творог", "кефир", "йогурт", "масло", "яйц", "ряженк").any { norm.contains(it) } ->
                Department.DAIRY
            listOf("свёкл", "свекл", "капуст", "карто", "морков", "лук", "чеснок", "помидор", "огур", "яблок", "банан", "зелен", "фрукт", "овощ").any { norm.contains(it) } ->
                Department.VEGETABLES
            listOf("говяд", "свинин", "куриц", "филе", "мясо", "фарш", "колбас", "сосиск", "индейк", "рыб").any { norm.contains(it) } ->
                Department.MEAT
            listOf("хлеб", "батон", "булк", "багет", "выпеч", "круассан", "торт", "печен").any { norm.contains(it) } ->
                Department.BAKERY
            listOf("вода", "сок", "кола", "лимонад", "кофе", "чай", "напит").any { norm.contains(it) } ->
                Department.DRINKS
            listOf("круп", "греч", "рис", "макарон", "мук", "сахар", "соль", "спец", "приправ", "томат", "соус", "консерв").any { norm.contains(it) } ->
                Department.GROCERY
            listOf("шампун", "мыло", "порошок", "бумаг", "салфет", "губк", "щетк", "гель", "моющее").any { norm.contains(it) } ->
                Department.HARDWARE
            else -> Department.UNKNOWN
        }
    }
}
