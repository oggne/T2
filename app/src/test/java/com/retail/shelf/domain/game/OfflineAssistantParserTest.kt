package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.TargetManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAssistantParserTest {

    @Test
    fun `parseCommand extracts items with quantity and price from conversational Russian`() {
        val reply = OfflineAssistantParser.parseCommand("Добавь в список молоко x2, хлеб 60р и сметана")

        assertEquals(3, reply.addedItems.size)
        assertEquals("Молоко", reply.addedItems[0].name)
        assertEquals(2f, reply.addedItems[0].quantity, 0.01f)
        assertEquals(TargetManager.Department.DAIRY, reply.addedItems[0].department)

        assertEquals("Хлеб", reply.addedItems[1].name)
        assertEquals(60f, reply.addedItems[1].estimatedPrice, 0.01f)
        assertEquals(TargetManager.Department.BAKERY, reply.addedItems[1].department)

        assertEquals("Сметана", reply.addedItems[2].name)
        assertEquals(TargetManager.Department.DAIRY, reply.addedItems[2].department)
        assertTrue(reply.replyText.startsWith("Офлайн-ассистент: добавлено (3):"))
    }

    @Test
    fun `parseCommand expands borscht preset offline`() {
        val reply = OfflineAssistantParser.parseCommand("Собери набор на борщ")

        assertEquals(8, reply.addedItems.size)
        assertTrue(reply.addedItems.any { it.name == "Свёкла" && it.department == TargetManager.Department.VEGETABLES })
        assertTrue(reply.addedItems.any { it.name == "Говядина" && it.department == TargetManager.Department.MEAT })
    }

    @Test
    fun `parseCommand handles blank or filler-only input with hint`() {
        val blankReply = OfflineAssistantParser.parseCommand("   ")
        assertTrue(blankReply.addedItems.isEmpty())
        assertTrue(blankReply.replyText.contains("Офлайн-ассистент"))

        val fillerOnly = OfflineAssistantParser.parseCommand("Добавь пожалуйста в список")
        assertTrue(fillerOnly.addedItems.isEmpty())
        assertTrue(fillerOnly.replyText.contains("Настройках"))
    }
}
