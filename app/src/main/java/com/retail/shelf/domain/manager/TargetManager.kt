package com.retail.shelf.domain.manager

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object TargetManager {
    private const val PREFS_NAME = "t2_shopping"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_TARGETS = "targets"
    private const val KEY_COMPLETED = "completed"
    private const val KEY_TOTAL_BUDGET = "total_budget"
    private const val KEY_SPENT_BUDGET = "spent_budget"

    private var prefs: SharedPreferences? = null

    enum class TargetStatus { PENDING, ACQUIRED, SKIPPED }

    enum class Department(val titleRu: String) {
        ENTRY("ВХОД"),
        MEAT("МЯСО"),
        DAIRY("МОЛОЧНОЕ"),
        GROCERY("БАКАЛЕЯ"),
        HARDWARE("ХОЗТОВАРЫ"),
        CHECKOUT("КАССА"),
        VEGETABLES("ОВОЩИ/ФРУКТЫ"),
        BAKERY("ВЫПЕЧКА"),
        DRINKS("НАПИТКИ"),
        CLOTHING("ОДЕЖДА"),
        UNKNOWN("ПРОЧЕЕ"),
    }

    data class TargetItem(
        val name: String,
        val quantity: Float = 1f,
        val estimatedPrice: Float = 0f,
        var status: TargetStatus = TargetStatus.PENDING,
        val department: Department = Department.UNKNOWN,
        var searchKeywords: List<String> = emptyList(),
        val id: String = UUID.randomUUID().toString(),
        val barcode: String? = null,
    )

    data class AcquireResult(
        val acquired: Boolean,
        val budgetExceeded: Boolean,
        val spentTotal: Float,
    )

    val targets = mutableStateListOf<TargetItem>()
    val completedTargets = mutableStateListOf<TargetItem>()

    var totalBudget by mutableStateOf(3000f)
    var spentBudget by mutableStateOf(0f)

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        if (!sp.contains(KEY_INITIALIZED)) {
            targets.clear()
            completedTargets.clear()
            totalBudget = 3000f
            spentBudget = 0f
            seedDefaults()
            sp.edit().putBoolean(KEY_INITIALIZED, true).apply()
            persist()
            return
        }

        totalBudget = sp.getFloat(KEY_TOTAL_BUDGET, 3000f)
        spentBudget = sp.getFloat(KEY_SPENT_BUDGET, 0f)
        targets.clear()
        targets.addAll(decodeList(sp.getString(KEY_TARGETS, null)))
        completedTargets.clear()
        completedTargets.addAll(decodeList(sp.getString(KEY_COMPLETED, null)))
    }

    private fun seedDefaults() {
        targets.add(TargetItem("Молоко", 1f, 120f, department = Department.DAIRY))
        targets.add(TargetItem("Хлеб", 1f, 60f, department = Department.BAKERY))
        targets.add(TargetItem("Яблоки", 1f, 150f, department = Department.VEGETABLES))
    }

    fun acquireTarget(item: TargetItem, actualPrice: Float? = null): AcquireResult {
        val priceToAdd = actualPrice ?: (item.estimatedPrice * item.quantity)
        val newSpent = spentBudget + priceToAdd
        val exceeded = SettingsManager.isBudgetEnabled && totalBudget > 0f && newSpent > totalBudget

        val index = targets.indexOfFirst { it.id == item.id || it.name.equals(item.name, ignoreCase = true) }
        if (index != -1) {
            targets.removeAt(index)
        }
        val acquiredItem = item.copy(
            estimatedPrice = actualPrice ?: item.estimatedPrice,
            status = TargetStatus.ACQUIRED,
        )
        completedTargets.add(0, acquiredItem)
        spentBudget = newSpent
        persist()
        return AcquireResult(acquired = true, budgetExceeded = exceeded, spentTotal = newSpent)
    }

    fun restoreTarget(item: TargetItem) {
        completedTargets.removeAll { it.id == item.id }
        val delta = item.estimatedPrice * item.quantity
        spentBudget = (spentBudget - delta).coerceAtLeast(0f)
        targets.add(item.copy(status = TargetStatus.PENDING))
        persist()
    }

    fun addTarget(item: TargetItem) {
        val existingIndex = targets.indexOfFirst { it.name.equals(item.name, ignoreCase = true) }
        if (existingIndex != -1) {
            val existing = targets[existingIndex]
            targets[existingIndex] = existing.copy(
                quantity = existing.quantity + item.quantity,
                estimatedPrice = if (item.estimatedPrice > 0f) item.estimatedPrice else existing.estimatedPrice,
                barcode = item.barcode ?: existing.barcode,
            )
        } else {
            targets.add(item)
        }
        persist()
    }

    fun addTarget(name: String, price: Float = 0f, department: Department = Department.UNKNOWN) {
        addTarget(TargetItem(name = name, quantity = 1f, estimatedPrice = price, department = department))
    }

    fun removeTarget(item: TargetItem) {
        targets.removeAll { it.id == item.id || (it.name == item.name && it.estimatedPrice == item.estimatedPrice) }
        persist()
    }

    fun updateTargetPrice(item: TargetItem, newPrice: Float) {
        val idx = targets.indexOfFirst { it.id == item.id }
        if (idx != -1) {
            targets[idx] = targets[idx].copy(estimatedPrice = newPrice.coerceAtLeast(0f))
            persist()
        }
    }

    fun updateBudget(newBudget: Float) {
        totalBudget = newBudget.coerceAtLeast(0f)
        persist()
    }

    fun clearCompleted() {
        completedTargets.clear()
        spentBudget = 0f
        persist()
    }

    fun loadInitialTargets(isHumorEnabled: Boolean) {
        if (prefs == null && targets.isEmpty() && !isHumorEnabled) {
            seedDefaults()
        }
    }

    fun clearTerminatorTargets() {
        targets.clear()
        spentBudget = 0f
        persist()
    }

    fun persist() {
        val sp = prefs ?: return
        sp.edit().apply {
            putBoolean(KEY_INITIALIZED, true)
            putFloat(KEY_TOTAL_BUDGET, totalBudget)
            putFloat(KEY_SPENT_BUDGET, spentBudget)
            putString(KEY_TARGETS, encodeList(targets))
            putString(KEY_COMPLETED, encodeList(completedTargets))
            apply()
        }
    }

    private fun encodeList(list: List<TargetItem>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("quantity", item.quantity.toDouble())
                put("estimatedPrice", item.estimatedPrice.toDouble())
                put("status", item.status.name)
                put("department", item.department.name)
                put("barcode", item.barcode ?: JSONObject.NULL)
                put("keywords", JSONArray(item.searchKeywords))
            })
        }
        return arr.toString()
    }

    private fun decodeList(raw: String?): List<TargetItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val kwArr = obj.optJSONArray("keywords")
                    val keywords = buildList {
                        if (kwArr != null) {
                            for (j in 0 until kwArr.length()) {
                                add(kwArr.optString(j))
                            }
                        }
                    }
                    add(
                        TargetItem(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            name = obj.getString("name"),
                            quantity = obj.optDouble("quantity", 1.0).toFloat(),
                            estimatedPrice = obj.optDouble("estimatedPrice", 0.0).toFloat(),
                            status = runCatching {
                                TargetStatus.valueOf(obj.optString("status", TargetStatus.PENDING.name))
                            }.getOrDefault(TargetStatus.PENDING),
                            department = runCatching {
                                Department.valueOf(obj.optString("department", Department.UNKNOWN.name))
                            }.getOrDefault(Department.UNKNOWN),
                            searchKeywords = keywords,
                            barcode = obj.optString("barcode", "").takeIf { it.isNotBlank() && it != "null" },
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }
}
