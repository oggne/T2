package com.retail.shelf.data.vision

/**
 * Чистый Kotlin CTC-декодер и валидатор для модели PaddleOCR PP-OCRv5 East Slavic (`eslav`).
 */
object CyrillicOcrDecoder {

    data class DecodedLine(
        val text: String,
        val confidence: Float,
    )

    fun buildVocab(dictLines: List<String>): List<String> {
        val out = ArrayList<String>(dictLines.size + 2)
        out.add("") // CTC blank index 0
        for (line in dictLines) {
            out.add(line.trimEnd('\r', '\n'))
        }
        out.add(" ") // PaddleOCR trailing space class
        return out
    }

    fun decodeCtc(
        probsFlat: FloatArray,
        seqLen: Int,
        numClasses: Int,
        vocab: List<String>,
    ): DecodedLine {
        if (seqLen <= 0 || numClasses <= 1 || probsFlat.size < seqLen * numClasses) {
            return DecodedLine("", 0f)
        }

        val sb = StringBuilder()
        var prevIdx = -1
        var confSum = 0f
        var confCount = 0

        for (t in 0 until seqLen) {
            val rowOff = t * numClasses
            var bestIdx = 0
            var bestProb = Float.NEGATIVE_INFINITY
            for (c in 0 until numClasses) {
                val p = probsFlat[rowOff + c]
                if (p > bestProb) {
                    bestProb = p
                    bestIdx = c
                }
            }
            if (bestIdx != 0 && bestIdx != prevIdx && bestIdx < vocab.size) {
                sb.append(vocab[bestIdx])
                if (bestProb.isFinite()) {
                    confSum += bestProb.coerceIn(0f, 1f)
                    confCount++
                }
            }
            prevIdx = bestIdx
        }

        val meanConf = if (confCount > 0) confSum / confCount else 0f
        return DecodedLine(sb.toString().trim(), meanConf)
    }

    fun isReadableRussianLine(text: String, confidence: Float): Boolean {
        if (confidence < 0.62f) return false
        val trimmed = text.trim()
        if (trimmed.length < 2) return false

        var hasCyrillic = false
        var alnumCount = 0
        var nonSpaceCount = 0
        for (ch in trimmed) {
            if (!ch.isWhitespace()) {
                nonSpaceCount++
            }
            if (ch in '\u0400'..'\u04FF') {
                hasCyrillic = true
                alnumCount++
            } else if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9') {
                alnumCount++
            }
        }
        if (alnumCount < 2) return false
        if (nonSpaceCount > 0 && alnumCount * 2 < nonSpaceCount) return false
        return hasCyrillic || alnumCount >= 3
    }
}
