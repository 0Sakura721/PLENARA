package com.plenara.app.net

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * In-app update check against the rolling `cognara-branch` GitHub
 * Release (COGNARA branch, v0.19.0). The release title carries the
 * version (e.g. "COGNARA v0.19.0 …") and its COGNARA.apk asset is the
 * direct-download APK, the same link the README publishes. The repo
 * itself is still 0Sakura721/PLENARA; the branch publishes to its own
 * tag so it never overwrites PLENARA's `latest` release.
 *
 * Everything degrades to [Result] with a Chinese message; the UI always
 * keeps the browser direct link ([FALLBACK_APK_URL]) as the last resort.
 * No new permissions beyond REQUEST_INSTALL_PACKAGES (declared in the
 * manifest); on Android 8+ the user must also grant "install unknown
 * apps" for COGNARA, checked via [canInstallPackages].
 */

/** One published release as the update UI needs it. */
data class UpdateInfo(
    /** Version parsed from the release title/tag, e.g. "0.11.0". */
    val versionName: String,
    val title: String,
    /** Release notes (body), capped; may be empty. */
    val notes: String,
    val apkUrl: String,
    /** Asset size in bytes; 0 when GitHub did not report one. */
    val apkSizeBytes: Long,
    val publishedAt: String,
    /** True when [versionName] is newer than the running version. */
    val hasUpdate: Boolean,
)

object UpdateChecker {

    const val RELEASE_API_URL =
        "https://api.github.com/repos/0Sakura721/PLENARA/releases/tags/cognara-branch"
    const val FALLBACK_APK_URL =
        "https://github.com/0Sakura721/PLENARA/releases/download/cognara-branch/COGNARA.apk"
    const val RELEASE_PAGE_URL =
        "https://github.com/0Sakura721/PLENARA/releases/tag/cognara-branch"

    private const val APK_ASSET_NAME = "COGNARA.apk"
    private const val USER_AGENT = "COGNARA-Android"
    private const val MAX_NOTES_CHARS = 4000
    private const val MAX_JSON_BYTES = 1024 * 1024
    private const val PROGRESS_STEP_BYTES = 128L * 1024

    private val checkClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Running app versionName, e.g. "0.11.0"; empty when unreadable. */
    fun currentVersionName(context: Context): String = runCatching {
        val manager = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            manager.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty()
    }.getOrDefault("")

