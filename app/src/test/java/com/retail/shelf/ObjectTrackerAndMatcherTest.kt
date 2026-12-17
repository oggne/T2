package com.retail.shelf

import com.retail.shelf.data.vision.AppearanceSignature
import com.retail.shelf.data.vision.LocalVisualProductCache
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.BarcodeInput
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.Box2D
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.DetectionInput
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.OcrInput
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.model.MatchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ObjectTrackerAndMatcherTest {

    @Before
    fun clearVisualCache() {
        LocalVisualProductCache.clear()
    }

    @Test
    fun `tracker keeps track id, smooths box, attaches OCR price, and expires after TTL`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(
            TargetManager.TargetItem(name = "Молоко", estimatedPrice = 110f),
        )

        val det1 = DetectionInput(
            box = Box2D(100f, 100f, 200f, 300f),
            contourPoints = emptyList(),
            label = "бутылка",
            confidence = 0.85f,
        )
        val ocr = listOf(
            OcrInput(text = "Простоквашино", box = Box2D(110f, 140f, 190f, 190f)),
            OcrInput(text = "125 ₽", box = Box2D(110f, 305f, 190f, 345f)),
        )
        val bc = listOf(
            BarcodeInput(rawValue = "4607025392412", box = Box2D(120f, 180f, 180f, 220f)),
        )

        val frame1 = tracker.updatePure(listOf(det1), ocr, bc, targets, 640, 480, nowMs = 1000L)
        assertEquals(1, frame1.size)
        val first = frame1.first()
        assertNotNull(first.matchedTarget)
        assertEquals("Молоко", first.matchedTarget?.name)
        assertEquals(125f, first.detectedPrice)
        assertEquals(MatchSource.OCR, first.matchSource)
        assertEquals("4607025392412", first.barcode)

        // Frame 2 shifted slightly: same trackId should be preserved with EMA smoothing
        val det2 = DetectionInput(
            box = Box2D(120f, 100f, 220f, 300f),
            contourPoints = emptyList(),
            label = "бутылка",
            confidence = 0.88f,
        )
        val frame2 = tracker.updatePure(listOf(det2), ocr, emptyList(), targets, 640, 480, nowMs = 1100L)
        assertEquals(1, frame2.size)
        assertEquals(first.trackId, frame2.first().trackId)
        assertTrue(frame2.first().box.left > 100f && frame2.first().box.left < 120f)

        // Hysteresis keeps track alive within 550ms TTL even when detections momentarily drop
        val frame3 = tracker.updatePure(emptyList(), emptyList(), emptyList(), targets, 640, 480, nowMs = 1400L)
        assertEquals(1, frame3.size)
        assertEquals(first.trackId, frame3.first().trackId)

        // Track expires after TTL (>550ms)
        val frame4 = tracker.updatePure(emptyList(), emptyList(), emptyList(), targets, 640, 480, nowMs = 2000L)
        assertTrue(frame4.isEmpty())
    }

    @Test
    fun `garbled OCR does not overwrite clean YOLO label and bottle does not falsely match Water`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem(name = "Вода", estimatedPrice = 60f))
        val det = DetectionInput(
            box = Box2D(50f, 50f, 180f, 260f),
            contourPoints = emptyList(),
            label = "Бутылка",
            confidence = 0.78f,
        )
        val garbledOcr = listOf(
            OcrInput(text = "XJI6 r90m B3bIK", box = Box2D(60f, 100f, 160f, 140f)),
            OcrInput(text = "MOJIOKO", box = Box2D(60f, 145f, 160f, 185f)),
        )

        val result = tracker.updatePure(listOf(det), garbledOcr, emptyList(), targets, 640, 480, nowMs = 1000L)
        assertEquals(1, result.size)
        assertEquals("Бутылка", result.first().displayName)
        assertNull(result.first().matchedTarget)
    }

    @Test
    fun `panning camera away prevents new centered product from hijacking AI-verified target track`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem(name = "Молоко", estimatedPrice = 110f))
        val milkApp = AppearanceSignature.uniformColor(0.92f, 0.94f, 0.96f)
        val juiceApp = AppearanceSignature.uniformColor(0.95f, 0.45f, 0.10f)

        val centerBox = Box2D(220f, 140f, 420f, 340f)
        val frame1 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Бутылка", 0.85f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        val milkTrackId = frame1.single().trackId

        val injected = tracker.injectAiIdentificationPure(
            targetBox = centerBox,
            productName = "Молоко Домик",
            brand = "Домик в деревне",
            price = 115f,
            matchedTarget = targets.first(),
            nowMs = 1050L,
            sourceTrackId = milkTrackId,
            expectedAppearance = milkApp,
        )
        assertTrue(injected)

        // Pan camera right by 380px: Track 1 shifts far left out of frame (<35% visible); a new orange juice box enters center
        val frame2 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Пакет", 0.88f, juiceApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1200L,
            cameraShiftX = -380f,
            cameraShiftY = 0f,
        )
        assertEquals(1, frame2.size)
        val centered = frame2.single()
        assertTrue(centered.trackId != milkTrackId)
        assertEquals(false, centered.aiVerified)
        assertNull(centered.matchedTarget)
    }

    @Test
    fun `different appearance product at same box position cannot hijack AI-verified target track`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem(name = "Молоко", estimatedPrice = 110f))
        val milkApp = AppearanceSignature.uniformColor(0.95f, 0.95f, 0.95f)
        val darkCoffeeApp = AppearanceSignature.uniformColor(0.12f, 0.08f, 0.06f)

        val centerBox = Box2D(220f, 140f, 420f, 340f)
        val frame1 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Бутылка", 0.85f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        val milkTrackId = frame1.single().trackId
        assertTrue(
            tracker.injectAiIdentificationPure(
                targetBox = centerBox,
                productName = "Молоко",
                brand = null,
                price = 110f,
                matchedTarget = targets.first(),
                nowMs = 1020L,
                sourceTrackId = milkTrackId,
                expectedAppearance = milkApp,
            ),
        )

        // Even at identical screen box with zero IMU shift, dark coffee box must NOT hijack milk's AI track
        val frame2 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Банка", 0.90f, darkCoffeeApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1150L,
        )
        val coffeeTrack = frame2.firstOrNull { !it.aiVerified }
        assertNotNull(coffeeTrack)
        assertTrue(coffeeTrack!!.trackId != milkTrackId)
        assertNull(coffeeTrack.matchedTarget)
    }

    @Test
    fun `delayed AI injection after anchor track expired does not hijack new center track or spawn phantom box`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem(name = "Молоко", estimatedPrice = 110f))
        val milkApp = AppearanceSignature.uniformColor(0.90f, 0.92f, 0.95f)
        val cerealApp = AppearanceSignature.uniformColor(0.85f, 0.20f, 0.20f)
        val centerBox = Box2D(220f, 140f, 420f, 340f)

        val frame1 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Бутылка", 0.85f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        val oldMilkId = frame1.single().trackId

        // Camera pans while AI request is in flight: milk exits frame (<35% visible), red cereal box is now in center
        val frame2 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Коробка", 0.87f, cerealApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1400L,
            cameraShiftX = -380f,
            cameraShiftY = 0f,
        )
        assertEquals(1, frame2.size)
        val cerealId = frame2.single().trackId

        // Late AI result arrives: anchored to oldMilkId -> rejected
        val injectedById = tracker.injectAiIdentificationPure(
            targetBox = centerBox,
            productName = "Молоко",
            brand = null,
            price = 110f,
            matchedTarget = targets.first(),
            nowMs = 1500L,
            sourceTrackId = oldMilkId,
            expectedAppearance = milkApp,
            cameraMovedSignificantly = true,
        )
        assertEquals(false, injectedById)

        // Late AI result without trackId while camera moved -> also rejected, no phantom box
        val injectedFallback = tracker.injectAiIdentificationPure(
            targetBox = centerBox,
            productName = "Молоко",
            brand = null,
            price = 110f,
            matchedTarget = targets.first(),
            nowMs = 1500L,
            sourceTrackId = null,
            expectedAppearance = milkApp,
            cameraMovedSignificantly = true,
        )
        assertEquals(false, injectedFallback)

        val frame3 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Коробка", 0.87f, cerealApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1550L,
        )
        assertEquals(1, frame3.size)
        assertEquals(cerealId, frame3.single().trackId)
        assertEquals(false, frame3.single().aiVerified)
        assertNull(frame3.single().matchedTarget)
    }

    @Test
    fun `delayed AI injection locks onto original anchored track even after it shifted off-center`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val targets = listOf(TargetManager.TargetItem(name = "Молоко", estimatedPrice = 110f))
        val milkApp = AppearanceSignature.uniformColor(0.92f, 0.94f, 0.96f)
        val teaApp = AppearanceSignature.uniformColor(0.15f, 0.55f, 0.25f)

        val centerBox = Box2D(220f, 140f, 420f, 340f)
        val shiftedLeftBox = Box2D(60f, 140f, 260f, 340f)

        val frame1 = tracker.updatePure(
            detections = listOf(DetectionInput(centerBox, emptyList(), "Бутылка", 0.85f, milkApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        val milkTrackId = frame1.single().trackId

        // Camera pans slightly right so milk moves left to shiftedLeftBox (still visible!) and green tea enters centerBox
        val frame2 = tracker.updatePure(
            detections = listOf(
                DetectionInput(shiftedLeftBox, emptyList(), "Бутылка", 0.86f, milkApp),
                DetectionInput(centerBox, emptyList(), "Коробка", 0.88f, teaApp),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1150L,
            cameraShiftX = -160f,
            cameraShiftY = 0f,
        )
        assertEquals(2, frame2.size)

        // Late AI result arrives with stale centerBox, but anchored to milkTrackId
        val injected = tracker.injectAiIdentificationPure(
            targetBox = centerBox,
            productName = "Молоко Домик",
            brand = "Домик в деревне",
            price = 115f,
            matchedTarget = targets.first(),
            nowMs = 1200L,
            sourceTrackId = milkTrackId,
            expectedAppearance = milkApp,
            cameraMovedSignificantly = true,
        )
        assertTrue(injected)

        val frame3 = tracker.updatePure(
            detections = listOf(
                DetectionInput(shiftedLeftBox, emptyList(), "Бутылка", 0.86f, milkApp),
                DetectionInput(centerBox, emptyList(), "Коробка", 0.88f, teaApp),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1250L,
        )
        val milkTrack = frame3.first { it.trackId == milkTrackId }
        val teaTrack = frame3.first { it.trackId != milkTrackId }
        assertTrue(milkTrack.aiVerified)
        assertEquals("Молоко Домик", milkTrack.displayName)
        assertEquals(targets.first().id, milkTrack.matchedTarget?.id)
        assertEquals(false, teaTrack.aiVerified)
        assertNull(teaTrack.matchedTarget)
    }
}
