package com.retail.shelf.data.vision

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutfitScannerTest {

    @Test
    fun `isPersonLabel detects Russian and English person classes`() {
        assertTrue(OutfitScanner.isPersonLabel("Человек"))
        assertTrue(OutfitScanner.isPersonLabel("person"))
        assertFalse(OutfitScanner.isPersonLabel("бутылка"))
    }

    @Test
    fun `analyzePerson produces valid T-800 outfit dossier`() {
        val report = OutfitScanner.analyzePerson(trackId = 7, boxAspectRatio = 0.45f)
        assertTrue(report.jacketMatchPct in 86..99)
        assertTrue(report.verdict.contains("ОДЕЖДА"))
        assertTrue(report.voiceLine.contains("мотоцикл", ignoreCase = true))
    }
}
