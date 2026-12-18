package com.plenara.app.net

import com.plenara.app.data.ProviderSettings
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class ChatTurn(
    val role: String,
    val content: String,
    /** Base64-encoded image attached to this turn, if any (vision models). */
    val imageBase64: String? = null,
    val imageMime: String = "image/jpeg",
)

data class ModelParams(
    val temperature: Double = 0.7,
    val topP: Double = 1.0,
    /** 0 = unlimited (field omitted). */
    val maxTokens: Int = 0,
    val streaming: Boolean = true,
    /** v3: "low"/"medium"/"high"; null omits the field entirely. */
    val reasoningEffort: String? = null,
)

class ChatException(message: String) : Exception(message)

/**
 * Minimal client for OpenAI-compatible chat completions. Works with any
 * provider exposing POST {baseUrl}/chat/completions (SSE when streaming)
 * and GET {baseUrl}/models. The API key is sent only to the configured
 * base URL and is never logged. All error messages are in Chinese.
 */
class ChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    @Volatile
    private var currentCall: Call? = null

    /** Cancels the in-flight request, if any. The pending call then throws IOException. */
    fun cancelCurrent() {
        currentCall?.cancel()
    }

    /**
     * Runs one completion. When [ModelParams.streaming] is true, [onDelta]
     * is called on a background thread for each text fragment; otherwise it
     * is called once with the full text. Returns the full assembled reply.
     * Throws [ChatException] with a user-readable Chinese message on failure,
     * or [IOException] if the call was cancelled via [cancelCurrent].
     */
    suspend fun streamCompletion(
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        params: ModelParams = ModelParams(),
        onDelta: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("model", settings.model)
            put("stream", params.streaming)
            put("temperature", params.temperature)
            put("top_p", params.topP)
            if (params.maxTokens > 0) put("max_tokens", params.maxTokens)
            params.reasoningEffort?.takeIf { it.isNotBlank() }
                ?.let { put("reasoning_effort", it) }
            put(
                "messages",
                JSONArray().apply {
                    turns.forEach { turn -> put(turnToJson(turn)) }
                },
            )
        }
        val request = Request.Builder()
            .url(endpoint(settings.baseUrl))
            .header("Authorization", "Bearer ${settings.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", if (params.streaming) "text/event-stream" else "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = http.newCall(request)
        currentCall = call
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                if (call.isCanceled()) throw e
                throw ChatException("网络错误：${e.message ?: "无法连接到服务商"}")
            }
            response.use { resp ->
                val body = resp.body ?: throw ChatException("服务商返回了空响应。")
                if (!resp.isSuccessful) {
                    val detail = runCatching { body.string().take(400) }.getOrDefault("")
                    throw ChatException(
                        "服务商返回 HTTP ${resp.code}。" +
                            if (detail.isNotBlank()) "\n$detail" else "",
                    )
                }
                if (params.streaming) {
                    readStream(call, body.charStream().buffered(), onDelta)
                } else {
                    val text = parseMessageContent(body.string())
                    if (text.isNullOrEmpty()) {
                        throw ChatException("模型返回了空回复，请检查模型名称后重试。")
                    }
                    onDelta(text)
                    text
                }
            }
        } finally {
            if (currentCall === call) currentCall = null
        }
    }

    /** Lists model ids from GET {baseUrl}/models, sorted. */
    suspend fun fetchModels(settings: ProviderSettings): List<String> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(modelsEndpoint(settings.baseUrl))
                .header("Authorization", "Bearer ${settings.apiKey}")
                .header("Accept", "application/json")
                .get()
                .build()
            val call = http.newCall(request)
            currentCall = call
            try {
                val response = try {
                    call.execute()
                } catch (e: IOException) {
                    if (call.isCanceled()) throw e
                    throw ChatException("网络错误：${e.message ?: "无法连接到服务商"}")
                }
                response.use { resp ->
                    val body = resp.body ?: throw ChatException("服务商返回了空响应。")
                    val text = body.string()
                    if (!resp.isSuccessful) {
                        throw ChatException(
                            "获取模型列表失败，服务商返回 HTTP ${resp.code}。" +
                                if (text.isNotBlank()) "\n${text.take(400)}" else "",
                        )
                    }
                    val data = runCatching { JSONObject(text).optJSONArray("data") }
                        .getOrNull()
                        ?: throw ChatException("服务商返回的模型列表格式无法解析。")
                    buildList {
                        for (i in 0 until data.length()) {
                            val id = data.optJSONObject(i)?.optString("id")?.trim()
                            if (!id.isNullOrEmpty()) add(id)
                        }
                    }.sorted()
                }
            } finally {
                if (currentCall === call) currentCall = null
            }
        }

    /** Verifies connectivity/credentials; returns a Chinese success summary. */
    suspend fun testConnection(settings: ProviderSettings): String {
        val models = fetchModels(settings)
        return if (models.isEmpty()) {
            "连接成功，但服务商未返回任何模型。"
        } else {
            "连接成功，共 ${models.size} 个模型。"
        }
    }

    private fun turnToJson(turn: ChatTurn): JSONObject = JSONObject().apply {
        put("role", turn.role)
        val image = turn.imageBase64
        if (image.isNullOrBlank()) {
            put("content", turn.content)
        } else {
            put(
                "content",
                JSONArray().apply {
                    if (turn.content.isNotBlank()) {
                        put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", turn.content)
                            },
                        )
                    }
                    put(
                        JSONObject().apply {
                            put("type", "image_url")
                            put(
                                "image_url",
                                JSONObject().apply {
                                    put("url", "data:${turn.imageMime};base64,$image")
                                },
                            )
                        },
                    )
                },
            )
        }
    }

    private fun readStream(
        call: Call,
        reader: java.io.BufferedReader,
        onDelta: (String) -> Unit,
    ): String {
        val full = StringBuilder()
        while (true) {
            val line = try {
                reader.readLine()
            } catch (e: IOException) {
                if (call.isCanceled()) throw e
                throw ChatException("连接中断：${e.message ?: "流已关闭"}")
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
            throw ChatException("模型返回了空回复，请检查模型名称后重试。")
        }
        return full.toString()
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

    private fun parseMessageContent(body: String): String? = runCatching {
        val choices = JSONObject(body).optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        choices.optJSONObject(0)?.optJSONObject("message")?.optString("content")
    }.getOrNull()

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Accepts a base URL with or without a trailing /chat/completions. */
        fun endpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed
            else "$trimmed/chat/completions"
        }

        /** Models endpoint derived from a base URL (or a full chat endpoint). */
        fun modelsEndpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            val base = trimmed.removeSuffix("/chat/completions")
            return "$base/models"
        }
    }
}
