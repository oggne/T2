package com.retail.shelf.data.ai

import com.retail.shelf.domain.manager.SettingsManager

/**
 * Pure-Kotlin resolver for Vision & Chat LLM providers optimized for access in Russia
 * (Qwen-VL, Tencent Hunyuan, DeepSeek, custom OpenAI-compatible gateways, plus Gemini/Grok fallback).
 */
object AiEndpointResolver {

    data class CustomAiConfig(
        val baseUrl: String,
        val apiKey: String,
        val visionModel: String,
        val chatModel: String,
    )

    data class BuildAiKeys(
        val qwenKey: String,
        val hunyuanKey: String,
        val deepseekKey: String,
        val geminiKey: String,
        val grokKey: String,
    )

    data class AiGatewayPreset(
        val id: String,
        val label: String,
        val subtitleRu: String,
        val baseUrl: String,
        val visionModel: String,
        val chatModel: String,
        val keyHelpUrl: String,
    )

    data class AiProviderSpec(
        val name: String,
        val group: String,
        val apiKey: String,
        val endpoint: String,
        val visionModel: String,
        val chatModel: String,
        val isGemini: Boolean = false,
    )

    const val NATIVE_GEMINI_URL = "native:gemini"

    val presets: List<AiGatewayPreset> = listOf(
        AiGatewayPreset(
            id = "PROXYAPI",
            label = "ProxyAPI",
            subtitleRu = "РФ · карта МИР",
            baseUrl = "https://api.proxyapi.ru/openai/v1",
            visionModel = "gpt-4o-mini",
            chatModel = "gpt-4o-mini",
            keyHelpUrl = "https://proxyapi.ru/cabinet",
        ),
        AiGatewayPreset(
            id = "VSEGPT",
            label = "VseGPT",
            subtitleRu = "РФ · дёшево",
            baseUrl = "https://api.vsegpt.ru/v1",
            visionModel = "openai/gpt-4o-mini",
            chatModel = "deepseek/deepseek-chat",
            keyHelpUrl = "https://vsegpt.ru/User/Keys",
        ),
        AiGatewayPreset(
            id = "QWEN",
            label = "Qwen / Alibaba",
            subtitleRu = "Без VPN · Vision",
            baseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
            visionModel = "qwen-vl-max",
            chatModel = "qwen-plus",
            keyHelpUrl = "https://modelstudio.console.alibabacloud.com",
        ),
        AiGatewayPreset(
            id = "HUNYUAN",
            label = "Tencent Hunyuan",
            subtitleRu = "Без VPN · Vision",
            baseUrl = "https://api.hunyuan.cloud.tencent.com/v1",
            visionModel = "hunyuan-vision",
            chatModel = "hunyuan-turbos-latest",
            keyHelpUrl = "https://console.cloud.tencent.com/hunyuan",
        ),
        AiGatewayPreset(
            id = "OPENROUTER",
            label = "OpenRouter",
            subtitleRu = "Все модели мира",
            baseUrl = "https://openrouter.ai/api/v1",
            visionModel = "openai/gpt-4o-mini",
            chatModel = "deepseek/deepseek-chat",
            keyHelpUrl = "https://openrouter.ai/keys",
        ),
        AiGatewayPreset(
            id = "GEMINI",
            label = "Google Gemini",
            subtitleRu = "Нужен VPN",
            baseUrl = NATIVE_GEMINI_URL,
            visionModel = "gemini-2.5-flash",
            chatModel = "gemini-2.5-flash",
            keyHelpUrl = "https://aistudio.google.com/apikey",
        ),
        AiGatewayPreset(
            id = "GROK",
            label = "Grok (xAI)",
            subtitleRu = "Нужен VPN",
            baseUrl = "https://api.x.ai/v1",
            visionModel = "grok-4.3",
            chatModel = "grok-4.3",
            keyHelpUrl = "https://console.x.ai",
        ),
    )

    private const val QWEN_CHAT_COMPLETIONS_URL = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions"
    private const val HUNYUAN_CHAT_COMPLETIONS_URL = "https://api.hunyuan.cloud.tencent.com/v1/chat/completions"
    private const val DEEPSEEK_CHAT_COMPLETIONS_URL = "https://api.deepseek.com/chat/completions"
    private const val GROK_CHAT_COMPLETIONS_URL = "https://api.x.ai/v1/chat/completions"

