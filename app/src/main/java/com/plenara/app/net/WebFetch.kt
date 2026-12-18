package com.plenara.app.net

import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.charset.Charset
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
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

/**
 * Result of fetching one web page as readable text. [error] is empty on
 * success. [totalChars] is the full extracted length, [offset] the start
 * of this slice within it, and [nextOffset] where to continue reading
 * (-1 when this slice reaches the end).
 */
data class WebFetchResult(
    val ok: Boolean,
    val title: String,
    val text: String,
    val finalUrl: String,
    val error: String,
    val totalChars: Int = 0,
    val nextOffset: Int = -1,
    val offset: Int = 0,
)

/**
 * Fetches a single http/https page and extracts readable text, for model
 * tool use. Never throws (except [CancellationException], which propagates);
 * every failure is reported as `ok = false` with a Chinese [WebFetchResult.error].
 *
 * SSRF guard: only http/https, no embedded credentials, `localhost` / `*.local`
 * hostnames are rejected, and every hop (initial URL and each redirect target)
 * is resolved with [InetAddress.getAllByName] and rejected if any resolved
 * address is loopback / link-local / site-local / multicast / any-local or in
 * another non-public range. A validating [Dns] re-checks the addresses OkHttp
 * actually connects to, closing the DNS-rebinding gap between the pre-check
 * and the connection. Redirects are followed manually (max 5) so each
 * `Location` is validated before it is requested.
 *
 * Limits: connect 10s / read 20s per hop, 45s overall, response body read up
 * to ~1.5 MB, extracted text sliced by the caller's `offset`/`maxChars`
 * (continuation note included in the cap; see [WebFetchResult.nextOffset]).
 * Images are kept as Markdown `![alt](src)` and tables as Markdown tables.
 */
object WebFetcher {

    private const val MAX_REDIRECTS = 5
    private const val MAX_BODY_BYTES = 1536 * 1024
    private const val OVERALL_TIMEOUT_SECONDS = 45L
    private const val MIN_ARTICLE_CHARS = 200
    private const val MAX_TITLE_CHARS = 300
    private const val MAX_TABLE_ROWS = 200
    private const val MAX_TABLE_COLS = 20
    private const val MAX_CELL_CHARS = 500
    private const val BLOCKED_MESSAGE = "出于安全原因，已阻止访问本地或内网地址"
    private const val BLOCKED_DNS_MARKER = "plenara-blocked-address"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val PLAIN_TEXT_SUBTYPES = setOf("plain", "markdown", "x-markdown", "csv")

    /** Tags whose whole subtree is dropped before text extraction. */
    private val STRIP_TAGS = setOf(
        "head", "script", "style", "noscript", "template", "nav", "header",
        "footer", "aside", "form", "svg", "iframe", "button", "select", "textarea",
    )

    /** Strip tags that, when unclosed, swallow the rest of the document. */
    private val DROP_TO_END_TAGS = setOf(
        "head", "script", "style", "noscript", "template", "iframe",
    )

    private val HEADING_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")

