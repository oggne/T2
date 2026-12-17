package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.retail.shelf.domain.model.TrackedShelfItem
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-shelf Set-of-Mark (SoM) multi-target scanner:
 * 1) Selects up to [maxCandidates] tracked shelf items and renders numbered badges [1..N] onto
 *    the frame snapshot so a single VLM call identifies ALL matching shopping-list targets at once.
 * 2) Pure-Kotlin JSON parser extracts `found` items (with `id` and/or normalized `box_2d`)
 *    without depending on Android `org.json` so unit tests run directly on the JVM.
 */
object ShelfSetOfMarkScanner {

    data class MarkedCandidate(
        val markId: Int,
        val trackId: Int,
        val box: ObjectTrackerAndMatcher.Box2D,
        val appearance: FloatArray?,
    )

    data class ShelfMatchItem(
        val markId: Int?,
        val productName: String,
        val brand: String,
        val variant: String,
        val size: String,
        val price: Float?,
        val matchedTargetName: String,
        val normBox: ObjectTrackerAndMatcher.Box2D?,
        val confidence: String,
    )

    data class ParsedShelfResponse(
        val items: List<ShelfMatchItem>,
        val shelfSummary: String?,
    )

    fun selectShelfCandidates(
        tracks: List<ObjectTrackerAndMatcher.PureTrackSnapshot>,
        frameW: Int,
        frameH: Int,
        maxCandidates: Int = 12,
    ): List<MarkedCandidate> {
        if (frameW <= 0 || frameH <= 0 || maxCandidates <= 0) return emptyList()
        val minW = frameW * 0.04f
        val minH = frameH * 0.04f
        val rowBucketH = max(24f, frameH / 5f)

        val eligible = tracks
            .filter { !it.isPerson && it.box.width >= minW && it.box.height >= minH }
            .sortedWith(
                compareBy<ObjectTrackerAndMatcher.PureTrackSnapshot> { it.matchedTarget != null }
                    .thenBy { (it.box.centerY / rowBucketH).toInt() }
                    .thenBy { it.box.centerX },
            )
            .take(maxCandidates)

        return eligible.mapIndexed { idx, t ->
            MarkedCandidate(
                markId = idx + 1,
                trackId = t.trackId,
                box = t.box,
                appearance = null,
            )
        }
    }

    fun selectShelfCandidatesFromTracked(
        items: List<TrackedShelfItem>,
        frameW: Int,
        frameH: Int,
        appearances: Map<Int, FloatArray?>,
        maxCandidates: Int = 12,
    ): List<MarkedCandidate> {
        if (frameW <= 0 || frameH <= 0 || maxCandidates <= 0) return emptyList()
        val minW = frameW * 0.04f
        val minH = frameH * 0.04f
        val rowBucketH = max(24f, frameH / 5f)

        val eligible = items
            .filter { !it.isPerson && it.boundingBox.width() >= minW && it.boundingBox.height() >= minH }
            .sortedWith(
                compareBy<TrackedShelfItem> { it.matchedTarget != null }
                    .thenBy { (it.boundingBox.centerY() / rowBucketH).toInt() }
                    .thenBy { it.boundingBox.centerX() },
            )
            .take(maxCandidates)

        return eligible.mapIndexed { idx, t ->
            MarkedCandidate(
                markId = idx + 1,
                trackId = t.trackId,
                box = ObjectTrackerAndMatcher.Box2D.fromRectF(t.boundingBox),
                appearance = appearances[t.trackId],
            )
        }
    }

    fun buildShelfPrompt(
        shoppingTargets: List<String>,
        candidatesCount: Int,
    ): String {
        val targetsText = if (shoppingTargets.isEmpty()) {
            "Список покупок пуст — назови до 4 главных товаров на полке"
        } else {
            shoppingTargets.joinToString(", ")
        }
        val markerHint = if (candidatesCount > 0) {
            "На изображении некоторые упаковки отмечены красными номерами [1]..[$candidatesCount]. " +
                "Если подходящий товар отмечен номером, обязательно укажи его \"id\". Если товар есть в списке, но не пронумерован — укажи \"id\": null и точные координаты \"box_2d\": [ymin, xmin, ymax, xmax] в масштабе 0..1000."
        } else {
            "Укажи точные координаты каждого найденного товара в \"box_2d\": [ymin, xmin, ymax, xmax] в масштабе 0..1000."
        }

        return """
            You are a high-precision Russian retail shelf scanner for AR glasses.
            Inspect the ENTIRE store shelf photo carefully and find ALL products visible on the shelf that match ANY item in USER SHOPPING LIST.

            USER SHOPPING LIST: [$targetsText]

            INSTRUCTIONS:
            1. $markerHint
            2. Match carefully by real Russian package labels, graphics, and nearby price tags. Never invent items from the list if they are not actually on this shelf!
            3. STRICT PRICE RULE: Set "price" > 0 ONLY when a physical price tag for that product is clearly readable in the photo. If no price tag is visible, you MUST return "price": 0. NEVER guess or estimate average prices!
            4. Return ALL matching items visible simultaneously (up to 6 items).
            5. Return ONLY valid JSON:
            {
              "shelf_summary": "Коротко какой это отдел/полка на русском (2-5 слов)",
              "found": [
                {
                  "id": 1,
                  "product_name": "Точное название товара на русском",
                  "brand": "Бренд или пустая строка",
                  "variant": "Вкус/жирность или пустая строка",
                  "size": "Вес/объем (например 950 мл) или пустая строка",
                  "price": 0,
                  "matched_target": "Точное название из USER SHOPPING LIST",
                  "box_2d": [ymin, xmin, ymax, xmax],
                  "confidence": "High/Medium/Low"
                }
              ]
            }
        """.trimIndent()
    }

