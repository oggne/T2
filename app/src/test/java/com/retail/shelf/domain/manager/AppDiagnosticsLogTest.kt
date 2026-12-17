package com.retail.shelf.domain.manager

import com.retail.shelf.data.vision.OfflineBarcodeCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDiagnosticsLogTest {

    @Test
    fun `formatReport includes metadata crash and events without secrets`() {
        val report = AppDiagnosticsLog.formatReport(
            appVersion = "2.0",
            versionCode = 2,
            androidRelease = "14",
            sdkInt = 34,
            deviceModel = "INMO IMA301",
            displayMode = "GLASSES_SEETHROUGH",
            powerProfile = "ECO_GLASSES",
            offlineOnly = true,
            lastCrash = "java.lang.IllegalStateException: Camera busy\n  at com.retail.shelf.Foo.bar(Foo.kt:12)",
            events = listOf("[12:00:01] APP: Startup complete", "[12:00:05] SCAN: Offline match"),
        )

        assertTrue(report.contains("Версия: 2.0 (2)"))
        assertTrue(report.contains("Android: 14 (API 34)"))
        assertTrue(report.contains("INMO IMA301"))
        assertTrue(report.contains("ECO_GLASSES"))
        assertTrue(report.contains("Последний сбой"))
        assertTrue(report.contains("Camera busy"))
        assertTrue(report.contains("Startup complete"))
        assertFalse(report.contains("AIza"))
        assertFalse(report.contains("sk-"))
    }

    @Test
    fun `offline barcode catalog contains broad Russian staple coverage`() {
        assertTrue(OfflineBarcodeCatalog.catalogSize() >= 95)
        assertTrue(OfflineBarcodeCatalog.prefixCount() >= 40)
    }
}
