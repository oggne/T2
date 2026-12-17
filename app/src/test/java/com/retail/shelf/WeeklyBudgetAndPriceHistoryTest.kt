package com.retail.shelf

import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.data.vision.ShrinkflationAndBioAnalyzer
import com.retail.shelf.domain.game.WeeklyGroceryPlanner
import com.retail.shelf.domain.manager.TargetManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyBudgetAndPriceHistoryTest {

    @Test
    fun `household scaling multiplies quantities while keeping non-scalable items at base qty`() {
        val basePreset = WeeklyGroceryPlanner.presets.first { it.id == "base_week" }
        val (soloItems, soloBudget) = WeeklyGroceryPlanner.buildWeeklyPlan(
            basePreset,
            WeeklyGroceryPlanner.HouseholdSize.SOLO,
        )
        val (familyItems, familyBudget) = WeeklyGroceryPlanner.buildWeeklyPlan(
            basePreset,
            WeeklyGroceryPlanner.HouseholdSize.FAMILY,
        )

        val soloMilk = soloItems.first { it.name == "Молоко" }
        val familyMilk = familyItems.first { it.name == "Молоко" }
        assertEquals(2f, soloMilk.quantity, 0.01f)
        assertEquals(6f, familyMilk.quantity, 0.01f)

        val soloOil = soloItems.first { it.name.startsWith("Масло") }
        val familyOil = familyItems.first { it.name.startsWith("Масло") }
        assertEquals(1f, soloOil.quantity, 0.01f)
        assertEquals(1f, familyOil.quantity, 0.01f)

        assertTrue("Family budget ($familyBudget) must exceed solo budget ($soloBudget)", familyBudget > soloBudget * 1.8f)
    }

    @Test
    fun `budget forecast predicts checkout total and detects projected overspend`() {
        val pending = listOf(
            TargetManager.TargetItem("Молоко", quantity = 2f, estimatedPrice = 110f),
            TargetManager.TargetItem("Сыр", quantity = 1f, estimatedPrice = 300f),
        )
        val ok = WeeklyGroceryPlanner.computeBudgetForecast(
            targets = pending,
            spentBudget = 1200f,
            totalBudget = 2000f,
            budgetEnabled = true,
        )
        assertEquals(520f, ok.pendingEstimatedRub, 0.01f)
        assertEquals(1720f, ok.projectedTotalRub, 0.01f)
        assertEquals(280f, ok.remainingAfterPlanRub, 0.01f)
        assertFalse(ok.isProjectedOverBudget)

        val over = WeeklyGroceryPlanner.computeBudgetForecast(
            targets = pending,
            spentBudget = 1600f,
            totalBudget = 2000f,
            budgetEnabled = true,
        )
        assertEquals(2120f, over.projectedTotalRub, 0.01f)
        assertEquals(-120f, over.remainingAfterPlanRub, 0.01f)
        assertTrue(over.isProjectedOverBudget)
    }

    @Test
    fun `weekly basket snapshot codec round-trips items and budget`() {
        val original = listOf(
            TargetManager.TargetItem("Творог | 5%", quantity = 3f, estimatedPrice = 145f, department = TargetManager.Department.DAIRY),
            TargetManager.TargetItem("Хлеб", quantity = 2f, estimatedPrice = 65f, department = TargetManager.Department.BAKERY),
        )
        val encoded = WeeklyGroceryPlanner.encodeBasketSnapshot(original, 4100f)
        val decoded = WeeklyGroceryPlanner.decodeBasketSnapshot(encoded)
        assertNotNull(decoded)
        val (items, budget) = decoded!!
        assertEquals(4100f, budget, 0.01f)
        assertEquals(2, items.size)
        assertEquals("Творог   5%", items[0].name)
        assertEquals(3f, items[0].quantity, 0.01f)
        assertEquals(145f, items[0].estimatedPrice, 0.01f)
        assertEquals(TargetManager.Department.DAIRY, items[0].department)
    }

    @Test
    fun `price memory detects cheaper best-ever and more-expensive across stores`() {
        val key = PriceHistoryStore.normalizeItemKey("Молоко 3.2%", null)
        val history = listOf(
            PriceHistoryStore.PriceRecord(
                itemKey = key,
                displayName = "Молоко 3.2%",
                priceRub = 115f,
                storeName = "МАГНИТ",
                timestampMs = 1_000L,
            ),
            PriceHistoryStore.PriceRecord(
                itemKey = key,
                displayName = "Молоко 3.2%",
                priceRub = 109f,
                storeName = "ПЯТЁРОЧКА",
                timestampMs = 2_000L,
            ),
        )

        val bestEver = PriceHistoryStore.evaluatePriceAgainstHistory(key, 94f, "ЛЕНТА", history)
        assertNotNull(bestEver)
        assertEquals(PriceHistoryStore.PriceVerdictKind.BEST_EVER, bestEver!!.kind)
        assertTrue(bestEver.badgeText.contains("15 ₽"))
        assertTrue(bestEver.badgeText.contains("ПЯТЁРОЧКА"))

        val moreExpensive = PriceHistoryStore.evaluatePriceAgainstHistory(key, 129f, "ПЕРЕКРЁСТОК", history)
        assertNotNull(moreExpensive)
        assertEquals(PriceHistoryStore.PriceVerdictKind.MORE_EXPENSIVE, moreExpensive!!.kind)
        assertTrue(moreExpensive.badgeText.contains("ДОРОЖЕ НА 20 ₽"))
    }

    @Test
    fun `price history records and receipts serialize cleanly`() {
        val recs = listOf(
            PriceHistoryStore.PriceRecord("ean:4607001410219", "Молоко Домик", 99f, "ПЯТЁРОЧКА", 1700000L, 106.45f, "₽/л"),
        )
        val decodedRecs = PriceHistoryStore.decodeRecords(PriceHistoryStore.encodeRecords(recs))
        assertEquals(1, decodedRecs.size)
        assertEquals("ean:4607001410219", decodedRecs[0].itemKey)
        assertEquals(99f, decodedRecs[0].priceRub, 0.01f)
        assertEquals(106.45f, decodedRecs[0].unitPricePerBase!!, 0.01f)

        val trips = listOf(
            PriceHistoryStore.TripReceipt(1700001L, "МАГНИТ", 2450f, 3000f, 11, 180f),
        )
        val decodedTrips = PriceHistoryStore.decodeReceipts(PriceHistoryStore.encodeReceipts(trips))
        assertEquals(1, decodedTrips.size)
        assertEquals("МАГНИТ", decodedTrips[0].storeName)
        assertEquals(2450f, decodedTrips[0].spentRub, 0.01f)
        assertEquals(11, decodedTrips[0].itemsCount)
    }

    @Test
    fun `two-product shelf comparison exposes shrinkflation by unit price`() {
        // Item 1 looks cheaper on the shelf (95 ₽) but is 750 ml (~126.7 ₽/l)
        // Item 2 costs more nominally (110 ₽) but is 1000 ml (110 ₽/l) -> Item 2 wins!
        val shrinkMilk = PriceHistoryStore.ComparedProduct(
            name = "Молоко 750 мл",
            priceRub = 95f,
            sizeText = "750 мл",
            unitPricePerBase = 95f / 0.75f,
            baseUnit = ShrinkflationAndBioAnalyzer.BaseUnit.LITER,
            unitPriceFormatted = "127 ₽/л",
        )
        val honestMilk = PriceHistoryStore.ComparedProduct(
            name = "Молоко 1 л",
            priceRub = 110f,
            sizeText = "1 л",
            unitPricePerBase = 110f,
            baseUnit = ShrinkflationAndBioAnalyzer.BaseUnit.LITER,
            unitPriceFormatted = "110 ₽/л",
        )

        val unitResult = PriceHistoryStore.compareTwoProducts(shrinkMilk, honestMilk)
        assertEquals(PriceHistoryStore.ComparisonWinner.SECOND, unitResult.winner)
        assertTrue(unitResult.comparedByUnit)
        assertTrue("Expected honest 1L milk to win (-13%), got ${unitResult.verdictRu}", unitResult.savingsPct in 12..14)

        // Fallback when units missing: raw price wins
        val rawA = PriceHistoryStore.ComparedProduct(name = "Сыр А", priceRub = 180f)
        val rawB = PriceHistoryStore.ComparedProduct(name = "Сыр Б", priceRub = 200f)
        val rawResult = PriceHistoryStore.compareTwoProducts(rawA, rawB)
        assertEquals(PriceHistoryStore.ComparisonWinner.FIRST, rawResult.winner)
        assertFalse(rawResult.comparedByUnit)
        assertEquals(10, rawResult.savingsPct)
    }
}
