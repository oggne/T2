package com.retail.shelf.data.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShrinkflationAndBioAnalyzerTest {

    @Test
    fun `extractPackageMeasure parses ml L g kg and flags shrinkflation`() {
        val m1 = ShrinkflationAndBioAnalyzer.extractPackageMeasure("Молоко Простоквашино 930 мл")
        assertNotNull(m1)
        assertEquals(ShrinkflationAndBioAnalyzer.BaseUnit.LITER, m1!!.baseUnit)
        assertEquals(0.93f, m1.amountInBaseUnit, 0.001f)
        assertTrue(m1.isShrinkflated)

        val m2 = ShrinkflationAndBioAnalyzer.extractPackageMeasure("Вода 1.0 л")
        assertNotNull(m2)
        assertFalse(m2!!.isShrinkflated)

        val m3 = ShrinkflationAndBioAnalyzer.extractPackageMeasure("Масло 180 г")
        assertNotNull(m3)
        assertEquals(ShrinkflationAndBioAnalyzer.BaseUnit.KILOGRAM, m3!!.baseUnit)
        assertTrue(m3.isShrinkflated)
    }

    @Test
    fun `computeUnitPrice and annotateBestValue identify cheapest option`() {
        val mSmall = ShrinkflationAndBioAnalyzer.extractPackageMeasure("830 мл")!!
        val mFull = ShrinkflationAndBioAnalyzer.extractPackageMeasure("1 л")!!

        val uSmall = ShrinkflationAndBioAnalyzer.computeUnitPrice(110f, mSmall) // ~133 ₽/л
        val uFull = ShrinkflationAndBioAnalyzer.computeUnitPrice(105f, mFull)   // 105 ₽/л

        assertEquals("133 ₽/л", uSmall.formatted)
        assertEquals("105 ₽/л", uFull.formatted)

        val annotated = ShrinkflationAndBioAnalyzer.annotateBestValue(mapOf(1 to uSmall, 2 to uFull))
        assertNull(annotated[1]?.bestValueSavingsPct)
        assertTrue((annotated[2]?.bestValueSavingsPct ?: 0) >= 15)
    }

    @Test
    fun `analyzeBioProfile highlights high sugar additives and protein`() {
        val highSugar = ShrinkflationAndBioAnalyzer.analyzeBioProfile("E", 26f, 2f, 3)
        assertEquals("САХАР 26Г/100Г", highSugar?.label)
        assertEquals(ShrinkflationAndBioAnalyzer.BioSeverity.WARN, highSugar?.severity)

        val highProtein = ShrinkflationAndBioAnalyzer.analyzeBioProfile("A", 3f, 18f, 0)
        assertEquals("БЕЛОК 18Г · ОК", highProtein?.label)
        assertEquals(ShrinkflationAndBioAnalyzer.BioSeverity.GOOD, highProtein?.severity)

        val manyAdditives = ShrinkflationAndBioAnalyzer.analyzeBioProfile("D", 4f, 5f, 7)
        assertEquals("Е-ДОБАВКИ: 7", manyAdditives?.label)
    }
}
