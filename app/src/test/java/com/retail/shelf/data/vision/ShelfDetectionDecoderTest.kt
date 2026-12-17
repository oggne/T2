package com.retail.shelf.data.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfDetectionDecoderTest {

    private data class AnchorSpec(
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val score: Float,
    )

    private fun buildFlatOutput(numAnchors: Int, specs: Map<Int, AnchorSpec>): FloatArray {
        val out = FloatArray(5 * numAnchors)
        for ((idx, spec) in specs) {
            out[0 * numAnchors + idx] = spec.cx
            out[1 * numAnchors + idx] = spec.cy
            out[2 * numAnchors + idx] = spec.w
            out[3 * numAnchors + idx] = spec.h
            out[4 * numAnchors + idx] = spec.score
        }
        return out
    }

    private val defaultMeta = FramePreprocessor.LetterboxMeta(
        scale = 0.5f,
        padX = 0f,
        padY = 0f,
        srcWidth = 1280,
        srcHeight = 1280,
    )

    @Test
    fun `decodes high-confidence anchor back to original coordinates`() {
        val out = buildFlatOutput(
            numAnchors = 16,
            specs = mapOf(3 to AnchorSpec(cx = 320f, cy = 320f, w = 100f, h = 200f, score = 0.9f)),
        )
        val boxes = ShelfDetectionDecoder.decode(out, numChannels = 5, numAnchors = 16, meta = defaultMeta)
        assertEquals(1, boxes.size)
        val b = boxes.first()
        assertEquals(540f, b.left, 0.2f)
        assertEquals(440f, b.top, 0.2f)
        assertEquals(740f, b.right, 0.2f)
        assertEquals(840f, b.bottom, 0.2f)
        assertEquals(0.9f, b.confidence, 0.001f)
    }

    @Test
    fun `filters low confidence detection`() {
        val out = buildFlatOutput(
            numAnchors = 8,
            specs = mapOf(0 to AnchorSpec(cx = 320f, cy = 320f, w = 100f, h = 200f, score = 0.1f)),
        )
        val boxes = ShelfDetectionDecoder.decode(out, numChannels = 5, numAnchors = 8, meta = defaultMeta)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun `nms suppresses overlapping box with lower score`() {
        val out = buildFlatOutput(
            numAnchors = 8,
            specs = mapOf(
                1 to AnchorSpec(cx = 320f, cy = 320f, w = 100f, h = 200f, score = 0.70f),
                2 to AnchorSpec(cx = 325f, cy = 325f, w = 100f, h = 200f, score = 0.92f),
            ),
        )
        val boxes = ShelfDetectionDecoder.decode(out, numChannels = 5, numAnchors = 8, meta = defaultMeta)
        assertEquals(1, boxes.size)
        assertEquals(0.92f, boxes.first().confidence, 0.001f)
    }

    @Test
    fun `filters tiny noise box`() {
        val out = buildFlatOutput(
            numAnchors = 8,
            specs = mapOf(0 to AnchorSpec(cx = 320f, cy = 320f, w = 10f, h = 10f, score = 0.95f)),
        )
        val boxes = ShelfDetectionDecoder.decode(out, numChannels = 5, numAnchors = 8, meta = defaultMeta)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun `filters oversized background box exceeding max area`() {
        val out = buildFlatOutput(
            numAnchors = 8,
            specs = mapOf(0 to AnchorSpec(cx = 320f, cy = 320f, w = 600f, h = 600f, score = 0.95f)),
        )
        val boxes = ShelfDetectionDecoder.decode(out, numChannels = 5, numAnchors = 8, meta = defaultMeta)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun `returns empty cleanly when flatOutput is too short`() {
        val shortOut = FloatArray(12)
        val boxes = ShelfDetectionDecoder.decode(shortOut, numChannels = 5, numAnchors = 10, meta = defaultMeta)
        assertTrue(boxes.isEmpty())
    }
}
