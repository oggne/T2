package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Test

class ShoppingListImporterTest {

    @Test
    fun `parseRawList extracts items quantities prices and inferred departments`() {
        val raw = """
            - Молоко 1,5л x2 180₽
            • Хлеб 60р
            3. Говядина 550 руб
            - Шампунь 2шт
        """.trimIndent()

        val items = ShoppingListImporter.parseRawList(raw)
        assertEquals(4, items.size)

        assertEquals(Department.DAIRY, items[0].department)
        assertEquals(2f, items[0].quantity, 0.01f)
        assertEquals(180f, items[0].estimatedPrice, 0.01f)

        assertEquals(Department.BAKERY, items[1].department)
        assertEquals(60f, items[1].estimatedPrice, 0.01f)

        assertEquals(Department.MEAT, items[2].department)
        assertEquals(550f, items[2].estimatedPrice, 0.01f)

        assertEquals(Department.HARDWARE, items[3].department)
        assertEquals(2f, items[3].quantity, 0.01f)
    }

    @Test
    fun `parseRawList handles comma separated list while preserving decimal weights`() {
        val raw = "Сметана, Картофель 1,5 кг, Вода"
        val items = ShoppingListImporter.parseRawList(raw)
        assertEquals(3, items.size)
        assertEquals(Department.DAIRY, items[0].department)
        assertEquals(Department.VEGETABLES, items[1].department)
        assertEquals(Department.DRINKS, items[2].department)
    }
}
