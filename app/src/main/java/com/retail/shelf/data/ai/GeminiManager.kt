package com.retail.shelf.data.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.retail.shelf.BuildConfig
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
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiManager @Inject constructor() {

    data class ChatMessage(val role: String, val content: String)

    companion object {
        private const val TAG = "GeminiManager"
    }

    // ──────────────────── Provider chain ────────────────────

    private data class Provider(
        val name: String,
        val apiKey: String,
        val endpoint: String,
        val visionModel: String,
        val chatModel: String,
        val isGemini: Boolean = false,
    )

    /** Возвращает список доступных провайдеров в порядке приоритета: DeepSeek → Gemini → Grok */
    private fun availableProviders(): List<Provider> {
        val list = mutableListOf<Provider>()
        val grokKey = BuildConfig.GROK_API_KEY.trim()
        val geminiKey = BuildConfig.GEMINI_API_KEY.trim()
        val deepseekKey = BuildConfig.DEEPSEEK_API_KEY.trim()

        if (deepseekKey.length > 10) {
            list.add(Provider(
                name = "DeepSeek",
                apiKey = deepseekKey,
                endpoint = "https://api.deepseek.com/chat/completions",
                visionModel = "deepseek-chat",
                chatModel = "deepseek-chat",
            ))
        }
        if (geminiKey.length > 10) {
            list.add(Provider(
                name = "Gemini",
                apiKey = geminiKey,
                endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$geminiKey",
                visionModel = "gemini-2.0-flash",
                chatModel = "gemini-2.0-flash",
                isGemini = true,
            ))
        }
        if (grokKey.length > 10) {
            list.add(Provider(
                name = "Grok",
                apiKey = grokKey,
                endpoint = "https://api.x.ai/v1/chat/completions",
                visionModel = "grok-2-vision-latest",
                chatModel = "grok-3-mini-fast",
            ))
        }
        return list
    }

    // ──────────────────── Image Analysis ────────────────────

    private val imagePrompt = """
        You are a helpful retail assistant built for a mobile app. 
        Look at this image. Your goal is to identify the main product.
        
        INSTRUCTIONS:
        1. Try to read any text on the package (Brand, Product Name, Flavor).
        2. If text is blurry or missing, DESCRIBE what you see visually.
        3. Do NOT return "Not Applicable". Make a best guess based on colors and shapes.
        4. **IMPORTANT: TRANSLATE ALL VALUES TO RUSSIAN.**
        
        Return ONLY a JSON object:
        {
            "product_name": "Название продукта ИЛИ Визуальное описание (НА РУССКОМ)",
            "brand": "Бренд ИЛИ 'Неизвестно' (НА РУССКОМ/ОРИГИНАЛ)",
            "variant": "Вкус/Тип ИЛИ 'Стандарт' (НА РУССКОМ)",
            "size": "Примерный размер (например, 500мл) ИЛИ 'Неизвестно' (НА РУССКОМ)",
            "confidence": "High/Medium/Low"
        }
    """.trimIndent()

    suspend fun analyzeImage(bitmap: Bitmap): Result<String> {
        return withContext(Dispatchers.IO) {
            val byteArrayOutputStream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 60, byteArrayOutputStream)
            val byteArray = byteArrayOutputStream.toByteArray()
            val base64Image = Base64.encodeToString(byteArray, Base64.NO_WRAP)

            val providers = availableProviders()
            if (providers.isEmpty()) {
                return@withContext Result.failure(Exception("Нет API-ключей. Добавьте GROK_API_KEY, GEMINI_API_KEY или DEEPSEEK_API_KEY в local.properties"))
            }

            val errors = mutableListOf<String>()

            for (provider in providers) {
                Log.d(TAG, "Trying ${provider.name} for image analysis...")
                val result = try {
                    if (provider.isGemini) {
                        callGeminiVision(provider, imagePrompt, base64Image)
                    } else {
                        callOpenAiVision(provider, imagePrompt, base64Image)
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
                Exception("Все провайдеры недоступны:\n${errors.joinToString("\n")}")
            )
        }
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
            val providers = availableProviders()
            if (providers.isEmpty()) {
                return@withContext Result.failure(Exception("Нет API-ключей"))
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

    // ──────────────── OpenAI-compatible (Grok / DeepSeek) ────────────────

    private fun callOpenAiVision(provider: Provider, prompt: String, base64Image: String): Result<String> {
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

    private fun callOpenAiChat(provider: Provider, history: List<ChatMessage>): Result<String> {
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

    private fun executeOpenAiRequest(provider: Provider, jsonBody: JSONObject): Result<String> {
        val connection = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer ${provider.apiKey}")
            doOutput = true
            connectTimeout = 30000
            readTimeout = 60000
        }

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
                Log.d(TAG, "${provider.name} response: ${content?.take(200)}")
                val clean = content?.replace("```json", "")?.replace("```", "")?.trim()
                return Result.success(clean ?: "{}")
            }
            return Result.failure(Exception("Пустой ответ"))
        }

        val errorBody = readErrorBody(connection)
        return Result.failure(Exception("HTTP $code: ${summarizeError(errorBody)}"))
    }

    // ──────────────── Gemini Native API ────────────────

    private fun callGeminiVision(provider: Provider, prompt: String, base64Image: String): Result<String> {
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

    private fun callGeminiChat(provider: Provider, history: List<ChatMessage>): Result<String> {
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

    private fun executeGeminiRequest(provider: Provider, jsonBody: JSONObject): Result<String> {
        val connection = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            doOutput = true
            connectTimeout = 30000
            readTimeout = 60000
        }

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
                    Log.d(TAG, "${provider.name} response: ${text.take(200)}")
                    val clean = text.replace("```json", "").replace("```", "").trim()
                    return Result.success(clean)
                }
            }
            return Result.failure(Exception("Пустой ответ"))
        }

        val errorBody = readErrorBody(connection)
        return Result.failure(Exception("HTTP $code: ${summarizeError(errorBody)}"))
    }

    // ──────────────── Helpers ────────────────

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

    /** Извлекает краткое сообщение из JSON-ошибки */
    private fun summarizeError(body: String): String {
        return try {
            val json = JSONObject(body)
            val error = json.optJSONObject("error")
            val msg = error?.optString("message") ?: body
            when {
                msg.contains("quota", ignoreCase = true) -> "Квота исчерпана"
                msg.contains("rate limit", ignoreCase = true) -> "Слишком много запросов"
                msg.contains("invalid", ignoreCase = true) && msg.contains("key", ignoreCase = true) -> "Неверный API-ключ"
                msg.contains("not found", ignoreCase = true) -> "Модель не найдена"
                msg.length > 120 -> msg.take(120) + "…"
                else -> msg
            }
        } catch (_: Exception) {
            if (body.length > 120) body.take(120) + "…" else body
        }
    }
}
