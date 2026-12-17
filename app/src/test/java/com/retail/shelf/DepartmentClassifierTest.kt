package com.retail.shelf

import com.retail.shelf.data.vision.DepartmentClassifier
import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DepartmentClassifierTest {

    @Test
    fun `classifyScene detects aisle signage with high confidence`() {
        val veg = DepartmentClassifier.classifyScene(
            ocrTexts = listOf("ОТДЕЛ ОВОЩИ И ФРУКТЫ"),
            objectLabels = emptyList(),
        )
        assertNotNull(veg)
        assertEquals(Department.VEGETABLES, veg?.department)
        assertTrue(veg?.fromSign == true)

        val checkout = DepartmentClassifier.classifyScene(
            ocrTexts = listOf("КАССЫ И ВЫХОД"),
            objectLabels = emptyList(),
        )
        assertEquals(Department.CHECKOUT, checkout?.department)
    }

    @Test
    fun `classifyScene infers hardware from household objects and advises moving to borsch depts`() {
        val hw = DepartmentClassifier.classifyScene(
            ocrTexts = listOf("Порошок Tide", "Шампунь 400мл"),
            objectLabels = listOf("зубная щетка", "ножницы"),
        )
        assertNotNull(hw)
        assertEquals(Department.HARDWARE, hw?.department)

        val guidance = DepartmentClassifier.buildTacticalGuidance(
            currentDept = hw?.department,
            neededDepts = setOf(Department.VEGETABLES, Department.MEAT),
            discoveredDepts = setOf(Department.HARDWARE),
            isExtractionMode = false,
        )
        assertTrue(guidance.contains("ХОЗТОВАРЫ"))
        assertTrue(guidance.contains("ОВОЩИ") || guidance.contains("МЯСО"))
    }
}
