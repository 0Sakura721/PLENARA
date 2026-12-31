package com.plenara.app.net

import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.ThinkTags
import com.plenara.app.data.ProviderSettings
import com.plenara.app.data.normalizeBaseUrl
import com.plenara.app.data.resolvedChatUrl
import java.io.BufferedReader
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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
    /** Base64-encoded audio attached to this turn (input_audio part). */
    val audioBase64: String? = null,
    val audioFormat: String = "mp3",
    /** Base64-encoded video attached to this turn (video_url part). */
    val videoBase64: String? = null,
    val videoMime: String = "video/mp4",
    /** Assistant turn: raw JSON array string of tool_calls to echo back. */
    val toolCallsJson: String? = null,
    /** Tool-role turn: id of the call being answered. */
    val toolCallId: String? = null,
    /** Assistant turn with tools: DeepSeek requires reasoning_content echoed. */
    val reasoningContent: String? = null,
)

/** One tool call requested by the model (function calling). */
data class ToolCallData(
    val id: String,
    val name: String,
    /** Raw JSON object string of the function arguments. */
    val argumentsJson: String,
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
    val includeUsage: Boolean = true,
    // v0.6.0 additions; null/empty = omit the field entirely.
    val presencePenalty: Double? = null,
    val frequencyPenalty: Double? = null,
    val seed: Int? = null,
    val stopSequences: List<String> = emptyList(),
    /** Raw JSON array string of OpenAI tool definitions; null = no tools. */
    val toolsJson: String? = null,
)

/**
 * Transport-level options (Operit-style model configuration): custom
 * headers, extra request-body fields, per-call timeouts, retry and the
 * global request queue. Applied to every request; the queue and retry
 * only wrap the heavy calls (completion / responses search).
 */
data class RequestOptions(
    /** Extra HTTP headers; a user Authorization replaces the Bearer one. */
    val headers: List<Pair<String, String>> = emptyList(),
    /** Raw JSON object merged into the body before core fields override. */
    val extraBodyJson: String = "",
    val connectTimeoutSec: Int = 30,
    val readTimeoutSec: Int = 300,
    /** Extra attempts on HTTP 429/5xx or IO failure before any output. */
    val retryCount: Int = 0,
    val queueEnabled: Boolean = true,
    val maxConcurrency: Int = 2,
    val minIntervalMs: Int = 0,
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
    /** Tool calls requested by the model; text may be empty when present. */
    val toolCalls: List<ToolCallData> = emptyList(),
    val finishReason: String = "",
    /** v0.8.0: JSON array of tool timeline records for this reply. */
    val toolTimelineJson: String? = null,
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

/** Result of a connection test: Chinese summary, latency, model count. */
data class ConnectionTestResult(
    val message: String,
    val latencyMs: Long,
    val modelCount: Int,
)

/** Result of a Responses-API web search (DeepSeek 联网搜索）. */
data class ResponsesResult(
    val text: String,
    /** Citation lines ("标题：URL" or bare URL), de-duplicated. */
    val citations: List<String>,
    val usage: UsageInfo,
    val model: String,
)

class ChatException(message: String, val httpCode: Int = 0) : Exception(message)

/**
 * Minimal client for OpenAI-compatible chat completions, with deep
 * DeepSeek adaptation: thinking mode parameters, reasoning_content
 * streaming, usage/cache accounting, balance query, and Chinese error
 * guidance per HTTP status. Works with any provider exposing
 * POST {baseUrl}/chat/completions (SSE when streaming) and
 * GET {baseUrl}/models. The API key is sent only to the configured
 * base URL and is never logged.
 *
 * v0.6.0 adds Operit-style model configuration: custom headers, extra
 * body fields, per-call timeouts, retry with backoff, a global FIFO
 * request queue ([RequestGate]), function calling (tool definitions in,
 * tool calls out, tool results echoed back), audio/video content parts,
 * and DeepSeek Responses-API web search.
 */

/**
 * Per-request cancellation registry (v0.19.0 legacy-bug fix).
 *
 * The old client kept one global current-call + cancel-requested
 * flag: starting any request reset the flag, and cancelling hit
 * whichever call happened to be latest, so stopping the foreground
 * generation could kill (or fail to kill) a background summary /
 * diagnosis / feed request sharing the client, and a cancel aimed at
 * one request poisoned the next one's retry logic.
 *
 * Here every request registers a [Handle] under a caller-chosen id
 * (request id, or a session-scoped id such as "session:42"; several
 * in-flight requests may share one id and cancel together). Cancelling
 * an id touches only its handles. A handle cancelled before its HTTP
 * call exists (still queued) fires the cancel action the moment one
 * attaches, and [Handle.isCancelled] lets retry/queue code bail out.
 * Pure and thread-safe; unit-tested without OkHttp.
 */
class RequestCancellationRegistry {

    class Handle internal constructor(val id: String) {
        @Volatile
        var isCancelled: Boolean = false
            private set

        @Volatile
        private var cancelAction: (() -> Unit)? = null

        /** Idempotent; runs the attached action at most once. */
        fun cancel() {
            val action: (() -> Unit)?
            synchronized(this) {
                if (isCancelled) return
                isCancelled = true
                action = cancelAction
                cancelAction = null
            }
            action?.invoke()
        }

        /**
         * Attaches the live call's cancel action (retries attach a
         * fresh one per attempt). If already cancelled, runs it now.
         */
        fun attach(action: () -> Unit) {
            val runNow: Boolean
            synchronized(this) {
                runNow = isCancelled
                if (!runNow) cancelAction = action
            }
            if (runNow) action()
        }

        /** Detaches [action] only if it is still the attached one. */
        fun detach(action: () -> Unit) {
            synchronized(this) {
                if (cancelAction === action) cancelAction = null
            }
        }
    }

    private val lock = Any()
    private val byId = mutableMapOf<String, MutableSet<Handle>>()
    private val registrationOrder = ArrayDeque<Handle>()

    fun register(id: String): Handle {
        val handle = Handle(id)
        synchronized(lock) {
            byId.getOrPut(id) { mutableSetOf() }.add(handle)
            registrationOrder.addLast(handle)
        }
        return handle
    }

    fun unregister(handle: Handle) {
        synchronized(lock) {
            byId[handle.id]?.let { handles ->
                handles.remove(handle)
                if (handles.isEmpty()) byId.remove(handle.id)
            }
            registrationOrder.remove(handle)
        }
    }

    /** Cancels every in-flight request registered under [id]. */
    fun cancel(id: String): Boolean {
        val targets = synchronized(lock) { byId[id]?.toList().orEmpty() }
        targets.forEach { it.cancel() }
        return targets.isNotEmpty()
    }

    /** Cancels only the most recently registered in-flight request. */
    fun cancelLatest(): Boolean {
        val target = synchronized(lock) { registrationOrder.lastOrNull() }
        target?.cancel()
        return target != null
    }

    fun cancelAll(): Int {
        val targets = synchronized(lock) { registrationOrder.toList() }
        targets.forEach { it.cancel() }
        return targets.size
    }

    fun activeCount(id: String? = null): Int = synchronized(lock) {
        if (id == null) registrationOrder.size else byId[id]?.size ?: 0
    }

    fun isCancelled(id: String): Boolean = synchronized(lock) {
        byId[id]?.any { it.isCancelled } ?: false
    }
}

class ChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) {

