package com.retail.shelf.domain.game

import android.content.Context
import android.content.SharedPreferences
import com.retail.shelf.domain.manager.TargetManager
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure-Kotlin weekly grocery planner, household scaler, budget forecast engine,
 * and persistent last-week basket snapshot store.
 */
object WeeklyGroceryPlanner {

    private const val PREFS_NAME = "t2_weekly_planner"
    private const val KEY_LAST_BASKET = "last_weekly_basket"

    private var prefs: SharedPreferences? = null

    enum class HouseholdSize(
        val labelRu: String,
        val qtyMultiplier: Float,
        val budgetScale: Float,
    ) {
        SOLO("1 ЧЕЛ", 1.0f, 1.0f),
        COUPLE("ПАРА", 1.8f, 1.7f),
        FAMILY("СЕМЬЯ 3-4", 3.0f, 2.6f),
    }

    data class WeeklyPresetItem(
        val name: String,
        val baseQuantity: Float,
        val estimatedUnitPrice: Float,
        val department: TargetManager.Department,
        val scalable: Boolean = true,
    )

    data class WeeklyPreset(
        val id: String,
        val titleRu: String,
        val subtitleRu: String,
        val baseBudgetRub: Float,
        val items: List<WeeklyPresetItem>,
    )

    data class BudgetForecast(
        val spentRub: Float,
        val pendingEstimatedRub: Float,
        val projectedTotalRub: Float,
        val budgetLimitRub: Float,
        val remainingAfterPlanRub: Float,
        val isProjectedOverBudget: Boolean,
    )