    fun normalizeChatCompletionsUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        val afterScheme = when {
            lower.startsWith("https://") -> trimmed.substring(8)
            lower.startsWith("http://") -> trimmed.substring(7)
            else -> return null
        }
        val hostPart = afterScheme.substringBefore('/').substringBefore('?')
        if (hostPart.isBlank() || hostPart.any { it.isWhitespace() }) return null
        val noTrailingSlash = trimmed.trimEnd('/')
        return if (noTrailingSlash.lowercase().endsWith("/chat/completions")) {
            noTrailingSlash
        } else {
            "$noTrailingSlash/chat/completions"
        }
    }

    fun isCustomConfigUsable(config: CustomAiConfig): Boolean {
        if (config.baseUrl.trim().equals(NATIVE_GEMINI_URL, ignoreCase = true)) {
            return config.apiKey.trim().isNotEmpty()
        }
        val url = normalizeChatCompletionsUrl(config.baseUrl) ?: return false
        return if (url.lowercase().startsWith("https://")) {
            config.apiKey.trim().isNotEmpty()
        } else {
            // Allow empty API key on local HTTP gateways (e.g. Ollama / LM Studio)
            true
        }
    }

    private fun buildCustomProviderSpec(custom: CustomAiConfig, forVision: Boolean): AiProviderSpec? {
        if (!isCustomConfigUsable(custom)) return null
        val cleanKey = custom.apiKey.trim()
        if (custom.baseUrl.trim().equals(NATIVE_GEMINI_URL, ignoreCase = true)) {
            val vModel = custom.visionModel.trim().ifBlank { "gemini-2.5-flash" }
            val cModel = custom.chatModel.trim().ifBlank { vModel }
            val activeModel = if (forVision) vModel else cModel
            return AiProviderSpec(
                name = "Custom Gemini ($activeModel)",
                group = "CUSTOM",
                apiKey = cleanKey,
                endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$activeModel:generateContent?key=$cleanKey",
                visionModel = vModel,
                chatModel = cModel,
                isGemini = true,
            )
        }
        val endpoint = normalizeChatCompletionsUrl(custom.baseUrl) ?: return null
        return AiProviderSpec(
            name = "Custom OpenAI",
            group = "CUSTOM",
            apiKey = cleanKey,
            endpoint = endpoint,
            visionModel = custom.visionModel.trim().ifBlank { "qwen-vl-max" },
            chatModel = custom.chatModel.trim().ifBlank { "deepseek-chat" },
        )
    }

    fun resolveVisionProviders(
        priority: SettingsManager.AiProvider,
        offlineOnly: Boolean,
        custom: CustomAiConfig,
        keys: BuildAiKeys,
        blockedGroups: Set<String>,
    ): List<AiProviderSpec> {
        if (offlineOnly) return emptyList()

        val groups = LinkedHashMap<String, List<AiProviderSpec>>()

        if ("CUSTOM" !in blockedGroups) {
            buildCustomProviderSpec(custom, forVision = true)?.let { groups["CUSTOM"] = listOf(it) }
        }

        val qwenKey = keys.qwenKey.trim()
        if (qwenKey.length > 10 && "QWEN" !in blockedGroups) {
            groups["QWEN"] = listOf("qwen-vl-max", "qwen2.5-vl-72b-instruct").map { model ->
                AiProviderSpec(
                    name = "Qwen ($model)",
                    group = "QWEN",
                    apiKey = qwenKey,
                    endpoint = QWEN_CHAT_COMPLETIONS_URL,
                    visionModel = model,
                    chatModel = "qwen-plus",
                )
            }
        }

        val hunyuanKey = keys.hunyuanKey.trim()
        if (hunyuanKey.length > 10 && "HUNYUAN" !in blockedGroups) {
            groups["HUNYUAN"] = listOf("hunyuan-vision", "hunyuan-turbo-vision").map { model ->
                AiProviderSpec(
                    name = "Hunyuan ($model)",
                    group = "HUNYUAN",
                    apiKey = hunyuanKey,
                    endpoint = HUNYUAN_CHAT_COMPLETIONS_URL,
                    visionModel = model,
                    chatModel = "hunyuan-turbos-latest",
                )
            }
        }

        val geminiKey = keys.geminiKey.trim()
        if (geminiKey.length > 10 && "GEMINI" !in blockedGroups) {
            groups["GEMINI"] = listOf(
                AiProviderSpec(
                    name = "Gemini-2.5",
                    group = "GEMINI",
                    apiKey = geminiKey,
                    endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$geminiKey",
                    visionModel = "gemini-2.5-flash",
                    chatModel = "gemini-2.5-flash",
                    isGemini = true,
                ),
                AiProviderSpec(
                    name = "Gemini-2.0",
                    group = "GEMINI",
                    apiKey = geminiKey,
                    endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$geminiKey",
                    visionModel = "gemini-2.0-flash",
                    chatModel = "gemini-2.0-flash",
                    isGemini = true,
                ),
            )
        }

        val grokKey = keys.grokKey.trim()
        if (grokKey.length > 10 && "GROK" !in blockedGroups) {
            groups["GROK"] = listOf("grok-4.3", "grok-4.20-0309-non-reasoning").map { model ->
                AiProviderSpec(
                    name = "Grok ($model)",
                    group = "GROK",
                    apiKey = grokKey,
                    endpoint = GROK_CHAT_COMPLETIONS_URL,
                    visionModel = model,
                    chatModel = "grok-4.3",
                )
            }
        }

        val defaultOrder = listOf("CUSTOM", "QWEN", "HUNYUAN", "GEMINI", "GROK")
        return orderProviders(groups, defaultOrder, priority)
    }

    fun resolveChatProviders(
        priority: SettingsManager.AiProvider,
        offlineOnly: Boolean,
        custom: CustomAiConfig,
        keys: BuildAiKeys,
        blockedGroups: Set<String>,
    ): List<AiProviderSpec> {
        if (offlineOnly) return emptyList()

        val groups = LinkedHashMap<String, List<AiProviderSpec>>()

        if ("CUSTOM" !in blockedGroups) {
            buildCustomProviderSpec(custom, forVision = false)?.let { groups["CUSTOM"] = listOf(it) }
        }

        val deepseekKey = keys.deepseekKey.trim()
        if (deepseekKey.length > 10 && "DEEPSEEK" !in blockedGroups) {
            groups["DEEPSEEK"] = listOf(
                AiProviderSpec(
                    name = "DeepSeek",
                    group = "DEEPSEEK",
                    apiKey = deepseekKey,
                    endpoint = DEEPSEEK_CHAT_COMPLETIONS_URL,
                    visionModel = "deepseek-chat",
                    chatModel = "deepseek-chat",
                ),
            )
        }

        val qwenKey = keys.qwenKey.trim()
        if (qwenKey.length > 10 && "QWEN" !in blockedGroups) {
            groups["QWEN"] = listOf(
                AiProviderSpec(
                    name = "Qwen",
                    group = "QWEN",
                    apiKey = qwenKey,
                    endpoint = QWEN_CHAT_COMPLETIONS_URL,
                    visionModel = "qwen-vl-max",
                    chatModel = "qwen-plus",
                ),
            )
        }

        val hunyuanKey = keys.hunyuanKey.trim()
        if (hunyuanKey.length > 10 && "HUNYUAN" !in blockedGroups) {
            groups["HUNYUAN"] = listOf(
                AiProviderSpec(
                    name = "Hunyuan",
                    group = "HUNYUAN",
                    apiKey = hunyuanKey,
                    endpoint = HUNYUAN_CHAT_COMPLETIONS_URL,
                    visionModel = "hunyuan-vision",
                    chatModel = "hunyuan-turbos-latest",
                ),
            )
        }

        val geminiKey = keys.geminiKey.trim()
        if (geminiKey.length > 10 && "GEMINI" !in blockedGroups) {
            groups["GEMINI"] = listOf(
                AiProviderSpec(
                    name = "Gemini",
                    group = "GEMINI",
                    apiKey = geminiKey,
                    endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$geminiKey",
                    visionModel = "gemini-2.0-flash",
                    chatModel = "gemini-2.0-flash",
                    isGemini = true,
                ),
            )
        }

        val grokKey = keys.grokKey.trim()
        if (grokKey.length > 10 && "GROK" !in blockedGroups) {
            groups["GROK"] = listOf(
                AiProviderSpec(
                    name = "Grok",
                    group = "GROK",
                    apiKey = grokKey,
                    endpoint = GROK_CHAT_COMPLETIONS_URL,
                    visionModel = "grok-4.3",
                    chatModel = "grok-4.3",
                ),
            )
        }

        val defaultOrder = listOf("CUSTOM", "DEEPSEEK", "QWEN", "HUNYUAN", "GEMINI", "GROK")
        return orderProviders(groups, defaultOrder, priority)
    }

    private fun orderProviders(
        groups: Map<String, List<AiProviderSpec>>,
        defaultOrder: List<String>,
        priority: SettingsManager.AiProvider,
    ): List<AiProviderSpec> {
        val preferredGroup = when (priority) {
            SettingsManager.AiProvider.CUSTOM -> "CUSTOM"
            SettingsManager.AiProvider.QWEN -> "QWEN"
            SettingsManager.AiProvider.HUNYUAN -> "HUNYUAN"
            SettingsManager.AiProvider.GEMINI -> "GEMINI"
            SettingsManager.AiProvider.GROK -> "GROK"
            SettingsManager.AiProvider.AUTO_RF -> null
        }
        val order = if (preferredGroup != null) {
            listOf(preferredGroup) + defaultOrder.filter { it != preferredGroup }
        } else {
            defaultOrder
        }
        return order.flatMap { group -> groups[group].orEmpty() }
    }
}
