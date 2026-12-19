package com.plenara.app.agent

import com.plenara.app.data.KeystoreCrypto
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
* MCP (Model Context Protocol) remote-server support (v0.11.0).
*
* Only the Streamable HTTP transport is implemented: the phone cannot spawn
* stdio server processes, so servers must be reachable over http/https and
* speak JSON-RPC 2.0 at a single endpoint, answering either with
* `application/json` or with a `text/event-stream` (SSE) body. The legacy
* HTTP+SSE two-endpoint transport is not supported.
*
* Security posture mirrors [CustomTools] / WebFetcher: by default the
* endpoint host must resolve to public addresses only (hostname blocklist,
* resolved-address range checks, a validating [Dns] that re-checks the
* addresses OkHttp actually connects to, manual redirect following with
* per-hop validation and credential stripping on host change). A server
* may opt in to intranet targets with [McpServerConfig.allowIntranet]
* (e.g. a home-server MCP endpoint) — that choice is per server and the
* settings UI warns about it.
*
* Custom header values (typically an Authorization token) are stored
* encrypted with [KeystoreCrypto] inside [McpServerConfig.headers] and are
* decrypted only on the IO thread at request time. Exports must use
* [McpServers.toJson] with `includeHeaderValues = false`.
*
* Every public operation returns [Result] and never throws except
* [CancellationException]; failures carry a Chinese message fit for the
* settings UI or for feeding back to the model.
*/

/** One custom request header; [encryptedValue] is KeystoreCrypto ciphertext. */
data class McpHeaderEntry(
val name: String,
val encryptedValue: String = "",
)

/**
* One user-configured MCP server. [disabledTools] holds original MCP tool
* names the user switched off; tools not listed are enabled, so newly
* appearing server tools default to on.
*/
data class McpServerConfig(
val id: String,
val name: String,
val url: String = "",
val headers: List<McpHeaderEntry> = emptyList(),
val enabled: Boolean = true,
val allowIntranet: Boolean = false,
val disabledTools: Set<String> = emptySet(),
/** Browser OAuth authorization state; null when never authorized. */
val oauth: McpOAuthState? = null,
)

/** One tool advertised by a server via tools/list. */
data class McpToolInfo(
val serverId: String,
val serverName: String,
val name: String,
val title: String = "",
val description: String = "",
/** Raw JSON Schema object text (the MCP inputSchema), "{}" when absent. */
val inputSchemaJson: String = "{}",
/** annotations.readOnlyHint when the server declares it. */
val readOnlyHint: Boolean? = null,
)

/** Identity a server reported in its initialize result. */
data class McpServerInfo(
val name: String = "",
val version: String = "",
val protocolVersion: String = "",
val instructions: String = "",
)

/** initialize + tools/list outcome, for the settings "测试连接" action. */
data class McpProbeResult(
val serverInfo: McpServerInfo,
val tools: List<McpToolInfo>,
)

/** Failure with a user-readable Chinese message. */
open class McpException(message: String): Exception(message)