    /** Every in-flight request, keyed by caller id (see registry doc). */
    private val cancellations = RequestCancellationRegistry()

    /** Requests currently waiting in the global queue. */
    val queueWaiting: StateFlow<Int> = RequestGate.waiting

    /**
     * Legacy entry point, kept for existing callers: cancels only the
     * most recently started in-flight request. Prefer [cancel] with the
     * id passed as `requestId`, so stopping one generation can never
     * kill an unrelated background request (or miss its own).
     */
    fun cancelCurrent() {
        cancellations.cancelLatest()
    }

    /**
     * Cancels the in-flight request(s) registered under [requestId]
     * (the same id passed to streamCompletion / responsesSearch / the
     * light calls; a session-scoped id cancels that session's work).
     * Other requests are untouched. True when something was cancelled.
     * A cancelled call throws IOException and is never retried.
     */
    fun cancel(requestId: String): Boolean = cancellations.cancel(requestId)

    /** Cancels every in-flight request on this client. */
    fun cancelAll(): Int = cancellations.cancelAll()

    /** In-flight request count, overall or for one [requestId]. */
    fun activeRequests(requestId: String? = null): Int =
        cancellations.activeCount(requestId)

    private fun register(requestId: String?): RequestCancellationRegistry.Handle =
        cancellations.register(requestId?.takeIf { it.isNotBlank() }
            ?: "req:" + UUID.randomUUID().toString())

