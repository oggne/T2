package com.retail.shelf.data.ai

import com.retail.shelf.domain.manager.SettingsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiEndpointResolverTest {

    private val fullKeys = AiEndpointResolver.BuildAiKeys(
        qwenKey = "sk-qwen-valid-key-12345",
        hunyuanKey = "sk-hunyuan-valid-key-12345",
        deepseekKey = "sk-deepseek-valid-key-12345",
        geminiKey = "AIzaSyGeminiValidKey12345",
        grokKey = "xai-grok-valid-key-12345",
    )

    private val emptyCustom = AiEndpointResolver.CustomAiConfig(
        baseUrl = "",
        apiKey = "",
        visionModel = "qwen-vl-max",
        chatModel = "deepseek-chat",
    )

    @Test
    fun `normalizeChatCompletionsUrl handles v1 slash completions and invalid values`() {
        assertEquals(
            "https://api.proxyapi.ru/openai/v1/chat/completions",
            AiEndpointResolver.normalizeChatCompletionsUrl("https://api.proxyapi.ru/openai/v1"),
        )
        assertEquals(
            "https://api.vsegpt.ru/v1/chat/completions",
            AiEndpointResolver.normalizeChatCompletionsUrl("  https://api.vsegpt.ru/v1/  "),
        )
        assertEquals(
            "http://192.168.1.5:11434/v1/chat/completions",
            AiEndpointResolver.normalizeChatCompletionsUrl("http://192.168.1.5:11434/v1/chat/completions/"),
        )
        assertNull(AiEndpointResolver.normalizeChatCompletionsUrl(""))
        assertNull(AiEndpointResolver.normalizeChatCompletionsUrl("ftp://example.com/v1"))
        assertNull(AiEndpointResolver.normalizeChatCompletionsUrl("https://"))
    }

    @Test
    fun `isCustomConfigUsable requires key for https and allows keyless local http`() {
        assertFalse(
            AiEndpointResolver.isCustomConfigUsable(
                AiEndpointResolver.CustomAiConfig("https://api.vsegpt.ru/v1", "", "m1", "m2"),
            ),
        )
        assertTrue(
            AiEndpointResolver.isCustomConfigUsable(
                AiEndpointResolver.CustomAiConfig("https://api.vsegpt.ru/v1", "sk-test", "m1", "m2"),
            ),
        )
        assertTrue(
            AiEndpointResolver.isCustomConfigUsable(
                AiEndpointResolver.CustomAiConfig("http://192.168.0.10:11434/v1", "", "llava", "qwen2.5"),
            ),
        )
    }

    @Test
    fun `autoRf prioritizes custom then qwen hunyuan gemini grok for vision and deepseek for chat`() {
        val custom = AiEndpointResolver.CustomAiConfig(
            baseUrl = "https://api.proxyapi.ru/openai/v1",
            apiKey = "sk-proxy-123",
            visionModel = "gpt-4o-mini",
            chatModel = "gpt-4o-mini",
        )

        val visionGroups = AiEndpointResolver.resolveVisionProviders(
            priority = SettingsManager.AiProvider.AUTO_RF,
            offlineOnly = false,
            custom = custom,
            keys = fullKeys,
            blockedGroups = emptySet(),
        ).map { it.group }.distinct()
        assertEquals(listOf("CUSTOM", "QWEN", "HUNYUAN", "GEMINI", "GROK"), visionGroups)

        val chatGroups = AiEndpointResolver.resolveChatProviders(
            priority = SettingsManager.AiProvider.AUTO_RF,
            offlineOnly = false,
            custom = custom,
            keys = fullKeys,
            blockedGroups = emptySet(),
        ).map { it.group }.distinct()
        assertEquals(listOf("CUSTOM", "DEEPSEEK", "QWEN", "HUNYUAN", "GEMINI", "GROK"), chatGroups)
    }

    @Test
    fun `offlineOnly returns empty lists and explicit provider moves to front while skipping blocked`() {
        assertTrue(
            AiEndpointResolver.resolveVisionProviders(
                priority = SettingsManager.AiProvider.AUTO_RF,
                offlineOnly = true,
                custom = emptyCustom,
                keys = fullKeys,
                blockedGroups = emptySet(),
            ).isEmpty(),
        )
        assertTrue(
            AiEndpointResolver.resolveChatProviders(
                priority = SettingsManager.AiProvider.QWEN,
                offlineOnly = true,
                custom = emptyCustom,
                keys = fullKeys,
                blockedGroups = emptySet(),
            ).isEmpty(),
        )

        val reordered = AiEndpointResolver.resolveVisionProviders(
            priority = SettingsManager.AiProvider.HUNYUAN,
            offlineOnly = false,
            custom = emptyCustom,
            keys = fullKeys,
            blockedGroups = setOf("GEMINI"),
        ).map { it.group }.distinct()
        assertEquals(listOf("HUNYUAN", "QWEN", "GROK"), reordered)
    }
}
