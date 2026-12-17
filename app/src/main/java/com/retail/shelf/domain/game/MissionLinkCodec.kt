package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.TargetManager.Department
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Pure-Kotlin encoder/decoder for serverless shareable T2 shopping missions.
 * Encodes target items, budget, sender, and optional note into a compact URL-safe token:
 * - "z<base64url>" = RFC 1951 raw deflate + Base64Url (no padding)
 * - "u<base64url>" = UTF-8 + Base64Url (universal browser fallback)
 */
object MissionLinkCodec {

    data class SharedMissionItem(
        val name: String,
        val quantity: Float = 1f,
        val price: Float = 0f,
        val department: Department = Department.UNKNOWN,
    )

    data class SharedMissionPayload(
        val title: String,
        val sender: String = "Командование",
        val note: String = "",
        val budget: Float = 0f,
        val items: List<SharedMissionItem>,
    )

    private const val MAX_INFLATED_BYTES = 32 * 1024

    private val MARKER_REGEX = Regex("""T2MISSION:([zu][A-Za-z0-9_-]{8,})""")
    private val QUERY_M_REGEX = Regex("""(?:[?&#]|^)m=([zu][A-Za-z0-9_-]{8,})""")
    private val REFERRER_T2M_REGEX = Regex("""(?:^|[?&#])t2m=([zu][A-Za-z0-9_-]{8,})""")

    fun encode(payload: SharedMissionPayload): String {
        val sb = StringBuilder()
        sb.append("v1|")
            .append(escapeField(payload.title.ifBlank { "Миссия: Покупки" }))
            .append('|')
            .append(escapeField(payload.sender.ifBlank { "Командование" }))
            .append('|')
            .append(payload.budget.toInt().coerceAtLeast(0))
            .append('|')
            .append(escapeField(payload.note))

        for (item in payload.items) {
            val cleanName = item.name.trim()
            if (cleanName.isEmpty()) continue
            val qtyStr = if (item.quantity % 1f == 0f) {
                item.quantity.toInt().coerceAtLeast(1).toString()
            } else {
                item.quantity.toString()
            }
            sb.append('\n')
                .append(escapeField(cleanName))
                .append('|')
                .append(qtyStr)
                .append('|')
                .append(item.price.toInt().coerceAtLeast(0))
                .append('|')
                .append(item.department.name)
        }

        val rawBytes = sb.toString().toByteArray(Charsets.UTF_8)
        val compressed = deflateRaw(rawBytes)
        return "z" + Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
    }

    fun decodeToken(token: String): SharedMissionPayload? {
        val clean = token.trim()
        if (clean.length < 10) return null

        val prefix = clean[0]
        val body = clean.substring(1)
        val wireText = runCatching {
            val decodedBytes = Base64.getUrlDecoder().decode(body)
            when (prefix) {
                'z' -> inflateRaw(decodedBytes).toString(Charsets.UTF_8)
                'u' -> decodedBytes.toString(Charsets.UTF_8)
                else -> return null
            }
        }.getOrNull() ?: return null

        val lines = wireText.split('\n').filter { it.isNotEmpty() }
        if (lines.size < 2) return null

        val headerParts = splitEscaped(lines[0])
        if (headerParts.size < 5 || headerParts[0] != "v1") return null

        val title = unescapeField(headerParts[1]).ifBlank { "Миссия: Покупки" }
        val sender = unescapeField(headerParts[2]).ifBlank { "Командование" }
        val budget = headerParts[3].toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
        val note = unescapeField(headerParts[4])

        val items = ArrayList<SharedMissionItem>()
        for (i in 1 until lines.size) {
            val parts = splitEscaped(lines[i])
            if (parts.isEmpty()) continue
            val name = unescapeField(parts[0]).trim()
            if (name.isEmpty()) continue
            val qty = parts.getOrNull(1)?.replace(',', '.')?.toFloatOrNull()?.coerceIn(0.1f, 999f) ?: 1f
            val price = parts.getOrNull(2)?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
            val dept = parts.getOrNull(3)?.let { d ->
                runCatching { Department.valueOf(d) }.getOrNull()
            } ?: Department.UNKNOWN
            items.add(SharedMissionItem(name = name, quantity = qty, price = price, department = dept))
        }

        if (items.isEmpty()) return null
        return SharedMissionPayload(
            title = title,
            sender = sender,
            note = note,
            budget = budget,
            items = items,
        )
    }

    fun buildDeepLink(payload: SharedMissionPayload, webBaseUrl: String? = null): String {
        val token = encode(payload)
        val trimmedWeb = webBaseUrl?.trim().orEmpty()
        return if (trimmedWeb.startsWith("http://", ignoreCase = true) ||
            trimmedWeb.startsWith("https://", ignoreCase = true)
        ) {
            val base = trimmedWeb.trimEnd('/')
            val sep = if ('?' in base) '&' else '?'
            "$base${sep}m=$token"
        } else {
            "t2mission://mission?m=$token"
        }
    }

    fun buildShareMessage(payload: SharedMissionPayload, webBaseUrl: String? = null): String {
        val token = encode(payload)
        val link = buildDeepLink(payload, webBaseUrl)
        return buildString {
            appendLine("🔴 КИБЕР-ДИРЕКТИВА // ${payload.title.uppercase()}")
            appendLine("От: ${payload.sender}")
            if (payload.note.isNotBlank()) {
                appendLine("Заметка: ${payload.note}")
            }
            if (payload.budget > 0f) {
                appendLine("Лимит бюджета: ${payload.budget.toInt()} ₽")
            }
            appendLine()
            payload.items.forEachIndexed { idx, item ->
                val qtyStr = if (item.quantity > 1f) " ×${item.quantity.toInt()}" else ""
                val priceStr = if (item.price > 0f) " (~${item.price.toInt()} ₽)" else ""
                appendLine("${idx + 1}. ${item.name}$qtyStr$priceStr")
            }
            appendLine()
            appendLine("Открыть миссию: $link")
            append("Код быстрого импорта: T2MISSION:$token")
        }
    }

    fun extractToken(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val candidates = buildList {
            add(trimmed)
            if ('%' in trimmed) {
                runCatching { URLDecoder.decode(trimmed, "UTF-8") }.getOrNull()?.let { add(it) }
            }
        }

        for (text in candidates) {
            MARKER_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
            QUERY_M_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
            REFERRER_T2M_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    fun extractFromAnyTextOrUri(raw: String): SharedMissionPayload? {
        val token = extractToken(raw) ?: return null
        return decodeToken(token)
    }

    private fun escapeField(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("|", "\\p")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun unescapeField(escaped: String): String {
        val sb = StringBuilder(escaped.length)
        var i = 0
        while (i < escaped.length) {
            val ch = escaped[i]
            if (ch == '\\' && i + 1 < escaped.length) {
                when (escaped[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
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

    private fun splitEscaped(line: String): List<String> = line.split('|')

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buffer = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflateRaw(input: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    if (out.size() + count > MAX_INFLATED_BYTES) {
                        error("Mission payload too large")
                    }
                    out.write(buffer, 0, count)
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
