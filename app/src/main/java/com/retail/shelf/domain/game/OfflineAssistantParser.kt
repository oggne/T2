package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.TargetManager.Department

/**
 * Pure-Kotlin offline Russian shopping assistant command parser.
 * Allows building/updating the shopping list via chat or voice even when
 * all cloud AI APIs are blocked, offline, or have zero balance.
 */
object OfflineAssistantParser {

    data class OfflineReply(
        val addedItems: List<TargetManager.TargetItem>,
        val replyText: String,
    )

    private val LEADING_PHRASES = listOf(
        "мне нужно купить",
        "мне нужно",
        "хочу купить",
        "добавь в список покупок",
        "добавь в список",
        "добавить в список",
        "запиши в список",
        "добавь пожалуйста",
        "добавь",
        "добавить",
        "запиши",
        "купить",
        "купи",
        "нужно",
        "надо",
        "хочу",
        "в список",
        "пожалуйста",
        "список:",
        "список",
    )

    private val CONJUNCTION_AND = Regex("""\s+и\s+""", RegexOption.IGNORE_CASE)

    fun parseCommand(rawInput: String): OfflineReply {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return OfflineReply(
                addedItems = emptyList(),
                replyText = "Офлайн-ассистент: назовите или введите товары через запятую (например: «Молоко x2, хлеб 60р»).",
            )
        }

        val lower = trimmed.lowercase()
        if (lower.contains("борщ")) {
            val borscht = listOf(
                TargetManager.TargetItem(name = "Свёкла", quantity = 2f, department = Department.VEGETABLES),
                TargetManager.TargetItem(name = "Капуста", quantity = 1f, department = Department.VEGETABLES),
                TargetManager.TargetItem(name = "Картофель", quantity = 1f, department = Department.VEGETABLES),
                TargetManager.TargetItem(name = "Морковь", quantity = 2f, department = Department.VEGETABLES),
                TargetManager.TargetItem(name = "Лук репчатый", quantity = 2f, department = Department.VEGETABLES),
                TargetManager.TargetItem(name = "Говядина", quantity = 1f, department = Department.MEAT),
                TargetManager.TargetItem(name = "Сметана", quantity = 1f, department = Department.DAIRY),
                TargetManager.TargetItem(name = "Томатная паста", quantity = 1f, department = Department.GROCERY),
            )
            return OfflineReply(
                addedItems = borscht,
                replyText = formatAddedReply(borscht),
            )
        }

        val stripped = stripConversationalFillers(trimmed)
        if (stripped.isBlank()) {
            return OfflineReply(
                addedItems = emptyList(),
                replyText = "Офлайн-ассистент: перечислите товары через запятую (например: «Молоко 2, хлеб 60р») или укажите рабочий AI-ключ / шлюз в Настройках.",
            )
        }

        val withSplitAnd = CONJUNCTION_AND.replace(stripped, ", ")
        val parsed = ShoppingListImporter.parseRawList(withSplitAnd)
        if (parsed.isEmpty()) {
            return OfflineReply(
                addedItems = emptyList(),
                replyText = "Офлайн-ассистент: перечислите товары через запятую (например: «Молоко 2, хлеб 60р») или укажите рабочий AI-ключ / шлюз в Настройках.",
            )
        }

        return OfflineReply(
            addedItems = parsed,
            replyText = formatAddedReply(parsed),
        )
    }

    private fun stripConversationalFillers(input: String): String {
        var current = input.trim().trim(':', '—', '-')
        var changed = true
        while (changed) {
            changed = false
            val lower = current.lowercase()
            for (phrase in LEADING_PHRASES) {
                if (lower == phrase) {
                    return ""
                }
                if (lower.startsWith(phrase) &&
                    (current.length == phrase.length || !current[phrase.length].isLetterOrDigit())
                ) {
                    current = current.substring(phrase.length).trimStart(' ', ',', ':', '-', '—', '.')
                    changed = true
                    break
                }
            }
        }
        return current.trim()
    }

    private fun formatAddedReply(items: List<TargetManager.TargetItem>): String {
        val summary = items.joinToString(", ") { item ->
            val qtyStr = if (item.quantity > 1f) " x${item.quantity.toInt()}" else ""
            val priceStr = if (item.estimatedPrice > 0f) " (${item.estimatedPrice.toInt()}₽)" else ""
            "${item.name}$qtyStr$priceStr"
        }
        return "Офлайн-ассистент: добавлено (${items.size}): $summary"
    }
}
