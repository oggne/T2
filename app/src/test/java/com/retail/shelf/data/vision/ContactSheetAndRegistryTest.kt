package com.retail.shelf.data.vision

import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.model.IdentState
import com.retail.shelf.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSheetAndRegistryTest {

    private fun det(
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        appearance: FloatArray? = null,
    ) = ObjectTrackerAndMatcher.DetectionInput(
        box = ObjectTrackerAndMatcher.Box2D(l, t, r, b),
        contourPoints = listOf(Point2D(l, t), Point2D(r, t), Point2D(r, b), Point2D(l, b)),
        label = "товар",
        confidence = 0.85f,
        appearance = appearance,
    )

    @Test
    fun `contact sheet layout geometry and prompt contract`() {
        val l1 = ContactSheetBuilder.layoutFor(1)
        assertEquals(1, l1.cols)
        assertEquals(1, l1.rows)
        assertEquals(320, l1.width)
        assertEquals(320, l1.height)

        val l4 = ContactSheetBuilder.layoutFor(4)
        assertEquals(3, l4.cols)
        assertEquals(2, l4.rows)
        assertEquals(960, l4.width)
        assertEquals(640, l4.height)

        val l9 = ContactSheetBuilder.layoutFor(9)
        assertEquals(3, l9.cols)
        assertEquals(3, l9.rows)

        val l20 = ContactSheetBuilder.layoutFor(20)
        assertEquals(3, l20.cols)
        assertEquals(3, l20.rows)

        val cell4 = ContactSheetBuilder.cellRect(4, l9)
        assertEquals(320, cell4.left)
        assertEquals(320, cell4.top)
        assertEquals(354, cell4.headerBottom)

        val prompt = ContactSheetBuilder.buildIdentifyPrompt(
            targets = listOf(TargetManager.TargetItem(name = "Молоко 3.2%")),
            slotTrackIds = listOf(2, 7),
        )
        assertTrue(prompt.contains("#7"))
        assertTrue(prompt.contains("Молоко 3.2%"))
        assertTrue(prompt.contains("\"found\""))
    }

    @Test
    fun `registry assigns UNKNOWN, prioritizes center pending, and handles queue and retry cooldown`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val now = 1_000L
        val snapshots = tracker.updatePure(
            detections = listOf(
                det(10f, 10f, 110f, 110f),      // corner (id 1)
                det(200f, 200f, 300f, 300f),    // mid (id 2)
                det(450f, 450f, 550f, 550f),    // center (id 3)
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = now,
        )
        assertEquals(3, snapshots.size)
        assertTrue(snapshots.all { it.identState == IdentState.UNKNOWN })

        val pending = tracker.pendingUnknownTracks(1000, 1000, maxCount = 2, nowMs = now)
        assertEquals(2, pending.size)
        val centerId = snapshots.first { it.box.centerX == 500f }.trackId
        val midId = snapshots.first { it.box.centerX == 250f }.trackId
        assertEquals(centerId, pending[0].trackId)
        assertEquals(midId, pending[1].trackId)

        tracker.markQueued(listOf(centerId))
        val afterQueue = tracker.updatePure(
            detections = listOf(
                det(10f, 10f, 110f, 110f),
                det(200f, 200f, 300f, 300f),
                det(450f, 450f, 550f, 550f),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = now + 50L,
        )
        assertEquals(IdentState.QUEUED, afterQueue.first { it.trackId == centerId }.identState)
        assertTrue(tracker.pendingUnknownTracks(1000, 1000, maxCount = 9, nowMs = now + 50L).none { it.trackId == centerId })

        tracker.releaseQueued(listOf(centerId), retryDelayMs = 15_000L, nowMs = now + 100L)
        assertTrue(tracker.pendingUnknownTracks(1000, 1000, maxCount = 9, nowMs = now + 5_000L).none { it.trackId == centerId })
        assertTrue(tracker.pendingUnknownTracks(1000, 1000, maxCount = 9, nowMs = now + 16_000L).any { it.trackId == centerId })
    }

    @Test
    fun `regression AI target lock survives subsequent generic frames and purgeNonTargets preserves UNKNOWN`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val milkTarget = TargetManager.TargetItem(name = "Молоко Простоквашино")
        val targets = listOf(milkTarget)
        val t0 = 2_000L

        val initial = tracker.updatePure(
            detections = listOf(
                det(450f, 450f, 550f, 550f), // id1 -> will match milk
                det(100f, 100f, 200f, 200f), // id2 -> rejected / other
                det(750f, 750f, 850f, 850f), // id3 -> remains UNKNOWN
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0,
        )
        val targetTrackId = initial.first { it.box.centerX == 500f }.trackId
        val otherTrackId = initial.first { it.box.centerX == 150f }.trackId
        val unknownTrackId = initial.first { it.box.centerX == 800f }.trackId

        tracker.applyIdentification(
            trackId = targetTrackId,
            productName = "Молоко Простоквашино",
            brand = "Простоквашино",
            sizeText = "930 мл",
            price = 99f,
            matchedTarget = milkTarget,
            nowMs = t0 + 20L,
        )
        tracker.applyIdentification(
            trackId = otherTrackId,
            productName = null,
            brand = null,
            sizeText = null,
            price = null,
            matchedTarget = null,
            nowMs = t0 + 20L,
        )

        var latest = emptyList<ObjectTrackerAndMatcher.PureTrackSnapshot>()
        for (step in 1..3) {
            latest = tracker.updatePure(
                detections = listOf(
                    det(450f, 450f, 550f, 550f),
                    det(100f, 100f, 200f, 200f),
                    det(750f, 750f, 850f, 850f),
                ),
                textBlocks = emptyList(),
                barcodes = emptyList(),
                targets = targets,
                frameWidth = 1000,
                frameHeight = 1000,
                nowMs = t0 + step * 100L,
            )
        }

        val survivedTarget = latest.first { it.trackId == targetTrackId }
        assertEquals(milkTarget.id, survivedTarget.matchedTarget?.id)
        assertEquals(IdentState.IDENTIFIED_TARGET, survivedTarget.identState)

        val rejectedOther = latest.first { it.trackId == otherTrackId }
        assertEquals(IdentState.IDENTIFIED_OTHER, rejectedOther.identState)
        assertNull(rejectedOther.matchedTarget)
        assertTrue(tracker.pendingUnknownTracks(1000, 1000, maxCount = 9, nowMs = t0 + 400L).none { it.trackId == otherTrackId })

        tracker.purgeNonTargets()
        val afterPurge = tracker.updatePure(
            detections = listOf(
                det(450f, 450f, 550f, 550f),
                det(100f, 100f, 200f, 200f),
                det(750f, 750f, 850f, 850f),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = targets,
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0 + 450L,
        )
        assertEquals(milkTarget.id, afterPurge.first { it.trackId == targetTrackId }.matchedTarget?.id)
        assertEquals(IdentState.IDENTIFIED_OTHER, afterPurge.first { it.trackId == otherTrackId }.identState)
        assertEquals(IdentState.UNKNOWN, afterPurge.first { it.trackId == unknownTrackId }.identState)
    }

    @Test
    fun `parseShelfResponse handles hash-prefixed and bracketed string IDs`() {
        val raw = """{"found":[{"id":"#4","product_name":"Молоко 3.2%","matched_target":"Молоко"},{"id":"[7]","product_name":"Кефир","matched_target":null}]}"""
        val parsed = ShelfSetOfMarkScanner.parseShelfResponse(raw)
        assertEquals(2, parsed.items.size)
        assertEquals(4, parsed.items[0].markId)
        assertEquals("Молоко 3.2%", parsed.items[0].productName)
        assertEquals(7, parsed.items[1].markId)
        assertEquals("Кефир", parsed.items[1].productName)
        assertEquals("", parsed.items[1].matchedTargetName)
    }

    @Test
    fun `matchDirectNameOnly matches target name without false brand synonym match`() {
        val targets = listOf(TargetManager.TargetItem(name = "Молоко"))
        val hit = PriceTagParser.matchDirectNameOnly("Молоко Домик в деревне 3.2%", targets)
        assertEquals("Молоко", hit?.name)

        val noFalseSynonym = PriceTagParser.matchDirectNameOnly("Кефир Простоквашино 2.5%", targets)
        assertNull(noFalseSynonym)
    }

    @Test
    fun `rejected fingerprint does not poison distinct packages with 0_86 similarity`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val appA = AppearanceSignature.uniformColor(0.80f, 0.80f, 0.80f)
        val appB = AppearanceSignature.uniformColor(0.66f, 0.66f, 0.66f)
        val t0 = 5_000L

        val first = tracker.updatePure(
            detections = listOf(
                ObjectTrackerAndMatcher.DetectionInput(
                    box = ObjectTrackerAndMatcher.Box2D(400f, 400f, 500f, 500f),
                    contourPoints = listOf(Point2D(400f, 400f), Point2D(500f, 400f), Point2D(500f, 500f), Point2D(400f, 500f)),
                    label = "товар",
                    confidence = 0.85f,
                    appearance = appA,
                ),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0,
        )
        val idA = first.first().trackId
        tracker.applyIdentification(idA, productName = null, brand = null, sizeText = null, price = null, matchedTarget = null, nowMs = t0 + 50L)

        // New nearby object with ~0.86 visual similarity should NOT be pre-marked IDENTIFIED_OTHER
        val next = tracker.updatePure(
            detections = listOf(
                ObjectTrackerAndMatcher.DetectionInput(
                    box = ObjectTrackerAndMatcher.Box2D(100f, 400f, 200f, 500f),
                    contourPoints = listOf(Point2D(100f, 400f), Point2D(200f, 400f), Point2D(200f, 500f), Point2D(100f, 500f)),
                    label = "товар",
                    confidence = 0.85f,
                    appearance = appB,
                ),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0 + 1_000L,
        )
        assertEquals(IdentState.UNKNOWN, next.first().identState)

        // Manual rescan restores previously rejected visible tracks back to UNKNOWN
        val both = tracker.updatePure(
            detections = listOf(
                det(400f, 400f, 500f, 500f, appearance = appA),
                det(100f, 400f, 200f, 500f, appearance = appB),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0 + 1_200L,
        )
        val rejectedId = both.first { it.box.left == 400f }.trackId
        tracker.applyIdentification(rejectedId, productName = "Вода", brand = null, sizeText = null, price = null, matchedTarget = null, nowMs = t0 + 1_250L)
        tracker.resetCheckedNonTargetsForRescan()
        val afterRescan = tracker.updatePure(
            detections = listOf(
                det(400f, 400f, 500f, 500f, appearance = appA),
                det(100f, 400f, 200f, 500f, appearance = appB),
            ),
            textBlocks = emptyList(),
            barcodes = emptyList(),
            targets = emptyList(),
            frameWidth = 1000,
            frameHeight = 1000,
            nowMs = t0 + 1_300L,
        )
        assertTrue(afterRescan.all { it.identState == IdentState.UNKNOWN })
    }
}
