package com.plenara.app.net

import com.plenara.app.data.normalizeBaseUrl
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Model-TTS configuration slot (v0.19 COGNARA branch).
 *
 * Field names mirror the preference fields one-to-one
 * (`ttsMode` / `ttsBaseUrl` / `ttsModel` / `ttsVoice` /
 * `ttsCustomVoiceId`) so the settings wiring is a straight copy.
 * The API key is NOT stored here by the app: the caller passes the
 * active provider profile's key in at construction time, exactly like
 * [EmbeddingClient] receives its key per call.
 *
 * Honest labeling for the "voice cloning" slot: [customVoiceId] is a
 * provider-side custom / cloned voice identifier that the user created
 * on the provider's platform (e.g. an OpenAI custom voice id or a
 * compatible vendor's cloned-voice id). COGNARA does not clone voices
 * on-device and does not upload voice samples; when [customVoiceId] is
 * non-blank it is simply sent as the `voice` field, which is how these
 * providers select a previously cloned voice.
 */
data class TtsModelConfig(
    /** "system" (Android engine) or "model" (this client). */
    val ttsMode: String = MODE_SYSTEM,
    val ttsBaseUrl: String = "",
    val ttsModel: String = "",
    val ttsVoice: String = "",
    /** Provider-supported custom/cloned voice id; wins over [ttsVoice]. */
    val ttsCustomVoiceId: String = "",
    /** Active profile key, supplied by the caller; never persisted here. */
    val apiKey: String = "",
) {
    /** Voice actually sent: custom/cloned id first, then the preset voice. */
    val effectiveVoice: String
        get() = ttsCustomVoiceId.trim().ifBlank { ttsVoice.trim() }

    /** True when model TTS is selected and minimally configured. */
    val isModelConfigured: Boolean
        get() = ttsMode == MODE_MODEL &&
            ttsBaseUrl.isNotBlank() &&
            ttsModel.isNotBlank() &&
            effectiveVoice.isNotBlank()

    /** Cache fingerprint; deliberately excludes the API key. */
    fun cacheFingerprint(): String =
        listOf(
            TtsProtocol.endpoint(ttsBaseUrl),
            ttsModel.trim(),
            effectiveVoice,
        ).joinToString("|")

    companion object {
        const val MODE_SYSTEM = "system"
        const val MODE_MODEL = "model"
    }
}

/** Failure with a user-facing Chinese message. */
class TtsException(message: String) : Exception(message)

/**
 * Pure request-building / error-mapping logic for the OpenAI-compatible
 * speech endpoint, kept free of Android and org.json so it unit-tests on
 * the JVM (org.json is a stub in local tests).
 */
object TtsProtocol {

    /** OpenAI speech input limit; callers chunk longer text. */
    const val MAX_INPUT_CHARS = 4096

    /** Sanity cap for one synthesized clip (mp3 at high bitrate). */
    const val MAX_AUDIO_BYTES = 25 * 1024 * 1024

    /**
     * POST target for [baseUrl]. Normalizes like the chat client and also
     * strips a pasted full speech URL, so "https://api.openai.com/v1",
     * ".../v1/" and ".../v1/audio/speech" all resolve identically.
     */
    fun endpoint(baseUrl: String): String {
        var base = normalizeBaseUrl(baseUrl)
        val lower = base.lowercase()
        if (lower.endsWith("/audio/speech")) {
            base = base.dropLast("/audio/speech".length)
        }
        while (base.endsWith("/")) base = base.dropLast(1)
        return if (base.isEmpty()) "" else "$base/audio/speech"
    }

    /** JSON string literal with the escapes JSON requires. */
    fun jsonString(value: String): String = buildString(value.length + 2) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (c.code < 0x20) {
                    append("\\u%04x".format(c.code))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }

    /**
     * Request body: model / voice / input / response_format=mp3.
     * [speed] is only sent when it differs from 1.0 (some compatible
     * providers reject unknown fields, and 1.0 is the default anyway).
     */
    fun requestJson(
        model: String,
        voice: String,
        input: String,
        speed: Float = 1f,
    ): String = buildString {
        append('{')
        append("\"model\":").append(jsonString(model.trim()))
        append(",\"voice\":").append(jsonString(voice.trim()))
        append(",\"input\":").append(jsonString(input))
        append(",\"response_format\":\"mp3\"")
        val clamped = speed.coerceIn(0.25f, 4f)
        if (clamped != 1f) append(",\"speed\":").append(clamped.toString())
        append('}')
    }

    /**
     * Validates [config] + [text] before any network work.
     * Returns a Chinese problem description, or null when usable.
     */
    fun validationProblem(config: TtsModelConfig, text: String): String? =
        when {
            config.ttsMode != TtsModelConfig.MODE_MODEL ->
                "未启用模型语音"
            config.ttsBaseUrl.isBlank() -> "未配置语音接口地址"
            config.ttsModel.isBlank() -> "未配置语音模型"
            config.effectiveVoice.isBlank() ->
                "未配置语音音色（预设音色或自定义音色 ID）"
            text.isBlank() -> "朗读文本为空"
            text.length > MAX_INPUT_CHARS ->
                "单段朗读文本过长（${text.length} 字，上限 $MAX_INPUT_CHARS 字）"
            else -> null
        }