    val presets: List<WeeklyPreset> = listOf(
        WeeklyPreset(
            id = "base_week",
            titleRu = "Базовая неделя",
            subtitleRu = "Молочка, хлеб, яйца, крупа, мясо, овощи",
            baseBudgetRub = 3200f,
            items = listOf(
                WeeklyPresetItem("Молоко", 2f, 110f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Яйца 10 шт", 1f, 140f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Хлеб", 2f, 65f, TargetManager.Department.BAKERY),
                WeeklyPresetItem("Курица филе", 1f, 380f, TargetManager.Department.MEAT),
                WeeklyPresetItem("Гречка", 1f, 120f, TargetManager.Department.GROCERY),
                WeeklyPresetItem("Сыр", 1f, 260f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Картофель", 2f, 75f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Яблоки", 1f, 150f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Масло подсолнечное", 1f, 160f, TargetManager.Department.GROCERY, scalable = false),
            ),
        ),
        WeeklyPreset(
            id = "family_borscht",
            titleRu = "Семейная + Борщ",
            subtitleRu = "Полный набор на неделю и кастрюлю борща",
            baseBudgetRub = 4200f,
            items = listOf(
                WeeklyPresetItem("Говядина", 1f, 590f, TargetManager.Department.MEAT),
                WeeklyPresetItem("Свёкла", 1f, 70f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Капуста", 1f, 80f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Картофель", 2f, 75f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Морковь", 1f, 65f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Лук", 1f, 55f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Томатная паста", 1f, 130f, TargetManager.Department.GROCERY, scalable = false),
                WeeklyPresetItem("Сметана", 1f, 120f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Молоко", 2f, 110f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Хлеб", 2f, 65f, TargetManager.Department.BAKERY),
                WeeklyPresetItem("Яйца 10 шт", 1f, 140f, TargetManager.Department.DAIRY),
            ),
        ),
        WeeklyPreset(
            id = "fitness_protein",
            titleRu = "ЗОЖ / Белок",
            subtitleRu = "Творог, филе, крупы, зелень и без сахара",
            baseBudgetRub = 4500f,
            items = listOf(
                WeeklyPresetItem("Творог", 3f, 145f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Курица филе", 2f, 380f, TargetManager.Department.MEAT),
                WeeklyPresetItem("Индейка", 1f, 450f, TargetManager.Department.MEAT),
                WeeklyPresetItem("Яйца 10 шт", 2f, 140f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Овсянка", 1f, 110f, TargetManager.Department.GROCERY),
                WeeklyPresetItem("Гречка", 1f, 120f, TargetManager.Department.GROCERY),
                WeeklyPresetItem("Огурцы", 1f, 180f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Помидоры", 1f, 220f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Вода питьевая", 2f, 75f, TargetManager.Department.DRINKS),
            ),
        ),
        WeeklyPreset(
            id = "economy_week",
            titleRu = "Эконом-корзина",
            subtitleRu = "Минимум затрат на базовые продукты",
            baseBudgetRub = 2200f,
            items = listOf(
                WeeklyPresetItem("Макароны", 2f, 75f, TargetManager.Department.GROCERY),
                WeeklyPresetItem("Рис", 1f, 110f, TargetManager.Department.GROCERY),
                WeeklyPresetItem("Курица", 1f, 290f, TargetManager.Department.MEAT),
                WeeklyPresetItem("Картофель", 2f, 65f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Лук", 1f, 50f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Морковь", 1f, 60f, TargetManager.Department.VEGETABLES),
                WeeklyPresetItem("Хлеб", 2f, 55f, TargetManager.Department.BAKERY),
                WeeklyPresetItem("Молоко", 1f, 95f, TargetManager.Department.DAIRY),
                WeeklyPresetItem("Яйца 10 шт", 1f, 125f, TargetManager.Department.DAIRY),
            ),
        ),
    )

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun buildWeeklyPlan(
        preset: WeeklyPreset,
        household: HouseholdSize,
    ): Pair<List<TargetManager.TargetItem>, Float> {
        val items = preset.items.map { item ->
            val scaledQty = if (item.scalable) {
                (item.baseQuantity * household.qtyMultiplier).roundToInt().coerceAtLeast(1).toFloat()
            } else {
                item.baseQuantity
            }
            TargetManager.TargetItem(
                name = item.name,
                quantity = scaledQty,
                estimatedPrice = item.estimatedUnitPrice,
                department = item.department,
            )
        }
        val estimatedTotal = items.sumOf { (it.estimatedPrice * it.quantity).toDouble() }.toFloat()
        val scaledBudget = preset.baseBudgetRub * household.budgetScale
        val rawBudget = maxOf(scaledBudget, estimatedTotal * 1.1f)
        val roundedBudget = (ceil(rawBudget / 100f) * 100f).coerceAtLeast(500f)
        return items to roundedBudget
    }

    fun computeBudgetForecast(
        targets: List<TargetManager.TargetItem>,
        spentBudget: Float,
        totalBudget: Float,
        budgetEnabled: Boolean,
    ): BudgetForecast {
        val pending = targets.sumOf { (it.estimatedPrice * it.quantity).toDouble() }.toFloat()
            .coerceAtLeast(0f)
        val spent = spentBudget.coerceAtLeast(0f)
        val projected = spent + pending
        val remaining = totalBudget - projected
        val isOver = budgetEnabled && totalBudget > 0f && projected > totalBudget
        return BudgetForecast(
            spentRub = spent,
            pendingEstimatedRub = pending,
            projectedTotalRub = projected,
            budgetLimitRub = totalBudget,
            remainingAfterPlanRub = remaining,
            isProjectedOverBudget = isOver,
        )
    }

    fun encodeBasketSnapshot(
        items: List<TargetManager.TargetItem>,
        budgetRub: Float,
    ): String {
        val header = "B1|${budgetRub.roundToInt()}"
        val lines = items.mapNotNull { item ->
            val cleanName = item.name.replace("|", " ").replace("\n", " ").trim()
            if (cleanName.isBlank()) return@mapNotNull null
            val qty = item.quantity.coerceAtLeast(1f).roundToInt()
            val price = item.estimatedPrice.coerceAtLeast(0f).roundToInt()
            "$cleanName|$qty|$price|${item.department.name}"
        }
        return (listOf(header) + lines).joinToString("\n")
    }

    fun decodeBasketSnapshot(raw: String?): Pair<List<TargetManager.TargetItem>, Float>? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val headerParts = lines.first().split("|")
        if (headerParts.size < 2 || headerParts[0] != "B1") return null
        val budget = headerParts[1].toFloatOrNull()?.coerceAtLeast(0f) ?: 3000f
        val items = lines.drop(1).mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 4) return@mapNotNull null
            val name = p[0].trim()
            if (name.isBlank()) return@mapNotNull null
            val qty = p[1].toFloatOrNull()?.coerceAtLeast(1f) ?: 1f
            val price = p[2].toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
            val dept = runCatching { TargetManager.Department.valueOf(p[3].trim()) }
                .getOrDefault(TargetManager.Department.UNKNOWN)
            TargetManager.TargetItem(
                name = name,
                quantity = qty,
                estimatedPrice = price,
                department = dept,
            )
        }
        if (items.isEmpty()) return null
        return items to budget
    }

    fun saveLastWeeklyBasket(
        items: List<TargetManager.TargetItem>,
        budgetRub: Float,
    ) {
        if (items.isEmpty()) return
        prefs?.edit()?.putString(KEY_LAST_BASKET, encodeBasketSnapshot(items, budgetRub))?.apply()
    }

    fun loadLastWeeklyBasket(): Pair<List<TargetManager.TargetItem>, Float>? {
        val raw = prefs?.getString(KEY_LAST_BASKET, null)
        return decodeBasketSnapshot(raw)
    }

    fun hasLastWeeklyBasket(): Boolean = loadLastWeeklyBasket() != null

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
