package com.bookphone.app.data.booktranslate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

object OpenAiCompatClient {

    private const val CONNECT_TIMEOUT_MS = 25_000
    private const val READ_TIMEOUT_MS = 180_000

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.endsWith("/chat/completions")) {
            trimmed.removeSuffix("/chat/completions")
        } else {
            trimmed
        }
    }

    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBaseUrl(baseUrl)
        if (cleanBase.isBlank() || apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a Base URL and API key"))
        }
        try {
            val url = URL("$cleanBase/models")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val body = readResponseBody(conn, code in 200..299)
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException(extractApiError(code, body)))
                }
                val json = JSONObject(body)
                val data = json.optJSONArray("data") ?: JSONArray()
                val ids = mutableListOf<String>()
                for (i in 0 until data.length()) {
                    val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                    if (id.isNotEmpty()) ids.add(id)
                }
                Result.success(ids.distinct().sorted())
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun testConnection(baseUrl: String, apiKey: String, model: String): Result<String> {
        return chatCompletion(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = "You are a translator. Reply with OK.",
            userPrompt = "Reply with only OK.",
            temperature = 0.0,
            maxRetries = 1
        )
    }

    suspend fun chatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.25,
        maxRetries: Int = 3
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBaseUrl(baseUrl)
        if (cleanBase.isBlank() || apiKey.isBlank() || model.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Incomplete API settings (URL, key, or model)"))
        }

        val payload = JSONObject().apply {
            put("model", model.trim())
            put("temperature", temperature)
            put("stream", false)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    put(JSONObject().put("role", "user").put("content", userPrompt))
                }
            )
        }.toString()

        var lastError: Throwable = IllegalStateException("Unknown API error")
        for (attempt in 1..maxRetries) {
            coroutineContext.ensureActive()
            try {
                val url = URL("$cleanBase/chat/completions")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                        writer.write(payload)
                        writer.flush()
                    }
                    val code = conn.responseCode
                    val body = readResponseBody(conn, code in 200..299)
                    if (code in 200..299) {
                        val content = parseAssistantContent(body)
                        if (content.isNotBlank()) {
                            return@withContext Result.success(content)
                        }
                        lastError = IllegalStateException("Model returned an empty response")
                    } else {
                        val errMsg = extractApiError(code, body)
                        lastError = IllegalStateException(errMsg)
                        val retryable = code == 429 || code in 500..599
                        if (!retryable || attempt == maxRetries) {
                            return@withContext Result.failure(lastError)
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (t: Throwable) {
                coroutineContext.ensureActive()
                lastError = t
                if (attempt == maxRetries) {
                    return@withContext Result.failure(t)
                }
            }
            delay(1500L * attempt)
        }
        Result.failure(lastError)
    }

    private fun parseAssistantContent(body: String): String {
        val json = JSONObject(body)
        val choices = json.optJSONArray("choices") ?: return ""
        val first = choices.optJSONObject(0) ?: return ""
        val msg = first.optJSONObject("message") ?: return ""
        val content = msg.opt("content")
        return when (content) {
            is String -> stripThinkingTags(content).trim()
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i)
                    if (part?.optString("type") == "text") {
                        append(part.optString("text"))
                    }
                }
            }.let { stripThinkingTags(it).trim() }
            else -> ""
        }
    }

    private fun stripThinkingTags(text: String): String {
        return text.replace(Regex("(?s)<think>.*?</think>"), "").trim()
    }

    private fun readResponseBody(conn: HttpURLConnection, isSuccess: Boolean): String {
        val stream = if (isSuccess) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun extractApiError(code: Int, body: String): String {
        val parsed = try {
            val json = JSONObject(body)
            json.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optString("detail").takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
        return when {
            code == 401 -> "Error 401: Invalid API key" + (parsed?.let { " ($it)" } ?: "")
            code == 403 -> "Error 403: Access denied" + (parsed?.let { " ($it)" } ?: "")
            code == 404 -> "Error 404: Invalid URL or model not found" + (parsed?.let { " ($it)" } ?: "")
            code == 429 -> "Error 429: Rate limit exceeded" + (parsed?.let { " ($it)" } ?: "")
            parsed != null -> "HTTP $code: $parsed"
            else -> "HTTP $code: ${body.take(180)}"
        }
    }
}
