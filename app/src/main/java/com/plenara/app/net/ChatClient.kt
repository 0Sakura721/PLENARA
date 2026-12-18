package com.plenara.app.net

import com.plenara.app.data.ProviderSettings
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class ChatTurn(val role: String, val content: String)

class ChatException(message: String) : Exception(message)

/**
 * Minimal streaming client for OpenAI-compatible chat completions.
 * Works with any provider exposing POST {baseUrl}/chat/completions with
 * Server-Sent Events. The API key is sent only to the configured base URL
 * and is never logged.
 */
class ChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    /**
     * Streams one completion. [onDelta] is called on a background thread for
     * each text fragment. Returns the full assembled reply.
     * Throws [ChatException] with a user-readable message on failure.
     */
    suspend fun streamCompletion(
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        onDelta: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val url = endpoint(settings.baseUrl)
        val payload = JSONObject().apply {
            put("model", settings.model)
            put("stream", true)
            put(
                "messages",
                JSONArray().apply {
                    turns.forEach { turn ->
                        put(
                            JSONObject().apply {
                                put("role", turn.role)
                                put("content", turn.content)
                            },
                        )
                    }
                },
            )
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw ChatException("Network error: ${e.message ?: "could not reach the provider"}")
        }

        response.use { resp ->
            val body = resp.body ?: throw ChatException("Empty response from provider.")
            if (!resp.isSuccessful) {
                val detail = runCatching { body.string().take(400) }.getOrDefault("")
                throw ChatException(
                    "Provider returned HTTP ${resp.code}." +
                        if (detail.isNotBlank()) "\n$detail" else "",
                )
            }
            val full = StringBuilder()
            val reader = body.charStream().buffered()
            while (true) {
                val line = try {
                    reader.readLine()
                } catch (e: IOException) {
                    throw ChatException("Connection interrupted: ${e.message ?: "stream closed"}")
                } ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val delta = parseDelta(data) ?: continue
                if (delta.isNotEmpty()) {
                    full.append(delta)
                    onDelta(delta)
                }
            }
            if (full.isEmpty()) {
                throw ChatException("The model returned an empty reply. Check the model name and try again.")
            }
            full.toString()
        }
    }

    private fun parseDelta(data: String): String? = runCatching {
        val choices = JSONObject(data).optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val choice = choices.optJSONObject(0) ?: return null
        val delta = choice.optJSONObject("delta")
        when {
            delta != null && delta.has("content") && !delta.isNull("content") ->
                delta.optString("content")
            else -> choice.optJSONObject("message")?.optString("content")
        }
    }.getOrNull()

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Accepts a base URL with or without a trailing /chat/completions. */
        fun endpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed
            else "$trimmed/chat/completions"
        }
    }
}
