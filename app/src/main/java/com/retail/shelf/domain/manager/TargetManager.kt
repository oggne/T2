package com.retail.shelf.domain.manager

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

object TargetManager {
    enum class TargetStatus { PENDING, ACQUIRED, SKIPPED }

    enum class Department { 
        ENTRY, 
        MEAT, 
        DAIRY, 
        GROCERY, 
        HARDWARE, 
        CHECKOUT, 
        VEGETABLES, 
        BAKERY,
        DRINKS,
        CLOTHING,
        UNKNOWN 
    }

    data class TargetItem(
        val name: String,
        val quantity: Float = 1f,
        val estimatedPrice: Float = 0f,
        var status: TargetStatus = TargetStatus.PENDING,
        val department: Department = Department.UNKNOWN,
        var searchKeywords: List<String> = emptyList()
    )

    val targets = mutableStateListOf<TargetItem>()
    val completedTargets = mutableStateListOf<TargetItem>()
    
    var totalBudget by mutableStateOf(100000f)
    var spentBudget by mutableStateOf(0f)

    fun acquireTarget(item: TargetItem): Boolean {
        if (spentBudget + item.estimatedPrice > totalBudget) return false
        targets.remove(item)
        completedTargets.add(item.copy(status = TargetStatus.ACQUIRED))
        spentBudget += item.estimatedPrice
        return true
    }

    fun addTarget(item: TargetItem) {
        val existingIndex = targets.indexOfFirst { it.name.equals(item.name, ignoreCase = true) }
        if (existingIndex != -1) {
            val existing = targets[existingIndex]
            targets[existingIndex] = existing.copy(quantity = existing.quantity + item.quantity)
        } else {
            targets.add(item)
        }
    }

    fun addTarget(name: String) {
        addTarget(TargetItem(name, 1f, 1000f)) 
    }
    
    fun removeTarget(item: TargetItem) {
        targets.remove(item)
    }

    fun loadInitialTargets(isHumorEnabled: Boolean) {
        if (targets.isEmpty() && isHumorEnabled) {
             // Terminator Easter Eggs if needed, but keeping it clean for T2 default
        } else if (targets.isEmpty()) {
            // Default Demo List
            addTarget(TargetItem("Молоко", 1f, 120f, department = Department.DAIRY))
            addTarget(TargetItem("Хлеб", 1f, 60f, department = Department.BAKERY))
        }
    }

    fun clearTerminatorTargets() {
        if (targets.isNotEmpty()) {
             targets.clear()
             spentBudget = 0f
        }
    }
}
