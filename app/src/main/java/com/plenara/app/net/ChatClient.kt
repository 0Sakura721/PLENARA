package com.plenara.app.net

import com.plenara.app.agent.DeepSeek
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
    /** "low"/"medium"/"high"/"max"; null omits the field entirely. */
    val reasoningEffort: String? = null,
    /**
     * DeepSeek thinking switch: true sends thinking:{type:enabled},
     * false sends thinking:{type:disabled}, null omits the field
     * (non-DeepSeek providers).
     */
    val thinkingEnabled: Boolean? = null,
    /**
     * False omits temperature/top_p entirely. DeepSeek thinking mode
     * ignores sampling parameters, so they are not sent there.
     */
    val sendSamplingParams: Boolean = true,
    /** Ask streaming responses to include a final usage chunk. */
    val includeUsage: Boolean = false,
)

/** Token usage reported by the provider (0 = not reported). */
data class UsageInfo(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val reasoningTokens: Int = 0,
    val cacheHitTokens: Int = 0,
    val cacheMissTokens: Int = 0,
) {
    val hasData: Boolean get() = promptTokens > 0 || completionTokens > 0
}

/** One completed reply: answer text, chain-of-thought, usage, model id. */
data class CompletionResult(
    val text: String,
    val reasoning: String = "",
    val usage: UsageInfo = UsageInfo(),
    val model: String = "",
)

/** DeepSeek account balance (GET /user/balance). */
data class BalanceInfo(
    val isAvailable: Boolean,
    val currency: String,
    val totalBalance: String,
    val grantedBalance: String,
    val toppedUpBalance: String,
) {
    /** Numeric total for low-balance warnings; null when unparsable. */
    val totalValue: Double? get() = totalBalance.toDoubleOrNull()
}

class ChatException(message: String, val httpCode: Int = 0) : Exception(message)

/**
 * Minimal client for OpenAI-compatible chat completions, with deep
 * DeepSeek adaptation: thinking mode parameters, reasoning_content
 * streaming, usage/cache accounting, balance query, and Chinese error
 * guidance per HTTP status. Works with any provider exposing
 * POST {baseUrl}/chat/completions (SSE when streaming) and
 * GET {baseUrl}/models. The API key is sent only to the configured
 * base URL and is never logged.
 */
class ChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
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
     * Runs one completion. [onDelta] receives answer fragments and
     * [onReasoning] chain-of-thought fragments (DeepSeek thinking mode),
     * both on a background thread. Returns the assembled
     * [CompletionResult]. Throws [ChatException] with a user-readable
     * Chinese message on failure, or [IOException] if cancelled via
     * [cancelCurrent].
     */
    suspend fun streamCompletion(
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        params: ModelParams = ModelParams(),
        onReasoning: (String) -> Unit = {},
        onDelta: (String) -> Unit,
    ): CompletionResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("model", settings.model)
            put("stream", params.streaming)
            if (params.streaming && params.includeUsage) {
                put("stream_options", JSONObject().apply {
                    put("include_usage", true)
                })
            }
            if (params.sendSamplingParams) {
                put("temperature", params.temperature)
                put("top_p", params.topP)
            }
            if (params.maxTokens > 0) put("max_tokens", params.maxTokens)
            params.thinkingEnabled?.let { enabled ->
                put("thinking", JSONObject().apply {
                    put("type", if (enabled) "enabled" else "disabled")
                })
            }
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
                    val detail = runCatching { body.string().take(600) }.getOrDefault("")
                    throw httpError(resp.code, detail, settings.baseUrl)
                }
                if (params.streaming) {
                    readStream(call, body.charStream().buffered(), onReasoning, onDelta)
                } else {
                    val result = parseMessageResult(body.string())
                    if (result.text.isEmpty() && result.reasoning.isEmpty()) {
                        throw ChatException("模型返回了空回复，请检查模型名称后重试。")
                    }
                    if (result.reasoning.isNotEmpty()) onReasoning(result.reasoning)
                    if (result.text.isNotEmpty()) onDelta(result.text)
                    result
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
                        throw httpError(resp.code, text.take(600), settings.baseUrl)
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

    /**
     * DeepSeek account balance via GET {root}/user/balance. Prefers the
     * CNY entry when several currencies are returned.
     */
    suspend fun fetchBalance(settings: ProviderSettings): BalanceInfo =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(balanceEndpoint(settings.baseUrl))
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
                    throw ChatException("网络错误：${e.message ?: "无法连接到 DeepSeek"}")
                }
                response.use { resp ->
                    val body = resp.body ?: throw ChatException("DeepSeek 返回了空响应。")
                    val text = body.string()
                    if (!resp.isSuccessful) {
                        throw httpError(resp.code, text.take(600), settings.baseUrl)
                    }
                    val root = runCatching { JSONObject(text) }.getOrNull()
                        ?: throw ChatException("余额信息格式无法解析。")
                    val infos = root.optJSONArray("balance_infos")
                    var chosen: JSONObject? = null
                    if (infos != null) {
                        for (i in 0 until infos.length()) {
                            val info = infos.optJSONObject(i) ?: continue
                            if (chosen == null) chosen = info
                            if (info.optString("currency").equals("CNY", ignoreCase = true)) {
                                chosen = info
                                break
                            }
                        }
                    }
                    val info = chosen
                        ?: throw ChatException("DeepSeek 未返回余额明细。")
                    BalanceInfo(
                        isAvailable = root.optBoolean("is_available", true),
                        currency = info.optString("currency", "CNY"),
                        totalBalance = info.optString("total_balance", "0"),
                        grantedBalance = info.optString("granted_balance", "0"),
                        toppedUpBalance = info.optString("topped_up_balance", "0"),
                    )
                }
            } finally {
                if (currentCall === call) currentCall = null
            }
        }

    /**
     * Maps an HTTP failure to specific Chinese guidance. DeepSeek codes:
     * 400 invalid, 401 auth, 402 insufficient balance, 422 param,
     * 429 rate limit, 500/503 server.
     */
    private fun httpError(code: Int, detail: String, baseUrl: String): ChatException {
        val serverMessage = runCatching {
            val obj = JSONObject(detail)
            obj.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
        val deepSeek = DeepSeek.isDeepSeek(baseUrl)
        val guidance = when (code) {
            400 -> "请求格式有误（HTTP 400）。请检查模型名称与参数设置后重试。"
            401 -> if (deepSeek) {
                "API Key 无效或已失效（HTTP 401）。请到「我的」检查 DeepSeek 密钥，" +
                    "或在 DeepSeek 开放平台重新创建密钥后填入。"
            } else {
                "API Key 无效或已失效（HTTP 401）。请到「我的」检查密钥是否填对。"
            }
            402 -> "账户余额不足（HTTP 402）。请到 DeepSeek 开放平台充值后再继续学习；" +
                "也可以先在「我的 → DeepSeek」查看当前余额。"
            403 -> "服务商拒绝了请求（HTTP 403）。可能是密钥权限不足或模型未开通，请检查档案设置。"
            404 -> "接口或模型不存在（HTTP 404）。请检查接口地址与模型名称" +
                if (deepSeek) "（旧模型 deepseek-chat / deepseek-reasoner 已退役，请切换到 Flash / Pro）。" else "。"
            422 -> "参数不被接受（HTTP 422）。可能是思考档位或输出长度超限，请调低后重试。"
            429 -> "请求太频繁，已被限流（HTTP 429）。稍等一会儿再重试；" +
                "圆桌多导师连续发言时更容易触发。"
            500, 502, 503 -> "服务商服务器暂时不可用（HTTP $code）。稍后重试即可，你的会话已保存。"
            else -> "服务商返回 HTTP $code。"
        }
        val suffix = serverMessage?.let { "\n服务商信息：$it" } ?: ""
        return ChatException(guidance + suffix, httpCode = code)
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
        onReasoning: (String) -> Unit,
        onDelta: (String) -> Unit,
    ): CompletionResult {
        val full = StringBuilder()
        val reasoning = StringBuilder()
        var usage = UsageInfo()
        var model = ""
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
            val chunk = parseChunk(data) ?: continue
            if (chunk.model.isNotBlank()) model = chunk.model
            if (chunk.usage.hasData) usage = chunk.usage
            if (chunk.reasoning.isNotEmpty()) {
                reasoning.append(chunk.reasoning)
                onReasoning(chunk.reasoning)
            }
            if (chunk.content.isNotEmpty()) {
                full.append(chunk.content)
                onDelta(chunk.content)
            }
        }
        if (full.isEmpty() && reasoning.isEmpty()) {
            throw ChatException("模型返回了空回复，请检查模型名称后重试。")
        }
        return CompletionResult(
            text = full.toString(),
            reasoning = reasoning.toString(),
            usage = usage,
            model = model,
        )
    }

    private data class Chunk(
        val content: String,
        val reasoning: String,
        val usage: UsageInfo,
        val model: String,
    )

    private fun parseChunk(data: String): Chunk? = runCatching {
        val root = JSONObject(data)
        val usage = parseUsage(root.optJSONObject("usage"))
        val model = root.optString("model")
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            // Final usage-only chunk (stream_options.include_usage).
            return@runCatching Chunk("", "", usage, model)
        }
        val choice = choices.optJSONObject(0)
            ?: return@runCatching Chunk("", "", usage, model)
        val delta = choice.optJSONObject("delta")
        val message = choice.optJSONObject("message")
        fun field(obj: JSONObject?, key: String): String =
            if (obj != null && obj.has(key) && !obj.isNull(key)) {
                obj.optString(key)
            } else {
                ""
            }
        Chunk(
            content = field(delta, "content").ifEmpty { field(message, "content") },
            reasoning = field(delta, "reasoning_content")
                .ifEmpty { field(message, "reasoning_content") },
            usage = usage,
            model = model,
        )
    }.getOrNull()

    private fun parseMessageResult(body: String): CompletionResult = runCatching {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
        val message = if (choices != null && choices.length() > 0) {
            choices.optJSONObject(0)?.optJSONObject("message")
        } else {
            null
        }
        CompletionResult(
            text = message?.optString("content").orEmpty(),
            reasoning = message?.optString("reasoning_content").orEmpty(),
            usage = parseUsage(root.optJSONObject("usage")),
            model = root.optString("model"),
        )
    }.getOrDefault(CompletionResult(text = ""))

    private fun parseUsage(obj: JSONObject?): UsageInfo {
        if (obj == null) return UsageInfo()
        val details = obj.optJSONObject("completion_tokens_details")
        return UsageInfo(
            promptTokens = obj.optInt("prompt_tokens"),
            completionTokens = obj.optInt("completion_tokens"),
            reasoningTokens = details?.optInt("reasoning_tokens") ?: 0,
            cacheHitTokens = obj.optInt("prompt_cache_hit_tokens"),
            cacheMissTokens = obj.optInt("prompt_cache_miss_tokens"),
        )
    }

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

        /**
         * DeepSeek balance endpoint: {root}/user/balance, where root is
         * the base URL without /v1 or /chat/completions suffixes.
         */
        fun balanceEndpoint(baseUrl: String): String {
            var base = baseUrl.trim().trimEnd('/')
            base = base.removeSuffix("/chat/completions")
            base = base.removeSuffix("/v1")
            return "$base/user/balance"
        }
    }
}
