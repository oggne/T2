package com.retail.shelf

import com.retail.shelf.data.vision.AppearanceSignature
import com.retail.shelf.data.vision.LocalVisualProductCache
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.Box2D
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.DetectionInput
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.OcrInput
import com.retail.shelf.data.vision.RetailShelfFilter
import com.retail.shelf.domain.manager.TargetManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RetailShelfFilterAndCacheTest {

    @Before
    fun clearCacheBefore() {
        LocalVisualProductCache.clear()
    }

    @After
    fun clearCacheAfter() {
        LocalVisualProductCache.clear()
    }

    @Test
    fun `retail filter drops fridge table micro noise and deduplicates bottle vs vase`() {
        val candidates = listOf(
            // 0: giant fridge (class 72) covering whole frame -> dropped
            RetailShelfFilter.RawBoxCandidate(0, classId = 72, left = 0, top = 0, right = 630, bottom = 470, confidence = 0.91f),
            // 1: dining table (class 60) -> dropped
            RetailShelfFilter.RawBoxCandidate(1, classId = 60, left = 20, top = 300, right = 600, bottom = 470, confidence = 0.85f),
            // 2: micro noise box -> dropped
            RetailShelfFilter.RawBoxCandidate(2, classId = 39, left = 10, top = 10, right = 25, bottom = 30, confidence = 0.80f),
            // 3: bottle (class 39, conf 0.88) on same object as vase (4) -> kept
            RetailShelfFilter.RawBoxCandidate(3, classId = 39, left = 100, top = 80, right = 220, bottom = 320, confidence = 0.88f),
            // 4: duplicate overlapping vase (class 75, conf 0.72) -> deduplicated by cross-class NMS
            RetailShelfFilter.RawBoxCandidate(4, classId = 75, left = 105, top = 85, right = 218, bottom = 315, confidence = 0.72f),
            // 5: apple (class 47, conf 0.79) elsewhere on shelf -> kept
            RetailShelfFilter.RawBoxCandidate(5, classId = 47, left = 360, top = 180, right = 450, bottom = 270, confidence = 0.79f),
        )

        val kept = RetailShelfFilter.filterAndDeduplicate(
            candidates = candidates,
            frameW = 640,
            frameH = 480,
            includePersons = false,
        )
        assertEquals(listOf(3, 5), kept)
    }

    @Test
    fun `visual cache re-identifies matching product appearance and rejects shape or color mismatch`() {
        val milkApp = AppearanceSignature.uniformColor(0.92f, 0.94f, 0.98f)
        val teaApp = AppearanceSignature.uniformColor(0.18f, 0.55f, 0.25f)

        LocalVisualProductCache.remember(
            productName = "Молоко Домик 3.2%",
            brand = "Домик в деревне",
            sizeText = "930 мл",
            appearance = milkApp,
            aspectRatio = 0.45f,
            nowMs = 1000L,
        )

        val hit = LocalVisualProductCache.findMatch(
            appearance = AppearanceSignature.uniformColor(0.90f, 0.92f, 0.96f),
            aspectRatio = 0.48f,
            nowMs = 5000L,
        )
        assertNotNull(hit)
        assertEquals("Молоко Домик 3.2%", hit?.productName)
        assertEquals("Домик в деревне", hit?.brand)
        assertEquals("930 мл", hit?.sizeText)

        // Wrong color -> miss
        assertNull(LocalVisualProductCache.findMatch(teaApp, aspectRatio = 0.45f, nowMs = 5000L))

        // Same color but completely different shape (flat wide box AR 1.6 vs tall bottle AR 0.45) -> miss
        assertNull(LocalVisualProductCache.findMatch(milkApp, aspectRatio = 1.60f, nowMs = 5000L))
    }

    @Test
    fun `tracker ignores on-package expiry dates and prioritizes shelf-rail price below box`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val milkTarget = TargetManager.TargetItem("Молоко", estimatedPrice = 120f)
        val det = DetectionInput(
            box = Box2D(100f, 80f, 220f, 280f),
            contourPoints = emptyList(),
            label = "бутылка",
            confidence = 0.85f,
        )

        // Only date on package inside box -> NO price assigned
        val fridgeOcr = listOf(
            OcrInput("Простоквашино 14.12.26", Box2D(110f, 130f, 210f, 165f)),
            OcrInput("Годен до 25.01", Box2D(115f, 170f, 205f, 195f)),
        )
        val fridgeFrame = tracker.updatePure(listOf(det), fridgeOcr, emptyList(), listOf(milkTarget), 640, 480, nowMs = 1000L)
        assertEquals(1, fridgeFrame.size)
        assertNull(fridgeFrame.single().detectedPrice)

        // Now add a real shelf-rail price tag below the bottle (y = 285..325 >= 280 - 24 = 256)
        val storeOcr = fridgeOcr + listOf(
            OcrInput("109.90", Box2D(115f, 288f, 205f, 322f)),
        )
        val storeFrame = tracker.updatePure(listOf(det), storeOcr, emptyList(), listOf(milkTarget), 640, 480, nowMs = 1100L)
        assertEquals(109.90f, storeFrame.single().detectedPrice!!, 0.01f)
    }

    @Test
    fun `tracker re-uses visual cache automatically when previously verified item re-enters`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem("Молоко"))
        val milkApp = AppearanceSignature.uniformColor(0.93f, 0.94f, 0.97f)
        val box = Box2D(120f, 90f, 220f, 290f) // AR = 0.50

        val f1 = tracker.updatePure(
            detections = listOf(DetectionInput(box, emptyList(), "бутылка", 0.85f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        assertTrue(
            tracker.injectAiIdentificationPure(
                targetBox = box,
                productName = "Молоко ЭкоНива 3.2%",
                brand = "ЭкоНива",
                price = null,
                matchedTarget = targets.first(),
                nowMs = 1050L,
                sourceTrackId = f1.single().trackId,
                expectedAppearance = milkApp,
            ),
        )

        // Track leaves frame on pan, then re-enters on return as a fresh YOLO "бутылка" box with matching appearance
        tracker.updatePure(emptyList(), emptyList(), emptyList(), targets, 640, 480, nowMs = 1800L)
        val f3 = tracker.updatePure(
            detections = listOf(DetectionInput(Box2D(200f, 90f, 300f, 290f), emptyList(), "бутылка", 0.84f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1900L,
        )
        assertEquals(1, f3.size)
        val reidentified = f3.single()
        assertTrue(reidentified.aiVerified)
        assertEquals("Молоко ЭкоНива 3.2%", reidentified.displayName)
        assertEquals("ЭкоНива", reidentified.brand)
    }
}
