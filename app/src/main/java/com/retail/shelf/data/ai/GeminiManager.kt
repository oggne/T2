package com.retail.shelf.data.ai

import android.graphics.Bitmap
import android.util.Base64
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

    private fun getProviderConfig(): Triple<String, String, String> {
        // Defaulting to GROK as in G's verifyProduct
        return Triple(
            BuildConfig.GROK_API_KEY.trim(),
            "https://api.x.ai/v1/chat/completions",
            "grok-beta"
        )
    }

    suspend fun analyzeImage(bitmap: Bitmap): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val (apiKey, endpoint, _) = getProviderConfig()
                // Force vision model
                val modelName = "grok-2-vision-1212"

                val prompt = """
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

                // Convert Bitmap to Base64
                val byteArrayOutputStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 60, byteArrayOutputStream)
                val byteArray = byteArrayOutputStream.toByteArray()
                val base64Image = Base64.encodeToString(byteArray, Base64.NO_WRAP)
                val imageUrl = "data:image/jpeg;base64,$base64Image"

                val jsonBody = JSONObject()
                jsonBody.put("model", modelName)
                jsonBody.put("stream", false)
                jsonBody.put("temperature", 0.1)

                val messagesArray = JSONArray()
                val userMessage = JSONObject()
                userMessage.put("role", "user")

                val contentArray = JSONArray()
                val textPart = JSONObject()
                textPart.put("type", "text")
                textPart.put("text", prompt)
                contentArray.put(textPart)

                val imagePart = JSONObject()
                imagePart.put("type", "image_url")
                val imageUrlObj = JSONObject()
                imageUrlObj.put("url", imageUrl)
                imagePart.put("image_url", imageUrlObj)
                contentArray.put(imagePart)

                userMessage.put("content", contentArray)
                messagesArray.put(userMessage)
                jsonBody.put("messages", messagesArray)

                val url = URL(endpoint)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Authorization", "Bearer $apiKey")
                connection.doOutput = true
                connection.connectTimeout = 30000
                connection.readTimeout = 30000

                val writer = OutputStreamWriter(connection.outputStream, "UTF-8")
                writer.write(jsonBody.toString())
                writer.flush()
                writer.close()

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(connection.inputStream))
                    val response = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        response.append(line)
                    }
                    reader.close()

                    val jsonResponse = JSONObject(response.toString())
                    val choices = jsonResponse.optJSONArray("choices")
                    if (choices != null && choices.length() > 0) {
                        val content = choices.getJSONObject(0).optJSONObject("message")?.optString("content")
                        android.util.Log.d("GeminiManager", "AI Raw Response: $content")
                        // Clean markdown
                        val cleanContent = content?.replace("```json", "")?.replace("```", "")?.trim()
                        return@withContext Result.success(cleanContent ?: "{}")
                    }
                }
                return@withContext Result.failure(Exception("HTTP Error ${connection.responseCode}"))
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext Result.failure(e)
            }
        }
    }
    suspend fun sendChat(history: List<ChatMessage>): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val (apiKey, endpoint, _) = getProviderConfig()
                val isGrok = endpoint.contains("x.ai")
                val modelName = if (isGrok) "grok-beta" else "deepseek-chat" // or just use config
                
                val messagesArray = JSONArray()
                
                // System Prompt
                val systemMessage = JSONObject()
                systemMessage.put("role", "system")
                val systemPrompt = """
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
                systemMessage.put("content", systemPrompt)
                messagesArray.put(systemMessage)
                
                // History
                history.forEach { msg ->
                    val m = JSONObject()
                    m.put("role", msg.role)
                    m.put("content", msg.content)
                    messagesArray.put(m)
                }

                val jsonBody = JSONObject()
                jsonBody.put("model", modelName)
                jsonBody.put("messages", messagesArray)
                jsonBody.put("stream", false)

                val url = URL(endpoint)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Authorization", "Bearer $apiKey")
                connection.doOutput = true
                connection.connectTimeout = 30000
                connection.readTimeout = 30000

                val writer = OutputStreamWriter(connection.outputStream, "UTF-8")
                writer.write(jsonBody.toString())
                writer.flush()
                writer.close()

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(connection.inputStream))
                    val response = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        response.append(line)
                    }
                    reader.close()

                    val jsonResponse = JSONObject(response.toString())
                    val choices = jsonResponse.optJSONArray("choices")
                    if (choices != null && choices.length() > 0) {
                        val content = choices.getJSONObject(0).optJSONObject("message")?.optString("content")
                        return@withContext Result.success(content ?: "")
                    }
                }
                return@withContext Result.failure(Exception("HTTP Error ${connection.responseCode}"))
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext Result.failure(e)
            }
        }
    }
}
