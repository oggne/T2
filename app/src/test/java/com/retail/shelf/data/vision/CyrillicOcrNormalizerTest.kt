package com.retail.shelf.data.vision

import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CyrillicOcrNormalizerTest {

    @Test
    fun `normalizeUnitsAndCurrency converts Latin OCR unit misreads`() {
        assertEquals("930 мл", CyrillicOcrNormalizer.normalizeUnitsAndCurrency("930 MJI"))
        assertEquals("450 г", CyrillicOcrNormalizer.normalizeUnitsAndCurrency("450 r"))
        assertEquals("1.5 кг", CyrillicOcrNormalizer.normalizeUnitsAndCurrency("1.5 kr"))
        assertEquals("129 р", CyrillicOcrNormalizer.normalizeUnitsAndCurrency("129 P"))

        val measure = ShrinkflationAndBioAnalyzer.extractPackageMeasure("MOJIOKO 930 MJI")
        assertNotNull(measure)
        assertEquals(0.93f, measure!!.amountInBaseUnit, 0.001f)
        assertTrue(measure.isShrinkflated)
    }

    @Test
    fun `expandCandidates enables PriceTagParser and DepartmentClassifier on Latin OCR Russian text`() {
        val dairyTarget = TargetManager.TargetItem("Молоко", 1f, 100f, department = Department.DAIRY)
        val cabbageTarget = TargetManager.TargetItem("Капуста", 1f, 90f, department = Department.VEGETABLES)

        assertEquals(
            dairyTarget,
            PriceTagParser.matchTarget(listOf("MOJIOKO 3.2%"), listOf(dairyTarget, cabbageTarget)),
        )
        assertEquals(
            cabbageTarget,
            PriceTagParser.matchTarget(listOf("KANYCTA"), listOf(dairyTarget, cabbageTarget)),
        )
        assertEquals(
            129f,
            PriceTagParser.extractPrice("MOJIOKO 930 MJI 129 P") ?: 0f,
            0.01f,
        )

        val checkoutReading = DepartmentClassifier.classifyScene(listOf("KACCA", "BbIXOD"), emptyList())
        assertEquals(Department.CHECKOUT, checkoutReading?.department)

        val vegReading = DepartmentClassifier.classifyScene(listOf("OBOLLI И ФРУКТЫ"), emptyList())
        assertEquals(Department.VEGETABLES, vegReading?.department)
    }

    @Test
    fun `isReadableDisplayLabel filters garbled Latin OCR while keeping clean labels`() {
        assertTrue(CyrillicOcrNormalizer.isReadableDisplayLabel("Молоко 3.2%"))
        assertTrue(CyrillicOcrNormalizer.isReadableDisplayLabel("Nescafe Gold"))
        assertTrue(CyrillicOcrNormalizer.isReadableDisplayLabel("Fairy"))
        assertTrue(CyrillicOcrNormalizer.isReadableDisplayLabel("Barilla"))

        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("MOJIOKO"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("XJI6"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("B3bIK"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("IIPOCT"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("r90m"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("cH3"))
        assertFalse(CyrillicOcrNormalizer.isReadableDisplayLabel("III"))
    }
}
