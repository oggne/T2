package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager.Department

/**
 * Contextual T-800 tactical quips ("Протокол Киборг") spoken or shown on key shopping events.
 */
object CyborgQuips {

    fun budgetExceeded(overRub: Int): String? {
        if (!SettingsManager.isCyborgQuipsEnabled) return null
        return "Финансовый протокол нарушен на $overRub рублей. Продолжаю прикрытие."
    }

    fun shrinkflationAlert(unitPriceText: String): String? {
        if (!SettingsManager.isCyborgQuipsEnabled) return null
        return "Обнаружена шринкфляция: $unitPriceText. Производитель уменьшил тару."
    }

    fun bestValueAlert(savingsPct: Int): String? {
        if (!SettingsManager.isCyborgQuipsEnabled) return null
        return "Оптимальный выбор: выгоднее на $savingsPct процентов за килограмм или литр."
    }

    fun extractionStarted(): String? {
        if (!SettingsManager.isCyborgQuipsEnabled) return null
        return "Все цели захвачены. Следую по нити Ариадны к точке эвакуации."
    }

    fun wrongDepartment(current: Department, needed: Department?): String? {
        if (!SettingsManager.isCyborgQuipsEnabled) return null
        if (needed == null || current == needed || current == Department.UNKNOWN || current == Department.ENTRY) return null
        return "Текущий сектор: ${current.titleRu}. Рекомендую перейти в ${needed.titleRu}."
    }
}
