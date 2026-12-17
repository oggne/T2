package com.retail.shelf.data.vision

import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.model.MatchSource
import com.retail.shelf.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CyrillicOcrAndGs1Test {

    @Test
    fun `ctc decoder decodes Russian string, collapses repeats, handles blank and trailing space`() {
        val dict = listOf("М", "О", "Л", "К", "3", ".", "2", "%")
        val vocab = CyrillicOcrDecoder.buildVocab(dict)
        // Expected indices: 0=blank, 1=М, 2=О, 3=Л, 4=К, 5=3, 6=., 7=2, 8=%, 9=' '
        assertEquals(10, vocab.size)
        assertEquals("", vocab[0])
        assertEquals(" ", vocab[9])

        // Sequence: М М blank О Л О К О ' ' 3 . 2 %
        val sequence = intArrayOf(1, 1, 0, 2, 3, 2, 4, 2, 9, 5, 6, 7, 8)
        val numClasses = vocab.size
        val flat = FloatArray(sequence.size * numClasses) { 0.001f }
        for ((t, cls) in sequence.withIndex()) {
            flat[t * numClasses + cls] = 0.92f
        }

        val decoded = CyrillicOcrDecoder.decodeCtc(flat, sequence.size, numClasses, vocab)
        assertEquals("МОЛОКО 3.2%", decoded.text)
        assertEquals(0.92f, decoded.confidence, 0.01f)
        assertTrue(CyrillicOcrDecoder.isReadableRussianLine(decoded.text, decoded.confidence))

        // Low-confidence / too-short flat array guards
        assertFalse(CyrillicOcrDecoder.isReadableRussianLine(decoded.text, 0.30f))
        assertEquals("", CyrillicOcrDecoder.decodeCtc(FloatArray(3), 5, numClasses, vocab).text)
    }

    @Test
    fun `gs1 normalizer extracts EAN-13 from Chestny Znak DataMatrix and preserves standard barcodes`() {
        val cz = OfflineBarcodeCatalog.normalizeBarcodeToGtin("0104607025392415215abc\u001D93dGVz")
        assertTrue(cz.isChestnyZnak)
        assertEquals("4607025392415", cz.code)
        assertEquals("Простоквашино", OfflineBarcodeCatalog.lookupExact(cz.code)?.brand)

        val parenCz = OfflineBarcodeCatalog.normalizeBarcodeToGtin("(01)04600605024189")
        assertTrue(parenCz.isChestnyZnak)
        assertEquals("4600605024189", parenCz.code)

        val standard = OfflineBarcodeCatalog.normalizeBarcodeToGtin("4607025392415")
        assertFalse(standard.isChestnyZnak)
        assertEquals("4607025392415", standard.code)
    }

    @Test
    fun `tracker attaches Russian ocrLabel and normalized GS1 barcode onto detected track`() {
        val tracker = ObjectTrackerAndMatcher(barcodeRepo = null)
        val milkTarget = TargetManager.TargetItem(name = "Молоко")
        val det = ObjectTrackerAndMatcher.DetectionInput(
            box = ObjectTrackerAndMatcher.Box2D(200f, 150f, 420f, 650f),
            contourPoints = listOf(Point2D(200f, 150f), Point2D(420f, 150f), Point2D(420f, 650f), Point2D(200f, 650f)),
            label = "бутылка",
            confidence = 0.88f,
        )
        val ocr = ObjectTrackerAndMatcher.OcrInput(
            text = "Молоко 3.2%",
            box = ObjectTrackerAndMatcher.Box2D(240f, 260f, 380f, 320f),
            language = "ru",
        )
        val bc = ObjectTrackerAndMatcher.BarcodeInput(
            rawValue = "0104607025392415215xyz",
            box = ObjectTrackerAndMatcher.Box2D(280f, 420f, 340f, 480f),
        )

        val out = tracker.updatePure(
            detections = listOf(det),
            textBlocks = listOf(ocr),
            barcodes = listOf(bc),
            targets = listOf(milkTarget),
            frameWidth = 1080,
            frameHeight = 1920,
            nowMs = 10_000L,
        )

        assertEquals(1, out.size)
        val item = out.first()
        assertEquals("Молоко 3.2%", item.ocrLabel)
        assertEquals("4607025392415", item.barcode)
        assertEquals(milkTarget.id, item.matchedTarget?.id)
        assertEquals(MatchSource.OCR, item.matchSource)
    }
}