    fun mapNormBoxToFrame(
        normBox: ObjectTrackerAndMatcher.Box2D,
        frameW: Int,
        frameH: Int,
    ): ObjectTrackerAndMatcher.Box2D {
        val l = (normBox.left / 1000f * frameW).coerceIn(0f, frameW.toFloat())
        val t = (normBox.top / 1000f * frameH).coerceIn(0f, frameH.toFloat())
        val r = (normBox.right / 1000f * frameW).coerceIn(l, frameW.toFloat())
        val b = (normBox.bottom / 1000f * frameH).coerceIn(t, frameH.toFloat())
        return ObjectTrackerAndMatcher.Box2D(l, t, r, b)
    }

    fun renderAnnotatedShelfBitmap(
        source: Bitmap,
        candidates: List<MarkedCandidate>,
        maxDim: Int = 960,
    ): Bitmap {
        val longest = max(source.width, source.height).coerceAtLeast(1)
        val scale = if (longest > maxDim) maxDim.toFloat() / longest.toFloat() else 1f
        val dstW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (source.height * scale).roundToInt().coerceAtLeast(1)

        val out = if (scale != 1f) {
            Bitmap.createScaledBitmap(source, dstW, dstH, true)
                .copy(Bitmap.Config.ARGB_8888, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (candidates.isEmpty()) return out

        val canvas = Canvas(out)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 59, 48)
            style = Paint.Style.STROKE
            strokeWidth = max(2f, dstW / 320f)
        }
        val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(205, 16, 4, 4)
            style = Paint.Style.FILL
        }
        val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 82, 72)
            style = Paint.Style.STROKE
            strokeWidth = max(1.8f, dstW / 360f)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = max(18f, dstW * 0.025f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent

        for (cand in candidates) {
            val l = cand.box.left * scale
            val t = cand.box.top * scale
            val r = cand.box.right * scale
            val b = cand.box.bottom * scale
            canvas.drawRect(l, t, r, b, boxPaint)

            val label = "[${cand.markId}]"
            val tw = textPaint.measureText(label) + 12f
            val th = textH + 6f
            // Anchor badge at top-left corner so centered package logos & brand names stay readable
            val badgeLeft = (l + 2f).coerceIn(2f, max(2f, dstW - tw - 2f))
            val badgeTop = (t + 2f).coerceIn(2f, max(2f, dstH - th - 2f))
            val badgeRect = RectF(badgeLeft, badgeTop, badgeLeft + tw, badgeTop + th)
            canvas.drawRoundRect(badgeRect, 5f, 5f, badgeFillPaint)
            canvas.drawRoundRect(badgeRect, 5f, 5f, badgeBorderPaint)
            canvas.drawText(label, badgeLeft + tw * 0.5f, badgeTop - fm.ascent + 3f, textPaint)
        }

        return out
    }

    fun parseShelfResponse(raw: String): ParsedShelfResponse {
        val cleaned = raw
            .replace("```json", "")
            .replace("```", "")
            .trim()
        if (cleaned.isEmpty()) return ParsedShelfResponse(emptyList(), null)

        val summary = extractJsonStringField(cleaned, "shelf_summary")
        val foundSlice = extractJsonArraySlice(cleaned, "found")
            ?: if (cleaned.startsWith("[")) cleaned else return ParsedShelfResponse(emptyList(), summary)

        val objStrings = splitTopLevelObjects(foundSlice)
        val items = objStrings.mapNotNull { obj ->
            val name = extractJsonStringField(obj, "product_name")?.trim().orEmpty()
            val matchedTarget = extractJsonStringField(obj, "matched_target")?.trim().orEmpty()
            if (name.isBlank() && matchedTarget.isBlank()) return@mapNotNull null

            val markId = extractJsonNumberField(obj, "id")?.toInt()?.takeIf { it > 0 }
            val brand = extractJsonStringField(obj, "brand")
                ?.takeUnless { it.equals("Неизвестно", true) || it.equals("null", true) }
                .orEmpty()
            val variant = extractJsonStringField(obj, "variant")
                ?.takeUnless { it.equals("Стандарт", true) || it.equals("null", true) }
                .orEmpty()
            val size = extractJsonStringField(obj, "size")
                ?.takeUnless { it.equals("Неизвестно", true) || it.equals("null", true) }
                .orEmpty()
            val price = extractJsonNumberField(obj, "price")?.toFloat()?.takeIf { it > 0f }
            val confidence = extractJsonStringField(obj, "confidence")?.trim().orEmpty().ifBlank { "Medium" }
            val normBox = extractBox2D(obj)

            ShelfMatchItem(
                markId = markId,
                productName = name.ifBlank { matchedTarget },
                brand = brand,
                variant = variant,
                size = size,
                price = price,
                matchedTargetName = matchedTarget,
                normBox = normBox,
                confidence = confidence,
            )
        }

        return ParsedShelfResponse(items = items, shelfSummary = summary)
    }

    private fun extractJsonArraySlice(json: String, key: String): String? {
        val keyIdx = findJsonKeyValueStart(json, key) ?: return null
        val arrStart = json.indexOf('[', keyIdx)
        if (arrStart == -1) return null
        var depth = 0
        var inStr = false
        var escaped = false
        for (i in arrStart until json.length) {
            val ch = json[i]
            if (inStr) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inStr = false
                }
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) return json.substring(arrStart, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun splitTopLevelObjects(arraySlice: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var objStart = -1
        var inStr = false
        var escaped = false
        for (i in arraySlice.indices) {
            val ch = arraySlice[i]
            if (inStr) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inStr = false
                }
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> {
                        if (depth == 0) objStart = i
                        depth++
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && objStart >= 0) {
                            out.add(arraySlice.substring(objStart, i + 1))
                            objStart = -1
                        }
                    }
                }
            }
        }
        return out
    }

    private fun findJsonKeyValueStart(json: String, key: String): Int? {
        val pattern = Regex(""""$key"\s*:\s*""")
        val m = pattern.find(json) ?: return null
        return m.range.last + 1
    }

    private fun extractJsonStringField(json: String, key: String): String? {
        var idx = findJsonKeyValueStart(json, key) ?: return null
        while (idx < json.length && json[idx].isWhitespace()) idx++
        if (idx >= json.length || json[idx] != '"') return null
        idx++
        val sb = StringBuilder()
        var escaped = false
        while (idx < json.length) {
            val ch = json[idx]
            if (escaped) {
                when (ch) {
                    '"', '\\', '/' -> sb.append(ch)
                    'n' -> sb.append('\n')
                    't' -> sb.append(' ')
                    else -> sb.append(ch)
                }
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                return sb.toString()
            } else {
                sb.append(ch)
            }
            idx++
        }
        return sb.toString()
    }

    private fun extractJsonNumberField(json: String, key: String): Double? {
        var idx = findJsonKeyValueStart(json, key) ?: return null
        while (idx < json.length && json[idx].isWhitespace()) idx++
        if (idx >= json.length || json.startsWith("null", idx)) return null
        if (json[idx] == '"') idx++
        while (idx < json.length && (json[idx].isWhitespace() || json[idx] == '#' || json[idx] == '[')) {
            idx++
        }
        val numMatch = Regex("""-?\d+(?:[.,]\d+)?""").find(json, idx) ?: return null
        if (numMatch.range.first != idx) return null
        return numMatch.value.replace(',', '.').toDoubleOrNull()
    }

    private fun extractBox2D(objJson: String): ObjectTrackerAndMatcher.Box2D? {
        val slice = extractJsonArraySlice(objJson, "box_2d") ?: return null
        val nums = Regex("""-?\d+(?:\.\d+)?""").findAll(slice)
            .mapNotNull { it.value.toFloatOrNull() }
            .toList()
        if (nums.size < 4) return null
        val ymin = nums[0].coerceIn(0f, 1000f)
        val xmin = nums[1].coerceIn(0f, 1000f)
        val ymax = nums[2].coerceIn(ymin, 1000f)
        val xmax = nums[3].coerceIn(xmin, 1000f)
        if (xmax - xmin < 10f || ymax - ymin < 10f) return null
        return ObjectTrackerAndMatcher.Box2D(xmin, ymin, xmax, ymax)
    }
}
