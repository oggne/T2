package com.retail.shelf.data.vision

/**
 * Pure-Kotlin offline normalizer that decodes Latin-script OCR misreads of Cyrillic
 * Russian shelf labels, store signage, weights, and price tags (e.g. "MOJIOKO" -> "молоко",
 * "KACCA" -> "касса", "OBOLLI" -> "овощи", "930 MJI" -> "930 мл", "450 r" -> "450 г").
 */
object CyrillicOcrNormalizer {

    private val MULTI_LOOKALIKES: List<Pair<String, String>> = listOf(
        "lli" to "щи",
        "llu" to "щи",
        "shch" to "щ",
        "mji" to "мл",
        "mjl" to "мл",
        "ji" to "л",
        "j1" to "л",
        "bi" to "ы",
        "bl" to "ы",
        "b1" to "ы",
        "ll" to "щ",
        "io" to "ло",
    )

    private val CHAR_LOOKALIKES: Map<Char, Char> = mapOf(
        'a' to 'а',
        'b' to 'в',
        'c' to 'с',
        'e' to 'е',
        'h' to 'н',
        'k' to 'к',
        'm' to 'м',
        'n' to 'п',
        'o' to 'о',
        'p' to 'р',
        'r' to 'г',
        't' to 'т',
        'u' to 'и',
        'w' to 'ш',
        'x' to 'х',
        'y' to 'у',
        'i' to 'и',
        'l' to 'л',
        'd' to 'д',
        'v' to 'в',
        'z' to 'з',
        's' to 'с',
        'g' to 'г',
        'f' to 'ф',
        '0' to 'о',
        '3' to 'з',
        '4' to 'ч',
        '6' to 'б',
    )

    private val PHONETIC_DIGRAPHS: List<Pair<String, String>> = listOf(
        "shch" to "щ",
        "zh" to "ж",
        "ch" to "ч",
        "sh" to "ш",
        "ya" to "я",
        "yu" to "ю",
        "yo" to "ё",
        "je" to "е",
        "kh" to "х",
        "ts" to "ц",
    )

    private val PHONETIC_CHARS: Map<Char, Char> = mapOf(
        'a' to 'а',
        'b' to 'б',
        'c' to 'с',
        'd' to 'д',
        'e' to 'е',
        'f' to 'ф',
        'g' to 'г',
        'h' to 'н',
        'i' to 'и',
        'j' to 'ж',
        'k' to 'к',
        'l' to 'л',
        'm' to 'м',
        'n' to 'н',
        'o' to 'о',
        'p' to 'п',
        'q' to 'к',
        'r' to 'р',
        's' to 'с',
        't' to 'т',
        'u' to 'у',
        'v' to 'в',
        'w' to 'в',
        'x' to 'х',
        'y' to 'ы',
        'z' to 'з',
        '4' to 'ч',
        '3' to 'з',
        '6' to 'б',
    )

    private val ML_MISREAD = Regex("""(?<=\d)\s*(?:MJI|MJ1|Mn|Mjl|MJl|mji|mj1)(?![а-яa-z0-9])""")
    private val G_MISREAD = Regex("""(?<=\d)\s*(?:rp|r)(?![а-яa-z0-9])""", RegexOption.IGNORE_CASE)
    private val KG_MISREAD = Regex("""(?<=\d)\s*(?:kr|k[rg])(?![а-яa-z0-9])""", RegexOption.IGNORE_CASE)
    private val L_MISREAD = Regex("""(?<=\d)\s*JI(?![а-яa-z0-9])""")
    private val RUB_MISREAD = Regex("""(?<=\d)\s*(?:py6|pyb|pyp|P)(?![а-яa-z0-9])""")

    fun normalizeUnitsAndCurrency(raw: String): String {
        if (raw.isBlank()) return raw
        var out = ML_MISREAD.replace(raw, " мл")
        out = KG_MISREAD.replace(out, " кг")
        out = G_MISREAD.replace(out, " г")
        out = L_MISREAD.replace(out, " л")
        out = RUB_MISREAD.replace(out) { match ->
            val token = match.value.trim()
            if (token.equals("P", ignoreCase = false) || token.length >= 3) " р" else match.value
        }
        return out
    }

    fun decodeLatinLookalikesToCyrillic(raw: String): String {
        if (raw.isBlank()) return ""
        val lower = raw.lowercase()
        val sb = StringBuilder(lower.length)
        var i = 0
        while (i < lower.length) {
            var matchedDigraph = false
            for ((lat, cyr) in MULTI_LOOKALIKES) {
                if (lower.startsWith(lat, i)) {
                    sb.append(cyr)
                    i += lat.length
                    matchedDigraph = true
                    break
                }
            }
            if (!matchedDigraph) {
                val ch = lower[i]
                sb.append(CHAR_LOOKALIKES[ch] ?: ch)
                i++
            }
        }
        return sb.toString()
    }

