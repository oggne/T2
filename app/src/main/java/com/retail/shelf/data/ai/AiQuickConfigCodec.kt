package com.retail.shelf.data.ai

import java.util.Base64

/**
 * Pure-Kotlin helper for:
 * 1) Detecting AI provider presets from API key prefixes.
 * 2) Encoding/decoding compact QR transfer payloads ("t2ai://cfg?d=...") for INMO Air 3.
 * 3) Formatting human-friendly ping/error diagnostics.
 */
object AiQuickConfigCodec {

    data class DetectedKeyResult(
        val preset: AiEndpointResolver.AiGatewayPreset,
        val isAmbiguous: Boolean,
    )

    data class QrAiConfig(
        val presetId: String,
        val baseUrl: String,
        val apiKey: String,
        val visionModel: String,
        val chatModel: String,
    )

    const val QR_PREFIX = "t2ai://cfg?d="

    fun detectPresetByKey(rawKey: String): DetectedKeyResult? {
        val clean = rawKey.trim()
        if (clean.length < 10) return null

        val findPreset: (String) -> AiEndpointResolver.AiGatewayPreset? = { id ->
            AiEndpointResolver.presets.firstOrNull { it.id == id }
        }

        return when {
            clean.startsWith("AIza") && clean.length >= 20 ->
                findPreset("GEMINI")?.let { DetectedKeyResult(it, isAmbiguous = false) }
            clean.startsWith("xai-") && clean.length >= 12 ->
                findPreset("GROK")?.let { DetectedKeyResult(it, isAmbiguous = false) }
            clean.startsWith("sk-or-vv-") && clean.length >= 12 ->
                findPreset("VSEGPT")?.let { DetectedKeyResult(it, isAmbiguous = false) }
            clean.startsWith("sk-or-v1-") && clean.length >= 12 ->
                findPreset("OPENROUTER")?.let { DetectedKeyResult(it, isAmbiguous = false) }
            clean.startsWith("sk-") && clean.length >= 12 ->
                findPreset("PROXYAPI")?.let { DetectedKeyResult(it, isAmbiguous = true) }
            else -> null
        }
    }

    fun encodeQrPayload(config: QrAiConfig): String {
        val raw = listOf(
            "v1",
            escapeField(config.presetId.trim()),
            escapeField(config.baseUrl.trim()),
            escapeField(config.apiKey.trim()),
            escapeField(config.visionModel.trim()),
            escapeField(config.chatModel.trim()),
        ).joinToString("\n")
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))
        return "$QR_PREFIX$encoded"
    }

    fun decodeQrPayload(raw: String): QrAiConfig? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(QR_PREFIX)) return null
        val encoded = trimmed.removePrefix(QR_PREFIX).trim()
        if (encoded.isEmpty()) return null

        val text = runCatching {
            Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8)
        }.getOrNull() ?: return null

        val lines = text.split('\n')
        if (lines.size < 6 || lines[0] != "v1") return null

        val presetId = unescapeField(lines[1]).ifBlank { "CUSTOM" }
        val baseUrl = unescapeField(lines[2]).trim()
        val apiKey = unescapeField(lines[3]).trim()
        val visionModel = unescapeField(lines[4]).trim()
        val chatModel = unescapeField(lines[5]).trim()
        if (baseUrl.isBlank()) return null

        return QrAiConfig(
            presetId = presetId,
            baseUrl = baseUrl,
            apiKey = apiKey,
            visionModel = visionModel.ifBlank { "qwen-vl-max" },
            chatModel = chatModel.ifBlank { "deepseek-chat" },
        )
    }

    fun formatFriendlyConnectivityStatus(
        ok: Boolean,
        latencyMs: Long,
        replyOrError: String,
    ): String {
        if (ok) {
            return "✅ ГОТОВО (${latencyMs} мс): ${replyOrError.trim().take(36)}"
        }
        val msg = replyOrError.trim()
        val lower = msg.lowercase()
        return when {
            "402" in lower || "баланс" in lower || "биллинг" in lower || "billing" in lower || "кредит" in lower ->
                "⚠️ Ключ принят, но нужен баланс (HTTP 402)"
            "401" in lower || "неверный api-ключ" in lower || "invalid" in lower ->
                "❌ Неверный API-ключ — проверьте копирование"
            "403" in lower || "timeout" in lower || "timed out" in lower ||
                "unknownhost" in lower || "connect" in lower || "недоступ" in lower || "отклонены" in lower ->
                "🌍 Сервер недоступен (регион/VPN) — выберите ProxyAPI, Qwen или Офлайн"
            else -> "⚠️ ${msg.take(90)}"
        }
    }

    private fun escapeField(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\r", "")
        .replace("\n", "\\n")

    private fun unescapeField(escaped: String): String {
        val sb = StringBuilder(escaped.length)
        var i = 0
        while (i < escaped.length) {
            val ch = escaped[i]
            if (ch == '\\' && i + 1 < escaped.length) {
                when (escaped[i + 1]) {
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    else -> sb.append(escaped[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