/**
* Config parsing / serialization, header crypto helpers, tool naming and
* OpenAI-format schema conversion for [McpServerConfig]. Parsing is
* tolerant: malformed stored JSON yields defaults or an empty list.
*/
object McpServers {

private const val MAX_TOOL_NAME_CHARS = 64
private const val MAX_DESCRIPTION_CHARS = 500

/** Fresh id for a newly created server. */
fun newId(): String =
"mcp_" + System.currentTimeMillis().toString(36) + "_" +
(0..9999).random().toString().padStart(4, '0')

/**
* Tolerant parse of the stored / imported JSON. Accepts a top-level
* array (the stored shape) or an object with a "servers" array.
* Entries with neither a name nor a URL are dropped; a missing or
* duplicated id is derived from the position so re-saving is stable.
* Header values stay encrypted exactly as stored.
*/
fun parse(json: String): List<McpServerConfig> {
val trimmed = json.trim()
if (trimmed.isEmpty()) return emptyList()
val array: JSONArray = when {
trimmed.startsWith("[") ->
runCatching { JSONArray(trimmed)}.getOrNull()?: return emptyList()
trimmed.startsWith("{") -> {
val obj = runCatching { JSONObject(trimmed)}.getOrNull()
?: return emptyList()
obj.optJSONArray("servers")?: JSONArray().put(obj)
}
else -> return emptyList()
}
val result = mutableListOf<McpServerConfig>()
val seenIds = mutableSetOf<String>()
for (i in 0 until array.length()) {
val obj = array.optJSONObject(i)?: continue
val name = obj.optString("name").trim()
val url = obj.optString("url").trim()
if (name.isEmpty() && url.isEmpty()) continue
var id = obj.optString("id").trim()
if (id.isEmpty() || id in seenIds) id = "mcp_imported_$i"
seenIds.add(id)
val headers = mutableListOf<McpHeaderEntry>()
val headerArray = obj.optJSONArray("headers")
if (headerArray!= null) {
for (j in 0 until headerArray.length()) {
val entry = headerArray.optJSONObject(j)?: continue
val headerName = entry.optString("name").trim()
if (headerName.isEmpty()) continue
headers.add(
McpHeaderEntry(
name = headerName,
encryptedValue = entry.optString("encryptedValue"),
),
)
}
}
val disabled = mutableSetOf<String>()
val disabledArray = obj.optJSONArray("disabledTools")
if (disabledArray!= null) {
for (j in 0 until disabledArray.length()) {
val toolName = disabledArray.optString(j).trim()
if (toolName.isNotEmpty()) disabled.add(toolName)
}
}
result.add(
McpServerConfig(
id = id,
name = name,
url = url,
headers = headers,
enabled = obj.optBoolean("enabled", true),
allowIntranet = obj.optBoolean("allowIntranet", false),
disabledTools = disabled,
oauth = parseOAuthState(obj.optJSONObject("oauth")),
),
)
}
return result
}

/**
* Serializes [list] as a pretty-printed JSON array. Stored form keeps
* header values as KeystoreCrypto ciphertext; with
* [includeHeaderValues] false the values are blanked (names kept) and
* the oauth object is omitted entirely, so an exported file carries
* no credential material at all (no tokens, no pending flow).
*/
fun toJson(
list: List<McpServerConfig>,
includeHeaderValues: Boolean = true,
): String {
val array = JSONArray()
list.forEach { config ->
array.put(
JSONObject().apply {
put("id", config.id)
put("name", config.name)
put("url", config.url)
put(
"headers",
JSONArray().apply {
config.headers.forEach { header ->
put(
JSONObject().apply {
put("name", header.name)
put(
"encryptedValue",
if (includeHeaderValues) {
header.encryptedValue
} else {
""
},
)
},
)
}
},
)
put("enabled", config.enabled)
put("allowIntranet", config.allowIntranet)
put(
"disabledTools",
JSONArray().apply {
config.disabledTools.sorted().forEach { put(it)}
},
)
if (includeHeaderValues) {
config.oauth?.let { put("oauth", oauthToJson(it))}
}
},
)
}
return array.toString(2)
}

/**
* Tolerant parse of the stored oauth object: missing, non-object or
* all-empty yields null; a JSON null field reads as empty. Ciphertext
* fields pass through untouched.
*/
private fun parseOAuthState(obj: JSONObject?): McpOAuthState? {
if (obj == null) return null
fun clean(key: String): String =
if (!obj.has(key) || obj.isNull(key)) {
""
} else {
obj.optString(key).trim().takeIf { it != "null"}?: ""
}
val state = McpOAuthState(
clientId = clean("clientId"),
issuer = clean("issuer"),
authorizationEndpoint = clean("authorizationEndpoint"),
tokenEndpoint = clean("tokenEndpoint"),
resource = clean("resource"),
scope = clean("scope"),
encryptedAccessToken = clean("encryptedAccessToken"),
encryptedRefreshToken = clean("encryptedRefreshToken"),
expiresAtMs = obj.optLong("expiresAtMs", 0L).coerceAtLeast(0L),
pendingState = clean("pendingState"),
pendingEncryptedVerifier = clean("pendingEncryptedVerifier"),
pendingStartedAtMs = obj.optLong("pendingStartedAtMs", 0L)
.coerceAtLeast(0L),
)
return if (state == McpOAuthState()) null else state
}

private fun oauthToJson(state: McpOAuthState): JSONObject =
JSONObject().apply {
put("clientId", state.clientId)
put("issuer", state.issuer)
put("authorizationEndpoint", state.authorizationEndpoint)
put("tokenEndpoint", state.tokenEndpoint)
put("resource", state.resource)
put("scope", state.scope)
put("encryptedAccessToken", state.encryptedAccessToken)
put("encryptedRefreshToken", state.encryptedRefreshToken)
put("expiresAtMs", state.expiresAtMs)
put("pendingState", state.pendingState)
put("pendingEncryptedVerifier", state.pendingEncryptedVerifier)
put("pendingStartedAtMs", state.pendingStartedAtMs)
}

/**
* Encrypts plaintext header pairs for storage. Keystore work: call on
* a background thread, never on the click path.
*/
fun encryptHeaders(
plain: List<Pair<String, String>>,
): List<McpHeaderEntry> = plain
.filter { it.first.isNotBlank()}
.map { (name, value) ->
McpHeaderEntry(
name = name.trim(),
encryptedValue = if (value.isEmpty()) {
""
} else {
runCatching { KeystoreCrypto.encrypt(value)}
.getOrDefault("")
},
)
}

/**
* Decrypts stored headers for one request or for the editor. Entries
* whose ciphertext no longer decrypts (keystore reset, imported from
* another device) are dropped rather than sent empty; callers can
* compare sizes against [McpServerConfig.headers] to warn the user.
* Background thread only.
*/
fun decryptHeaders(
config: McpServerConfig,
): List<Pair<String, String>> = config.headers.mapNotNull { header ->
if (header.encryptedValue.isEmpty()) {
header.name to ""
} else {
KeystoreCrypto.decrypt(header.encryptedValue)
?.let { header.name to it}
}
}

/** Editor text form: one "Name: value" header per line. */
fun formatHeaderLines(plain: List<Pair<String, String>>): String =
plain.joinToString("\n") { (name, value) -> "$name: $value"}

/**
* Parses editor header lines. Blank lines and lines starting with '#'
* are skipped; the first ':' separates name and value. Returns the
* 1-based line number of the first malformed line as the failure.
*/
fun parseHeaderLines(text: String): Result<List<Pair<String, String>>> {
val result = mutableListOf<Pair<String, String>>()
text.lines().forEachIndexed { index, rawLine ->
val line = rawLine.trim()
if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
val colon = line.indexOf(':')
if (colon <= 0) {
return Result.failure(
McpException("第 ${index + 1} 行请求头格式不正确，应为「名称: 值」"),
)
}
val name = line.substring(0, colon).trim()
val value = line.substring(colon + 1).trim()
if (name.isEmpty() || name.any { it.isWhitespace()}) {
return Result.failure(
McpException("第 ${index + 1} 行请求头名称不合法"),
)
}
result.add(name to value)
}
return Result.success(result)
}

/**
* Shape-only URL validation (no DNS) for inline editor feedback;
* returns a Chinese problem description or null when acceptable.
* The full SSRF check runs again at request time in [McpClient].
*/
fun validateUrlShape(url: String, allowIntranet: Boolean): String? {
val trimmed = url.trim()
if (trimmed.isEmpty()) return "请填写服务器地址"
val parsed = trimmed.toHttpUrlOrNull()
?: return "地址格式不正确，应为 https:// 开头的完整地址"
return McpSsrf.validateUrlShape(parsed, allowIntranet)
}

fun isToolEnabled(config: McpServerConfig, toolName: String): Boolean =
config.enabled && toolName!in config.disabledTools

/**
* Function-calling name for one MCP tool:
* `mcp__<server>__<tool>` with both segments sanitized to [a-z0-9_-]
* and the total capped at 64 chars (the server segment shrinks first;
* a still-too-long tool segment is truncated with a hash suffix so
* distinct tools stay distinct). A segment with no usable ASCII
* (e.g. purely Chinese) falls back to a stable hash.
*/
fun toolName(config: McpServerConfig, toolName: String): String {
fun sanitize(raw: String): String = raw.lowercase(Locale.ROOT)
.replace(Regex("[^a-z0-9_-]+"), "_")
.replace(Regex("_{2,}"), "_")
.trim('_', '-')
val serverSegment = sanitize(config.name)
.ifEmpty { sanitize(config.id)}
.ifEmpty { "srv_" + hashSuffix(config.id + config.url)}
var toolSegment = sanitize(toolName)
.ifEmpty { "tool_" + hashSuffix(config.id + toolName)}
val prefix = "mcp__"
val separator = "__"
val budget = MAX_TOOL_NAME_CHARS - prefix.length - separator.length
if (serverSegment.length + toolSegment.length > budget) {
val serverBudget = (budget - toolSegment.length)
.coerceAtLeast(4)
val shrunkServer = serverSegment.take(serverBudget)
.trimEnd('_', '-')
.ifEmpty { "srv"}
if (shrunkServer.length + toolSegment.length > budget) {
val suffix = "_" + hashSuffix(config.id + toolName)
val toolBudget = (budget - shrunkServer.length - suffix.length)
.coerceAtLeast(4)
toolSegment = toolSegment.take(toolBudget)
.trimEnd('_', '-') + suffix
}
return prefix + shrunkServer + separator + toolSegment
}
return prefix + serverSegment + separator + toolSegment
}

private fun hashSuffix(raw: String): String =
raw.hashCode().toUInt().toString(16).padStart(8, '0').takeLast(6)

/** Timeline / UI label for one MCP tool. */
fun displayLabel(serverName: String, toolName: String): String =
if (serverName.isBlank()) "MCP·$toolName" else "MCP·$serverName/$toolName"

/**
* OpenAI function-tool schema for one MCP tool, ready to merge into
* LearningTools.toolsJson via its customToolSchemas parameter. The
* MCP inputSchema is passed through as `parameters` (type/properties
* backfilled when a server omits them); the description is prefixed
* with the server name and truncated so a verbose server cannot flood
* the prompt.
*/
fun toToolSchema(config: McpServerConfig, tool: McpToolInfo): JSONObject {
val parameters = runCatching {
JSONObject(tool.inputSchemaJson.trim())
}.getOrNull()?: JSONObject()
parameters.remove("\$schema")
if (!parameters.has("type")) parameters.put("type", "object")
if (parameters.optJSONObject("properties") == null) {
parameters.put("properties", JSONObject())
}
val rawDescription = tool.description.ifBlank { tool.title}
.ifBlank { tool.name}
val description = "" +
truncateText(rawDescription.trim(), MAX_DESCRIPTION_CHARS)
return JSONObject().apply {
put("type", "function")
put(
"function",
JSONObject().apply {
put("name", toolName(config, tool.name))
put("description", description)
put("parameters", parameters)
},
)
}
}

/**
* Schemas for every enabled tool of [config], de-duplicated by
* function name. Empty when the server itself is disabled.
*/
fun schemasFor(
config: McpServerConfig,
tools: List<McpToolInfo>,
): List<JSONObject> {
if (!config.enabled) return emptyList()
return tools
.filter { isToolEnabled(config, it.name)}
.distinctBy { toolName(config, it.name)}
.map { toToolSchema(config, it)}
}

internal fun truncateText(text: String, maxChars: Int): String {
if (text.length <= maxChars) return text
var end = maxChars - 1
if (end > 0 && Character.isHighSurrogate(text[end - 1])) end -= 1
return text.substring(0, end).trimEnd() + "…"
}
}