    /**
     * Fetches the latest release and compares it with [currentVersion].
     * Runs on IO; never throws except [CancellationException].
     */
    suspend fun check(currentVersion: String): Result<UpdateInfo> {
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) {
                Result.success(checkBlocking(currentVersion, job))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                UpdateException("检查更新失败：${e.message ?: "未知错误"}"),
            )
        }
    }

    private class UpdateException(message: String) : Exception(message)

    private fun checkBlocking(currentVersion: String, job: Job?): UpdateInfo {
        val request = Request.Builder()
            .url(RELEASE_API_URL)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .get()
            .build()
        val call = checkClient.newCall(request)
        val handle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                throw UpdateException(ioErrorMessage(e, "检查更新"))
            }
            response.use {
                if (!it.isSuccessful) {
                    throw UpdateException(
                        when (it.code) {
                            403, 429 ->
                                "检查更新失败：GitHub 接口限流（HTTP ${it.code}），" +
                                    "请稍后再试"
                            404 ->
                                "检查更新失败：未找到最新发布（HTTP 404）"
                            else ->
                                "检查更新失败：GitHub 返回 HTTP ${it.code}"
                        },
                    )
                }
                val text = readBodyTextCapped(it)
                val root = runCatching { JSONObject(text) }.getOrNull()
                    ?: throw UpdateException("检查更新失败：发布信息无法解析")
                val title = root.optString("name").trim()
                val tag = root.optString("tag_name").trim()
                val version = extractVersion(title)
                    ?: extractVersion(tag)
                    ?: throw UpdateException(
                        "检查更新失败：发布标题中没有可识别的版本号",
                    )
                var apkUrl = ""
                var apkSize = 0L
                var fallbackUrl = ""
                var fallbackSize = 0L
                val assets = root.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val assetName = asset.optString("name").trim()
                        val downloadUrl =
                            asset.optString("browser_download_url").trim()
                        if (downloadUrl.isEmpty()) continue
                        if (assetName == APK_ASSET_NAME) {
                            apkUrl = downloadUrl
                            apkSize = asset.optLong("size", 0L)
                        } else if (
                            fallbackUrl.isEmpty() &&
                            assetName.endsWith(".apk", ignoreCase = true)
                        ) {
                            fallbackUrl = downloadUrl
                            fallbackSize = asset.optLong("size", 0L)
                        }
                    }
                }
                if (apkUrl.isEmpty()) {
                    apkUrl = fallbackUrl
                    apkSize = fallbackSize
                }
                if (apkUrl.isEmpty()) {
                    throw UpdateException(
                        "检查更新失败：最新发布中没有 APK 附件，" +
                            "可到发布页手动下载",
                    )
                }
                val notes = root.optString("body").trim()
                return UpdateInfo(
                    versionName = version,
                    title = title.ifEmpty { "COGNARA v$version" },
                    notes = if (notes.length <= MAX_NOTES_CHARS) {
                        notes
                    } else {
                        notes.substring(0, MAX_NOTES_CHARS).trimEnd() + "…"
                    },
                    apkUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    publishedAt = root.optString("published_at").trim(),
                    hasUpdate = compareVersions(version, currentVersion) > 0,
                )
            }
        } finally {
            handle?.dispose()
        }
    }

    /**
     * Downloads [info]'s APK into cacheDir/updates (covered by the
     * existing FileProvider cache-path root) via a .part file renamed on
     * success, verifying the byte count when GitHub reported a size.
     * [onProgress] is invoked on the IO thread with (downloaded, total);
     * total is 0 when unknown. Cancellation deletes the partial file.
     */
    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> {
        val job = currentCoroutineContext()[Job]
        val cacheDir = context.cacheDir
        return try {
            withContext(Dispatchers.IO) {
                Result.success(
                    downloadBlocking(cacheDir, info, job, onProgress),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                UpdateException("下载更新失败：${e.message ?: "未知错误"}"),
            )
        }
    }

    private fun downloadBlocking(
        cacheDir: File,
        info: UpdateInfo,
        job: Job?,
        onProgress: (Long, Long) -> Unit,
    ): File {
        if (!info.apkUrl.startsWith("https://")) {
            throw UpdateException("下载更新失败：下载地址不是 https，已中止")
        }
        val dir = File(cacheDir, "updates")
        if (!dir.exists() && !dir.mkdirs()) {
            throw UpdateException("下载更新失败：无法创建缓存目录")
        }
        val safeVersion = info.versionName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "COGNARA-$safeVersion.apk")
        val partial = File(dir, "COGNARA-$safeVersion.apk.part")
        // A previous complete download of the same version is reusable.
        if (target.exists() && target.length() > 0 &&
            (info.apkSizeBytes <= 0 || target.length() == info.apkSizeBytes)
        ) {
            onProgress(target.length(), target.length())
            return target
        }
        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val call = downloadClient.newCall(request)
        val handle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                throw UpdateException(ioErrorMessage(e, "下载更新"))
            }
            response.use {
                if (!it.isSuccessful) {
                    throw UpdateException(
                        "下载更新失败：服务器返回 HTTP ${it.code}，" +
                            "可改用浏览器直链下载",
                    )
                }
                val body = it.body
                    ?: throw UpdateException("下载更新失败：响应为空")
                val total = when {
                    info.apkSizeBytes > 0 -> info.apkSizeBytes
                    body.contentLength() > 0 -> body.contentLength()
                    else -> 0L
                }
                var downloaded = 0L
                var lastReported = -PROGRESS_STEP_BYTES
                try {
                    body.byteStream().use { input ->
                        FileOutputStream(partial).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (job?.isCancelled == true) {
                                    throw CancellationException("下载已取消")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (downloaded - lastReported >=
                                    PROGRESS_STEP_BYTES
                                ) {
                                    lastReported = downloaded
                                    onProgress(downloaded, total)
                                }
                            }
                            output.flush()
                        }
                    }
                } catch (e: CancellationException) {
                    partial.delete()
                    throw e
                } catch (e: IOException) {
                    partial.delete()
                    if (job?.isCancelled == true) {
                        throw CancellationException("下载已取消")
                    }
                    throw UpdateException(ioErrorMessage(e, "下载更新"))
                }
                if (downloaded <= 0) {
                    partial.delete()
                    throw UpdateException("下载更新失败：下载到的文件为空")
                }
                if (info.apkSizeBytes > 0 && downloaded != info.apkSizeBytes) {
                    partial.delete()
                    throw UpdateException(
                        "下载更新失败：文件大小不完整" +
                            "（$downloaded / ${info.apkSizeBytes} 字节），请重试",
                    )
                }
                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) {
                    partial.delete()
                    throw UpdateException("下载更新失败：无法保存到缓存目录")
                }
                onProgress(downloaded, if (total > 0) total else downloaded)
                return target
            }
        } finally {
            handle?.dispose()
        }
    }

    /** Android 8+ per-app install grant; true below that (minSdk 26). */
    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching {
                context.packageManager.canRequestPackageInstalls()
            }.getOrDefault(false)
        } else {
            true
        }

    /**
     * Hands the downloaded APK to the system installer via FileProvider
     * (authority "<package>.fileprovider", cache root already declared).
     */
    fun installApk(context: Context, file: File): Result<Unit> {
        if (!file.exists() || file.length() <= 0) {
            return Result.failure(
                UpdateException("安装包文件不存在，请重新下载"),
            )
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: ActivityNotFoundException) {
            Result.failure(
                UpdateException("没有找到可用的安装器，可改用浏览器直链下载"),
            )
        } catch (e: IllegalArgumentException) {
            Result.failure(
                UpdateException("安装包路径未被文件共享配置覆盖，可改用浏览器直链下载"),
            )
        } catch (e: Exception) {
            Result.failure(
                UpdateException("调起安装失败：${e.message ?: "未知错误"}"),
            )
        }
    }

    /** Opens the system "install unknown apps" grant page for COGNARA. */
    fun openInstallPermissionSettings(context: Context): Result<Unit> =
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName),
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                UpdateException("无法打开系统授权页，请在系统设置中手动允许安装"),
            )
        }

    /** Browser fallback: the published direct APK link. */
    fun openFallbackInBrowser(context: Context): Result<Unit> =
        openUrlInBrowser(context, FALLBACK_APK_URL)

    fun openReleasePageInBrowser(context: Context): Result<Unit> =
        openUrlInBrowser(context, RELEASE_PAGE_URL)

    private fun openUrlInBrowser(context: Context, url: String): Result<Unit> =
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(UpdateException("无法打开浏览器，请手动访问：$url"))
        }

    // ------------------------------------------------------------ versions

    private val VERSION_REGEX = Regex(
        """(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?""",
    )

    /**
     * First version-looking token in [text] ("COGNARA v0.19.0 闭环" ->
     * "0.11.0", "v1.2" -> "1.2"), or null. A leading v is not required.
     */
    fun extractVersion(text: String): String? {
        val match = VERSION_REGEX.find(text) ?: return null
        val core = listOfNotNull(
            match.groupValues[1],
            match.groupValues[2],
            match.groupValues[3].takeIf { it.isNotEmpty() },
        ).joinToString(".")
        val preRelease = match.groupValues[4]
        return if (preRelease.isEmpty()) core else "$core-$preRelease"
    }

    /**
     * Semantic-ish version comparison: numeric core segments compared
     * left to right (missing segments count as 0, a leading v and build
     * metadata after '+' are ignored); a release outranks its own
     * pre-releases; pre-release segments compare numerically when both
     * are numbers, lexically otherwise, numeric below alphanumeric.
     * Unparseable input compares as 0.0.0. Pure function.
     */
    fun compareVersions(a: String, b: String): Int {
        val parsedA = parseVersion(a)
        val parsedB = parseVersion(b)
        val coreLength = maxOf(parsedA.first.size, parsedB.first.size)
        for (i in 0 until coreLength) {
            val segmentA = parsedA.first.getOrElse(i) { 0L }
            val segmentB = parsedB.first.getOrElse(i) { 0L }
            if (segmentA != segmentB) return if (segmentA < segmentB) -1 else 1
        }
        val preA = parsedA.second
        val preB = parsedB.second
        if (preA.isEmpty() && preB.isEmpty()) return 0
        if (preA.isEmpty()) return 1
        if (preB.isEmpty()) return -1
        val preLength = maxOf(preA.size, preB.size)
        for (i in 0 until preLength) {
            if (i >= preA.size) return -1
            if (i >= preB.size) return 1
            val segmentA = preA[i]
            val segmentB = preB[i]
            if (segmentA == segmentB) continue
            val numberA = segmentA.toLongOrNull()
            val numberB = segmentB.toLongOrNull()
            return when {
                numberA != null && numberB != null ->
                    if (numberA < numberB) -1 else 1
                numberA != null -> -1
                numberB != null -> 1
                else -> if (segmentA < segmentB) -1 else 1
            }
        }
        return 0
    }

    private fun parseVersion(raw: String): Pair<List<Long>, List<String>> {
        val cleaned = raw.trim()
            .removePrefix("v").removePrefix("V")
            .substringBefore('+')
        if (cleaned.isEmpty()) return emptyList<Long>() to emptyList()
        val corePart = cleaned.substringBefore('-')
        val prePart = cleaned.substringAfter('-', "")
        val core = corePart.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
        }
        val preRelease = if (prePart.isEmpty()) {
            emptyList()
        } else {
            prePart.split('.').filter { it.isNotEmpty() }
        }
        return core to preRelease
    }

    // ------------------------------------------------------------ helpers

    private fun readBodyTextCapped(response: okhttp3.Response): String {
        val body = response.body ?: return ""
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream(32 * 1024)
            while (out.size() < MAX_JSON_BYTES) {
                val read = input.read(
                    buffer, 0, minOf(buffer.size, MAX_JSON_BYTES - out.size()),
                )
                if (read == -1) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun ioErrorMessage(e: IOException, action: String): String = when {
        e is UnknownHostException ->
            "$action 失败：无法解析域名，请检查网络"
        e is SSLException ->
            "$action 失败：安全连接失败（SSL 证书或握手异常）"
        e is InterruptedIOException ->
            "$action 失败：请求超时，请稍后重试"
        e is ConnectException ->
            "$action 失败：无法连接到 GitHub，请检查网络"
        else -> {
            val detail = e.message?.takeIf { it.isNotBlank() }
            if (detail != null) {
                "$action 失败：网络异常（$detail）"
            } else {
                "$action 失败：网络异常"
            }
        }
    }
}