    /** Closing tags that end a line of text. */
    private val BLOCK_TAGS = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr", "div", "section",
        "article", "main", "blockquote", "pre", "table", "ul", "ol", "dl", "dt",
        "dd", "figure", "figcaption", "address", "details", "summary",
        "fieldset", "hgroup", "header", "footer", "nav", "aside", "form",
    )

    private val ENTITY_REGEX =
        Regex("""&(#(?:x|X)[0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]*);""")
    private val INLINE_WHITESPACE_REGEX =
        Regex("[ \\t\\f\\u000B\\u00A0\\u3000\\u200B\\uFEFF]+")

    private val ENTITY_MAP: Map<String, String> = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "ensp" to " ", "emsp" to " ", "thinsp" to " ",
        "zwnj" to "", "zwj" to "", "shy" to "",
        "Tab" to "\t", "NewLine" to "\n",
        "copy" to "©", "reg" to "®", "trade" to "™", "hellip" to "…",
        "mdash" to "—", "ndash" to "–", "minus" to "−",
        "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚",
        "ldquo" to "“", "rdquo" to "”", "bdquo" to "„",
        "laquo" to "«", "raquo" to "»", "middot" to "·", "bull" to "•",
        "deg" to "°", "plusmn" to "±", "times" to "×", "divide" to "÷",
        "le" to "≤", "ge" to "≥", "ne" to "≠", "approx" to "≈",
        "infin" to "∞", "radic" to "√", "sum" to "∑", "prod" to "∏",
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ε", "lambda" to "λ", "mu" to "μ", "pi" to "π",
        "sigma" to "σ", "omega" to "ω", "Delta" to "Δ", "Omega" to "Ω",
        "euro" to "€", "pound" to "£", "yen" to "¥", "cent" to "¢",
        "sect" to "§", "para" to "¶", "dagger" to "†", "Dagger" to "‡",
        "permil" to "‰", "prime" to "′", "Prime" to "″",
        "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓",
        "harr" to "↔", "check" to "✓", "cross" to "✗",
        "starf" to "★", "hearts" to "♥", "spades" to "♠",
        "clubs" to "♣", "diams" to "♦",
        "colon" to ":", "semi" to ";", "comma" to ",", "period" to ".",
        "sol" to "/", "bsol" to "\\", "lpar" to "(", "rpar" to ")",
        "lsqb" to "[", "rsqb" to "]", "lcub" to "{", "rcub" to "}",
        "excl" to "!", "quest" to "?", "commat" to "@", "dollar" to "$",
        "percnt" to "%", "plus" to "+", "equals" to "=", "ast" to "*",
        "Hat" to "^", "lowbar" to "_", "grave" to "`", "verbar" to "|",
        "num" to "#",
    )

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * DNS that refuses non-public addresses, so the addresses OkHttp connects
     * to are validated even if they differ from the pre-check resolution.
     */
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

    private enum class WebFetchKind { HTML, PLAIN, SNIFF, UNSUPPORTED }

    /**
     * Fetches [url] and returns at most [maxChars] of extracted text
     * starting at [offset] (for continuing a long page). The result's
     * [WebFetchResult.totalChars] / [WebFetchResult.nextOffset] say how
     * long the full text is and where to resume (-1 = end reached);
     * a short note with the same information is appended to the text
     * whenever this is not the whole page.
     */
    suspend fun fetch(url: String, maxChars: Int = 12000, offset: Int = 0): WebFetchResult {
        val trimmed = url.trim()
        if (maxChars <= 0) {
            return failure(trimmed, "抓取失败：文本长度上限不正确", offset)
        }
        if (offset < 0) {
            return failure(trimmed, "抓取失败：续读位置不正确", offset)
        }
        if (trimmed.isEmpty()) {
            return failure(trimmed, "抓取失败：网址为空", offset)
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return failure(
                trimmed,
                if (trimmed.contains("://") &&
                    !trimmed.startsWith("http://", ignoreCase = true) &&
                    !trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    "抓取失败：仅支持 http/https 网址"
                } else {
                    "抓取失败：网址格式不正确"
                },
                offset,
            )
        val initialUrl = parsed.newBuilder().fragment(null).build()
        validateUrlShape(initialUrl)?.let {
            return failure(initialUrl.toString(), it, offset)
        }
        return try {
            val result = withContext(Dispatchers.IO) {
                fetchBlocking(initialUrl, maxChars, offset)
            }
            if (result.offset == offset) result else result.copy(offset = offset)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            failure(trimmed, "抓取失败：${e.message ?: "未知错误"}", offset)
        }
    }

    private fun failure(finalUrl: String, error: String, offset: Int = 0): WebFetchResult =
        WebFetchResult(
            ok = false,
            title = "",
            text = "",
            finalUrl = finalUrl,
            error = error,
            offset = offset,
        )

    /** Runs on the IO dispatcher; blocking DNS / HTTP happens here. */
    private suspend fun fetchBlocking(
        initialUrl: HttpUrl,
        maxChars: Int,
        offset: Int,
    ): WebFetchResult {
        var currentUrl = initialUrl
        var currentCall: Call? = null
        val cancellationHandle =
            currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) currentCall?.cancel()
            }
        val deadlineNanos =
            System.nanoTime() + TimeUnit.SECONDS.toNanos(OVERALL_TIMEOUT_SECONDS)
        try {
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                validateHost(currentUrl)?.let { return failure(currentUrl.toString(), it) }
                currentCoroutineContext().ensureActive()
                val remainingMs =
                    TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
                if (remainingMs <= 0) {
                    return failure(currentUrl.toString(), "抓取失败：请求超时，请稍后重试")
                }
                val request = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header(
                        "Accept",
                        "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.5",
                    )
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .get()
                    .build()
                val client = baseClient.newBuilder()
                    .dns(validatingDns)
                    .callTimeout(remainingMs, TimeUnit.MILLISECONDS)
                    .build()
                val call = client.newCall(request)
                currentCall = call
                currentCoroutineContext().ensureActive()
                val response = call.execute()
                try {
                    if (response.code in REDIRECT_CODES) {
                        val location = response.header("Location")?.trim()
                        if (location.isNullOrEmpty()) {
                            return failure(
                                currentUrl.toString(),
                                "抓取失败：服务器返回重定向但未提供目标地址",
                            )
                        }
                        if (redirects >= MAX_REDIRECTS) {
                            return failure(currentUrl.toString(), "抓取失败：重定向次数过多")
                        }
                        val resolved = currentUrl.resolve(location)
                            ?: return failure(currentUrl.toString(), "抓取失败：重定向地址不正确")
                        val nextUrl = resolved.newBuilder().fragment(null).build()
                        validateUrlShape(nextUrl)?.let {
                            return failure(nextUrl.toString(), it)
                        }
                        redirects++
                        currentUrl = nextUrl
                        continue
                    }
                    if (!response.isSuccessful) {
                        val reason = response.message.takeIf { it.isNotBlank() }
                        return failure(
                            currentUrl.toString(),
                            if (reason != null) {
                                "抓取失败：HTTP ${response.code} $reason"
                            } else {
                                "抓取失败：HTTP ${response.code}"
                            },
                        )
                    }
                    val body = response.body
                        ?: return failure(currentUrl.toString(), "抓取失败：服务器未返回内容")
                    val mediaType = body.contentType()
                    val declaredKind = classify(mediaType)
                    if (declaredKind == WebFetchKind.UNSUPPORTED) {
                        return failure(
                            currentUrl.toString(),
                            "不支持的内容类型：" +
                                "${mediaType?.let { "${it.type}/${it.subtype}" } ?: "未知"}" +
                                "，仅支持网页和纯文本",
                        )
                    }
                    val (bytes, bodyTruncated) = readBodyLimited(body)
                    val kind = if (declaredKind == WebFetchKind.SNIFF) {
                        sniffKind(bytes)
                    } else {
                        declaredKind
                    }
                    if (kind == WebFetchKind.UNSUPPORTED) {
                        return failure(
                            currentUrl.toString(),
                            "不支持的内容类型：未知，仅支持网页和纯文本",
                        )
                    }
                    val charset = resolveCharset(mediaType?.parameter("charset"))
                    val decoded = String(bytes, charset)
                    val (title, rawText) = if (kind == WebFetchKind.HTML) {
                        extractHtml(decoded, currentUrl.toString())
                    } else {
                        "" to normalizeLines(decoded, trimTrailingPipe = false)
                    }
                    if (rawText.isBlank()) {
                        return WebFetchResult(
                            ok = false,
                            title = title,
                            text = "",
                            finalUrl = currentUrl.toString(),
                            error = "未能从页面提取到正文内容（页面可能依赖 JavaScript 渲染）",
                            offset = offset,
                        )
                    }
                    return sliceResult(
                        title = title,
                        rawText = rawText,
                        finalUrl = currentUrl.toString(),
                        maxChars = maxChars,
                        offset = offset,
                        bodyTruncated = bodyTruncated,
                    )
                } finally {
                    response.close()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            return failure(currentUrl.toString(), ioErrorMessage(e, currentUrl))
        } catch (e: IllegalArgumentException) {
            currentCoroutineContext().ensureActive()
            return failure(currentUrl.toString(), "抓取失败：网址不正确")
        } finally {
            cancellationHandle?.dispose()
        }
    }

    private fun ioErrorMessage(e: IOException, url: HttpUrl): String = when {
        e is UnknownHostException && e.message?.contains(BLOCKED_DNS_MARKER) == true ->
            BLOCKED_MESSAGE
        e is UnknownHostException -> "抓取失败：无法解析域名：${url.host}"
        e is SSLException -> "抓取失败：安全连接失败（SSL 证书或握手异常）"
        e is InterruptedIOException -> "抓取失败：请求超时，请稍后重试"
        e is ConnectException -> "抓取失败：无法连接到目标网站"
        else -> {
            val detail = e.message?.takeIf { it.isNotBlank() }
            if (detail != null) "抓取失败：网络异常（$detail）" else "抓取失败：网络异常"
        }
    }

    // ------------------------------------------------------------------ SSRF

    /** Scheme / credentials / hostname-shape checks that need no DNS. */
    private fun validateUrlShape(url: HttpUrl): String? {
        if (url.scheme != "http" && url.scheme != "https") {
            return "抓取失败：仅支持 http/https 网址"
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return "出于安全原因，已阻止访问带账号密码的网址"
        }
        if (url.host.isBlank()) {
            return "抓取失败：网址格式不正确"
        }
        if (isBlockedHostname(url.host)) {
            return BLOCKED_MESSAGE
        }
        return null
    }

    /** Full per-hop check including DNS resolution. Blocking; call on IO. */
    private fun validateHost(url: HttpUrl): String? {
        validateUrlShape(url)?.let { return it }
        val addresses = try {
            InetAddress.getAllByName(url.host)
        } catch (e: UnknownHostException) {
            return "抓取失败：无法解析域名：${url.host}"
        } catch (e: SecurityException) {
            return "抓取失败：无法解析域名：${url.host}"
        }
        if (addresses.isEmpty()) {
            return "抓取失败：无法解析域名：${url.host}"
        }
        if (addresses.any { isBlockedAddress(it) }) {
            return BLOCKED_MESSAGE
        }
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
            b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2) -> true // 192.0.0.0/24, TEST-NET-1
            b0 == 192 && b1 == 88 && b2 == 99 -> true // deprecated 6to4 relay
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
        // IPv4-mapped ::ffff:a.b.c.d and IPv4-compatible ::a.b.c.d
        if ((0..9).all { b(it) == 0 } && b(10) == 0xFF && b(11) == 0xFF) {
            return isBlockedIpv4(bytes, 12)
        }
        if ((0..11).all { b(it) == 0 }) {
            return isBlockedIpv4(bytes, 12)
        }
        // NAT64 well-known prefix 64:ff9b::/96 embeds an IPv4 address.
        if (b(0) == 0x00 && b(1) == 0x64 && b(2) == 0xFF && b(3) == 0x9B &&
            (4..11).all { b(it) == 0 }
        ) {
            return isBlockedIpv4(bytes, 12)
        }
        // 6to4 2002::/16 embeds an IPv4 address in bytes 2..5.
        if (b(0) == 0x20 && b(1) == 0x02) {
            return isBlockedIpv4(bytes, 2)
        }
        return when {
            (b(0) and 0xFE) == 0xFC -> true // fc00::/7 unique-local
            b(0) == 0xFE && (b(1) and 0xC0) == 0x80 -> true // fe80::/10 link-local
            b(0) == 0xFE && (b(1) and 0xC0) == 0xC0 -> true // fec0::/10 site-local
            b(0) == 0xFF -> true // multicast
            b(0) == 0x20 && b(1) == 0x01 && b(2) == 0x0D && b(3) == 0xB8 -> true // documentation
            b(0) == 0x01 && (1..7).all { b(it) == 0 } -> true // 100::/64 discard
            else -> false
        }
    }

    // ------------------------------------------------------------- body read

    /** Reads at most [MAX_BODY_BYTES]; second value reports truncation. */
    private suspend fun readBodyLimited(body: ResponseBody): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream(32 * 1024)
        var truncated = false
        body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val remaining = MAX_BODY_BYTES + 1 - out.size()
                if (remaining <= 0) {
                    truncated = true
                    break
                }
                val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                if (read == -1) break
                if (out.size() + read > MAX_BODY_BYTES) {
                    out.write(buffer, 0, MAX_BODY_BYTES - out.size())
                    truncated = true
                    break
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray() to truncated
    }

    private fun classify(mediaType: MediaType?): WebFetchKind {
        if (mediaType == null) return WebFetchKind.SNIFF
        val type = mediaType.type.lowercase(Locale.ROOT)
        val subtype = mediaType.subtype.lowercase(Locale.ROOT)
        return when {
            type == "text" && subtype == "html" -> WebFetchKind.HTML
            type == "application" && subtype == "xhtml+xml" -> WebFetchKind.HTML
            type == "text" && subtype == "xml" -> WebFetchKind.HTML
            type == "application" && (subtype == "xml" || subtype.endsWith("+xml")) ->
                WebFetchKind.HTML
            type == "text" && subtype in PLAIN_TEXT_SUBTYPES -> WebFetchKind.PLAIN
            type == "application" && (subtype == "json" || subtype.endsWith("+json")) ->
                WebFetchKind.PLAIN
            else -> WebFetchKind.UNSUPPORTED
        }
    }

    /** Kind detection when the server sent no Content-Type. */
    private fun sniffKind(bytes: ByteArray): WebFetchKind {
        val headLength = minOf(bytes.size, 4096)
        for (i in 0 until headLength) {
            if (bytes[i] == 0.toByte()) return WebFetchKind.UNSUPPORTED
        }
        val head = String(bytes, 0, headLength, Charsets.ISO_8859_1)
            .lowercase(Locale.ROOT)
        val looksHtml = head.contains("<html") ||
            head.contains("<!doctype html") ||
            head.contains("<body") ||
            head.contains("<head") ||
            head.contains("<title") ||
            head.contains("<article") ||
            head.contains("<main")
        return if (looksHtml) WebFetchKind.HTML else WebFetchKind.PLAIN
    }

    private fun resolveCharset(name: String?): Charset {
        if (name.isNullOrBlank()) return Charsets.UTF_8
        val normalized = name.trim().trim('"', '\'').lowercase(Locale.ROOT)
        val mapped = when (normalized) {
            // GB2312 is a subset of GBK; decoding as GBK is the safe superset.
            "gb2312", "gb_2312", "gb-2312", "gb_2312-80", "x-gbk", "gbk" -> "GBK"
            "gb18030" -> "GB18030"
            "utf8", "unicode-1-1-utf-8" -> "UTF-8"
            "iso8859-1", "iso88591", "iso_8859-1", "latin1", "l1" -> "ISO-8859-1"
            "shift-jis", "shift_jis", "sjis", "x-sjis", "windows-31j" -> "Shift_JIS"
            "euc-jp" -> "EUC-JP"
            "euc-kr", "ks_c_5601-1987", "windows-949" -> "EUC-KR"
            "big5", "big5-hkscs", "cn-big5" -> "Big5"
            else -> name.trim().trim('"', '\'')
        }
        return try {
            Charset.forName(mapped)
        } catch (e: Exception) {
            Charsets.UTF_8
        }
    }

    // -------------------------------------------------------- HTML extraction
    // Single-pass scanners instead of regexes over the whole document, so
    // malformed/adversarial markup cannot cause quadratic backtracking.

    private fun extractHtml(html: String, baseUrl: String): Pair<String, String> {
        val titleInner = extractTagInners(html, "title", maxCount = 1, unclosedToEnd = false)
            .firstOrNull()
        val title = if (titleInner == null) {
            ""
        } else {
            safeTake(htmlToText(titleInner, baseUrl).replace('\n', ' ').trim(), MAX_TITLE_CHARS)
        }
        val cleaned = stripUnwantedBlocks(html)
        val bodyInner = extractTagInners(cleaned, "body", maxCount = 1, unclosedToEnd = true)
            .firstOrNull() ?: cleaned
        val fullText = htmlToText(bodyInner, baseUrl)
        val candidates = mutableListOf<String>()
        candidates.addAll(
            extractTagInners(bodyInner, "main", maxCount = 2, unclosedToEnd = true),
        )
        candidates.addAll(
            extractTagInners(bodyInner, "article", maxCount = 10, unclosedToEnd = true),
        )
        val bestCandidate = candidates
            .sortedByDescending { it.length }
            .take(3)
            .map { htmlToText(it, baseUrl) }
            .maxByOrNull { it.length }
        val text = if (bestCandidate != null && bestCandidate.length >= MIN_ARTICLE_CHARS) {
            bestCandidate
        } else {
            fullText
        }
        return title to text
    }

    /** Removes comments and [STRIP_TAGS] subtrees; keeps CDATA content. */
    private fun stripUnwantedBlocks(html: String): String {
        val lower = asciiLowercase(html)
        val out = StringBuilder(html.length)
        // Strip tags already known to have no closing tag in the remainder,
        // so repeated unclosed tags do not each rescan to the end.
        val noCloseTags = mutableSetOf<String>()
        var i = 0
        while (i < html.length) {
            val lt = html.indexOf('<', i)
            if (lt == -1) {
                out.append(html, i, html.length)
                break
            }
            out.append(html, i, lt)
            if (lower.startsWith("<!--", lt)) {
                val end = lower.indexOf("-->", lt + 4)
                i = if (end == -1) html.length else end + 3
                continue
            }
            if (lower.startsWith("<![cdata[", lt)) {
                val end = lower.indexOf("]]>", lt + 9)
                if (end == -1) {
                    out.append(html, lt + 9, html.length)
                    i = html.length
                } else {
                    out.append(html, lt + 9, end)
                    i = end + 3
                }
                continue
            }
            val parsed = parseTagName(lower, lt)
            if (parsed == null || parsed.second || parsed.first !in STRIP_TAGS ||
                !hasTagBoundary(html, lt + 1 + parsed.first.length)
            ) {
                out.append('<')
                i = lt + 1
                continue
            }
            val name = parsed.first
            val tagEnd = findTagEnd(html, lt)
            if (tagEnd == -1) {
                i = if (name in DROP_TO_END_TAGS) {
                    html.length
                } else {
                    out.append(html, lt, html.length)
                    html.length
                }
                continue
            }
            // <svg/> is genuinely self-closing in HTML foreign content.
            if (name == "svg" && tagEnd > lt && html[tagEnd - 1] == '/') {
                i = tagEnd + 1
                continue
            }
            if (name in noCloseTags) {
                i = tagEnd + 1
                continue
            }
            val closeStart = findClosingTag(html, lower, name, tagEnd + 1)
            if (closeStart == -1) {
                if (name in DROP_TO_END_TAGS) {
                    i = html.length
                } else {
                    noCloseTags.add(name)
                    i = tagEnd + 1
                }
                continue
            }
            val closeEnd = findTagEnd(html, closeStart)
            i = if (closeEnd == -1) html.length else closeEnd + 1
        }
        return out.toString()
    }

    /**
     * Inner HTML of up to [maxCount] non-overlapping `<tag>...</tag>` elements.
     * Nested same-name elements end at the first closing tag (good enough for
     * title/body/main/article preference).
     */
    private fun extractTagInners(
        html: String,
        tag: String,
        maxCount: Int,
        unclosedToEnd: Boolean,
    ): List<String> {
        val lower = asciiLowercase(html)
        val results = mutableListOf<String>()
        var searchFrom = 0
        while (results.size < maxCount) {
            val lt = lower.indexOf("<$tag", searchFrom)
            if (lt == -1) break
            if (!hasTagBoundary(html, lt + 1 + tag.length)) {
                searchFrom = lt + 1
                continue
            }
            val tagEnd = findTagEnd(html, lt)
            if (tagEnd == -1) break
            val closeStart = findClosingTag(html, lower, tag, tagEnd + 1)
            if (closeStart == -1) {
                if (unclosedToEnd) {
                    results.add(html.substring(tagEnd + 1))
                }
                break
            }
            results.add(html.substring(tagEnd + 1, closeStart))
            val closeEnd = findTagEnd(html, closeStart)
            searchFrom = if (closeEnd == -1) html.length else closeEnd + 1
        }
        return results
    }

    /**
     * Converts an HTML fragment to readable plain text. Images become
     * Markdown `![alt](src)` (relative src resolved against [baseUrl],
     * data: URIs and 1x1 tracking pixels dropped) and tables become
     * Markdown tables (first row as header).
     */
    private fun htmlToText(fragment: String, baseUrl: String = ""): String {
        val lower = asciiLowercase(fragment)
        val out = StringBuilder(fragment.length)

        // Table state: rows/cells are collected and rendered as Markdown
        // when the outermost </table> closes. Nested tables flatten into
        // the enclosing cell's text.
        var tableDepth = 0
        val tableRows = mutableListOf<List<String>>()
        var currentRow: MutableList<String>? = null
        var cellBuffer: StringBuilder? = null

        fun appendText(text: String) {
            val cell = cellBuffer
            when {
                cell != null -> cell.append(text)
                tableDepth == 0 -> out.append(text)
                else -> Unit // text between rows/cells is structure, drop it
            }
        }

        fun finishCell() {
            val cell = cellBuffer ?: return
            val row = currentRow ?: mutableListOf<String>().also { currentRow = it }
            val cleaned = decodeEntities(cell.toString())
                .replace(Regex("\\s+"), " ")
                .trim()
                .replace("|", "\\|")
            row.add(cleaned.take(MAX_CELL_CHARS))
            cellBuffer = null
        }

        fun finishRow() {
            finishCell()
            val row = currentRow ?: return
            if (row.any { it.isNotEmpty() } && tableRows.size < MAX_TABLE_ROWS) {
                tableRows.add(row.toList())
            }
            currentRow = null
        }

        fun finishTable() {
            finishRow()
            if (tableRows.isNotEmpty()) {
                val cols = minOf(MAX_TABLE_COLS, tableRows.maxOf { it.size })
                out.append('\n')
                tableRows.forEachIndexed { index, row ->
                    val cells = List(cols) { row.getOrElse(it) { "" } }
                    out.append("| ").append(cells.joinToString(" | ")).append(" |\n")
                    if (index == 0) {
                        out.append("| ")
                            .append(List(cols) { "---" }.joinToString(" | "))
                            .append(" |\n")
                    }
                }
                out.append('\n')
            }
            tableRows.clear()
        }

        var i = 0
        while (i < fragment.length) {
            val lt = fragment.indexOf('<', i)
            if (lt == -1) {
                appendText(fragment.substring(i))
                break
            }
            appendText(fragment.substring(i, lt))
            if (lower.startsWith("<!--", lt)) {
                val end = lower.indexOf("-->", lt + 4)
                i = if (end == -1) fragment.length else end + 3
                continue
            }
            if (lower.startsWith("<![cdata[", lt)) {
                val end = lower.indexOf("]]>", lt + 9)
                if (end == -1) {
                    appendText(fragment.substring(lt + 9))
                    i = fragment.length
                } else {
                    appendText(fragment.substring(lt + 9, end))
                    i = end + 3
                }
                continue
            }
            if (lower.startsWith("<!", lt) || lower.startsWith("<?", lt)) {
                val tagEnd = findTagEnd(fragment, lt)
                i = if (tagEnd == -1) fragment.length else tagEnd + 1
                continue
            }
            val parsed = parseTagName(lower, lt)
            if (parsed == null) {
                appendText("<")
                i = lt + 1
                continue
            }
            val (name, isClosing) = parsed
            val afterName = lt + (if (isClosing) 2 else 1) + name.length
            if (!hasTagBoundary(fragment, afterName)) {
                appendText("<")
                i = lt + 1
                continue
            }
            val tagEnd = findTagEnd(fragment, lt)
            if (tagEnd == -1) {
                appendText(fragment.substring(lt))
                break
            }
            when {
                !isClosing && name == "table" -> tableDepth++
                isClosing && name == "table" -> {
                    if (tableDepth > 0) {
                        tableDepth--
                        if (tableDepth == 0) finishTable()
                    }
                }
                tableDepth == 1 && !isClosing && name == "tr" -> {
                    finishRow()
                    currentRow = mutableListOf()
                }
                tableDepth == 1 && isClosing && name == "tr" -> finishRow()
                tableDepth == 1 && !isClosing && (name == "td" || name == "th") -> {
                    finishCell()
                    if (currentRow == null) currentRow = mutableListOf()
                    cellBuffer = StringBuilder()
                }
                tableDepth == 1 && isClosing && (name == "td" || name == "th") ->
                    finishCell()
                !isClosing && name == "img" ->
                    appendText(imageMarkdown(fragment.substring(lt, tagEnd + 1), baseUrl))
                tableDepth > 0 && !isClosing && name == "br" -> appendText(" ")
                tableDepth > 0 -> Unit
                !isClosing && (name == "br" || name == "hr") -> out.append('\n')
                !isClosing && name == "li" -> out.append("\n- ")
                !isClosing && name in HEADING_TAGS -> out.append('\n')
                isClosing && name in BLOCK_TAGS -> out.append('\n')
                else -> Unit
            }
            i = tagEnd + 1
        }
        if (tableDepth > 0) finishTable()
        return normalizeLines(decodeEntities(out.toString()), trimTrailingPipe = true)
    }

    /** Markdown for one `<img>` tag, or "" when it carries no information. */
    private fun imageMarkdown(tag: String, baseUrl: String): String {
        val attrs = HashMap<String, String>()
        val attrRegex = Regex("""([A-Za-z][\w-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
        for (match in attrRegex.findAll(tag)) {
            val name = match.groupValues[1].lowercase(Locale.ROOT)
            val value = match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }
            attrs.putIfAbsent(name, value)
        }
        val width = attrs["width"]?.toIntOrNull()
        val height = attrs["height"]?.toIntOrNull()
        if (width != null && height != null && width in 0..1 && height in 0..1) {
            return "" // tracking pixel
        }
        val alt = decodeEntities(attrs["alt"].orEmpty())
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace("[", "")
            .replace("]", "")
        val src = decodeEntities(attrs["src"].orEmpty()).trim()
        if (src.isEmpty() || src.startsWith("data:", ignoreCase = true)) {
            return if (alt.isEmpty()) "" else " [图片：$alt] "
        }
        val resolved = baseUrl.toHttpUrlOrNull()?.resolve(src)?.toString() ?: src
        return " ![$alt]($resolved) "
    }

    /**
     * Tag name (lowercase) and whether it is a closing tag, for the `<` at
     * [lt] in an ASCII-lowercased copy of the document; null if not a tag.
     */
    private fun parseTagName(lower: String, lt: Int): Pair<String, Boolean>? {
        var i = lt + 1
        var isClosing = false
        if (i < lower.length && lower[i] == '/') {
            isClosing = true
            i++
        }
        if (i >= lower.length || lower[i] !in 'a'..'z') return null
        val start = i
        while (i < lower.length &&
            (lower[i] in 'a'..'z' || lower[i] in '0'..'9' || lower[i] == '-')
        ) {
            i++
        }
        return lower.substring(start, i) to isClosing
    }

    /** True if the character at [index] can legally follow a tag name. */
    private fun hasTagBoundary(html: String, index: Int): Boolean {
        if (index >= html.length) return true
        val c = html[index]
        return c == '>' || c == '/' || c.isWhitespace()
    }

    /** Index of the `>` closing the tag at [lt], respecting quoted attributes. */
    private fun findTagEnd(html: String, lt: Int): Int {
        var quote: Char? = null
        var i = lt + 1
        while (i < html.length) {
            val c = html[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i
            }
            i++
        }
        return -1
    }

    /** Index of the next valid `</name` at or after [from], or -1. */
    private fun findClosingTag(html: String, lower: String, name: String, from: Int): Int {
        var closeStart = lower.indexOf("</$name", from)
        while (closeStart != -1) {
            if (hasTagBoundary(html, closeStart + 2 + name.length)) {
                return closeStart
            }
            closeStart = lower.indexOf("</$name", closeStart + 1)
        }
        return -1
    }

    /** ASCII-only lowercase copy; length-preserving so indices stay aligned. */
    private fun asciiLowercase(text: String): String {
        val chars = text.toCharArray()
        for (i in chars.indices) {
            if (chars[i] in 'A'..'Z') {
                chars[i] = chars[i] + 32
            }
        }
        return String(chars)
    }

    private fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        return ENTITY_REGEX.replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    decodeCodePoint(body.substring(2).toIntOrNull(16)) ?: match.value
                body.startsWith("#") ->
                    decodeCodePoint(body.substring(1).toIntOrNull(10)) ?: match.value
                else -> ENTITY_MAP[body] ?: match.value
            }
        }
    }

    private fun decodeCodePoint(codePoint: Int?): String? {
        if (codePoint == null || codePoint <= 0 || codePoint > 0x10FFFF ||
            codePoint in 0xD800..0xDFFF
        ) {
            return null
        }
        return String(Character.toChars(codePoint))
    }

    /** Collapses inline whitespace and blank lines; one line per block. */
    private fun normalizeLines(raw: String, trimTrailingPipe: Boolean): String =
        raw.replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .map { line ->
                var cleaned = INLINE_WHITESPACE_REGEX.replace(line, " ").trim()
                if (trimTrailingPipe && !cleaned.startsWith("|")) {
                    cleaned = cleaned.trimEnd('|').trim()
                }
                cleaned
            }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

    /**
     * Slices [rawText] at [offset] for at most [maxChars] (continuation
     * note included in the cap) and reports total length / next offset.
     */
    private fun sliceResult(
        title: String,
        rawText: String,
        finalUrl: String,
        maxChars: Int,
        offset: Int,
        bodyTruncated: Boolean,
    ): WebFetchResult {
        val total = rawText.length
        val start = offset.coerceIn(0, total)
        if (start >= total) {
            return WebFetchResult(
                ok = true,
                title = title,
                text = "（已到达全文末尾，全文共 $total 字）",
                finalUrl = finalUrl,
                error = "",
                totalChars = total,
                nextOffset = -1,
                offset = offset,
            )
        }
        val wholePage = start == 0 && total <= maxChars && !bodyTruncated
        if (wholePage) {
            return WebFetchResult(
                ok = true,
                title = title,
                text = rawText,
                finalUrl = finalUrl,
                error = "",
                totalChars = total,
                nextOffset = -1,
                offset = offset,
            )
        }
        // Reserve room for the note; estimate with the longest form so the
        // final text (note included) stays within maxChars.
        val estimateEnd = minOf(total, start + maxChars)
        val noteLength = sliceNote(total, start, estimateEnd, bodyTruncated, hasMore = true)
            .length
        val budget = if (maxChars > noteLength + 40) maxChars - noteLength else maxChars
        var end = minOf(total, start + budget)
        if (end < total && end > start &&
            Character.isHighSurrogate(rawText[end - 1])
        ) {
            end--
        }
        val hasMore = end < total
        val text = if (budget == maxChars) {
            // Tiny cap: fields still carry total/nextOffset, skip the note.
            rawText.substring(start, end)
        } else {
            rawText.substring(start, end) +
                sliceNote(total, start, end, bodyTruncated, hasMore)
        }
        return WebFetchResult(
            ok = true,
            title = title,
            text = text,
            finalUrl = finalUrl,
            error = "",
            totalChars = total,
            nextOffset = if (hasMore) end else -1,
            offset = offset,
        )
    }

    private fun sliceNote(
        total: Int,
        start: Int,
        end: Int,
        bodyTruncated: Boolean,
        hasMore: Boolean,
    ): String = buildString {
        append("\n\n（全文共 ").append(total).append(" 字，本段为第 ")
            .append(start + 1).append("–").append(end).append(" 字")
        if (hasMore) {
            append("，续读请用 offset=").append(end)
        } else {
            append("，已到末尾")
        }
        if (bodyTruncated) append("；页面过长，仅抓取到前一部分")
        append("）")
    }

    /** Like [String.take] but never splits a surrogate pair. */
    private fun safeTake(text: String, count: Int): String {
        if (count >= text.length) return text
        if (count <= 0) return ""
        val end = if (Character.isHighSurrogate(text[count - 1])) count - 1 else count
        return text.substring(0, end)
    }
}