    fun decodePhoneticToCyrillic(raw: String): String {
        if (raw.isBlank()) return ""
        val lower = raw.lowercase()
        val sb = StringBuilder(lower.length)
        var i = 0
        while (i < lower.length) {
            var matched = false
            for ((lat, cyr) in PHONETIC_DIGRAPHS) {
                if (lower.startsWith(lat, i)) {
                    sb.append(cyr)
                    i += lat.length
                    matched = true
                    break
                }
            }
            if (!matched) {
                val ch = lower[i]
                sb.append(PHONETIC_CHARS[ch] ?: ch)
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Strict display filter preventing garbled Latin-only ML Kit OCR hallucinations
     * (e.g. "MOJIOKO", "XJI6", "B3bIK", "IIPOCT", "r90m", "cH3", "III") from appearing
     * on the HUD or overriding clean object labels.
     */
    fun isReadableDisplayLabel(raw: String): Boolean {
        val cleaned = raw.trim().replace(Regex("""\s+"""), " ")
        if (cleaned.length !in 3..28) return false

        val totalChars = cleaned.length
        val letters = cleaned.count { it.isLetter() }
        if (letters < 3) return false
        val letterOrSpaceCount = cleaned.count { it.isLetter() || it == ' ' || it == '.' || it == '%' || it == '-' }
        if (letterOrSpaceCount.toFloat() / totalChars.toFloat() < 0.75f) return false

        val distinctLetters = cleaned.filter { it.isLetter() }.map { it.lowercaseChar() }.toSet()
        if (distinctLetters.size <= 1) return false

        val tokens = cleaned.split(' ')
        var hasAlphaWord = false
        for (token in tokens) {
            val bare = token.trim('.', ',', ':', ';', '-', '!', '?', '(', ')', '%')
            if (bare.isEmpty()) continue
            val tokenHasLetter = bare.any { it.isLetter() }
            val tokenHasDigit = bare.any { it.isDigit() }
            if (tokenHasLetter && tokenHasDigit) return false

            if (!tokenHasLetter) continue
            hasAlphaWord = true

            val hasLatin = bare.any { it in 'A'..'Z' || it in 'a'..'z' }
            val hasCyrillic = bare.any { it in '\u0400'..'\u04FF' }
            if (hasLatin && hasCyrillic) return false

            // Reject mid-word case jumps like "cH3" or "MoJIoKo" (camelCase OCR noise)
            if (bare.length >= 2) {
                for (i in 1 until bare.length) {
                    if (bare[i].isUpperCase() && bare[i - 1].isLowerCase()) return false
                }
            }

            if (hasLatin) {
                val lower = bare.lowercase()
                if (lower.contains("jio") ||
                    lower.contains("lli") ||
                    lower.contains("llu") ||
                    lower.contains("iip") ||
                    lower.contains("bbi") ||
                    lower.contains("bbl") ||
                    lower.contains("kacc") ||
                    lower.contains("nyct") ||
                    lower.contains("mji") ||
                    lower.contains("mjl")
                ) {
                    return false
                }
            }

            val vowels = bare.count { it.lowercaseChar() in "аеёиоуыэюяaeiouy" }
            if (bare.length >= 4 && vowels.toFloat() / bare.length.toFloat() < 0.20f) {
                return false
            }

            var consonantRun = 0
            for (ch in bare) {
                if (ch.isLetter() && ch.lowercaseChar() !in "аеёиоуыэюяaeiouy") {
                    consonantRun++
                    if (consonantRun >= 5) return false
                } else {
                    consonantRun = 0
                }
            }
        }
        return hasAlphaWord
    }

    /**
     * Expands a single OCR text block into candidate forms (original + lookalike Cyrillic + phonetic Cyrillic).
     */
    fun expandCandidates(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hasLatin = trimmed.any { it in 'A'..'Z' || it in 'a'..'z' }
        val result = LinkedHashSet<String>()
        result.add(trimmed)
        if (hasLatin) {
            result.add(normalizeUnitsAndCurrency(trimmed))
            result.add(decodeLatinLookalikesToCyrillic(trimmed))
            result.add(decodePhoneticToCyrillic(trimmed))
        }
        return result.filter { it.isNotBlank() }
    }
}
