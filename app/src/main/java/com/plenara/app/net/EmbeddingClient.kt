package com.plenara.app.net

import com.plenara.app.data.normalizeBaseUrl
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI-compatible embeddings client: POST {base}/embeddings with
 * {"model": ..., "input": [...]}, reading data[].embedding ordered by
 * data[].index. The base URL is normalized exactly like [ChatClient]
 * (a trailing /chat/completions, /responses or /embeddings is stripped),
 * so the same provider settings can be reused.
 *
 * Inputs are sent in batches of at most 32. Failures throw [Exception]
 * with a Chinese message; cancellation propagates.
 */
class EmbeddingClient {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun embed(
        baseUrl: String,
        apiKey: String,
        model: String,
        inputs: List<String>,
        headers: Map<String, String> = emptyMap(),
    ): List<FloatArray> {
        if (inputs.isEmpty()) return emptyList()
        if (baseUrl.isBlank()) throw Exception("向量请求失败：未配置接口地址")
        if (model.isBlank()) throw Exception("向量请求失败：未配置向量模型")
        val endpoint = normalizeBaseUrl(baseUrl).removeSuffix("/embeddings") + "/embeddings"
        val results = ArrayList<FloatArray>(inputs.size)
        withContext(Dispatchers.IO) {
            for (batch in inputs.chunked(MAX_BATCH)) {
                currentCoroutineContext().ensureActive()
                results += embedBatch(endpoint, apiKey, model, batch, headers)
            }
        }
        return results
    }

    /** One blocking POST; call only on the IO dispatcher. */
    private fun embedBatch(
        endpoint: String,
        apiKey: String,
        model: String,
        batch: List<String>,
        headers: Map<String, String>,
    ): List<FloatArray> {
        val payload = JSONObject().apply {
            put("model", model)
            put("input", JSONArray().apply { batch.forEach { put(it) } })
        }
        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        for ((name, value) in headers) {
            if (name.isNotBlank() && value.isNotBlank()) {
                requestBuilder.header(name.trim(), value.trim())
            }
        }
        val hasAuthHeader = headers.keys.any { it.equals("Authorization", ignoreCase = true) }
        if (apiKey.isNotBlank() && !hasAuthHeader) {
            requestBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        val response = try {
            http.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw Exception("向量请求失败：网络异常（${e.message ?: "无法连接"}）")
        } catch (e: IllegalArgumentException) {
            throw Exception("向量请求失败：接口地址不正确")
        }
        response.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw Exception("向量请求失败：HTTP ${resp.code}${errorDetail(text)}")
            }
            val data = runCatching { JSONObject(text).optJSONArray("data") }.getOrNull()
                ?: throw Exception("向量请求失败：接口返回格式不正确")
            val byIndex = HashMap<Int, FloatArray>()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val embedding = item.optJSONArray("embedding") ?: continue
                val vector = FloatArray(embedding.length()) { j ->
                    embedding.optDouble(j, 0.0).toFloat()
                }
                if (vector.isEmpty()) continue
                byIndex[item.optInt("index", i)] = vector
            }
            return List(batch.size) { i ->
                byIndex[i] ?: throw Exception("向量请求失败：接口返回的向量数量不正确")
            }
        }
    }

    private fun errorDetail(body: String): String {
        val message = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: body.trim().takeIf { it.isNotEmpty() }?.take(200)
        return if (message != null) "（$message）" else ""
    }

    private companion object {
        const val MAX_BATCH = 32
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** Vector helpers for stored embeddings (JSON float arrays). */
object VectorMath {

    /** Cosine similarity in [-1, 1]; 0 when either vector is empty/zero
     *  or the dimensions differ (e.g. stale vectors from another model). */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 0.0 || normB <= 0.0) return 0f
        return (dot / (sqrt(normA) * sqrt(normB))).toFloat().coerceIn(-1f, 1f)
    }

    fun toJson(v: FloatArray): String =
        v.joinToString(separator = ",", prefix = "[", postfix = "]") { it.toString() }

    /** Parses a JSON float array; malformed input yields an empty array. */
    fun fromJson(s: String): FloatArray {
        val trimmed = s.trim()
        if (trimmed.isEmpty()) return FloatArray(0)
        val array = runCatching { JSONArray(trimmed) }.getOrNull() ?: return FloatArray(0)
        return FloatArray(array.length()) { array.optDouble(it, 0.0).toFloat() }
    }
}
