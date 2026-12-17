package com.retail.shelf.data.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CvTelemetryAndPromoTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun `CvTelemetryAnalyzer estimates depth and motion deadzone accurately`() {
        val distClose = CvTelemetryAnalyzer.estimateDistanceMeters("бутылка", boxHeightPx = 240f, frameHeightPx = 480)
        val distFar = CvTelemetryAnalyzer.estimateDistanceMeters("бутылка", boxHeightPx = 80f, frameHeightPx = 480)
        assertNotNull(distClose)
        assertNotNull(distFar)
        assertTrue(distClose!! < distFar!!)

        val personDist = CvTelemetryAnalyzer.estimateDistanceMeters("человек", boxHeightPx = 360f, frameHeightPx = 480)
        assertNotNull(personDist)
        assertTrue(personDist!! > distClose)

        assertEquals(0f, CvTelemetryAnalyzer.estimateSpeedMetersPerSec(2f, 1f, distClose, 480), 0.001f)
        val fastSpeed = CvTelemetryAnalyzer.estimateSpeedMetersPerSec(260f, 0f, 2.0f, 480)
        assertTrue(fastSpeed > 0.5f)
    }

    @Test
    fun `PromoTagDetector detects bright yellow promo tag rectangle and ignores gray background`() {
        val w = 320
        val h = 240
        val neutralPixels = IntArray(w * h) { argb(120, 122, 125) }
        assertTrue(PromoTagDetector.detectFromArgbPixels(neutralPixels, w, h).isEmpty())

        // Draw a 64x36 yellow retail promo rectangle in the center-right
        val pixels = neutralPixels.copyOf()
        val yellow = argb(255, 224, 24)
        for (y in 80 until 116) {
            for (x in 140 until 204) {
                pixels[y * w + x] = yellow
            }
        }
        val detected = PromoTagDetector.detectFromArgbPixels(pixels, w, h)
        assertTrue(detected.isNotEmpty())
        val first = detected.first()
        assertFalse(first.isRedPromo)
        assertTrue(first.width >= 48 && first.height >= 24)
    }
}