    /** Extracts error.message from a provider JSON error body, if present. */
    fun providerErrorMessage(body: String): String? {
        val key = "\"message\""
        val keyIndex = body.indexOf(key)
        if (keyIndex < 0) return null
        var i = body.indexOf(':', keyIndex + key.length)
        if (i < 0) return null
        i++
        while (i < body.length && body[i].isWhitespace()) i++
        if (i >= body.length || body[i] != '"') return null
        i++
        val out = StringBuilder()
        while (i < body.length) {
            val c = body[i]
            when {
                c == '"' -> return out.toString().trim().takeIf { it.isNotEmpty() }
                c == '\\' && i + 1 < body.length -> {
                    when (val esc = body[i + 1]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'u' -> {
                            val hex = body.substring(
                                i + 2,
                                minOf(i + 6, body.length),
                            )
                            val code = hex.toIntOrNull(16)
                            if (code != null && hex.length == 4) {
                                out.append(code.toChar())
                                i += 4
                            }
                        }
                        else -> out.append(esc)
                    }
                    i += 2
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString().trim().takeIf { it.isNotEmpty() }
    }

    /** Maps an HTTP failure to a Chinese, actionable message. */
    fun httpErrorMessage(code: Int, body: String): String {
        val detail = providerErrorMessage(body)
            ?: body.trim().takeIf { it.isNotEmpty() }?.take(200)
        val base = when (code) {
            400 -> "语音请求被拒绝（参数不正确，请检查模型与音色）"
            401, 403 -> "语音接口鉴权失败（请检查当前配置的 API Key）"
            404 -> "语音接口不存在（请检查接口地址与模型名，服务商可能不支持语音合成）"
            408 -> "语音请求超时，请稍后重试"
            413 -> "朗读文本过长，服务商拒绝处理"
            422 -> "语音参数不被服务商接受（请检查音色 ID）"
            429 -> "语音接口请求过于频繁或额度不足，请稍后重试"
            in 500..599 -> "语音服务商暂时不可用（HTTP $code）"
            else -> "语音请求失败（HTTP $code）"
        }
        return if (detail != null) "$base：$detail" else base
    }

    /** Stable cache file name for one (config, text) pair. */
    fun cacheFileName(config: TtsModelConfig, text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${config.cacheFingerprint()}\n$text".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "tts-$hex.mp3"
    }
}

/**
 * OpenAI-compatible text-to-speech client: POST {base}/audio/speech
 * returning mp3 bytes. Stateless; the caller supplies base URL, model,
 * voice (preset or provider custom/cloned voice id) and the active
 * profile's API key per call via [TtsModelConfig]. No key storage.
 *
 * Failures throw [TtsException] with a Chinese message; coroutine
 * cancellation propagates (an in-flight socket read is bounded by the
 * read timeout and its result is discarded by the caller).
 */
class TtsClient {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    /** Synthesizes [text] (at most [TtsProtocol.MAX_INPUT_CHARS] chars). */
    suspend fun synthesize(
        config: TtsModelConfig,
        text: String,
        speed: Float = 1f,
    ): ByteArray {
        TtsProtocol.validationProblem(config, text)?.let {
            throw TtsException(it)
        }
        val endpoint = TtsProtocol.endpoint(config.ttsBaseUrl)
        val payload = TtsProtocol.requestJson(
            model = config.ttsModel,
            voice = config.effectiveVoice,
            input = text,
            speed = speed,
        )
        return withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "audio/mpeg")
            if (config.apiKey.isNotBlank()) {
                requestBuilder.header(
                    "Authorization",
                    "Bearer ${config.apiKey.trim()}",
                )
            }
            val response = try {
                http.newCall(requestBuilder.build()).execute()
            } catch (e: IOException) {
                throw TtsException(
                    "语音请求失败：网络异常（${e.message ?: "无法连接"}）",
                )
            } catch (e: IllegalArgumentException) {
                throw TtsException("语音请求失败：接口地址不正确")
            }
            response.use { resp ->
                val body = resp.body
                    ?: throw TtsException("语音请求失败：接口未返回音频")
                if (!resp.isSuccessful) {
                    throw TtsException(
                        TtsProtocol.httpErrorMessage(
                            resp.code,
                            runCatching { body.string() }.getOrDefault(""),
                        ),
                    )
                }
                val contentType = body.contentType()?.toString().orEmpty()
                if (contentType.contains("json", ignoreCase = true) ||
                    contentType.contains("text", ignoreCase = true)
                ) {
                    // Some providers answer 200 with a JSON error envelope.
                    throw TtsException(
                        TtsProtocol.httpErrorMessage(
                            resp.code,
                            runCatching { body.string() }.getOrDefault(""),
                        ),
                    )
                }
                val bytes = readCapped(body.byteStream())
                if (bytes.isEmpty()) {
                    throw TtsException("语音请求失败：接口返回的音频为空")
                }
                currentCoroutineContext().ensureActive()
                bytes
            }
        }
    }

    /**
     * Synthesizes into [cacheDir] (created if needed), reusing a previous
     * identical (config, text) result. Returns the mp3 file. The cache is
     * pruned to [MAX_CACHE_FILES] / [MAX_CACHE_BYTES] oldest-first.
     */
    suspend fun synthesizeToFile(
        config: TtsModelConfig,
        text: String,
        cacheDir: File,
        speed: Float = 1f,
    ): File {
        val file = File(cacheDir, TtsProtocol.cacheFileName(config, text))
        if (file.isFile && file.length() > 0) {
            // Refresh mtime so pruning keeps recently replayed clips.
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val bytes = synthesize(config, text, speed)
        withContext(Dispatchers.IO) {
            cacheDir.mkdirs()
            val part = File(cacheDir, file.name + ".part")
            part.writeBytes(bytes)
            if (!part.renameTo(file)) {
                part.copyTo(file, overwrite = true)
                part.delete()
            }
            pruneCache(cacheDir)
        }
        return file
    }

    private fun readCapped(stream: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > TtsProtocol.MAX_AUDIO_BYTES) {
                throw TtsException("语音请求失败：返回音频过大")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun pruneCache(cacheDir: File) {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mp3") }
            ?.sortedBy { it.lastModified() }
            ?: return
        var totalBytes = files.sumOf { it.length() }
        var remaining = files.size
        for (file in files) {
            if (remaining <= MAX_CACHE_FILES && totalBytes <= MAX_CACHE_BYTES) {
                break
            }
            totalBytes -= file.length()
            remaining--
            file.delete()
        }
    }

    private companion object {
        const val MAX_CACHE_FILES = 200
        const val MAX_CACHE_BYTES = 50L * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
