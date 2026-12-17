package com.retail.shelf.data.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineBarcodeCatalogTest {

    @Test
    fun `lookupExact resolves built-in Russian dairy barcode`() {
        val product = OfflineBarcodeCatalog.lookupExact("4607025392415")
        assertNotNull(product)
        assertEquals("Молоко 3.2%", product!!.name)
        assertEquals("Простоквашино", product.brand)
        assertEquals("930 мл", product.quantity)
    }

    @Test
    fun `lookupBrandByPrefix identifies manufacturer from 7-digit GS1 prefix`() {
        val match = OfflineBarcodeCatalog.lookupBrandByPrefix("4607065999999")
        assertNotNull(match)
        assertEquals("Макфа", match!!.brand)
        assertEquals("Бакалея", match.defaultCategory)
    }

    @Test
    fun `lookupCountry decodes common GS1 country prefixes`() {
        assertEquals("Россия", OfflineBarcodeCatalog.lookupCountry("4601234567890"))
        assertEquals("Россия", OfflineBarcodeCatalog.lookupCountry("4699999999999"))
        assertEquals("Беларусь", OfflineBarcodeCatalog.lookupCountry("4810268000012"))
        assertEquals("Германия", OfflineBarcodeCatalog.lookupCountry("4006381333931"))
        assertNull(OfflineBarcodeCatalog.lookupCountry("12"))
    }
}