    /**
     * Runs [block] with [handle] registered; coroutine cancellation of
     * the caller also cancels the handle, so a cancelled generation
     * aborts its socket instead of blocking an IO thread to timeout.
     */
    private suspend fun <T> withRegistered(
        handle: RequestCancellationRegistry.Handle,
        block: suspend () -> T,
    ): T {
        val job = currentCoroutineContext()[Job]
        val hook = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) handle.cancel()
        }
        try {
            return block()
        } finally {
            hook?.dispose()
            cancellations.unregister(handle)
        }
    }

    /**
     * Runs one completion. [onDelta] receives answer fragments and
     * [onReasoning] chain-of-thought fragments (DeepSeek thinking mode),
     * both on a background thread. Returns the assembled
     * [CompletionResult] (which may carry tool calls instead of text).
     * Throws [ChatException] with a user-readable Chinese message on
     * failure, or [IOException] if cancelled via [cancel] / [cancelCurrent].
     */
    suspend fun streamCompletion(
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        params: ModelParams = ModelParams(),
        options: RequestOptions = RequestOptions(),
        requestId: String? = null,
        onReasoning: (String) -> Unit = {},
        onDelta: (String) -> Unit,
    ): CompletionResult {
        val handle = register(requestId)
        var emitted = false
        val work: suspend () -> CompletionResult = {
            if (handle.isCancelled) throw IOException("请求已取消")
            withContext(Dispatchers.IO) {
                withRetry(options, handle, emitted = { emitted }) {
                    attemptCompletion(
                        handle, settings, turns, params, options,
                        onReasoning = { fragment ->
                            emitted = true
                            onReasoning(fragment)
                        },
                        onDelta = { fragment ->
                            emitted = true
                            onDelta(fragment)
                        },
                    )
                }
            }
        }
        return withRegistered(handle) {
            if (options.queueEnabled) {
                RequestGate.withPermit(
                    options.maxConcurrency, options.minIntervalMs, work,
                )
            } else {
                work()
            }
        }
    }

    private fun attemptCompletion(
        handle: RequestCancellationRegistry.Handle,
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        params: ModelParams,
        options: RequestOptions,
        onReasoning: (String) -> Unit,
        onDelta: (String) -> Unit,
    ): CompletionResult {
        val payload = buildPayload(settings, turns, params, options)
        val request = Request.Builder()
            .url(endpoint(settings.baseUrl))
            .header(
                "Accept",
                if (params.streaming) "text/event-stream" else "application/json",
            )
            .apply { applyHeaders(this, settings, options, jsonBody = true) }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return executeForResult(handle, request, settings, options) { call, bodyText, streamReader ->
            if (params.streaming) {
                readStream(call, streamReader(), onReasoning, onDelta)
            } else {
                val result = parseMessageResult(bodyText())
                if (result.text.isEmpty() && result.reasoning.isEmpty() &&
                    result.toolCalls.isEmpty()
                ) {
                    throw ChatException("模型返回了空回复，请检查模型名称后重试。")
                }
                if (result.reasoning.isNotEmpty()) onReasoning(result.reasoning)
                if (result.text.isNotEmpty()) onDelta(result.text)
                result
            }
        }
    }

    private fun buildPayload(
        settings: ProviderSettings,
        turns: List<ChatTurn>,
        params: ModelParams,
        options: RequestOptions,
    ): JSONObject {
        val payload = JSONObject()
        mergeExtraBody(payload, options)
        payload.put("model", settings.model)
        payload.put("stream", params.streaming)
        if (params.streaming && params.includeUsage) {
            payload.put(
                "stream_options",
                JSONObject().apply { put("include_usage", true) },
            )
        }
        if (params.sendSamplingParams) {
            payload.put("temperature", params.temperature)
            payload.put("top_p", params.topP)
        }
        if (params.maxTokens > 0) payload.put("max_tokens", params.maxTokens)
        params.presencePenalty?.let { payload.put("presence_penalty", it) }
        params.frequencyPenalty?.let { payload.put("frequency_penalty", it) }
        params.seed?.let { payload.put("seed", it) }
        if (params.stopSequences.isNotEmpty()) {
            payload.put(
                "stop",
                JSONArray().apply { params.stopSequences.forEach { put(it) } },
            )
        }
        params.thinkingEnabled?.let { enabled ->
            payload.put(
                "thinking",
                JSONObject().apply {
                    put("type", if (enabled) "enabled" else "disabled")
                },
            )
        }
        params.reasoningEffort?.takeIf { it.isNotBlank() }
            ?.let { payload.put("reasoning_effort", it) }
        params.toolsJson?.takeIf { it.isNotBlank() }?.let { tools ->
            runCatching { JSONArray(tools) }.getOrNull()
                ?.let { payload.put("tools", it) }
        }
        payload.put(
            "messages",
            JSONArray().apply { turns.forEach { put(turnToJson(it)) } },
        )
        return payload
    }

    /**
     * Merges user-supplied extra body fields first; core fields written
     * afterwards override same-named keys. Invalid JSON is ignored here
     * (the UI validates it before saving).
     */
    private fun mergeExtraBody(payload: JSONObject, options: RequestOptions) {
        val extra = options.extraBodyJson.trim()
        if (extra.isEmpty()) return
        runCatching {
            val obj = JSONObject(extra)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                payload.put(key, obj.get(key))
            }
        }
    }

    /** Lists model ids from GET {baseUrl}/models, sorted. Bypasses the queue. */
    suspend fun fetchModels(
        settings: ProviderSettings,
        options: RequestOptions = RequestOptions(),
        requestId: String? = null,
    ): List<String> {
        val handle = register(requestId)
        return withRegistered(handle) {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(modelsEndpoint(settings.baseUrl))
                    .header("Accept", "application/json")
                    .apply { applyHeaders(this, settings, options, jsonBody = false) }
                    .get()
                    .build()
                val text = executeForText(handle, request, settings, options)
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
        }
    }

    /**
     * Verifies connectivity/credentials by listing models; the Chinese
     * summary includes latency, model count and whether the configured
     * model appears in the list.
     */
    suspend fun testConnection(
        settings: ProviderSettings,
        options: RequestOptions = RequestOptions(),
        requestId: String? = null,
    ): ConnectionTestResult {
        val startedAt = System.currentTimeMillis()
        val models = fetchModels(settings, options, requestId)
        val latencyMs = System.currentTimeMillis() - startedAt
        val message = when {
            models.isEmpty() ->
                "连接成功（${latencyMs}ms），但服务商未返回任何模型。"
            settings.model.trim() in models ->
                "连接成功（${latencyMs}ms），共 ${models.size} 个模型，当前模型可用。"
            else ->
                "连接成功（${latencyMs}ms），共 ${models.size} 个模型，" +
                    "但列表中未找到该模型（${settings.model.trim()}），请检查模型名称。"
        }
        return ConnectionTestResult(
            message = message,
            latencyMs = latencyMs,
            modelCount = models.size,
        )
    }

    /**
     * DeepSeek account balance via GET {root}/user/balance. Prefers the
     * CNY entry when several currencies are returned. Bypasses the queue.
     */
    suspend fun fetchBalance(
        settings: ProviderSettings,
        options: RequestOptions = RequestOptions(),
        requestId: String? = null,
    ): BalanceInfo {
        val handle = register(requestId)
        return withRegistered(handle) {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(balanceEndpoint(settings.baseUrl))
                    .header("Accept", "application/json")
                    .apply { applyHeaders(this, settings, options, jsonBody = false) }
                    .get()
                    .build()
                val text = executeForText(
                    handle, request, settings, options, ioTarget = "DeepSeek",
                )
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
            val info = chosen ?: throw ChatException("DeepSeek 未返回余额明细。")
            BalanceInfo(
                isAvailable = root.optBoolean("is_available", true),
                currency = info.optString("currency", "CNY"),
                totalBalance = info.optString("total_balance", "0"),
                grantedBalance = info.optString("granted_balance", "0"),
                toppedUpBalance = info.optString("topped_up_balance", "0"),
            )
            }
        }
    }

    /**
     * DeepSeek Responses-API web search: POST {baseUrl}/responses with a
     * web_search tool, non-streaming. Parsing is tolerant (output_text
     * shortcut or output[] message items, citations from annotations).
     * Runs inside the request queue like a completion.
     */
    suspend fun responsesSearch(
        settings: ProviderSettings,
        input: String,
        options: RequestOptions = RequestOptions(),
        requestId: String? = null,
    ): ResponsesResult {
        val handle = register(requestId)
        val work: suspend () -> ResponsesResult = {
            if (handle.isCancelled) throw IOException("请求已取消")
            withContext(Dispatchers.IO) {
                withRetry(options, handle, emitted = { false }) {
                    attemptResponsesSearch(handle, settings, input, options)
                }
            }
        }
        return withRegistered(handle) {
            if (options.queueEnabled) {
                RequestGate.withPermit(
                    options.maxConcurrency, options.minIntervalMs, work,
                )
            } else {
                work()
            }
        }
    }

    private fun attemptResponsesSearch(
        handle: RequestCancellationRegistry.Handle,
        settings: ProviderSettings,
        input: String,
        options: RequestOptions,
    ): ResponsesResult {
        val payload = JSONObject()
        mergeExtraBody(payload, options)
        payload.put("model", settings.model)
        payload.put("input", input)
        payload.put(
            "tools",
            JSONArray().apply {
                put(JSONObject().apply { put("type", "web_search") })
            },
        )
        val request = Request.Builder()
            .url(responsesEndpoint(settings.baseUrl))
            .header("Accept", "application/json")
            .apply { applyHeaders(this, settings, options, jsonBody = true) }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val text = executeForText(handle, request, settings, options, retryableIo = true)
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw ChatException("DeepSeek 联网搜索未返回内容。")
        val result = parseResponsesResult(root, settings.model)
        if (result.text.isBlank()) {
            throw ChatException("DeepSeek 联网搜索未返回内容。")
        }
        return result
    }

    private fun parseResponsesResult(root: JSONObject, fallbackModel: String): ResponsesResult {
        val citations = linkedSetOf<String>()
        fun addCitation(url: String, title: String) {
            val cleanUrl = url.trim()
            if (cleanUrl.isEmpty()) return
            val cleanTitle = title.trim()
            citations += if (cleanTitle.isEmpty()) cleanUrl else "$cleanTitle：$cleanUrl"
        }
        val text = StringBuilder()
        val outputText = root.optString("output_text")
        if (outputText.isNotBlank()) text.append(outputText)
        val output = root.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                val content = item.optJSONArray("content") ?: continue
                val itemText = StringBuilder()
                for (j in 0 until content.length()) {
                    val part = content.optJSONObject(j) ?: continue
                    val type = part.optString("type")
                    if (type == "output_text" || type == "text" || type.isEmpty()) {
                        itemText.append(part.optString("text"))
                    }
                    addCitation(part.optString("url"), part.optString("title"))
                    val annotations = part.optJSONArray("annotations")
                    if (annotations != null) {
                        for (k in 0 until annotations.length()) {
                            val annotation = annotations.optJSONObject(k) ?: continue
                            addCitation(
                                annotation.optString("url"),
                                annotation.optString("title"),
                            )
                        }
                    }
                }
                if (itemText.isNotEmpty() && outputText.isBlank()) {
                    if (text.isNotEmpty() && !text.endsWith("\n")) text.append("\n\n")
                    text.append(itemText)
                }
            }
        }
        return ResponsesResult(
            text = text.toString().trim(),
            citations = citations.toList(),
            usage = parseUsage(root.optJSONObject("usage")),
            model = root.optString("model").ifBlank { fallbackModel },
        )
    }

    // ---- Transport plumbing ----

    /** IO failure that may be retried; carries the Chinese user message. */
    private class IoFailure(message: String) : Exception(message)

    /**
     * Retries [block] up to `options.retryCount` extra times on HTTP
     * 429/5xx or IO failure, but only while nothing has been emitted to
     * the UI yet and the user has not cancelled. Backoff 1s/2s/4s
     * (capped), cancellable via coroutine cancellation.
     */
    private suspend fun <T> withRetry(
        options: RequestOptions,
        handle: RequestCancellationRegistry.Handle,
        emitted: () -> Boolean,
        block: suspend () -> T,
    ): T {
        val maxRetries = options.retryCount.coerceIn(0, 5)
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: ChatException) {
                val retryable = e.httpCode == 429 || e.httpCode in 500..599
                if (!retryable || emitted() || handle.isCancelled ||
                    attempt >= maxRetries
                ) {
                    throw e
                }
            } catch (e: IoFailure) {
                if (emitted() || handle.isCancelled || attempt >= maxRetries) {
                    throw ChatException(e.message ?: "网络错误：无法连接到服务商")
                }
            }
            // Raw IOException (cancelled call) and CancellationException
            // are deliberately not caught: they always propagate.
            attempt++
            delay(minOf(1000L shl (attempt - 1).coerceAtMost(2), 4000L))
            if (handle.isCancelled) throw IOException("请求已取消")
        }
    }

    private fun clientFor(options: RequestOptions): OkHttpClient =
        http.newBuilder()
            .connectTimeout(options.connectTimeoutSec.coerceAtLeast(1).toLong(), TimeUnit.SECONDS)
            .readTimeout(options.readTimeoutSec.coerceAtLeast(1).toLong(), TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

    /**
     * Default auth/content headers first, then user headers via header()
     * (replace semantics): a user Authorization replaces the Bearer
     * header and duplicate names keep the last value. Malformed header
     * names/values are skipped instead of crashing the request.
     */
    private fun applyHeaders(
        builder: Request.Builder,
        settings: ProviderSettings,
        options: RequestOptions,
        jsonBody: Boolean,
    ) {
        builder.header("Authorization", "Bearer ${settings.apiKey}")
        if (jsonBody) builder.header("Content-Type", "application/json")
        for ((name, value) in options.headers) {
            val cleanName = name.trim()
            if (cleanName.isEmpty()) continue
            runCatching { builder.header(cleanName, value) }
        }
    }

    /**
     * Executes [request] and hands the success body to [consume] as lazy
     * text / stream accessors. Non-2xx maps to [httpError]; network IO
     * failures become [IoFailure] (retryable); a cancelled call rethrows
     * the raw [IOException] as before.
     */
    private fun <T> executeForResult(
        handle: RequestCancellationRegistry.Handle,
        request: Request,
        settings: ProviderSettings,
        options: RequestOptions,
        consume: (call: Call, bodyText: () -> String, streamReader: () -> BufferedReader) -> T,
    ): T {
        val call = clientFor(options).newCall(request)
        val cancelAction: () -> Unit = { call.cancel() }
        handle.attach(cancelAction)
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                if (call.isCanceled()) throw e
                throw IoFailure("网络错误：${e.message ?: "无法连接到服务商"}")
            }
            response.use { resp ->
                val body = resp.body ?: throw ChatException("服务商返回了空响应。")
                if (!resp.isSuccessful) {
                    val detail = runCatching { body.string().take(600) }
                        .getOrDefault("")
                    throw httpError(resp.code, detail, settings.baseUrl)
                }
                return consume(
                    call,
                    { readBodyText(call) { body.string() } },
                    { body.charStream().buffered() },
                )
            }
        } finally {
            handle.detach(cancelAction)
        }
    }

    /**
     * Executes [request] and returns the success body as text. With
     * [retryableIo] (responses search, inside [withRetry]) network IO
     * failures surface as [IoFailure]; light calls get [ChatException]
     * directly, as before.
     */
    private fun executeForText(
        handle: RequestCancellationRegistry.Handle,
        request: Request,
        settings: ProviderSettings,
        options: RequestOptions,
        retryableIo: Boolean = false,
        ioTarget: String = "服务商",
    ): String {
        fun ioError(e: IOException): Exception {
            val message = "网络错误：${e.message ?: "无法连接到$ioTarget"}"
            return if (retryableIo) IoFailure(message) else ChatException(message)
        }
        val call = clientFor(options).newCall(request)
        val cancelAction: () -> Unit = { call.cancel() }
        handle.attach(cancelAction)
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                if (call.isCanceled()) throw e
                throw ioError(e)
            }
            response.use { resp ->
                val body = resp.body ?: throw ChatException("服务商返回了空响应。")
                val text = try {
                    body.string()
                } catch (e: IOException) {
                    if (call.isCanceled()) throw e
                    throw ioError(e)
                }
                if (!resp.isSuccessful) {
                    throw httpError(resp.code, text.take(600), settings.baseUrl)
                }
                return text
            }
        } finally {
            handle.detach(cancelAction)
        }
    }

    private fun readBodyText(call: Call, read: () -> String): String =
        try {
            read()
        } catch (e: IOException) {
            if (call.isCanceled()) throw e
            throw IoFailure("连接中断：${e.message ?: "响应读取失败"}")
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

    private fun turnToJson(turn: ChatTurn): JSONObject {
        if (turn.role == "tool") {
            return JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", turn.toolCallId ?: "")
                put("content", turn.content)
            }
        }
        val toolCallsJson = turn.toolCallsJson
        if (!toolCallsJson.isNullOrBlank()) {
            return JSONObject().apply {
                put("role", turn.role)
                if (turn.content.isEmpty()) {
                    put("content", JSONObject.NULL)
                } else {
                    put("content", turn.content)
                }
                put(
                    "tool_calls",
                    runCatching { JSONArray(toolCallsJson) }
                        .getOrDefault(JSONArray()),
                )
                turn.reasoningContent?.let { put("reasoning_content", it) }
            }
        }
        val hasAttachments = !turn.imageBase64.isNullOrBlank() ||
            !turn.audioBase64.isNullOrBlank() ||
            !turn.videoBase64.isNullOrBlank()
        return JSONObject().apply {
            put("role", turn.role)
            if (!hasAttachments) {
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
                        turn.imageBase64?.takeIf { it.isNotBlank() }?.let { image ->
                            put(
                                JSONObject().apply {
                                    put("type", "image_url")
                                    put(
                                        "image_url",
                                        JSONObject().apply {
                                            put(
                                                "url",
                                                "data:${turn.imageMime};base64,$image",
                                            )
                                        },
                                    )
                                },
                            )
                        }
                        turn.audioBase64?.takeIf { it.isNotBlank() }?.let { audio ->
                            put(
                                JSONObject().apply {
                                    put("type", "input_audio")
                                    put(
                                        "input_audio",
                                        JSONObject().apply {
                                            put("data", audio)
                                            put("format", turn.audioFormat)
                                        },
                                    )
                                },
                            )
                        }
                        turn.videoBase64?.takeIf { it.isNotBlank() }?.let { video ->
                            put(
                                JSONObject().apply {
                                    put("type", "video_url")
                                    put(
                                        "video_url",
                                        JSONObject().apply {
                                            put(
                                                "url",
                                                "data:${turn.videoMime};base64,$video",
                                            )
                                        },
                                    )
                                },
                            )
                        }
                    },
                )
            }
        }
    }

    /** Accumulates one streamed tool call by its delta index. */
    private class ToolCallAccumulator {
        var id: String = ""
        var name: String = ""
        val arguments: StringBuilder = StringBuilder()
    }

    private fun readStream(
        call: Call,
        reader: BufferedReader,
        onReasoning: (String) -> Unit,
        onDelta: (String) -> Unit,
    ): CompletionResult {
        val full = StringBuilder()
        val reasoning = StringBuilder()
        val toolAccumulators = sortedMapOf<Int, ToolCallAccumulator>()
        var usage = UsageInfo()
        var model = ""
        var finishReason = ""
        while (true) {
            val line = try {
                reader.readLine()
            } catch (e: IOException) {
                if (call.isCanceled()) throw e
                throw IoFailure("连接中断：${e.message ?: "流已关闭"}")
            } ?: break
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") break
            val chunk = parseChunk(data) ?: continue
            if (chunk.model.isNotBlank()) model = chunk.model
            if (chunk.usage.hasData) {
                usage = UsageInfo(
                    promptTokens = maxOf(usage.promptTokens, chunk.usage.promptTokens),
                    completionTokens = maxOf(
                        usage.completionTokens, chunk.usage.completionTokens,
                    ),
                    reasoningTokens = maxOf(
                        usage.reasoningTokens, chunk.usage.reasoningTokens,
                    ),
                    cacheHitTokens = maxOf(
                        usage.cacheHitTokens, chunk.usage.cacheHitTokens,
                    ),
                    cacheMissTokens = maxOf(
                        usage.cacheMissTokens, chunk.usage.cacheMissTokens,
                    ),
                )
            }
            if (chunk.finishReason.isNotBlank()) finishReason = chunk.finishReason
            for (toolDelta in chunk.toolDeltas) {
                val acc = toolAccumulators.getOrPut(toolDelta.index) {
                    ToolCallAccumulator()
                }
                if (toolDelta.id.isNotBlank()) acc.id = toolDelta.id
                if (toolDelta.name.isNotBlank()) acc.name = toolDelta.name
                if (toolDelta.replace) acc.arguments.setLength(0)
                acc.arguments.append(toolDelta.argumentsFragment)
            }
            if (chunk.reasoning.isNotEmpty()) {
                reasoning.append(chunk.reasoning)
                onReasoning(chunk.reasoning)
            }
            if (chunk.content.isNotEmpty()) {
                full.append(chunk.content)
                onDelta(chunk.content)
            }
        }
        val toolCalls = toolAccumulators.entries
            .filter { (_, acc) -> acc.name.isNotBlank() || acc.id.isNotBlank() }
            .map { (index, acc) ->
                ToolCallData(
                    id = acc.id.ifBlank { "call_$index" },
                    name = acc.name,
                    argumentsJson = acc.arguments.toString().ifBlank { "{}" },
                )
            }
        if (full.isEmpty() && reasoning.isEmpty() && toolCalls.isEmpty()) {
            throw ChatException("模型返回了空回复，请检查模型名称后重试。")
        }
        val (visibleText, thinkText) = ThinkTags.split(full.toString())
        return CompletionResult(
            text = visibleText,
            reasoning = listOf(reasoning.toString(), thinkText)
                .filter { it.isNotBlank() }.joinToString("\n"),
            usage = usage,
            model = model,
            toolCalls = toolCalls,
            finishReason = finishReason,
        )
    }

    private data class ToolDelta(
        val index: Int,
        val id: String,
        val name: String,
        val argumentsFragment: String,
        /** True when sourced from a complete message (set, don't append). */
        val replace: Boolean,
    )

    private data class Chunk(
        val content: String,
        val reasoning: String,
        val usage: UsageInfo,
        val model: String,
        val finishReason: String,
        val toolDeltas: List<ToolDelta>,
    )

    private fun parseChunk(data: String): Chunk? = runCatching {
        val root = JSONObject(data)
        val usage = parseUsage(root.optJSONObject("usage"))
        val model = root.optString("model")
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            // Final usage-only chunk (stream_options.include_usage).
            return@runCatching Chunk("", "", usage, model, "", emptyList())
        }
        val choice = choices.optJSONObject(0)
            ?: return@runCatching Chunk("", "", usage, model, "", emptyList())
        val delta = choice.optJSONObject("delta")
        val message = choice.optJSONObject("message")
        val finishReason = if (choice.has("finish_reason") &&
            !choice.isNull("finish_reason")
        ) {
            choice.optString("finish_reason")
        } else {
            ""
        }
        val deltaTools = parseToolDeltas(delta?.optJSONArray("tool_calls"), replace = false)
        val toolDeltas = deltaTools.ifEmpty {
            parseToolDeltas(message?.optJSONArray("tool_calls"), replace = true)
        }
        Chunk(
            content = fieldText(delta, "content")
                .ifEmpty { fieldText(message, "content") },
            reasoning = fieldText(delta, "reasoning_content")
                .ifEmpty { fieldText(delta, "reasoning") }
                .ifEmpty { fieldText(message, "reasoning_content") }
                .ifEmpty { fieldText(message, "reasoning") },
            usage = usage,
            model = model,
            finishReason = finishReason,
            toolDeltas = toolDeltas,
        )
    }.getOrNull()

    /** Tolerant tool_calls[] parsing; malformed entries are skipped. */
    private fun parseToolDeltas(array: JSONArray?, replace: Boolean): List<ToolDelta> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val function = obj.optJSONObject("function")
                add(
                    ToolDelta(
                        index = obj.optInt("index", i),
                        id = obj.optString("id"),
                        name = function?.optString("name").orEmpty(),
                        argumentsFragment = argumentsText(function),
                        replace = replace,
                    ),
                )
            }
        }
    }

    /** function.arguments as text; some providers send a raw object. */
    private fun argumentsText(function: JSONObject?): String {
        if (function == null || !function.has("arguments") ||
            function.isNull("arguments")
        ) {
            return ""
        }
        return when (val value = function.get("arguments")) {
            is String -> value
            is JSONObject, is JSONArray -> value.toString()
            else -> value.toString()
        }
    }

    /**
     * A message field as text: plain string, or a content-parts array
     * whose text parts are joined. Missing/null yields "".
     */
    private fun fieldText(obj: JSONObject?, key: String): String {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return ""
        return when (val value = obj.get(key)) {
            is String -> value
            is JSONArray -> buildString {
                for (i in 0 until value.length()) {
                    val part = value.optJSONObject(i) ?: continue
                    append(part.optString("text"))
                }
            }
            else -> ""
        }
    }

    private fun parseMessageResult(body: String): CompletionResult = runCatching {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
        val choice = if (choices != null && choices.length() > 0) {
            choices.optJSONObject(0)
        } else {
            null
        }
        val message = choice?.optJSONObject("message")
        val toolCalls = parseToolDeltas(
            message?.optJSONArray("tool_calls"),
            replace = true,
        ).filter { it.name.isNotBlank() || it.id.isNotBlank() }
            .map { delta ->
                ToolCallData(
                    id = delta.id.ifBlank { "call_${delta.index}" },
                    name = delta.name,
                    argumentsJson = delta.argumentsFragment.ifBlank { "{}" },
                )
            }
        CompletionResult(
            text = fieldText(message, "content"),
            reasoning = fieldText(message, "reasoning_content")
                .ifEmpty { fieldText(message, "reasoning") },
            usage = parseUsage(root.optJSONObject("usage")),
            model = root.optString("model"),
            toolCalls = toolCalls,
            finishReason = if (choice != null && choice.has("finish_reason") &&
                !choice.isNull("finish_reason")
            ) {
                choice.optString("finish_reason")
            } else {
                ""
            },
        )
    }.getOrDefault(CompletionResult(text = ""))

    private fun parseUsage(obj: JSONObject?): UsageInfo {
        if (obj == null) return UsageInfo()
        val completionDetails = obj.optJSONObject("completion_tokens_details")
        val outputDetails = obj.optJSONObject("output_tokens_details")
        return UsageInfo(
            // Chat Completions names, with Responses-API fallbacks.
            promptTokens = obj.optInt("prompt_tokens")
                .takeIf { it > 0 } ?: obj.optInt("input_tokens"),
            completionTokens = obj.optInt("completion_tokens")
                .takeIf { it > 0 } ?: obj.optInt("output_tokens"),
            reasoningTokens = completionDetails?.optInt("reasoning_tokens")
                ?: outputDetails?.optInt("reasoning_tokens")
                ?: 0,
            cacheHitTokens = cacheHit(obj),
            cacheMissTokens = cacheMiss(obj),
        )
    }

    private fun cacheHit(obj: JSONObject): Int {
        val direct = obj.optInt("prompt_cache_hit_tokens")
        if (direct > 0) return direct
        // OpenAI-style: prompt_tokens_details.cached_tokens
        return obj.optJSONObject("prompt_tokens_details")
            ?.optInt("cached_tokens") ?: 0
    }

    private fun cacheMiss(obj: JSONObject): Int {
        val direct = obj.optInt("prompt_cache_miss_tokens")
        if (direct > 0) return direct
        val prompt = obj.optInt("prompt_tokens")
            .takeIf { it > 0 } ?: obj.optInt("input_tokens")
        val hit = cacheHit(obj)
        return if (prompt > 0 && hit > 0) (prompt - hit).coerceAtLeast(0) else 0
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Chat completions URL resolved from any accepted base URL form. */
        fun endpoint(baseUrl: String): String = resolvedChatUrl(baseUrl)

        /** Models endpoint derived from the normalized base URL. */
        fun modelsEndpoint(baseUrl: String): String =
            normalizeBaseUrl(baseUrl).removeSuffix("/chat/completions") + "/models"

        /**
         * DeepSeek balance endpoint: {root}/user/balance, where root is
         * the normalized base URL without /v1 or /chat/completions.
         */
        fun balanceEndpoint(baseUrl: String): String =
            normalizeBaseUrl(baseUrl)
                .removeSuffix("/chat/completions")
                .removeSuffix("/v1") + "/user/balance"

        /** Responses-API endpoint (DeepSeek web search). */
        fun responsesEndpoint(baseUrl: String): String =
            normalizeBaseUrl(baseUrl).removeSuffix("/chat/completions") + "/responses"
    }
}
