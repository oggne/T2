package com.retail.shelf

import com.retail.shelf.data.vision.PriceTagParser
import com.retail.shelf.domain.manager.TargetManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PriceTagParserTest {

    @Test
    fun `extractPrice parses ruble formats and ignores volume or weight`() {
        assertEquals(129f, PriceTagParser.extractPrice("Молоко 950 мл 129 ₽"))
        assertEquals(89.90f, PriceTagParser.extractPrice("Цена 89,90 руб"))
        assertEquals(149f, PriceTagParser.extractPrice("Акция 149 р."))
        assertEquals(1290f, PriceTagParser.extractPrice("1 290 ₽"))
        assertNull(PriceTagParser.extractPrice("500 мл 3.2% жирность"))
        assertNull(PriceTagParser.extractPrice("4607025392412"))
    }

    @Test
    fun `extractPrice rejects expiry dates and random decimals without currency`() {
        assertNull(PriceTagParser.extractPrice("14.12"))
        assertNull(PriceTagParser.extractPrice("25.01"))
        assertNull(PriceTagParser.extractPrice("17.12.26"))
        assertNull(PriceTagParser.extractPrice("Годен до 14.12.2026"))
        assertNull(PriceTagParser.extractPrice("Дата: 05.2026"))
        assertNull(PriceTagParser.extractPrice("14.37"))

        assertEquals(109.90f, PriceTagParser.extractPrice("109.90"))
        assertEquals(89.99f, PriceTagParser.extractPrice("89,99"))
        assertEquals(75.50f, PriceTagParser.extractPrice("75.50"))
        assertNull(PriceTagParser.extractPrice("109.90", requireExplicitCurrency = true))
        assertEquals(109.90f, PriceTagParser.extractPrice("109.90 ₽", requireExplicitCurrency = true))
    }

    @Test
    fun `matchTarget matches exact, ocr, and russian synonyms`() {
        val targets = listOf(
            TargetManager.TargetItem(name = "Молоко", estimatedPrice = 120f),
            TargetManager.TargetItem(name = "Хлеб", estimatedPrice = 60f),
            TargetManager.TargetItem(name = "Яблоки", estimatedPrice = 150f),
        )

        val byBrand = PriceTagParser.matchTarget(listOf("бутылка", "Простоквашино 3.2%"), targets)
        assertNotNull(byBrand)
        assertEquals("Молоко", byBrand?.name)

        val byBread = PriceTagParser.matchTarget(listOf("Батон нарезной 400г"), targets)
        assertNotNull(byBread)
        assertEquals("Хлеб", byBread?.name)

        val byCoco = PriceTagParser.matchTarget(listOf("яблоко"), targets)
        assertNotNull(byCoco)
        assertEquals("Яблоки", byCoco?.name)

        val unrelated = PriceTagParser.matchTarget(listOf("стиральный порошок"), targets)
        assertNull(unrelated)
    }

    @Test
    fun `matchTarget prefers explicit barcode match`() {
        val targets = listOf(
            TargetManager.TargetItem(name = "Кофе", barcode = "4601234567890"),
            TargetManager.TargetItem(name = "Чай"),
        )
        val matched = PriceTagParser.matchTarget(listOf("неизвестно"), targets, barcode = "4601234567890")
        assertEquals("Кофе", matched?.name)
    }
}
