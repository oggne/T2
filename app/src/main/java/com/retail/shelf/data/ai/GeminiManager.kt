package com.retail.shelf.data.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.retail.shelf.BuildConfig
import com.retail.shelf.domain.manager.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

@Singleton
class GeminiManager @Inject constructor() {

    data class ChatMessage(val role: String, val content: String)

    data class ProviderDiagnostic(
        val name: String,
        val configured: Boolean,
        val billingBlocked: Boolean,
        val lastError: String? = null,
    )

    companion object {
        private const val TAG = "GeminiManager"
        private const val MAX_CROP_DIMENSION = 512
        private const val MAX_SHELF_DIMENSION = 960
        private val billingBlockedGroups = ConcurrentHashMap.newKeySet<String>()
        private val lastGroupErrors = ConcurrentHashMap<String, String>()
    }

    // ──────────────────── Provider chain ────────────────────

    private fun currentCustomConfig() = AiEndpointResolver.CustomAiConfig(
        baseUrl = SettingsManager.customAiBaseUrl,
        apiKey = SettingsManager.customAiApiKey,
        visionModel = SettingsManager.customAiVisionModel,
        chatModel = SettingsManager.customAiChatModel,
    )

    private fun currentBuildKeys() = AiEndpointResolver.BuildAiKeys(
        qwenKey = BuildConfig.QWEN_API_KEY,
        hunyuanKey = BuildConfig.HUNYUAN_API_KEY,
        deepseekKey = BuildConfig.DEEPSEEK_API_KEY,
        geminiKey = BuildConfig.GEMINI_API_KEY,
        grokKey = BuildConfig.GROK_API_KEY,
    )

    fun clearBlockedGroups(group: String? = null) {
        if (group == null) {
            billingBlockedGroups.clear()
            lastGroupErrors.clear()
        } else {
            billingBlockedGroups.remove(group)
            lastGroupErrors.remove(group)
        }
    }

    fun hasAvailableVisionProvider(): Boolean = availableVisionProviders().isNotEmpty()

    fun hasAvailableChatProvider(): Boolean = availableChatProviders().isNotEmpty()

    fun getProviderDiagnostics(): List<ProviderDiagnostic> {
        return listOf(
            ProviderDiagnostic(
                name = "CUSTOM",
                configured = AiEndpointResolver.isCustomConfigUsable(currentCustomConfig()),
                billingBlocked = "CUSTOM" in billingBlockedGroups,
                lastError = lastGroupErrors["CUSTOM"],
            ),
            ProviderDiagnostic(
                name = "QWEN",
                configured = BuildConfig.QWEN_API_KEY.trim().length > 10,
                billingBlocked = "QWEN" in billingBlockedGroups,
                lastError = lastGroupErrors["QWEN"],
            ),
            ProviderDiagnostic(
                name = "HUNYUAN",
                configured = BuildConfig.HUNYUAN_API_KEY.trim().length > 10,
                billingBlocked = "HUNYUAN" in billingBlockedGroups,
                lastError = lastGroupErrors["HUNYUAN"],
            ),
            ProviderDiagnostic(
                name = "DEEPSEEK",
                configured = BuildConfig.DEEPSEEK_API_KEY.trim().length > 10,
                billingBlocked = "DEEPSEEK" in billingBlockedGroups,
                lastError = lastGroupErrors["DEEPSEEK"],
            ),
            ProviderDiagnostic(
                name = "GEMINI",
                configured = BuildConfig.GEMINI_API_KEY.trim().length > 10,
                billingBlocked = "GEMINI" in billingBlockedGroups,
                lastError = lastGroupErrors["GEMINI"],
            ),
            ProviderDiagnostic(
                name = "GROK",
                configured = BuildConfig.GROK_API_KEY.trim().length > 10,
                billingBlocked = "GROK" in billingBlockedGroups,
                lastError = lastGroupErrors["GROK"],
            ),
        )
    }

