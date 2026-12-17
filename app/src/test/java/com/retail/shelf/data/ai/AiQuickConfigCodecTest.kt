package com.retail.shelf.data.ai

import com.retail.shelf.domain.manager.SettingsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiQuickConfigCodecTest {

    @Test
    fun `detectPresetByKey identifies unambiguous and sk prefixes`() {
        val gemini = AiQuickConfigCodec.detectPresetByKey("AIzaSyDummyGeminiKey123456789")
        assertNotNull(gemini)
        assertEquals("GEMINI", gemini!!.preset.id)
        assertFalse(gemini.isAmbiguous)

        val grok = AiQuickConfigCodec.detectPresetByKey("xai-1234567890abcdef")
        assertEquals("GROK", grok?.preset?.id)
        assertFalse(grok!!.isAmbiguous)

        val vsegpt = AiQuickConfigCodec.detectPresetByKey("sk-or-vv-1234567890")
        assertEquals("VSEGPT", vsegpt?.preset?.id)
        assertFalse(vsegpt!!.isAmbiguous)

        val openrouter = AiQuickConfigCodec.detectPresetByKey("sk-or-v1-1234567890")
        assertEquals("OPENROUTER", openrouter?.preset?.id)
        assertFalse(openrouter!!.isAmbiguous)

        val genericSk = AiQuickConfigCodec.detectPresetByKey("sk-1234567890abcdef")
        assertEquals("PROXYAPI", genericSk?.preset?.id)
        assertTrue(genericSk!!.isAmbiguous)

        assertNull(AiQuickConfigCodec.detectPresetByKey("short"))
    }

    @Test
    fun `encodeQrPayload and decodeQrPayload roundtrip preserves fields and ignores store barcodes`() {
        val original = AiQuickConfigCodec.QrAiConfig(
            presetId = "PROXYAPI",
            baseUrl = "https://api.proxyapi.ru/openai/v1",
            apiKey = "sk-proxy-secret-key-42",
            visionModel = "gpt-4o-mini",
            chatModel = "gpt-4o-mini",
        )
        val encoded = AiQuickConfigCodec.encodeQrPayload(original)
        assertTrue(encoded.startsWith(AiQuickConfigCodec.QR_PREFIX))

        val decoded = AiQuickConfigCodec.decodeQrPayload(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)

        assertNull(AiQuickConfigCodec.decodeQrPayload("4607025392415"))
        assertNull(AiQuickConfigCodec.decodeQrPayload("t2ai://cfg?d=!!!bad"))
    }

    @Test
    fun `AiEndpointResolver handles native gemini custom config cleanly`() {
        val custom = AiEndpointResolver.CustomAiConfig(
            baseUrl = AiEndpointResolver.NATIVE_GEMINI_URL,
            apiKey = "AIzaSyCustomGeminiKey12345",
            visionModel = "gemini-2.5-flash",
            chatModel = "gemini-2.5-flash",
        )
        assertTrue(AiEndpointResolver.isCustomConfigUsable(custom))

        val vision = AiEndpointResolver.resolveVisionProviders(
            priority = SettingsManager.AiProvider.CUSTOM,
            offlineOnly = false,
            custom = custom,
            keys = AiEndpointResolver.BuildAiKeys("", "", "", "", ""),
            blockedGroups = emptySet(),
        )
        assertEquals(1, vision.size)
        assertTrue(vision.first().isGemini)
        assertTrue(vision.first().endpoint.contains("generativelanguage.googleapis.com"))
    }

    @Test
    fun `formatFriendlyConnectivityStatus formats latency and human errors`() {
        val okMsg = AiQuickConfigCodec.formatFriendlyConnectivityStatus(true, 315, "ОК")
        assertTrue(okMsg.contains("315 мс"))

        val billingMsg = AiQuickConfigCodec.formatFriendlyConnectivityStatus(false, 200, "HTTP 402: balance")
        assertTrue(billingMsg.contains("баланс"))

        val authMsg = AiQuickConfigCodec.formatFriendlyConnectivityStatus(false, 200, "HTTP 401: Неверный API-ключ")
        assertTrue(authMsg.contains("Неверный"))

        val vpnMsg = AiQuickConfigCodec.formatFriendlyConnectivityStatus(false, 200, "HTTP 403: region blocked")
        assertTrue(vpnMsg.contains("ProxyAPI"))
    }
}
