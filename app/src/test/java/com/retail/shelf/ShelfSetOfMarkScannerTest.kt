package com.retail.shelf

import com.retail.shelf.data.vision.AppearanceSignature
import com.retail.shelf.data.vision.LocalVisualProductCache
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.Box2D
import com.retail.shelf.data.vision.ObjectTrackerAndMatcher.DetectionInput
import com.retail.shelf.data.vision.ShelfSetOfMarkScanner
import com.retail.shelf.domain.manager.TargetManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShelfSetOfMarkScannerTest {

    @Before
    fun clearVisualCache() {
        LocalVisualProductCache.clear()
    }

    private fun snap(
        id: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        isPerson: Boolean = false,
        matched: TargetManager.TargetItem? = null,
    ) = ObjectTrackerAndMatcher.PureTrackSnapshot(
        trackId = id,
        box = Box2D(left, top, right, bottom),
        contourPoints = emptyList(),
        displayName = "Бутылка",
        confidence = 0.85f,
        matchedTarget = matched,
        firstSeenMs = 1000L,
        lastUpdatedMs = 1000L,
        isPerson = isPerson,
    )

    @Test
    fun `selectShelfCandidates filters persons and tiny boxes and sorts left-to-right`() {
        val milkTarget = TargetManager.TargetItem("Молоко")
        val tracks = listOf(
            snap(1, left = 400f, top = 60f, right = 520f, bottom = 220f),
            snap(2, left = 200f, top = 50f, right = 340f, bottom = 210f, isPerson = true),
            snap(3, left = 30f, top = 65f, right = 130f, bottom = 215f),
            snap(4, left = 10f, top = 10f, right = 25f, bottom = 20f), // tiny box filtered out
            snap(5, left = 200f, top = 60f, right = 300f, bottom = 220f, matched = milkTarget),
        )

        val candidates = ShelfSetOfMarkScanner.selectShelfCandidates(tracks, frameW = 640, frameH = 480)
        assertEquals(3, candidates.size)
        // Unmatched tracks prioritized and sorted left-to-right: 3 (x=80) -> 1 (x=460) -> already-matched 5
        assertEquals(listOf(3, 1, 5), candidates.map { it.trackId })
        assertEquals(listOf(1, 2, 3), candidates.map { it.markId })
    }

    @Test
    fun `parseShelfResponse parses multi-target JSON with markdown fences prices and box_2d`() {
        val raw = """
            ```json
            {
              "shelf_summary": "Молочный отдел",
              "found": [
                {
                  "id": 2,
                  "product_name": "Молоко Простоквашино 3.2%",
                  "brand": "Простоквашино",
                  "variant": "3.2%",
                  "size": "930 мл",
                  "price": 109.5,
                  "matched_target": "Молоко",
                  "box_2d": [120, 310, 480, 470],
                  "confidence": "High"
                },
                {
                  "id": null,
                  "product_name": "Сметана Брест-Литовск 20%",
                  "brand": "Брест-Литовск",
                  "variant": "20%",
                  "size": "300 г",
                  "price": 115,
                  "matched_target": "Сметана",
                  "box_2d": [500, 620, 780, 790],
                  "confidence": "High"
                }
              ]
            }
            ```
        """.trimIndent()

        val parsed = ShelfSetOfMarkScanner.parseShelfResponse(raw)
        assertEquals("Молочный отдел", parsed.shelfSummary)
        assertEquals(2, parsed.items.size)

        val first = parsed.items[0]
        assertEquals(2, first.markId)
        assertEquals("Молоко Простоквашино 3.2%", first.productName)
        assertEquals("Простоквашино", first.brand)
        assertEquals("930 мл", first.size)
        assertEquals(109.5f, first.price!!, 0.01f)
        assertEquals("Молоко", first.matchedTargetName)
        assertNotNull(first.normBox)

        val second = parsed.items[1]
        assertNull(second.markId)
        assertEquals("Сметана Брест-Литовск 20%", second.productName)
        assertEquals(115f, second.price!!, 0.01f)
        val pxBox = ShelfSetOfMarkScanner.mapNormBoxToFrame(second.normBox!!, frameW = 1000, frameH = 1000)
        assertEquals(620f, pxBox.left, 0.1f)
        assertEquals(500f, pxBox.top, 0.1f)
        assertEquals(790f, pxBox.right, 0.1f)
        assertEquals(780f, pxBox.bottom, 0.1f)
    }

    @Test
    fun `buildShelfPrompt embeds shopping targets and numbered mark count`() {
        val prompt = ShelfSetOfMarkScanner.buildShelfPrompt(
            shoppingTargets = listOf("Молоко", "Сметана", "Творог"),
            candidatesCount = 8,
        )
        assertTrue(prompt.contains("Молоко, Сметана, Творог"))
        assertTrue(prompt.contains("[1]..[8]"))
        assertTrue(prompt.contains("\"found\""))
    }

    @Test
    fun `multi-target shelf injection lights up 3 targets simultaneously and blocks hijack on pan`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val milkTarget = TargetManager.TargetItem("Молоко", estimatedPrice = 110f)
        val sourCreamTarget = TargetManager.TargetItem("Сметана", estimatedPrice = 120f)
        val curdTarget = TargetManager.TargetItem("Творог", estimatedPrice = 140f)
        val targets = listOf(milkTarget, sourCreamTarget, curdTarget)

        val milkApp = AppearanceSignature.uniformColor(0.95f, 0.95f, 0.98f)
        val creamApp = AppearanceSignature.uniformColor(0.15f, 0.35f, 0.85f)
        val curdApp = AppearanceSignature.uniformColor(0.92f, 0.80f, 0.25f)
        val distractionApp = AppearanceSignature.uniformColor(0.80f, 0.12f, 0.12f)

        val box1 = Box2D(40f, 100f, 160f, 320f)
        val box2 = Box2D(240f, 100f, 360f, 320f)
        val extraBox = Box2D(440f, 100f, 580f, 320f)

        val frame1 = tracker.updatePure(
            detections = listOf(
                DetectionInput(box1, emptyList(), "Бутылка", 0.85f, milkApp),
                DetectionInput(box2, emptyList(), "Ваза", 0.82f, creamApp),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1000L,
        )
        val id1 = frame1.first { it.box.centerX < 180f }.trackId
        val id2 = frame1.first { it.box.centerX in 180f..380f }.trackId

        // Inject 2 anchored targets + 1 VLM-localized un-tracked target (curd at extraBox) simultaneously
        assertTrue(
            tracker.injectAiIdentificationPure(
                targetBox = box1,
                productName = "Молоко Домик",
                brand = "Домик",
                price = 109f,
                matchedTarget = milkTarget,
                nowMs = 1100L,
                sourceTrackId = id1,
                expectedAppearance = milkApp,
            ),
        )
        assertTrue(
            tracker.injectAiIdentificationPure(
                targetBox = box2,
                productName = "Сметана 20%",
                brand = null,
                price = 115f,
                matchedTarget = sourCreamTarget,
                nowMs = 1100L,
                sourceTrackId = id2,
                expectedAppearance = creamApp,
            ),
        )
        assertTrue(
            tracker.injectAiIdentificationPure(
                targetBox = extraBox,
                productName = "Творог 9%",
                brand = null,
                price = 135f,
                matchedTarget = curdTarget,
                nowMs = 1100L,
                sourceTrackId = null,
                expectedAppearance = curdApp,
                allowNewAppearanceLockedTrack = true,
            ),
        )

        val frame2 = tracker.updatePure(
            detections = listOf(
                DetectionInput(box1, emptyList(), "Бутылка", 0.85f, milkApp),
                DetectionInput(box2, emptyList(), "Ваза", 0.82f, creamApp),
                DetectionInput(extraBox, emptyList(), "Коробка", 0.80f, curdApp),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1200L,
        )
        val matchedIds = frame2.mapNotNull { it.matchedTarget?.id }.toSet()
        assertEquals(setOf(milkTarget.id, sourCreamTarget.id, curdTarget.id), matchedIds)

        // Pan camera away so milk exits and a red distraction bottle appears at box1 -> must NOT hijack milkTarget
        val frame3 = tracker.updatePure(
            detections = listOf(DetectionInput(box1, emptyList(), "Бутылка", 0.90f, distractionApp)),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 640,
            frameHeight = 480,
            nowMs = 1600L,
            cameraShiftX = -380f,
        )
        assertEquals(1, frame3.size)
        assertNull(frame3.single().matchedTarget)
    }
}