    suspend fun testAiConnectivity(): String {
        if (SettingsManager.isOfflineOnlyMode) {
            return "📴 Режим «Только офлайн» — облако отключено"
        }
        clearBlockedGroups()
        val startMs = System.currentTimeMillis()
        val result = sendChat(listOf(ChatMessage("user", "Ответь одним словом: ОК")))
        val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return result.fold(
            onSuccess = { reply ->
                AiQuickConfigCodec.formatFriendlyConnectivityStatus(ok = true, latencyMs = latencyMs, replyOrError = reply)
            },
            onFailure = { err ->
                AiQuickConfigCodec.formatFriendlyConnectivityStatus(
                    ok = false,
                    latencyMs = latencyMs,
                    replyOrError = err.message ?: "AI недоступен",
                )
            },
        )
    }

    private fun availableVisionProviders(): List<AiEndpointResolver.AiProviderSpec> {
        return AiEndpointResolver.resolveVisionProviders(
            priority = SettingsManager.aiProvider,
            offlineOnly = SettingsManager.isOfflineOnlyMode,
            custom = currentCustomConfig(),
            keys = currentBuildKeys(),
            blockedGroups = billingBlockedGroups,
        )
    }

    private fun availableChatProviders(): List<AiEndpointResolver.AiProviderSpec> {
        return AiEndpointResolver.resolveChatProviders(
            priority = SettingsManager.aiProvider,
            offlineOnly = SettingsManager.isOfflineOnlyMode,
            custom = currentCustomConfig(),
            keys = currentBuildKeys(),
            blockedGroups = billingBlockedGroups,
        )
    }

    // ──────────────────── Image / Crop Analysis ────────────────────

    private val imagePrompt = """
        You are a helpful retail assistant built for a mobile app.
        Look at this image. Your goal is to identify the main product.

        INSTRUCTIONS:
        1. Try to read any text on the package (Brand, Product Name, Flavor).
        2. If text is blurry or missing, DESCRIBE what you see visually.
        3. Do NOT return "Not Applicable". Make a best guess based on colors and shapes.
        4. IMPORTANT: TRANSLATE ALL VALUES TO RUSSIAN.

        Return ONLY a JSON object:
        {
            "product_name": "Название продукта ИЛИ Визуальное описание (НА РУССКОМ)",
            "brand": "Бренд ИЛИ 'Неизвестно'",
            "variant": "Вкус/Тип ИЛИ 'Стандарт'",
            "size": "Примерный размер (например, 500мл) ИЛИ 'Неизвестно'",
            "confidence": "High/Medium/Low"
        }
    """.trimIndent()

    suspend fun analyzeImage(bitmap: Bitmap): Result<String> {
        return runVisionRequest(bitmap, imagePrompt, jpegQuality = 65)
    }

