package com.plenara.app.agent

import com.plenara.app.data.SourceEmbeddingEntity
import com.plenara.app.data.SourceEntity
import com.plenara.app.net.VectorMath

/** One retrieved excerpt from a source document. */
data class SourceExcerpt(
val sourceTitle: String,
val text: String,
val score: Double,
)

/**
* Original lightweight retrieval over the user's 资料库： documents are
* chunked by paragraph, and chunks are scored against the query by
* keyword overlap (Latin words + CJK bigrams, TF-style with a title
* bonus). No embeddings, no network — fast and fully on-device.
*/
object SourceRetrieval {

private const val CHUNK_TARGET = 600
private const val CHUNK_MAX = 1000

fun chunk(content: String): List<String> {
val paragraphs = content.replace("\r\n", "\n")
.split(Regex("\n\\s*\n"))
.map { it.trim()}
.filter { it.isNotEmpty()}
if (paragraphs.isEmpty()) return emptyList()
val chunks = mutableListOf<String>()
val current = StringBuilder()
for (paragraph in paragraphs) {
if (paragraph.length > CHUNK_MAX) {
if (current.isNotEmpty()) {
chunks += current.toString()
current.clear()
}
// Hard-split very long paragraphs on sentence boundaries.
var rest = paragraph
while (rest.length > CHUNK_MAX) {
val cut = rest.lastIndexOfAny(
charArrayOf('。', '！', '？', '.', '!', '?', '\n'),
CHUNK_MAX,
).takeIf { it > CHUNK_MAX / 2}?: CHUNK_MAX
chunks += rest.substring(0, cut + 1).trim()
rest = rest.substring(cut + 1).trim()
}
if (rest.isNotEmpty()) chunks += rest
continue
}
if (current.length + paragraph.length > CHUNK_TARGET && current.isNotEmpty()) {
chunks += current.toString()
current.clear()
}
if (current.isNotEmpty()) current.append("\n\n")
current.append(paragraph)
}
if (current.isNotEmpty()) chunks += current.toString()
return chunks
}

/** Query terms: Latin/digit words (len>=2) + CJK bigrams. */
fun terms(text: String): Set<String> {
val result = mutableSetOf<String>()
val lower = text.lowercase()
Regex("[a-z0-9][a-z0-9_\\-]{1,}").findAll(lower).forEach {
result += it.value
}
val cjk = lower.filter { it in '\u4e00'..'\u9fff'}
for (i in 0 until cjk.length - 1) {
result += cjk.substring(i, i + 2)
}
// Single CJK chars from short queries still count.
if (cjk.length in 1..2) cjk.forEach { result += it.toString()}
return result
}

/**
* Top [limit] excerpts from [sources] relevant to [query]. Returns
* empty when nothing matches: injecting unrelated opening chunks
* only misleads the model into citing material that does not cover
* the question.
*/
fun retrieve(
sources: List<SourceEntity>,
query: String,
limit: Int = 4,
): List<SourceExcerpt> {
if (sources.isEmpty() || limit <= 0) return emptyList()
val queryTerms = terms(query)
if (queryTerms.isEmpty()) return emptyList()
val scored = mutableListOf<SourceExcerpt>()
for (source in sources) {
val titleTerms = terms(source.title)
val titleBonus = queryTerms.count { it in titleTerms} * 2.0
for (chunkText in chunk(source.content)) {
val chunkTerms = terms(chunkText)
if (chunkTerms.isEmpty()) continue
val hits = queryTerms.count { it in chunkTerms}
if (hits == 0) continue
val score = hits.toDouble() / kotlin.math.sqrt(chunkTerms.size.toDouble()) +
titleBonus
scored += SourceExcerpt(source.title, chunkText, score)
}
}
return scored.sortedByDescending { it.score}.take(limit)
}

/** Formats excerpts as a system-prompt section with citation markers. */
fun contextSection(excerpts: List<SourceExcerpt>): String {
if (excerpts.isEmpty()) return ""
val body = excerpts.joinToString("\n\n") { excerpt ->
"【${excerpt.sourceTitle}】\n${excerpt.text}"
}
return "## 学习者提供的资料（优先依据这些内容回答）\n" +
"引用资料中的事实时，在句末标注 [资料名]，例如 [${excerpts.first().sourceTitle}]。" +
"资料没有覆盖的部分可以补充你的知识，但要说明那是资料之外的补充，不要假装出自资料。\n\n" +
body
}

/**
 * Hybrid retrieval: when [queryVector] and stored [embeddings] are
 * available, chunks are ranked by cosine similarity blended with the
 * keyword overlap used by [retrieve] (0.7 vector + 0.3 keyword, plus a
 * small title bonus). Without vectors this degrades to [retrieve].
 * Embeddings whose source is not in [sources] are ignored, as are
 * stale vectors whose dimension differs from [queryVector] (their
 * cosine is 0, so they can still rank on keywords alone).
 */
fun retrieveHybrid(
    sources: List<SourceEntity>,
    query: String,
    embeddings: List<SourceEmbeddingEntity>,
    queryVector: FloatArray?,
    limit: Int = 4,
): List<SourceExcerpt> {
    if (sources.isEmpty() || limit <= 0) return emptyList()
    if (queryVector == null || queryVector.isEmpty() || embeddings.isEmpty()) {
        return retrieve(sources, query, limit)
    }
    val sourceById = sources.associateBy { it.id }
    val queryTerms = terms(query)
    val titleBonusById = sources.associate { source ->
        val titleTerms = terms(source.title)
        source.id to queryTerms.count { it in titleTerms } * 0.05
    }
    val bestByChunk = LinkedHashMap<Pair<Long, String>, SourceExcerpt>()
    for (embedding in embeddings) {
        val source = sourceById[embedding.sourceId] ?: continue
        if (embedding.chunkText.isBlank()) continue
        val cosine = VectorMath.cosine(
            queryVector,
            VectorMath.fromJson(embedding.vectorJson),
        ).toDouble()
        val chunkTerms = terms(embedding.chunkText)
        val hits = if (queryTerms.isEmpty()) {
            0
        } else {
            queryTerms.count { it in chunkTerms }
        }
        if (hits == 0 && cosine < MIN_COSINE_NO_KEYWORD) continue
        val keywordScore = if (queryTerms.isEmpty()) {
            0.0
        } else {
            hits.toDouble() / queryTerms.size
        }
        val score = VECTOR_WEIGHT * cosine +
            (1.0 - VECTOR_WEIGHT) * keywordScore +
            (titleBonusById[source.id] ?: 0.0)
        val key = source.id to embedding.chunkText
        val existing = bestByChunk[key]
        if (existing == null || score > existing.score) {
            bestByChunk[key] = SourceExcerpt(source.title, embedding.chunkText, score)
        }
    }
    if (bestByChunk.isEmpty()) return retrieve(sources, query, limit)
    return bestByChunk.values.sortedByDescending { it.score }.take(limit)
}

private const val VECTOR_WEIGHT = 0.7

// A chunk with no keyword overlap needs a clearly meaningful cosine
// to count as a hit; near-zero similarity is noise, not relevance.
private const val MIN_COSINE_NO_KEYWORD = 0.2
}
