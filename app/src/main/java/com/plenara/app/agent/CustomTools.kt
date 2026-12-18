package com.plenara.app.agent

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.plenara.app.data.KeystoreCrypto
import org.json.JSONArray
import org.json.JSONObject

/**
 * One user-defined HTTP tool (v0.10.0): the model calls it like a built-in
 * function tool; PLENARA substitutes `{{param}}` placeholders in [url],
 * header values and [bodyTemplate] with the call arguments' top-level
 * values, then performs the HTTP request.
 *
 * [parametersJson] is a JSON Schema object (OpenAI function `parameters`
 * shape). [headersJson] is a flat JSON object of header name -> value;
 * values may contain placeholders (e.g. an API key the user pasted in).
 *
 * v0.11.0: header values are encrypted at rest. In the stored form
 * (Preferences.customToolsJson) every non-empty value carries the
 * "enc:v1:" prefix + KeystoreCrypto ciphertext; [CustomTools.parse]
 * preserves that stored form, [CustomTools.decrypted] produces the
 * in-memory plaintext form for editing/export, [CustomTools.execute]
 * decrypts on IO before sending, and the default export blanks header
 * values entirely. Legacy plaintext values are recognised by the
 * missing prefix and migrated on read/write without data loss.
 */
data class CustomToolDef(
    val id: String,
    val name: String,
    val description: String = "",
    val parametersJson: String = "",
    val url: String = "",
    /** "GET" or "POST". */
    val method: String = "GET",
    val headersJson: String = "{}",
    val bodyTemplate: String = "",
    val enabled: Boolean = true,
)

/**
 * Parsing / serialization / schema conversion / execution for
 * [CustomToolDef]. Everything is tolerant: malformed stored JSON yields
 * defaults or an empty list, and [execute] never throws (except
 * [CancellationException]) — failures come back as Chinese strings the
 * model (or the settings test dialog) can read.
 *
 * SSRF: [com.plenara.app.net.WebFetcher]'s host validation is private, so
 * this file carries its own copy of the same policy (hostname blocklist,
 * resolved-address range checks, a validating [Dns] that re-checks the
 * addresses OkHttp actually connects to, manual redirect following with
 * per-hop validation). It applies whenever `allowIntranet` is false,
 * which is the default; the user can opt in to intranet targets in
 * settings (e.g. a home-server API) behind a confirmation dialog.
 */
object CustomTools {

    private const val MAX_RESPONSE_CHARS = 8000
    private const val MAX_BODY_BYTES = 512 * 1024
    private const val MAX_REDIRECTS = 3
    private const val TIMEOUT_SECONDS = 15L
    private const val BLOCKED_MESSAGE =
        "出于安全原因，已阻止访问本地或内网地址（如确需访问，" +
            "请在设置中开启「允许自定义工具访问内网地址」）"
    private const val BLOCKED_DNS_MARKER = "plenara-blocked-address"
    private const val TRUNCATION_NOTE = "\n\n（响应过长，已截断）"

    private val PLACEHOLDER_REGEX =
        Regex("""\{\{\s*([A-Za-z0-9_.\-]+)\s*\}\}""")
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /** Stored-form marker for an encrypted header value (v0.11.0). */
    private const val ENCRYPTED_HEADER_PREFIX = "enc:v1:"

    /** Fresh id for a newly created tool. */
    fun newId(): String =
        "ct_" + System.currentTimeMillis().toString(36) + "_" +
            (0..9999).random().toString().padStart(4, '0')

