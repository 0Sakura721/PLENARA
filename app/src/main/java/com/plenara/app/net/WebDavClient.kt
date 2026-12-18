package com.plenara.app.net

import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Outcome of one WebDAV operation; [message] is user-facing Chinese. */
data class WebDavResult(
    val ok: Boolean,
    val message: String,
    /** Remote mtime when the server reported one, else 0. */
    val remoteModifiedAt: Long = 0L,
)

/**
 * Minimal WebDAV backup client (v0.11.1): PROPFIND / MKCOL / PUT / GET
 * against a user-supplied server, backups under a "plenara-backups"
 * collection inside [baseUrl]. Basic auth, 30s timeouts.
 *
 * https is required unless [allowHttp] is explicitly on, because the
 * Basic credentials and the backup itself would otherwise travel in
 * clear text. Nothing throws except [CancellationException]; failures
 * come back as [WebDavResult] / null / empty list with a Chinese
 * explanation. All network work runs on Dispatchers.IO.
 */
class WebDavClient(
    baseUrl: String,
    private val user: String,
    private val password: String,
    private val allowHttp: Boolean,
) {

    /** Normalized base URL: trimmed, exactly one trailing slash. */
    private val normalizedBase: String = baseUrl.trim().let { raw ->
        if (raw.isEmpty()) raw else raw.trimEnd('/') + "/"
    }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** PROPFIND Depth:0 on the base collection. */
    suspend fun test(): WebDavResult = runOp { base ->
        val request = requestBuilder(base)
            .header("Depth", "0")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            when {
                response.code == 207 || response.isSuccessful ->
                    WebDavResult(
                        ok = true,
                        message = "连接成功，WebDAV 服务器可用。",
                        remoteModifiedAt = parseModified(body),
                    )
                else -> failureFor(response.code, "连接测试")
            }
        }
    }

    /**
     * Uploads [bytes] as plenara-backups/[fileName], creating the
     * collection first (MKCOL failures are tolerated: it usually just
     * means the collection already exists).
     */
    suspend fun upload(fileName: String, bytes: ByteArray): WebDavResult {
        val safeName = safeFileName(fileName)
            ?: return WebDavResult(false, "备份文件名无效。")
        return runOp { base ->
            runCatching {
                val mkcol = requestBuilder(backupsDir(base))
                    .method("MKCOL", ByteArray(0).toRequestBody(null))
                    .build()
                http.newCall(mkcol).execute().use { it.body?.string() }
            }
            val target = backupsDir(base).newBuilder()
                .addPathSegment(safeName)
                .build()
            val request = requestBuilder(target)
                .put(bytes.toRequestBody(OCTET_MEDIA_TYPE))
                .build()
            http.newCall(request).execute().use { response ->
                response.body?.string()
                if (response.isSuccessful) {
                    WebDavResult(true, "已上传备份 $safeName。")
                } else {
                    failureFor(response.code, "上传备份")
                }
            }
        }
    }

    /**
     * Lists backup files (name to remote mtime, newest first).
     * A missing collection or any failure yields an empty list.
     */
    suspend fun listBackups(): List<Pair<String, Long>> {
        val base = validBase() ?: return emptyList()
        return try {
            withContext(Dispatchers.IO) {
                val request = requestBuilder(backupsDir(base))
                    .header("Depth", "1")
                    .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                    .build()
                http.newCall(request).execute().use { response ->
                    if (response.code != 207 && !response.isSuccessful) {
                        return@use emptyList()
                    }
                    parseListing(response.body?.string().orEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Downloads plenara-backups/[fileName]; null on any failure. */
    suspend fun download(fileName: String): ByteArray? {
        val safeName = safeFileName(fileName) ?: return null
        val base = validBase() ?: return null
        return try {
            withContext(Dispatchers.IO) {
                val target = backupsDir(base).newBuilder()
                    .addPathSegment(safeName)
                    .build()
                val request = requestBuilder(target).get().build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.bytes()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // ---- internals ----

    /** Validates the URL, then runs [block] on IO; never throws. */
    private suspend fun runOp(
        block: (HttpUrl) -> WebDavResult,
    ): WebDavResult {
        val base = validBase() ?: return WebDavResult(false, urlProblem())
        return try {
            withContext(Dispatchers.IO) { block(base) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WebDavResult(
                false,
                "网络请求失败：${e.message ?: "无法连接到服务器"}，请检查网络与地址。",
            )
        }
    }

    private fun validBase(): HttpUrl? {
        val url = normalizedBase.toHttpUrlOrNull() ?: return null
        if (url.scheme == "http" && !allowHttp) return null
        return url
    }

    private fun urlProblem(): String {
        val url = normalizedBase.toHttpUrlOrNull()
        return when {
            normalizedBase.isEmpty() -> "请先填写 WebDAV 服务器地址。"
            url == null ->
                "WebDAV 地址格式不正确，请填写完整地址（以 https:// 开头）。"
            url.scheme == "http" && !allowHttp ->
                "当前地址是 http 明文连接，账号密码与备份会明文传输，已阻止。" +
                    "请改用 https，或在设置中明确允许 http。"
            else -> "WebDAV 地址不可用，请检查后重试。"
        }
    }

    private fun backupsDir(base: HttpUrl): HttpUrl =
        base.newBuilder().addPathSegment(BACKUP_DIR).addPathSegment("").build()

    private fun requestBuilder(url: HttpUrl): Request.Builder {
        val builder = Request.Builder().url(url)
        if (user.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic(user, password))
        }
        return builder
    }

    private fun failureFor(code: Int, action: String): WebDavResult {
        val message = when (code) {
            401 -> "$action 失败：用户名或密码不正确（401），请检查账号信息。"
            403 -> "$action 失败：服务器拒绝访问（403），该账号可能没有此目录的权限。"
            404 -> "$action 失败：地址不存在（404），请检查服务器地址与路径。"
            405 -> "$action 失败：服务器不支持 WebDAV（405），请确认这是 WebDAV 地址。"
            507 -> "$action 失败：服务器存储空间不足（507）。"
            else -> "$action 失败：服务器返回 HTTP $code。"
        }
        return WebDavResult(false, message)
    }

    private fun safeFileName(fileName: String): String? {
        val name = fileName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        return name.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    /** Tolerant PROPFIND multistatus parse: href + getlastmodified. */
    private fun parseListing(xml: String): List<Pair<String, Long>> {
        if (xml.isBlank()) return emptyList()
        val results = mutableListOf<Pair<String, Long>>()
        // Split per response element; namespace prefixes vary by server.
        val blocks = RESPONSE_SPLIT.split(xml)
        for (block in blocks) {
            val href = HREF_REGEX.find(block)?.groupValues?.getOrNull(1)
                ?.trim().orEmpty()
            if (href.isEmpty() || href.endsWith("/")) continue
            val rawName = href.trimEnd('/').substringAfterLast('/')
            val name = runCatching {
                URLDecoder.decode(rawName, "UTF-8")
            }.getOrDefault(rawName)
            if (name.isEmpty()) continue
            results.add(name to parseModified(block))
        }
        return results
            .distinctBy { it.first }
            .sortedByDescending { it.second }
    }

    private fun parseModified(xml: String): Long {
        val raw = MODIFIED_REGEX.find(xml)?.groupValues?.getOrNull(1)
            ?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        for (pattern in DATE_PATTERNS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                    isLenient = false
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    private companion object {
        const val BACKUP_DIR = "plenara-backups"
        val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()
        const val PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                "<propfind xmlns=\"DAV:\"><prop>" +
                "<displayname/><getlastmodified/><getcontentlength/>" +
                "<resourcetype/></prop></propfind>"

        // Namespace-tolerant element matchers (d:href, D:href, href...).
        val RESPONSE_SPLIT = Regex(
            "<(?:[A-Za-z0-9_-]+:)?response[\\s>]",
            RegexOption.IGNORE_CASE,
        )
        val HREF_REGEX = Regex(
            "<(?:[A-Za-z0-9_-]+:)?href[^>]*>([^<]+)</(?:[A-Za-z0-9_-]+:)?href>",
            RegexOption.IGNORE_CASE,
        )
        val MODIFIED_REGEX = Regex(
            "<(?:[A-Za-z0-9_-]+:)?getlastmodified[^>]*>([^<]+)" +
                "</(?:[A-Za-z0-9_-]+:)?getlastmodified>",
            RegexOption.IGNORE_CASE,
        )
        val DATE_PATTERNS = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        )
    }
}
