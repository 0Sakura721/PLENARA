package com.plenara.app.net

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** One web search result used for grounding. */
data class SearchResult(
    val title: String,
    val url: String,
    val content: String,
)

/**
 * Minimal client for Tavily-compatible search endpoints
 * (POST {endpoint} with {api_key, query, max_results, search_depth},
 * responding {results: [{title, url, content}]}). The user supplies
 * their own key in settings; it is sent only to the configured endpoint.
 * Failures throw [ChatException] with a Chinese message so the caller can
 * degrade gracefully.
 */
class SearchClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun search(
        endpoint: String,
        apiKey: String,
        query: String,
        maxResults: Int = 5,
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("api_key", apiKey)
            put("query", query.take(400))
            put("max_results", maxResults)
            put("search_depth", "basic")
            put("include_answer", false)
        }
        val request = Request.Builder()
            .url(endpoint.trim())
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw ChatException("联网搜索失败：${e.message ?: "无法连接到搜索服务"}")
        } catch (e: IllegalArgumentException) {
            throw ChatException("联网搜索失败：搜索接口地址不正确")
        }
        response.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ChatException(
                    "联网搜索失败，搜索服务返回 HTTP ${resp.code}。" +
                        if (text.isNotBlank()) "\n${text.take(300)}" else "",
                )
            }
            val results = runCatching { JSONObject(text).optJSONArray("results") }
                .getOrNull()
                ?: throw ChatException("联网搜索失败：搜索结果格式无法解析")
            buildList {
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val content = obj.optString("content").trim()
                    if (title.isEmpty() && content.isEmpty()) continue
                    add(
                        SearchResult(
                            title = title.ifEmpty { "未命名来源" },
                            url = obj.optString("url").trim(),
                            content = content.take(1200),
                        ),
                    )
                }
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Formats results as a system-prompt section with citation markers. */
        fun contextSection(results: List<SearchResult>): String {
            if (results.isEmpty()) return ""
            val body = results.mapIndexed { index, result ->
                "[${index + 1}] ${result.title}\n${result.url}\n${result.content}"
            }.joinToString("\n\n")
            return "## 联网搜索结果（回答时引用编号，如 [1]，并在末尾列出参考链接）\n" +
                "搜索结果可能过时或有误，与你的知识冲突时说明分歧，不要盲从。\n\n" + body
        }
    }
}