    suspend fun analyzeProductCrop(
        bitmap: Bitmap,
        shoppingTargets: List<String>,
    ): Result<String> {
        val scaled = downscaleForVision(bitmap, MAX_CROP_DIMENSION)
        val targetsText = if (shoppingTargets.isEmpty()) {
            "Список покупок пуст"
        } else {
            shoppingTargets.joinToString(", ")
        }
        val prompt = """
            You are a fast Russian retail product scanner for AR glasses.
            Identify the product in this cropped photo and check if it matches any item in the user's shopping list.

            USER SHOPPING LIST: [$targetsText]

            INSTRUCTIONS:
            1. Read package text (product name, brand, flavor/fat%, weight/volume) and price tag if visible.
            2. STRICT PRICE RULE: Set "price" > 0 ONLY if a physical store price tag or printed price sticker is visibly present in the photo. If NO price tag is visible (e.g., at home, in a fridge, or held in hand), you MUST return "price": 0. NEVER guess or estimate average retail prices.
            3. Return ONLY a JSON object in Russian:
            {
              "product_name": "Короткое точное название товара на русском",
              "brand": "Бренд или пустая строка",
              "variant": "Вкус/тип/жирность или пустая строка",
              "size": "Объем/вес (например 950 мл) или пустая строка",
              "price": 0,
              "matched_target": "Точное название из USER SHOPPING LIST если товар подходит, иначе пустая строка",
              "confidence": "High/Medium/Low"
            }
        """.trimIndent()

        return try {
            runVisionRequest(scaled, prompt, jpegQuality = 75)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    suspend fun analyzeFullShelf(
        annotatedShelfBitmap: Bitmap,
        shoppingTargets: List<String>,
        candidatesCount: Int,
    ): Result<String> {
        val scaled = downscaleForVision(annotatedShelfBitmap, MAX_SHELF_DIMENSION)
        val prompt = com.retail.shelf.data.vision.ShelfSetOfMarkScanner.buildShelfPrompt(
            shoppingTargets = shoppingTargets,
            candidatesCount = candidatesCount,
        )
        return try {
            runVisionRequest(scaled, prompt, jpegQuality = 78)
        } finally {
            if (scaled !== annotatedShelfBitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Пакетное распознавание кропов на одном контакт-листе (до 3x3 ячеек `#ID`).
     */
    suspend fun identifyContactSheet(
        sheet: Bitmap,
        prompt: String,
    ): Result<String> {
        val scaled = downscaleForVision(sheet, MAX_SHELF_DIMENSION)
        return try {
            runVisionRequest(scaled, prompt, jpegQuality = 82)
        } finally {
            if (scaled !== sheet && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private suspend fun runVisionRequest(
        bitmap: Bitmap,
        prompt: String,
        jpegQuality: Int,
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            if (SettingsManager.isOfflineOnlyMode) {
                return@withContext Result.failure(
                    Exception("Включён режим «Только офлайн». Облачный Vision отключён.")
                )
            }
            val byteArrayOutputStream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, byteArrayOutputStream)
            val base64Image = Base64.encodeToString(byteArrayOutputStream.toByteArray(), Base64.NO_WRAP)

            val providers = availableVisionProviders()
            if (providers.isEmpty()) {
                return@withContext Result.failure(
                    Exception(buildMissingOrBlockedError(isVision = true))
                )
            }

            val errors = mutableListOf<String>()

            for (provider in providers) {
                Log.d(TAG, "Trying ${provider.name} for vision analysis...")
                val result = try {
                    if (provider.isGemini) {
                        callGeminiVision(provider, prompt, base64Image)
                    } else {
                        callOpenAiVision(provider, prompt, base64Image)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "${provider.name} exception", e)
                    errors.add("${provider.name}: ${e.message}")
                    continue
                }

                if (result.isSuccess) {
                    Log.d(TAG, "✓ ${provider.name} success")
                    return@withContext result
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "unknown"
                    Log.w(TAG, "✗ ${provider.name} failed: $msg")
                    errors.add("${provider.name}: $msg")
                }
            }

            return@withContext Result.failure(
                Exception("Все Vision-провайдеры недоступны:\n${errors.joinToString("\n")}")
            )
        }
    }

    private fun downscaleForVision(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest.toFloat()
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    // ──────────────────── Chat ────────────────────

    private val chatSystemPrompt = """
        You are a Shopping Assistant.
        User speaks Russian.
        Your goal is to help user build a shopping list.

        If user says "Add milk", return JSON: [{"name": "Молоко", "quantity": 1, "department": "DAIRY"}]
        If user says "Remove bread", handle naturally in text or think about logic.

        ALWAYS return a JSON array at the start if items are added.
        Then provide a short helpful comment in Russian.

        Example response:
        [{"name": "Яблоки", "quantity": 5, "department": "VEGETABLES"}]
        Добавила 5 яблок. Что-то еще?
    """.trimIndent()

    suspend fun sendChat(history: List<ChatMessage>): Result<String> {
        return withContext(Dispatchers.IO) {
            if (SettingsManager.isOfflineOnlyMode) {
                return@withContext Result.failure(
                    Exception("Включён режим «Только офлайн». Облачный чат отключён.")
                )
            }
            val providers = availableChatProviders()
            if (providers.isEmpty()) {
                return@withContext Result.failure(Exception(buildMissingOrBlockedError(isVision = false)))
            }

            val errors = mutableListOf<String>()

            for (provider in providers) {
                Log.d(TAG, "Trying ${provider.name} for chat...")
                val result = try {
                    if (provider.isGemini) {
                        callGeminiChat(provider, history)
                    } else {
                        callOpenAiChat(provider, history)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "${provider.name} chat exception", e)
                    errors.add("${provider.name}: ${e.message}")
                    continue
                }

                if (result.isSuccess) {
                    return@withContext result
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "unknown"
                    errors.add("${provider.name}: $msg")
                }
            }

            return@withContext Result.failure(
                Exception("Все провайдеры недоступны:\n${errors.joinToString("\n")}")
            )
        }
    }

    // ──────────────── OpenAI-compatible (Qwen / Hunyuan / DeepSeek / Custom / Grok) ────────────────

    private fun callOpenAiVision(provider: AiEndpointResolver.AiProviderSpec, prompt: String, base64Image: String): Result<String> {
        val imageUrl = "data:image/jpeg;base64,$base64Image"
        val jsonBody = JSONObject().apply {
            put("model", provider.visionModel)
            put("stream", false)
            put("temperature", 0.1)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "text")
                            put("text", prompt)
                        })
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", imageUrl)
                            })
                        })
                    })
                })
            })
        }
        return executeOpenAiRequest(provider, jsonBody)
    }

    private fun callOpenAiChat(provider: AiEndpointResolver.AiProviderSpec, history: List<ChatMessage>): Result<String> {
        val jsonBody = JSONObject().apply {
            put("model", provider.chatModel)
            put("stream", false)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", chatSystemPrompt)
                })
                history.forEach { msg ->
                    put(JSONObject().apply {
                        put("role", msg.role)
                        put("content", msg.content)
                    })
                }
            })
        }
        return executeOpenAiRequest(provider, jsonBody)
    }

    private fun executeOpenAiRequest(provider: AiEndpointResolver.AiProviderSpec, jsonBody: JSONObject): Result<String> {
        val connection = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (provider.apiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${provider.apiKey}")
            }
            doOutput = true
            connectTimeout = 15000
            readTimeout = 30000
        }

        return try {
            OutputStreamWriter(connection.outputStream, "UTF-8").use {
                it.write(jsonBody.toString())
                it.flush()
            }

            val code = connection.responseCode
            Log.d(TAG, "${provider.name} HTTP $code")

            if (code == HttpURLConnection.HTTP_OK) {
                val body = readBody(connection)
                val jsonResponse = JSONObject(body)
                val choices = jsonResponse.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    val content = choices.getJSONObject(0)
                        .optJSONObject("message")?.optString("content")
                    val clean = content?.replace("```json", "")?.replace("```", "")?.trim()
                    return Result.success(clean ?: "{}")
                }
                return Result.failure(Exception("Пустой ответ"))
            }

            val errorBody = readErrorBody(connection)
            val summary = "HTTP $code: ${summarizeError(errorBody)}"
            if (code == 401 || code == 402 || code == 403) {
                billingBlockedGroups.add(provider.group)
                lastGroupErrors[provider.group] = summary
            }
            Result.failure(Exception(summary))
        } finally {
            connection.disconnect()
        }
    }

    // ──────────────── Gemini Native API ────────────────

    private fun callGeminiVision(provider: AiEndpointResolver.AiProviderSpec, prompt: String, base64Image: String): Result<String> {
        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                        put(JSONObject().apply {
                            put("inlineData", JSONObject().apply {
                                put("mimeType", "image/jpeg")
                                put("data", base64Image)
                            })
                        })
                    })
                })
            })
        }
        return executeGeminiRequest(provider, jsonBody)
    }

    private fun callGeminiChat(provider: AiEndpointResolver.AiProviderSpec, history: List<ChatMessage>): Result<String> {
        val jsonBody = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", chatSystemPrompt) })
                })
            })
            put("contents", JSONArray().apply {
                history.forEach { msg ->
                    put(JSONObject().apply {
                        put("role", if (msg.role == "assistant") "model" else "user")
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", msg.content) })
                        })
                    })
                }
            })
        }
        return executeGeminiRequest(provider, jsonBody)
    }

    private fun executeGeminiRequest(provider: AiEndpointResolver.AiProviderSpec, jsonBody: JSONObject): Result<String> {
        val connection = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            doOutput = true
            connectTimeout = 15000
            readTimeout = 30000
        }

        return try {
            OutputStreamWriter(connection.outputStream, "UTF-8").use {
                it.write(jsonBody.toString())
                it.flush()
            }

            val code = connection.responseCode
            Log.d(TAG, "${provider.name} HTTP $code")

            if (code == HttpURLConnection.HTTP_OK) {
                val body = readBody(connection)
                val jsonResponse = JSONObject(body)
                val candidates = jsonResponse.optJSONArray("candidates")
                if (candidates != null && candidates.length() > 0) {
                    val parts = candidates.getJSONObject(0)
                        .optJSONObject("content")
                        ?.optJSONArray("parts")
                    if (parts != null && parts.length() > 0) {
                        val text = parts.getJSONObject(0).optString("text", "{}")
                        val clean = text.replace("```json", "").replace("```", "").trim()
                        return Result.success(clean)
                    }
                }
                return Result.failure(Exception("Пустой ответ"))
            }

            val errorBody = readErrorBody(connection)
            val summary = "HTTP $code: ${summarizeError(errorBody)}"
            if (code == 401 || code == 402 || code == 403) {
                billingBlockedGroups.add(provider.group)
                lastGroupErrors[provider.group] = summary
            }
            Result.failure(Exception(summary))
        } finally {
            connection.disconnect()
        }
    }

    // ──────────────── Helpers ────────────────

    private fun buildMissingOrBlockedError(isVision: Boolean): String {
        val relevantNames = if (isVision) {
            setOf("CUSTOM", "QWEN", "HUNYUAN", "GEMINI", "GROK")
        } else {
            setOf("CUSTOM", "DEEPSEEK", "QWEN", "HUNYUAN", "GEMINI", "GROK")
        }
        val blocked = getProviderDiagnostics().filter { it.name in relevantNames && it.configured && it.billingBlocked }
        if (blocked.isNotEmpty()) {
            val blockedSummary = blocked.joinToString("; ") { d ->
                val reason = d.lastError?.take(45) ?: "квота/регион"
                "${d.name}: $reason"
            }
            return "Ключи отклонены ($blockedSummary). Укажите свой шлюз в Настройках или включите «Только офлайн»."
        }
        return if (isVision) {
            "Нет Vision API-ключей. Настройте Qwen, Hunyuan или свой шлюз в Настройках."
        } else {
            "Нет API-ключей для чата. Укажите ключ или свой шлюз в Настройках."
        }
    }

    private fun readBody(connection: HttpURLConnection): String {
        return BufferedReader(InputStreamReader(connection.inputStream)).use { reader ->
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) sb.append(line)
            sb.toString()
        }
    }

    private fun readErrorBody(connection: HttpURLConnection): String {
        return try {
            val errorStream = connection.errorStream ?: return "no error body"
            BufferedReader(InputStreamReader(errorStream)).use { reader ->
                val sb = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) sb.append(line)
                sb.toString()
            }
        } catch (e: Exception) {
            "error reading body: ${e.message}"
        }
    }

    private fun summarizeError(body: String): String {
        return try {
            val json = JSONObject(body)
            val errorObj = json.optJSONObject("error")
            val msg = errorObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: json.optString("error").takeIf { it.isNotBlank() }
                ?: body
            when {
                msg.contains("prepayment credits", ignoreCase = true) ||
                    msg.contains("billing", ignoreCase = true) -> "Закончились кредиты / биллинг API"
                msg.contains("quota", ignoreCase = true) -> "Квота исчерпана"
                msg.contains("rate limit", ignoreCase = true) -> "Слишком много запросов"
                msg.contains("invalid", ignoreCase = true) && msg.contains("key", ignoreCase = true) -> "Неверный API-ключ"
                msg.contains("not found", ignoreCase = true) ||
                    msg.contains("does not exist", ignoreCase = true) -> "Модель недоступна для этого ключа"
                msg.length > 100 -> msg.take(100) + "…"
                else -> msg
            }
        } catch (_: Exception) {
            if (body.length > 100) body.take(100) + "…" else body
        }
    }
}