/**
 * Streamable HTTP client for one [McpServerConfig]. Stateful: it keeps
 * the negotiated protocol version and the `Mcp-Session-Id` the server
 * issued at initialize, and replays both on later requests. The owner
 * should cache one client per server id and drop it when the config
 * changes (url / headers / allowIntranet) or the server is disabled.
 *
 * Not thread-safe for concurrent first use: [initialize] is guarded, but
 * callers should still serialize probe vs. tool calls per server (the
 * agent loop naturally does). All operations run on Dispatchers.IO,
 * decrypt headers there, and honor coroutine cancellation by cancelling
 * the in-flight OkHttp call.
 */
class McpClient(
    private val config: McpServerConfig,
    private val clientVersion: String = "0.13.1",
) {

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var negotiatedProtocol: String? = null

    @Volatile
    private var serverInfo: McpServerInfo? = null

    private val nextRequestId = AtomicInteger(1)
    private val initLock = Any()

    /** Decrypted once per client, on IO; null until first request. */
    @Volatile
    private var plainHeaders: List<Pair<String, String>>? = null

    /** Decrypted OAuth access token, resolved once per client on IO. */
    @Volatile
    private var oauthAccessToken: String? = null

    @Volatile
    private var oauthTokenResolved: Boolean = false

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .apply { if (!config.allowIntranet) dns(McpSsrf.validatingDns) }
        .build()

    /** initialize + tools/list, for the settings test button. */
    suspend fun probe(): Result<McpProbeResult> {
        val info = initialize().getOrElse { return Result.failure(it) }
        val tools = listTools().getOrElse { return Result.failure(it) }
        return Result.success(McpProbeResult(info, tools))
    }

    /**
     * Performs the initialize handshake once (later calls return the
     * cached [McpServerInfo]): sends our newest supported protocol
     * version, adopts whatever version the server answers with, stores
     * any Mcp-Session-Id, then posts notifications/initialized.
     */
    suspend fun initialize(): Result<McpServerInfo> {
        serverInfo?.let { return Result.success(it) }
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) {
                synchronized(initLock) {
                    serverInfo?.let { return@synchronized Result.success(it) }
                    initializeBlocking(job)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(McpException("连接 MCP 服务器失败：${e.message ?: "未知错误"}"))
        }
    }

    /**
     * tools/list with cursor pagination (capped pages/tools). Initializes
     * first when needed; on a session-expired answer it re-initializes
     * once and retries.
     */
    suspend fun listTools(): Result<List<McpToolInfo>> =
        withSessionRetry { job ->
            val tools = mutableListOf<McpToolInfo>()
            var cursor: String? = null
            var pages = 0
            while (pages < MAX_LIST_PAGES && tools.size < MAX_TOOLS) {
                pages++
                val params = JSONObject().apply {
                    if (!cursor.isNullOrEmpty()) put("cursor", cursor)
                }
                val result = rpcBlocking(
                    method = "tools/list",
                    params = params,
                    readTimeoutSeconds = META_READ_TIMEOUT_SECONDS,
                    callTimeoutSeconds = META_CALL_TIMEOUT_SECONDS,
                    job = job,
                )
                val array = result.optJSONArray("tools") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val toolName = item.optString("name").trim()
                    if (toolName.isEmpty()) continue
                    val annotations = item.optJSONObject("annotations")
                    tools.add(
                        McpToolInfo(
                            serverId = config.id,
                            serverName = config.name,
                            name = toolName,
                            title = item.optString("title").trim(),
                            description = item.optString("description").trim(),
                            inputSchemaJson =
                                item.optJSONObject("inputSchema")?.toString()
                                    ?: "{}",
                            readOnlyHint = if (
                                annotations != null &&
                                annotations.has("readOnlyHint") &&
                                !annotations.isNull("readOnlyHint")
                            ) {
                                annotations.optBoolean("readOnlyHint")
                            } else {
                                null
                            },
                        ),
                    )
                    if (tools.size >= MAX_TOOLS) break
                }
                cursor = result.optString("nextCursor").trim()
                    .takeIf { it.isNotEmpty() && it != "null" }
                if (cursor == null) break
            }
            tools
        }

    /**
     * tools/call. Success text is the flattened content blocks (text
     * verbatim; image/audio/resource blocks become bracketed notes since
     * tool results go back to the model as text), plus structuredContent
     * JSON when present, capped at [MAX_RESULT_CHARS]. A server-side
     * isError result still returns success text prefixed with
     * "工具执行失败：" so the model sees the failure and the existing
     * timeline ok-flag logic marks it; transport/protocol failures
     * return Result.failure with a Chinese message.
     */
    suspend fun callTool(
        toolName: String,
        arguments: JSONObject,
    ): Result<String> = withSessionRetry { job ->
        val params = JSONObject().apply {
            put("name", toolName)
            put("arguments", arguments)
        }
        val result = rpcBlocking(
            method = "tools/call",
            params = params,
            readTimeoutSeconds = CALL_READ_TIMEOUT_SECONDS,
            callTimeoutSeconds = 0L,
            job = job,
        )
        flattenToolResult(result)
    }

    /**
     * Best-effort session termination (HTTP DELETE with the session id,
     * per spec). Servers may answer 405; every outcome is swallowed and
     * local session state is cleared either way.
     */
    suspend fun close() {
        val session = sessionId
        sessionId = null
        serverInfo = null
        negotiatedProtocol = null
        if (session.isNullOrEmpty()) return
        try {
            withContext(Dispatchers.IO) {
                val url = endpointUrl() ?: return@withContext
                val builder = Request.Builder().url(url).delete()
                applyHeaders(builder, includeSession = false)
                builder.header(SESSION_HEADER, session)
                val client = baseClient.newBuilder()
                    .readTimeout(META_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .callTimeout(META_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build()
                runCatching { client.newCall(builder.build()).execute().close() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Termination is advisory only.
        }
    }

    // ------------------------------------------------------------ handshake

    /** Blocking; caller holds initLock and runs on IO. */
    private fun initializeBlocking(job: Job?): Result<McpServerInfo> {
        val params = JSONObject().apply {
            put("protocolVersion", REQUESTED_PROTOCOL_VERSION)
            put("capabilities", JSONObject())
            put(
                "clientInfo",
                JSONObject().apply {
                    put("name", "PLENARA")
                    put("version", clientVersion)
                },
            )
        }
        val result = try {
            rpcBlocking(
                method = "initialize",
                params = params,
                readTimeoutSeconds = META_READ_TIMEOUT_SECONDS,
                callTimeoutSeconds = META_CALL_TIMEOUT_SECONDS,
                isInitialize = true,
                job = job,
            )
        } catch (e: McpException) {
            return Result.failure(e)
        }
        val infoObject = result.optJSONObject("serverInfo")
        val info = McpServerInfo(
            name = infoObject?.optString("name")?.trim().orEmpty(),
            version = infoObject?.optString("version")?.trim().orEmpty(),
            protocolVersion = result.optString("protocolVersion").trim()
                .ifEmpty { REQUESTED_PROTOCOL_VERSION },
            instructions = McpServers.truncateText(
                result.optString("instructions").trim(),
                MAX_INSTRUCTIONS_CHARS,
            ),
        )
        negotiatedProtocol = info.protocolVersion
        serverInfo = info
        // Spec-required follow-up; a failure here is not fatal because
        // some minimal servers answer 405/404 to notifications yet serve
        // tools fine. Real breakage surfaces on the next request.
        runCatching {
            postNotificationBlocking("notifications/initialized", job)
        }
        return Result.success(info)
    }

    /**
     * Runs [block] on IO after ensuring initialization; if the server
     * reports the session is gone (HTTP 404 carrying our session id, or
     * a JSON-RPC error mentioning the session), local state is cleared,
     * initialize runs again and [block] retries exactly once.
     */
    private suspend fun <T> withSessionRetry(
        block: (Job?) -> T,
    ): Result<T> {
        initialize().getOrElse { return Result.failure(it) }
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) { Result.success(block(job)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            sessionId = null
            serverInfo = null
            negotiatedProtocol = null
            initialize().getOrElse { return Result.failure(it) }
            try {
                withContext(Dispatchers.IO) { Result.success(block(job)) }
            } catch (e2: CancellationException) {
                throw e2
            } catch (e2: McpException) {
                Result.failure(e2)
            } catch (e2: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure(
                    McpException("MCP 请求失败：${e2.message ?: "未知错误"}"),
                )
            }
        } catch (e: McpException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(McpException("MCP 请求失败：${e.message ?: "未知错误"}"))
        }
    }

    private class SessionExpiredException : McpException("MCP 会话已过期")

    // ------------------------------------------------------------ transport

    private fun endpointUrl(): HttpUrl? =
        config.url.trim().toHttpUrlOrNull()
            ?.newBuilder()?.fragment(null)?.build()

    private fun headers(): List<Pair<String, String>> {
        plainHeaders?.let { return it }
        val decrypted = McpServers.decryptHeaders(config)
        plainHeaders = decrypted
        return decrypted
    }

    /**
     * Decrypted OAuth access token, or null when there is no OAuth
     * state, the ciphertext no longer decrypts, or the plaintext is
     * not header-safe. Expiry is not checked here: refreshing is the
     * caller's job ([McpOAuth.refreshIfNeeded]) before building the
     * client, and a stale token simply draws a 401 that points at
     * re-authorizing. IO thread only (Keystore work).
     */
    private fun resolveOAuthAccessToken(): String? {
        if (oauthTokenResolved) return oauthAccessToken
        val encrypted = config.oauth?.encryptedAccessToken.orEmpty()
        val decrypted = if (encrypted.isEmpty()) {
            null
        } else {
            KeystoreCrypto.decrypt(encrypted)?.takeIf { token ->
                token.isNotBlank() &&
                    token.none { it.isWhitespace() || it.isISOControl() }
            }
        }
        oauthAccessToken = decrypted
        oauthTokenResolved = true
        return decrypted
    }

    /**
     * Applies protocol headers plus user headers. User headers may not
     * override Content-Type / Accept / Mcp-Session-Id /
     * MCP-Protocol-Version; those are owned by the transport. When the
     * user did not fill an Authorization header manually and an OAuth
     * access token is available, it is sent as a Bearer token; a manual
     * Authorization header always wins, the two are never both sent.
     * Cross-host redirects pass includeUserHeaders = false, which also
     * strips the OAuth token.
     */
    private fun applyHeaders(
        builder: Request.Builder,
        includeSession: Boolean = true,
        includeUserHeaders: Boolean = true,
    ) {
        builder.header("Accept", "application/json, text/event-stream")
        if (includeSession) {
            sessionId?.takeIf { it.isNotEmpty() }
                ?.let { builder.header(SESSION_HEADER, it) }
            negotiatedProtocol?.takeIf { it.isNotEmpty() }
                ?.let { builder.header(PROTOCOL_HEADER, it) }
        }
        if (!includeUserHeaders) return
        var manualAuthorization = false
        headers().forEach { (name, value) ->
            val trimmedName = name.trim()
            if (trimmedName.isEmpty()) return@forEach
            if (PROTECTED_HEADERS.any {
                    it.equals(trimmedName, ignoreCase = true)
                }
            ) {
                return@forEach
            }
            if (trimmedName.equals("Authorization", ignoreCase = true) &&
                value.isNotBlank()
            ) {
                manualAuthorization = true
            }
            builder.header(trimmedName, value)
        }
        if (!manualAuthorization) {
            resolveOAuthAccessToken()?.let { token ->
                builder.header("Authorization", "Bearer $token")
            }
        }
    }

    /**
     * One JSON-RPC request round trip. Returns the `result` object.
     * Throws [McpException] (Chinese message) on any failure.
     * Blocking; IO thread only.
     */
    private fun rpcBlocking(
        method: String,
        params: JSONObject,
        readTimeoutSeconds: Long,
        callTimeoutSeconds: Long,
        isInitialize: Boolean = false,
        job: Job? = null,
    ): JSONObject {
        val requestId = nextRequestId.getAndIncrement()
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", requestId)
            put("method", method)
            put("params", params)
        }.toString()
        val responseMessage = postBlocking(
            payload = payload,
            readTimeoutSeconds = readTimeoutSeconds,
            callTimeoutSeconds = callTimeoutSeconds,
            expectResponseId = requestId,
            isInitialize = isInitialize,
            job = job,
        ) ?: throw McpException(
            "MCP 服务器「${config.name}」没有返回响应（$method）",
        )
        val error = responseMessage.optJSONObject("error")
        if (error != null) {
            val code = if (error.has("code")) error.opt("code").toString() else "?"
            val message = error.optString("message").trim()
                .ifEmpty { "未知错误" }
            if (!isInitialize && isSessionErrorText(message)) {
                throw SessionExpiredException()
            }
            throw McpException(
                "MCP 服务器「${config.name}」返回错误（$code）：" +
                    McpServers.truncateText(message, 300),
            )
        }
        return responseMessage.optJSONObject("result")
            ?: throw McpException(
                "MCP 服务器「${config.name}」的响应缺少 result（$method）",
            )
    }

    /** Fire-and-forget JSON-RPC notification (no id, no result expected). */
    private fun postNotificationBlocking(method: String, job: Job?) {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
        }.toString()
        postBlocking(
            payload = payload,
            readTimeoutSeconds = META_READ_TIMEOUT_SECONDS,
            callTimeoutSeconds = META_CALL_TIMEOUT_SECONDS,
            expectResponseId = null,
            isInitialize = false,
            job = job,
        )
    }

    /**
     * POSTs [payload] to the endpoint, following redirects manually with
     * per-hop SSRF validation. When [expectResponseId] is non-null the
     * JSON-RPC response message with that id is returned (from a JSON
     * body or from the matching SSE event); notifications and unrelated
     * server messages inside an SSE stream are skipped, and reading
     * stops as soon as the matching response arrives so a server that
     * keeps the stream open cannot hang the call.
     */
    private fun postBlocking(
        payload: String,
        readTimeoutSeconds: Long,
        callTimeoutSeconds: Long,
        expectResponseId: Int?,
        isInitialize: Boolean,
        job: Job?,
    ): JSONObject? {
        var currentUrl = endpointUrl()
            ?: throw McpException(
                "MCP 服务器「${config.name}」的地址格式不正确：${config.url}",
            )
        McpSsrf.validateUrlShape(currentUrl, config.allowIntranet)
            ?.let { throw McpException(it) }
        var includeUserHeaders = true
        var redirects = 0
        val client = baseClient.newBuilder()
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .apply {
                if (callTimeoutSeconds > 0) {
                    callTimeout(callTimeoutSeconds, TimeUnit.SECONDS)
                }
            }
            .build()
        while (true) {
            if (!config.allowIntranet) {
                McpSsrf.validateHost(currentUrl)
                    ?.let { throw McpException(it) }
            }
            val request = try {
                val builder = Request.Builder()
                    .url(currentUrl)
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                applyHeaders(
                    builder,
                    includeSession = !isInitialize,
                    includeUserHeaders = includeUserHeaders,
                )
                builder.build()
            } catch (e: IllegalArgumentException) {
                throw McpException(
                    "MCP 服务器「${config.name}」的请求头不合法：" +
                        (e.message ?: "包含非法字符"),
                )
            }
            val call = client.newCall(request)
            val cancellationHandle = job?.invokeOnCompletion { cause ->
                if (cause is CancellationException) call.cancel()
            }
            try {
                val response = try {
                    call.execute()
                } catch (e: IOException) {
                    throw McpException(ioErrorMessage(e, currentUrl))
                }
                try {
                    if (response.code in REDIRECT_CODES) {
                        val location = response.header("Location")?.trim()
                        if (location.isNullOrEmpty()) {
                            throw McpException(
                                "MCP 服务器「${config.name}」请求失败：" +
                                    "HTTP ${response.code}（重定向未提供目标地址）",
                            )
                        }
                        if (redirects >= MAX_REDIRECTS) {
                            throw McpException(
                                "MCP 服务器「${config.name}」请求失败：重定向次数过多",
                            )
                        }
                        val nextUrl = currentUrl.resolve(location)
                            ?.newBuilder()?.fragment(null)?.build()
                            ?: throw McpException(
                                "MCP 服务器「${config.name}」请求失败：重定向地址不正确",
                            )
                        McpSsrf.validateUrlShape(nextUrl, config.allowIntranet)
                            ?.let { throw McpException(it) }
                        if (nextUrl.host != currentUrl.host) {
                            // Credentials and the session belong to the
                            // original host; never forward them.
                            includeUserHeaders = false
                            sessionId = null
                        }
                        redirects++
                        currentUrl = nextUrl
                        continue
                    }
                    // Capture / refresh the session id whenever offered.
                    response.header(SESSION_HEADER)?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { sessionId = it }
                    if (!response.isSuccessful) {
                        throw httpError(response, hadSession = !isInitialize)
                    }
                    if (expectResponseId == null) return null
                    return readResponseMessage(response, expectResponseId)
                } finally {
                    response.close()
                }
            } finally {
                cancellationHandle?.dispose()
            }
        }
    }

    /**
     * Extracts the JSON-RPC message answering [expectResponseId] from a
     * 2xx response, dispatching on Content-Type with a body sniff as
     * fallback for servers that mislabel.
     */
    private fun readResponseMessage(
        response: Response,
        expectResponseId: Int,
    ): JSONObject {
        val body = response.body
            ?: throw McpException("MCP 服务器「${config.name}」返回了空响应")
        val contentType = body.contentType()
        val subtype = contentType?.subtype?.lowercase(Locale.ROOT).orEmpty()
        val type = contentType?.type?.lowercase(Locale.ROOT).orEmpty()
        return when {
            type == "text" && subtype == "event-stream" ->
                readSseMessage(response, expectResponseId)
            subtype.contains("json") -> {
                val text = readBodyTextCapped(response, MAX_JSON_BYTES)
                parseJsonRpcMessage(text, expectResponseId)
            }
            else -> {
                val text = readBodyTextCapped(response, MAX_JSON_BYTES)
                val trimmed = text.trimStart()
                when {
                    trimmed.startsWith("{") ->
                        parseJsonRpcMessage(text, expectResponseId)
                    trimmed.contains("data:") ->
                        parseSseText(text, expectResponseId)
                            ?: throw noMatchingResponse()
                    trimmed.isEmpty() -> throw McpException(
                        "MCP 服务器「${config.name}」返回了空响应",
                    )
                    else -> throw McpException(
                        "MCP 服务器「${config.name}」返回了无法识别的内容" +
                            "（Content-Type: ${contentType ?: "未知"}），" +
                            "请确认地址是 MCP Streamable HTTP 端点",
                    )
                }
            }
        }
    }

    private fun noMatchingResponse(): McpException = McpException(
        "MCP 服务器「${config.name}」的响应中没有对应的 JSON-RPC 结果",
    )

    private fun parseJsonRpcMessage(
        text: String,
        expectResponseId: Int,
    ): JSONObject {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            throw McpException("MCP 服务器「${config.name}」返回了空响应")
        }
        // A batch array is not part of current MCP, but tolerate it by
        // picking the element that answers our id.
        if (trimmed.startsWith("[")) {
            val array = runCatching { JSONArray(trimmed) }.getOrNull()
                ?: throw McpException(
                    "MCP 服务器「${config.name}」返回了无法解析的 JSON",
                )
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (isResponseFor(item, expectResponseId)) return item
            }
            throw noMatchingResponse()
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: throw McpException(
                "MCP 服务器「${config.name}」返回了无法解析的 JSON",
            )
        if (!isResponseFor(obj, expectResponseId) &&
            !obj.has("result") && !obj.has("error")
        ) {
            throw noMatchingResponse()
        }
        return obj
    }

    private fun isResponseFor(message: JSONObject, expectResponseId: Int): Boolean {
        if (!message.has("id") || message.isNull("id")) return false
        val id = message.opt("id")
        return when (id) {
            is Number -> id.toInt() == expectResponseId
            else -> id?.toString() == expectResponseId.toString()
        }
    }

    /**
     * Reads an SSE body event by event until the event carrying our
     * JSON-RPC response arrives, then stops (the caller closes the
     * response) instead of waiting for a stream the server may hold
     * open for notifications. Server notifications/requests interleaved
     * in the stream are skipped; PLENARA declares no client capabilities,
     * so a compliant server will not expect answers to its requests.
     */
    private fun readSseMessage(
        response: Response,
        expectResponseId: Int,
    ): JSONObject {
        val body = response.body ?: throw noMatchingResponse()
        val source = body.source()
        val dataLines = StringBuilder()
        var totalBytes = 0L
        while (true) {
            val line = try {
                source.readUtf8Line()
            } catch (e: IOException) {
                throw McpException(ioErrorMessage(e, response.request.url))
            } ?: break
            totalBytes += line.length + 1
            if (totalBytes > MAX_SSE_BYTES) {
                throw McpException(
                    "MCP 服务器「${config.name}」的响应过长，已中断读取",
                )
            }
            when {
                line.isEmpty() -> {
                    val payload = dataLines.toString()
                    dataLines.setLength(0)
                    matchSsePayload(payload, expectResponseId)
                        ?.let { return it }
                }
                line.startsWith(":") -> Unit // SSE comment / keepalive
                line.startsWith("data:") -> {
                    if (dataLines.isNotEmpty()) dataLines.append('\n')
                    dataLines.append(line.substring(5).trimStart())
                    if (dataLines.length > MAX_SSE_EVENT_CHARS) {
                        throw McpException(
                            "MCP 服务器「${config.name}」的单条响应过长，已中断读取",
                        )
                    }
                }
                else -> Unit // event: / id: / retry: lines carry no payload
            }
        }
        matchSsePayload(dataLines.toString(), expectResponseId)
            ?.let { return it }
        throw noMatchingResponse()
    }

    private fun parseSseText(
        text: String,
        expectResponseId: Int,
    ): JSONObject? {
        val dataLines = StringBuilder()
        text.lineSequence().forEach { line ->
            when {
                line.isEmpty() -> {
                    matchSsePayload(dataLines.toString(), expectResponseId)
                        ?.let { return it }
                    dataLines.setLength(0)
                }
                line.startsWith("data:") -> {
                    if (dataLines.isNotEmpty()) dataLines.append('\n')
                    dataLines.append(line.substring(5).trimStart())
                }
            }
        }
        return matchSsePayload(dataLines.toString(), expectResponseId)
    }

    private fun matchSsePayload(
        payload: String,
        expectResponseId: Int,
    ): JSONObject? {
        val trimmed = payload.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        return if (isResponseFor(obj, expectResponseId)) obj else null
    }

    private fun readBodyTextCapped(response: Response, maxBytes: Int): String {
        val body = response.body ?: return ""
        val charsetName = body.contentType()?.parameter("charset")
        val charset = charsetName?.let {
            runCatching { java.nio.charset.Charset.forName(it) }.getOrNull()
        } ?: Charsets.UTF_8
        val bytes = try {
            body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream(32 * 1024)
                while (out.size() < maxBytes) {
                    val read = input.read(
                        buffer, 0, minOf(buffer.size, maxBytes - out.size()),
                    )
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (e: IOException) {
            throw McpException(ioErrorMessage(e, response.request.url))
        }
        return String(bytes, charset)
    }

    // ------------------------------------------------------------ errors

    private fun httpError(response: Response, hadSession: Boolean): McpException {
        val detail = runCatching {
            McpServers.truncateText(
                readBodyTextCapped(response, 4096).trim(), 300,
            )
        }.getOrDefault("")
        val suffix = if (detail.isEmpty()) "" else "\n$detail"
        return when {
            response.code == 404 && hadSession && !sessionId.isNullOrEmpty() ->
                SessionExpiredException()
            response.code == 401 || response.code == 403 -> McpException(
                "MCP 服务器「${config.name}」拒绝访问（HTTP ${response.code}），" +
                    "请在该服务器设置中通过浏览器重新授权，" +
                    "或检查手动填写的 Authorization 令牌$suffix",
            )
            response.code == 404 || response.code == 405 -> McpException(
                "MCP 服务器「${config.name}」在该地址没有可用的 MCP 端点" +
                    "（HTTP ${response.code}），请确认地址是 Streamable HTTP " +
                    "端点而不是旧版 SSE 或网页地址$suffix",
            )
            response.code == 429 -> McpException(
                "MCP 服务器「${config.name}」请求过于频繁（HTTP 429），请稍后再试",
            )
            response.code >= 500 -> McpException(
                "MCP 服务器「${config.name}」内部错误（HTTP ${response.code}）$suffix",
            )
            else -> McpException(
                "MCP 服务器「${config.name}」请求失败（HTTP ${response.code}）$suffix",
            )
        }
    }

    private fun ioErrorMessage(e: IOException, url: HttpUrl): String = when {
        e is UnknownHostException &&
            e.message?.contains(McpSsrf.BLOCKED_DNS_MARKER) == true ->
            McpSsrf.BLOCKED_MESSAGE
        e is UnknownHostException ->
            "连接 MCP 服务器「${config.name}」失败：无法解析域名：${url.host}"
        e is SSLException ->
            "连接 MCP 服务器「${config.name}」失败：安全连接失败" +
                "（SSL 证书或握手异常）"
        e is InterruptedIOException ->
            "MCP 服务器「${config.name}」响应超时，请稍后重试"
        e is ConnectException ->
            "连接 MCP 服务器「${config.name}」失败：无法连接到目标地址"
        else -> {
            val detail = e.message?.takeIf { it.isNotBlank() }
            if (detail != null) {
                "连接 MCP 服务器「${config.name}」失败：网络异常（$detail）"
            } else {
                "连接 MCP 服务器「${config.name}」失败：网络异常"
            }
        }
    }

    private fun isSessionErrorText(message: String): Boolean {
        val lower = message.lowercase(Locale.ROOT)
        return "session" in lower &&
            ("not found" in lower || "expired" in lower ||
                "invalid" in lower || "unknown" in lower)
    }

    // ------------------------------------------------------------ result

    private fun flattenToolResult(result: JSONObject): String {
        val parts = mutableListOf<String>()
        val content = result.optJSONArray("content")
        if (content != null) {
            for (i in 0 until content.length()) {
                val item = content.optJSONObject(i) ?: continue
                when (item.optString("type")) {
                    "text" -> item.optString("text")
                        .takeIf { it.isNotEmpty() }?.let { parts.add(it) }
                    "image" -> parts.add(
                        "（工具返回了一张图片，文本通道无法转交，已省略）",
                    )
                    "audio" -> parts.add(
                        "（工具返回了一段音频，文本通道无法转交，已省略）",
                    )
                    "resource" -> {
                        val resource = item.optJSONObject("resource")
                        val text = resource?.optString("text").orEmpty()
                        val uri = resource?.optString("uri").orEmpty()
                        when {
                            text.isNotEmpty() -> parts.add(text)
                            uri.isNotEmpty() -> parts.add("（资源：$uri）")
                        }
                    }
                    "resource_link" -> {
                        val name = item.optString("name").trim()
                        val uri = item.optString("uri").trim()
                        parts.add(
                            when {
                                name.isNotEmpty() && uri.isNotEmpty() ->
                                    "（资源链接：$name $uri）"
                                uri.isNotEmpty() -> "（资源链接：$uri）"
                                else -> "（资源链接）"
                            },
                        )
                    }
                    else -> parts.add(
                        McpServers.truncateText(item.toString(), 1000),
                    )
                }
            }
        }
        val structured = result.optJSONObject("structuredContent")
        if (structured != null && structured.length() > 0) {
            parts.add(structured.toString())
        }
        var text = parts.joinToString("\n").trim()
        if (text.isEmpty()) text = "（工具没有返回内容）"
        if (result.optBoolean("isError", false)) {
            text = "工具执行失败：$text"
        }
        return McpServers.truncateText(text, MAX_RESULT_CHARS)
    }

    companion object {
        /** Newest protocol revision this client offers at initialize. */
        const val REQUESTED_PROTOCOL_VERSION = "2025-03-26"
        private const val SESSION_HEADER = "Mcp-Session-Id"
        private const val PROTOCOL_HEADER = "MCP-Protocol-Version"
        private val JSON_MEDIA_TYPE =
            "application/json; charset=utf-8".toMediaType()
        private val PROTECTED_HEADERS = listOf(
            "Content-Type", "Accept", SESSION_HEADER, PROTOCOL_HEADER,
            "Content-Length", "Host",
        )
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 3
        private const val MAX_LIST_PAGES = 20
        private const val MAX_TOOLS = 500
        private const val MAX_JSON_BYTES = 2 * 1024 * 1024
        private const val MAX_SSE_BYTES = 4L * 1024 * 1024
        private const val MAX_SSE_EVENT_CHARS = 1024 * 1024
        private const val MAX_RESULT_CHARS = 8000
        private const val MAX_INSTRUCTIONS_CHARS = 1000
        private const val CONNECT_TIMEOUT_SECONDS = 10L
        private const val WRITE_TIMEOUT_SECONDS = 15L
        private const val META_READ_TIMEOUT_SECONDS = 30L
        private const val META_CALL_TIMEOUT_SECONDS = 45L
        private const val CALL_READ_TIMEOUT_SECONDS = 90L
    }
}

/**
 * SSRF policy for MCP endpoints: same rules as WebFetcher / [CustomTools]
 * (whose checks are private to their files, hence this copy). Applies
 * whenever a server's allowIntranet is false, which is the default.
 */
internal object McpSsrf {

    const val BLOCKED_MESSAGE =
        "出于安全原因，已阻止访问本地或内网地址（如确需访问，" +
            "请在该 MCP 服务器设置中开启「允许访问内网地址」）"
    const val BLOCKED_DNS_MARKER = "plenara-blocked-address"

    val validatingDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isBlockedHostname(hostname)) {
                throw UnknownHostException(BLOCKED_DNS_MARKER)
            }
            val addresses = InetAddress.getAllByName(hostname).toList()
            if (addresses.isEmpty() || addresses.any { isBlockedAddress(it) }) {
                throw UnknownHostException(BLOCKED_DNS_MARKER)
            }
            return addresses
        }
    }

    /** Scheme / credentials / hostname-shape checks that need no DNS. */
    fun validateUrlShape(url: HttpUrl, allowIntranet: Boolean): String? {
        if (url.scheme != "http" && url.scheme != "https") {
            return "MCP 服务器仅支持 http/https 地址"
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return "出于安全原因，已阻止访问带账号密码的网址，请改用请求头传密钥"
        }
        if (url.host.isBlank()) return "MCP 服务器地址格式不正确"
        if (!allowIntranet && isBlockedHostname(url.host)) {
            return BLOCKED_MESSAGE
        }
        return null
    }

    /** Full check including DNS resolution. Blocking; call on IO. */
    fun validateHost(url: HttpUrl): String? {
        validateUrlShape(url, allowIntranet = false)?.let { return it }
        val addresses = try {
            InetAddress.getAllByName(url.host)
        } catch (e: UnknownHostException) {
            return "连接 MCP 服务器失败：无法解析域名：${url.host}"
        } catch (e: SecurityException) {
            return "连接 MCP 服务器失败：无法解析域名：${url.host}"
        }
        if (addresses.isEmpty()) {
            return "连接 MCP 服务器失败：无法解析域名：${url.host}"
        }
        if (addresses.any { isBlockedAddress(it) }) return BLOCKED_MESSAGE
        return null
    }

    private fun isBlockedHostname(hostname: String): Boolean {
        val host = hostname.lowercase(Locale.ROOT).trimEnd('.')
        return host == "localhost" ||
            host.endsWith(".localhost") ||
            host == "local" ||
            host.endsWith(".local") ||
            host == "broadcasthost"
    }

    private fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress ||
            address.isAnyLocalAddress
        ) {
            return true
        }
        val bytes = address.address ?: return true
        return when (bytes.size) {
            4 -> isBlockedIpv4(bytes, 0)
            16 -> isBlockedIpv6(bytes)
            else -> true
        }
    }

    private fun isBlockedIpv4(bytes: ByteArray, offset: Int): Boolean {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        return when {
            b0 == 0 -> true
            b0 == 10 -> true
            b0 == 100 && b1 in 64..127 -> true
            b0 == 127 -> true
            b0 == 169 && b1 == 254 -> true
            b0 == 172 && b1 in 16..31 -> true
            b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2) -> true
            b0 == 192 && b1 == 88 && b2 == 99 -> true
            b0 == 192 && b1 == 168 -> true
            b0 == 198 && (b1 == 18 || b1 == 19) -> true
            b0 == 198 && b1 == 51 && b2 == 100 -> true
            b0 == 203 && b1 == 0 && b2 == 113 -> true
            b0 >= 224 -> true
            else -> false
        }
    }

    private fun isBlockedIpv6(bytes: ByteArray): Boolean {
        fun b(index: Int): Int = bytes[index].toInt() and 0xFF
        if ((0..9).all { b(it) == 0 } && b(10) == 0xFF && b(11) == 0xFF) {
            return isBlockedIpv4(bytes, 12)
        }
        if ((0..11).all { b(it) == 0 }) {
            return isBlockedIpv4(bytes, 12)
        }
        if (b(0) == 0x00 && b(1) == 0x64 && b(2) == 0xFF && b(3) == 0x9B &&
            (4..11).all { b(it) == 0 }
        ) {
            return isBlockedIpv4(bytes, 12)
        }
        if (b(0) == 0x20 && b(1) == 0x02) {
            return isBlockedIpv4(bytes, 2)
        }
        return when {
            (b(0) and 0xFE) == 0xFC -> true
            b(0) == 0xFE && (b(1) and 0xC0) == 0x80 -> true
            b(0) == 0xFE && (b(1) and 0xC0) == 0xC0 -> true
            b(0) == 0xFF -> true
            b(0) == 0x20 && b(1) == 0x01 && b(2) == 0x0D && b(3) == 0xB8 -> true
            b(0) == 0x01 && (1..7).all { b(it) == 0 } -> true
            else -> false
        }
    }
}
