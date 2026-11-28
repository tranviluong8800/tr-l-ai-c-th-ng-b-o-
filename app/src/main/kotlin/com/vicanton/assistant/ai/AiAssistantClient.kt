package com.vicanton.assistant.ai

import com.vicanton.assistant.data.ChatTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class AiAssistantClient {
    suspend fun ask(
        provider: String,
        apiKey: String,
        model: String,
        history: List<ChatTurn>,
        prompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Chưa nhập API Key AI"))
        }
        return@withContext try {
            val reply = if (provider == "openrouter") {
                callOpenRouter(apiKey, model.ifBlank { "openai/gpt-4o-mini" }, history, prompt)
            } else {
                callGemini(apiKey, model.ifBlank { "gemini-2.5-flash" }, history, prompt)
            }
            Result.success(reply)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        history: List<ChatTurn>,
        prompt: String
    ): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val contents = JSONArray()

        history.takeLast(12).forEach { turn ->
            val role = if (turn.role == "assistant") "model" else "user"
            contents.put(
                JSONObject().apply {
                    put("role", role)
                    put("parts", JSONArray().put(JSONObject().put("text", turn.content)))
                }
            )
        }
        contents.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }
        )

        val body = JSONObject().apply {
            put("contents", contents)
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", "Trả lời ngắn gọn, rõ ràng, tự nhiên bằng tiếng Việt hoặc ngôn ngữ người dùng hỏi."))
                )
            )
        }

        val responseRaw = postJson(url, body.toString(), emptyMap())
        val root = JSONObject(responseRaw)
        val candidates = root.optJSONArray("candidates") ?: return "Không có phản hồi từ Gemini."
        val first = candidates.optJSONObject(0) ?: return "Không có phản hồi từ Gemini."
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return parts.optJSONObject(0)?.optString("text", "")?.trim().orEmpty()
    }

    private fun callOpenRouter(
        apiKey: String,
        model: String,
        history: List<ChatTurn>,
        prompt: String
    ): String {
        val url = URL("https://openrouter.ai/api/v1/chat/completions")
        val messages = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", "Trả lời ngắn gọn, rõ ràng, tự nhiên.")
                }
            )
            history.takeLast(12).forEach { turn ->
                put(
                    JSONObject().apply {
                        put("role", turn.role)
                        put("content", turn.content)
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }
            )
        }

        val body = JSONObject().apply {
            put("model", model)
            put("messages", messages)
        }

        val headers = mapOf(
            "Authorization" to "Bearer $apiKey",
            "HTTP-Referer" to "https://vicanton.local",
            "X-Title" to "ViCanton Assistant"
        )
        val responseRaw = postJson(url, body.toString(), headers)
        val root = JSONObject(responseRaw)
        val choices = root.optJSONArray("choices") ?: return "Không có phản hồi từ OpenRouter."
        return choices.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "")
            ?.trim()
            .orEmpty()
    }

    private fun postJson(url: URL, jsonPayload: String, extraHeaders: Map<String, String>): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonPayload) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}: $text")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