    /**
     * Tolerant parse of the stored / imported JSON. Accepts a top-level
     * array (the stored and exported shape) or an object with a "tools"
     * array. Entries with neither a name nor a URL are dropped; missing
     * fields fall back to defaults; a missing id is derived from the
     * position so re-saving stays stable. Header values keep their
     * stored form (possibly "enc:v1:" ciphertext); use [decrypted]
     * for the editable plaintext form. No crypto runs here, so this
     * stays safe to call from composition / click paths.
     */
    fun parse(json: String): List<CustomToolDef> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array: JSONArray = when {
            trimmed.startsWith("[") ->
                runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyList()
            trimmed.startsWith("{") -> {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                    ?: return emptyList()
                obj.optJSONArray("tools") ?: JSONArray().put(obj)
            }
            else -> return emptyList()
        }
        val result = mutableListOf<CustomToolDef>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val url = obj.optString("url").trim()
            if (name.isEmpty() && url.isEmpty()) continue
            var id = obj.optString("id").trim()
            if (id.isEmpty() || id in seenIds) id = "ct_imported_$i"
            seenIds.add(id)
            result.add(
                CustomToolDef(
                    id = id,
                    name = name,
                    description = obj.optString("description"),
                    parametersJson = obj.optString("parametersJson"),
                    url = url,
                    method = normalizeMethod(obj.optString("method")),
                    headersJson = obj.optString("headersJson").ifBlank { "{}" },
                    bodyTemplate = obj.optString("bodyTemplate"),
                    enabled = obj.optBoolean("enabled", true),
                ),
            )
        }
        return result
    }

    /**
     * Serializes [list] as a pretty-printed JSON array, header values
     * exactly as held in memory. With [includeHeaderValues] false,
     * header values are blanked (keys kept, works for both plaintext
     * and ciphertext forms) so an exported file does not leak API keys
     * pasted into headers — this is the default export. For persisting
     * to Preferences use [toStoredJson] (encrypts); for a readable
     * include-values export pass a [decrypted] list.
     */
    fun toJson(
        list: List<CustomToolDef>,
        includeHeaderValues: Boolean = true,
    ): String {
        val array = JSONArray()
        list.forEach { def ->
            array.put(
                JSONObject().apply {
                    put("id", def.id)
                    put("name", def.name)
                    put("description", def.description)
                    put("parametersJson", def.parametersJson)
                    put("url", def.url)
                    put("method", normalizeMethod(def.method))
                    put(
                        "headersJson",
                        if (includeHeaderValues) {
                            def.headersJson
                        } else {
                            blankHeaderValues(def.headersJson)
                        },
                    )
                    put("bodyTemplate", def.bodyTemplate)
                    put("enabled", def.enabled)
                },
            )
        }
        return array.toString(2)
    }

    /** True when any header value is still legacy plaintext (non-empty, no prefix). */
    fun hasPlaintextHeaderValues(list: List<CustomToolDef>): Boolean =
        list.any { def ->
            parseHeaders(def.headersJson)?.values?.any { value ->
                value.isNotEmpty() && !value.startsWith(ENCRYPTED_HEADER_PREFIX)
            } == true
        }

    /**
     * In-memory plaintext form of [list]: "enc:v1:" header values are
     * decrypted (IO thread; KeystoreCrypto also caches), legacy
     * plaintext passes through, and a value that fails to decrypt is
     * kept verbatim so no data is lost (re-saving preserves it, and
     * [execute] reports the failure instead of sending ciphertext).
     */
    suspend fun decrypted(list: List<CustomToolDef>): List<CustomToolDef> =
        withContext(Dispatchers.IO) {
            list.map { def ->
                val plain = decryptHeadersJson(def.headersJson, keepOnFailure = true)
                if (plain == null || plain == def.headersJson) def else def.copy(headersJson = plain)
            }
        }

    /**
     * Stored form for Preferences: every non-empty plaintext header
     * value is encrypted with the "enc:v1:" prefix (IO thread, never
     * call from a click handler synchronously). Already-encrypted and
     * empty values pass through, so re-saving is idempotent. If the
     * Keystore is unavailable the value is kept as-is rather than
     * losing the tool definition.
     */
    suspend fun toStoredJson(list: List<CustomToolDef>): String =
        withContext(Dispatchers.IO) {
            val stored = list.map { def ->
                val headers = parseHeaders(def.headersJson) ?: return@map def
                if (headers.values.none {
                        it.isNotEmpty() && !it.startsWith(ENCRYPTED_HEADER_PREFIX)
                    }
                ) {
                    return@map def
                }
                val obj = JSONObject()
                headers.forEach { (name, value) ->
                    obj.put(
                        name,
                        if (value.isEmpty() ||
                            value.startsWith(ENCRYPTED_HEADER_PREFIX)
                        ) {
                            value
                        } else {
                            runCatching {
                                ENCRYPTED_HEADER_PREFIX + KeystoreCrypto.encrypt(value)
                            }.getOrDefault(value)
                        },
                    )
                }
                def.copy(headersJson = obj.toString())
            }
            toJson(stored, includeHeaderValues = true)
        }

    /**
     * One-shot legacy migration: returns the encrypted stored JSON
     * when [storedJson] still holds plaintext header values, or null
     * when there is nothing to migrate. Runs on IO; callers compare
     * the current stored value before writing back so a concurrent
     * edit is never overwritten.
     */
    suspend fun migrateStoredJson(storedJson: String): String? =
        withContext(Dispatchers.IO) {
            val parsed = parse(storedJson)
            if (!hasPlaintextHeaderValues(parsed)) {
                null
            } else {
                toStoredJson(parsed)
            }
        }

    /**
     * Decrypts "enc:v1:" values in a headers JSON object. With
     * [keepOnFailure] a failed value stays verbatim; otherwise the
     * whole result is null. Malformed JSON returns the input so
     * callers surface their usual format error.
     */
    private fun decryptHeadersJson(
        headersJson: String,
        keepOnFailure: Boolean,
    ): String? {
        // Malformed JSON passes through so callers report the format
        // error rather than a decryption failure.
        val headers = parseHeaders(headersJson) ?: return headersJson
        if (headers.values.none { it.startsWith(ENCRYPTED_HEADER_PREFIX) }) {
            return headersJson
        }
        val obj = JSONObject()
        for ((name, value) in headers) {
            if (!value.startsWith(ENCRYPTED_HEADER_PREFIX)) {
                obj.put(name, value)
                continue
            }
            val plain = KeystoreCrypto.decrypt(
                value.removePrefix(ENCRYPTED_HEADER_PREFIX),
            )
            when {
                plain != null -> obj.put(name, plain)
                keepOnFailure -> obj.put(name, value)
                else -> return null
            }
        }
        return obj.toString()
    }

    /**
     * Function-calling name for [def]: `custom_` plus the sanitized tool
     * name (lowercase, [a-z0-9_-] only, max 64 chars total). A name with
     * no usable ASCII (e.g. purely Chinese) falls back to the sanitized
     * id, then to a stable hash, so the name is never empty. Callers
     * offering several tools should de-duplicate identical results.
     */
    fun toolName(def: CustomToolDef): String {
        fun sanitize(raw: String): String = raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .replace(Regex("_{2,}"), "_")
            .trim('_', '-')
        val base = sanitize(def.name).ifEmpty { sanitize(def.id) }
            .ifEmpty { "tool_" + (def.name + def.url).hashCode().toUInt().toString(16) }
        return ("custom_" + base).take(64).trimEnd('_', '-')
    }

    /**
     * OpenAI function-tool schema for [def]. A [CustomToolDef.parametersJson]
     * that fails to parse (or is not an object) degrades to an empty
     * object schema so the tool stays callable with no arguments.
     */
    fun toToolSchema(def: CustomToolDef): JSONObject {
        val parameters = runCatching {
            JSONObject(def.parametersJson.trim())
        }.getOrNull() ?: JSONObject()
        if (!parameters.has("type")) parameters.put("type", "object")
        if (parameters.optJSONObject("properties") == null) {
            parameters.put("properties", JSONObject())
        }
        return JSONObject().apply {
            put("type", "function")
            put(
                "function",
                JSONObject().apply {
                    put("name", toolName(def))
                    put(
                        "description",
                        def.description.ifBlank { "自定义工具：${def.name}" },
                    )
                    put("parameters", parameters)
                },
            )
        }
    }

    /**
     * Example arguments built from the parameter schema (declared
     * `example` / `default` first, else a type-based placeholder), for
     * the settings "测试" button. Empty object when there is no schema.
     */
    fun sampleArgs(def: CustomToolDef): JSONObject {
        val schema = runCatching {
            JSONObject(def.parametersJson.trim())
        }.getOrNull() ?: return JSONObject()
        val properties = schema.optJSONObject("properties") ?: return JSONObject()
        val result = JSONObject()
        val keys = properties.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val prop = properties.optJSONObject(key) ?: continue
            val value: Any = when {
                prop.has("example") -> prop.opt("example")
                prop.has("default") -> prop.opt("default")
                else -> when (prop.optString("type")) {
                    "integer", "number" -> 1
                    "boolean" -> true
                    "array" -> JSONArray()
                    "object" -> JSONObject()
                    else -> "测试"
                }
            }
            result.put(key, value)
        }
        return result
    }

    /**
     * Runs [def] with [args]: `{{param}}` placeholders in the URL, header
     * values and body are replaced from [args]' top-level keys (missing
     * keys become empty strings; objects/arrays are JSON-encoded).
     * Returns the response body text (status line prefixed on non-2xx),
     * capped at 8000 chars, or a Chinese error string. Never throws
     * except [CancellationException].
     */
    suspend fun execute(
        def: CustomToolDef,
        args: JSONObject,
        allowIntranet: Boolean,
    ): String {
        val rawUrl = substitute(def.url.trim(), args)
        if (rawUrl.isBlank()) return "自定义工具「${def.name}」未配置请求地址"
        // Spaces from substituted values would make the URL unparseable.
        val parsed = rawUrl.replace(" ", "%20").toHttpUrlOrNull()
            ?: return "自定义工具「${def.name}」的请求地址格式不正确：$rawUrl"
        validateUrlShape(parsed, allowIntranet)?.let { return it }

        // Header values may be stored encrypted; decrypt off the
        // caller's thread and never send ciphertext as a header.
        val plainHeadersJson = withContext(Dispatchers.IO) {
            decryptHeadersJson(def.headersJson, keepOnFailure = false)
        } ?: return "自定义工具「${def.name}」的请求头解密失败，" +
            "请在设置里重新填写请求头后再试"
        val headers = parseHeaders(plainHeadersJson)
            ?: return "自定义工具「${def.name}」的请求头 JSON 格式不正确"
        val substitutedHeaders = headers.mapValues { (_, value) ->
            substitute(value, args)
        }
        val method = normalizeMethod(def.method)
        val bodyText = if (method == "POST") {
            substitute(def.bodyTemplate, args)
        } else {
            ""
        }
        return try {
            withContext(Dispatchers.IO) {
                executeBlocking(
                    def = def,
                    initialUrl = parsed.newBuilder().fragment(null).build(),
                    method = method,
                    headers = substitutedHeaders,
                    bodyText = bodyText,
                    allowIntranet = allowIntranet,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            "自定义工具「${def.name}」执行失败：${e.message ?: "未知错误"}"
        }
    }

    // ------------------------------------------------------------- execution

    private suspend fun executeBlocking(
        def: CustomToolDef,
        initialUrl: HttpUrl,
        method: String,
        headers: Map<String, String>,
        bodyText: String,
        allowIntranet: Boolean,
    ): String {
        var currentUrl = initialUrl
        var currentMethod = method
        var currentBody = bodyText
        var currentHeaders = headers
        var currentCall: Call? = null
        val cancellationHandle =
            currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) currentCall?.cancel()
            }
        try {
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!allowIntranet) {
                    validateHost(currentUrl)?.let { return it }
                }
                val request = try {
                    buildRequest(
                        currentUrl, currentMethod, currentHeaders, currentBody,
                    )
                } catch (e: IllegalArgumentException) {
                    return "自定义工具「${def.name}」的请求头不合法：" +
                        (e.message ?: "包含非法字符")
                }
                val client = OkHttpClient.Builder()
                    .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .apply { if (!allowIntranet) dns(validatingDns) }
                    .build()
                val call = client.newCall(request)
                currentCall = call
                currentCoroutineContext().ensureActive()
                val response = call.execute()
                try {
                    if (response.code in REDIRECT_CODES) {
                        val location = response.header("Location")?.trim()
                        if (location.isNullOrEmpty()) {
                            return "自定义工具「${def.name}」请求失败：" +
                                "HTTP ${response.code}（重定向未提供目标地址）"
                        }
                        if (redirects >= MAX_REDIRECTS) {
                            return "自定义工具「${def.name}」请求失败：重定向次数过多"
                        }
                        val resolved = currentUrl.resolve(location)
                            ?: return "自定义工具「${def.name}」请求失败：重定向地址不正确"
                        val nextUrl = resolved.newBuilder().fragment(null).build()
                        validateUrlShape(nextUrl, allowIntranet)?.let { return it }
                        if (response.code == 303 ||
                            ((response.code == 301 || response.code == 302) &&
                                currentMethod == "POST")
                        ) {
                            currentMethod = "GET"
                            currentBody = ""
                        }
                        if (nextUrl.host != currentUrl.host) {
                            // Never forward credentials to another host.
                            currentHeaders = currentHeaders.filterKeys { key ->
                                !key.equals("Authorization", ignoreCase = true) &&
                                    !key.equals("Cookie", ignoreCase = true)
                            }
                        }
                        redirects++
                        currentUrl = nextUrl
                        continue
                    }
                    val text = readBodyText(response)
                    val capped = capText(text)
                    return when {
                        response.isSuccessful && capped.isBlank() ->
                            "（响应为空，HTTP ${response.code}）"
                        response.isSuccessful -> capped
                        capped.isBlank() ->
                            "自定义工具「${def.name}」请求失败：HTTP ${response.code}"
                        else ->
                            "自定义工具「${def.name}」请求失败：" +
                                "HTTP ${response.code}\n$capped"
                    }
                } finally {
                    response.close()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            return ioErrorMessage(e, def, currentUrl)
        } catch (e: IllegalArgumentException) {
            currentCoroutineContext().ensureActive()
            return "自定义工具「${def.name}」的请求地址不正确"
        } finally {
            cancellationHandle?.dispose()
        }
    }

    private fun buildRequest(
        url: HttpUrl,
        method: String,
        headers: Map<String, String>,
        bodyText: String,
    ): Request {
        val builder = Request.Builder().url(url)
        var contentType: String? = null
        headers.forEach { (name, value) ->
            if (name.isBlank()) return@forEach
            if (name.equals("Content-Type", ignoreCase = true)) {
                contentType = value
            }
            builder.header(name.trim(), value)
        }
        if (method == "POST") {
            val trimmed = bodyText.trim()
            val mediaType = contentType?.toMediaTypeOrNull()
                ?: if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    "application/json; charset=utf-8".toMediaTypeOrNull()
                } else {
                    "text/plain; charset=utf-8".toMediaTypeOrNull()
                }
            builder.post(bodyText.toRequestBody(mediaType))
        } else {
            builder.get()
        }
        return builder.build()
    }

    /** Reads at most [MAX_BODY_BYTES] and decodes with the declared charset. */
    private fun readBodyText(response: okhttp3.Response): String {
        val body = response.body ?: return ""
        val charsetName = body.contentType()?.parameter("charset")
        val charset = charsetName?.let {
            runCatching { java.nio.charset.Charset.forName(it) }.getOrNull()
        } ?: Charsets.UTF_8
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream(32 * 1024)
            while (out.size() < MAX_BODY_BYTES) {
                val read = input.read(
                    buffer, 0, minOf(buffer.size, MAX_BODY_BYTES - out.size()),
                )
                if (read == -1) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, charset)
    }

    private fun ioErrorMessage(
        e: IOException,
        def: CustomToolDef,
        url: HttpUrl,
    ): String = when {
        e is UnknownHostException &&
            e.message?.contains(BLOCKED_DNS_MARKER) == true -> BLOCKED_MESSAGE
        e is UnknownHostException ->
            "自定义工具「${def.name}」执行失败：无法解析域名：${url.host}"
        e is SSLException ->
            "自定义工具「${def.name}」执行失败：安全连接失败（SSL 证书或握手异常）"
        e is InterruptedIOException ->
            "自定义工具「${def.name}」执行失败：请求超时（15 秒），请稍后重试"
        e is ConnectException ->
            "自定义工具「${def.name}」执行失败：无法连接到目标地址"
        else -> {
            val detail = e.message?.takeIf { it.isNotBlank() }
            if (detail != null) {
                "自定义工具「${def.name}」执行失败：网络异常（$detail）"
            } else {
                "自定义工具「${def.name}」执行失败：网络异常"
            }
        }
    }

    // ------------------------------------------------------------- templating

    private fun substitute(template: String, args: JSONObject): String =
        PLACEHOLDER_REGEX.replace(template) { match ->
            val key = match.groupValues[1]
            if (!args.has(key) || args.isNull(key)) {
                ""
            } else {
                when (val value = args.opt(key)) {
                    is JSONObject, is JSONArray -> value.toString()
                    else -> value?.toString().orEmpty()
                }
            }
        }

    /** Flat header object; null when [headersJson] is not a JSON object. */
    private fun parseHeaders(headersJson: String): Map<String, String>? {
        val trimmed = headersJson.trim()
        if (trimmed.isEmpty()) return emptyMap()
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val result = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (obj.isNull(key)) continue
            result[key] = obj.opt(key)?.toString().orEmpty()
        }
        return result
    }

    private fun blankHeaderValues(headersJson: String): String {
        val headers = parseHeaders(headersJson) ?: return "{}"
        val obj = JSONObject()
        headers.keys.forEach { obj.put(it, "") }
        return obj.toString()
    }

    private fun normalizeMethod(method: String): String =
        if (method.trim().equals("POST", ignoreCase = true)) "POST" else "GET"

    private fun capText(text: String): String {
        if (text.length <= MAX_RESPONSE_CHARS) return text
        val limit = MAX_RESPONSE_CHARS - TRUNCATION_NOTE.length
        val end = if (Character.isHighSurrogate(text[limit - 1])) {
            limit - 1
        } else {
            limit
        }
        return text.substring(0, end).trimEnd() + TRUNCATION_NOTE
    }

    // ------------------------------------------------------------------ SSRF
    // Same policy as WebFetcher (whose checks are private): hostname
    // blocklist + resolved-address range checks + validating DNS.

    private val validatingDns: Dns = object : Dns {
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
    private fun validateUrlShape(url: HttpUrl, allowIntranet: Boolean): String? {
        if (url.scheme != "http" && url.scheme != "https") {
            return "自定义工具仅支持 http/https 地址"
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return "出于安全原因，已阻止访问带账号密码的网址，请改用请求头传密钥"
        }
        if (url.host.isBlank()) return "自定义工具的请求地址格式不正确"
        if (!allowIntranet && isBlockedHostname(url.host)) {
            return BLOCKED_MESSAGE
        }
        return null
    }

    /** Full check including DNS resolution. Blocking; call on IO. */
    private fun validateHost(url: HttpUrl): String? {
        validateUrlShape(url, allowIntranet = false)?.let { return it }
        val addresses = try {
            InetAddress.getAllByName(url.host)
        } catch (e: UnknownHostException) {
            return "自定义工具执行失败：无法解析域名：${url.host}"
        } catch (e: SecurityException) {
            return "自定义工具执行失败：无法解析域名：${url.host}"
        }
        if (addresses.isEmpty()) {
            return "自定义工具执行失败：无法解析域名：${url.host}"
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
            b0 == 0 -> true // 0.0.0.0/8 "this host"
            b0 == 10 -> true // private
            b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 CGNAT
            b0 == 127 -> true // loopback
            b0 == 169 && b1 == 254 -> true // link-local
            b0 == 172 && b1 in 16..31 -> true // private
            b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2) -> true
            b0 == 192 && b1 == 88 && b2 == 99 -> true
            b0 == 192 && b1 == 168 -> true // private
            b0 == 198 && (b1 == 18 || b1 == 19) -> true // benchmarking
            b0 == 198 && b1 == 51 && b2 == 100 -> true // TEST-NET-2
            b0 == 203 && b1 == 0 && b2 == 113 -> true // TEST-NET-3
            b0 >= 224 -> true // multicast + reserved + broadcast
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
            (b(0) and 0xFE) == 0xFC -> true // fc00::/7 unique-local
            b(0) == 0xFE && (b(1) and 0xC0) == 0x80 -> true // fe80::/10
            b(0) == 0xFE && (b(1) and 0xC0) == 0xC0 -> true // fec0::/10
            b(0) == 0xFF -> true // multicast
            b(0) == 0x20 && b(1) == 0x01 && b(2) == 0x0D && b(3) == 0xB8 -> true
            b(0) == 0x01 && (1..7).all { b(it) == 0 } -> true // 100::/64
            else -> false
        }
    }
}
