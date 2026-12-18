package com.plenara.app.agent

import com.plenara.app.data.SourceEmbeddingEntity
import com.plenara.app.data.SourceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

class SourceRetrievalTest {

    private fun source(id: Long, title: String, content: String) = SourceEntity(
        id = id,
        title = title,
        content = content,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun embedding(sourceId: Long, chunkText: String, vectorJson: String) =
        SourceEmbeddingEntity(
            sourceId = sourceId,
            chunkIndex = 0,
            chunkText = chunkText,
            vectorJson = vectorJson,
            model = "test-model",
            createdAt = 0L,
        )

    // ---- chunk ----

    @Test
    fun chunkEmptyAndBlankContent() {
        assertTrue(SourceRetrieval.chunk("").isEmpty())
        assertTrue(SourceRetrieval.chunk("   \n\n  \n ").isEmpty())
    }

    @Test
    fun chunkMergesShortParagraphsAndNormalizesCrlf() {
        assertEquals(
            listOf("第一段\n\n第二段"),
            SourceRetrieval.chunk("第一段\r\n\r\n第二段"),
        )
        // blank lines containing spaces still split paragraphs, then merge
        assertEquals(
            listOf("a\n\nb"),
            SourceRetrieval.chunk("  a  \n  \n  b  "),
        )
    }

    @Test
    fun chunkSplitsWhenExceedingTargetSize() {
        val first = "a".repeat(400)
        val second = "b".repeat(400)
        // 400 + 400 > 600 target, so the second paragraph starts a new chunk
        assertEquals(
            listOf(first, second),
            SourceRetrieval.chunk("$first\n\n$second"),
        )
        // two short paragraphs stay together
        val short = SourceRetrieval.chunk("${"a".repeat(100)}\n\n${"b".repeat(100)}")
        assertEquals(1, short.size)
        assertEquals(202, short[0].length)
    }

    @Test
    fun chunkHardSplitsVeryLongParagraph() {
        // no sentence punctuation: cut at the 1000-char limit (inclusive)
        val chunks = SourceRetrieval.chunk("a".repeat(1500))
        assertEquals(listOf(1001, 499), chunks.map { it.length })
        assertEquals("a".repeat(1500), chunks.joinToString(""))
    }

    @Test
    fun chunkHardSplitPrefersSentenceBoundary() {
        val content = "x".repeat(600) + "。" + "y".repeat(600)
        val chunks = SourceRetrieval.chunk(content)
        assertEquals(2, chunks.size)
        assertEquals(601, chunks[0].length)
        assertTrue(chunks[0].endsWith("。"))
        assertEquals("y".repeat(600), chunks[1])
    }

    // ---- terms ----

    @Test
    fun termsLatinAndCjk() {
        assertEquals(
            setOf("hello", "world42"),
            SourceRetrieval.terms("Hello, HELLO world42 a b"),
        )
        assertEquals(
            setOf("a-b_c", "xy"),
            SourceRetrieval.terms("a-b_c xy"),
        )
        assertTrue(SourceRetrieval.terms("").isEmpty())
        assertTrue(SourceRetrieval.terms("!@# $%").isEmpty())

        // CJK bigrams / short-query singles
        assertEquals(
            setOf("二次", "次函", "函数"),
            SourceRetrieval.terms("二次函数"),
        )
        // two-char query also yields the single chars
        assertEquals(
            setOf("函数", "函", "数"),
            SourceRetrieval.terms("函数"),
        )
        assertEquals(setOf("函"), SourceRetrieval.terms("函"))
        // mixed Latin + CJK
        assertEquals(
            setOf("kotlin", "协程", "协", "程"),
            SourceRetrieval.terms("Kotlin 协程"),
        )
    }

    // ---- retrieve ----

    @Test
    fun retrieveFromNoSourcesReturnsEmpty() {
        assertTrue(SourceRetrieval.retrieve(emptyList(), "函数").isEmpty())
    }

    @Test
    fun retrieveFindsMatchingChunk() {
        val sources = listOf(
            source(1, "数学笔记", "二次函数的图像是抛物线，顶点决定最值。"),
            source(2, "英语笔记", "The present perfect tense uses have or has."),
        )
        val results = SourceRetrieval.retrieve(sources, "二次函数")
        assertEquals(1, results.size)
        assertEquals("数学笔记", results[0].sourceTitle)
        assertTrue(results[0].text.contains("抛物线"))
        assertTrue(results[0].score > 0.0)
    }

    @Test
    fun retrieveRanksTitleMatchFirst() {
        val sources = listOf(
            source(1, "other notes", "alpha beta gamma delta"),
            source(2, "alpha beta", "alpha beta"),
        )
        val results = SourceRetrieval.retrieve(sources, "alpha beta")
        assertEquals(2, results.size)
        assertEquals("alpha beta", results[0].sourceTitle)
        assertTrue(results[0].score > results[1].score)
        // title bonus is 2.0 per matching title term
        assertTrue(results[0].score > 4.0)
    }

    @Test
    fun retrieveRespectsLimit() {
        val sources = (1L..3L).map { source(it, "doc$it", "alpha content $it") }
        assertEquals(2, SourceRetrieval.retrieve(sources, "alpha", limit = 2).size)
        assertEquals(3, SourceRetrieval.retrieve(sources, "alpha", limit = 10).size)
    }

    @Test
    fun retrieveFallsBackToOpeningChunkWhenNothingMatches() {
        val sources = listOf(
            source(1, "甲", "第一段内容\n\n第二段内容"),
            source(2, "乙", ""),
        )
        val results = SourceRetrieval.retrieve(sources, "zzzz")
        // empty-content source contributes nothing
        assertEquals(1, results.size)
        assertEquals("甲", results[0].sourceTitle)
        assertEquals("第一段内容\n\n第二段内容", results[0].text)
        assertEquals(0.0, results[0].score, 1e-9)
    }

    // ---- contextSection ----

    @Test
    fun contextSectionFormatsExcerpts() {
        assertEquals("", SourceRetrieval.contextSection(emptyList()))
        val section = SourceRetrieval.contextSection(
            listOf(
                SourceExcerpt("数学笔记", "抛物线开口向上。", 1.5),
                SourceExcerpt("物理笔记", "自由落体加速度。", 1.0),
            ),
        )
        assertTrue(section.startsWith("## 学习者提供的资料"))
        assertTrue(section.contains("[数学笔记]"))
        assertTrue(section.contains("抛物线开口向上。"))
        assertTrue(section.contains("自由落体加速度。"))
    }

    // ---- retrieveHybrid fallback paths (no vector math involved) ----

    @Test
    fun retrieveHybridFallsBackToKeywordWithoutVectors() {
        val sources = listOf(source(1, "数学笔记", "二次函数的图像是抛物线。"))
        val expected = SourceRetrieval.retrieve(sources, "二次函数")

        assertEquals(
            expected,
            SourceRetrieval.retrieveHybrid(sources, "二次函数", emptyList(), null),
        )
        assertEquals(
            expected,
            SourceRetrieval.retrieveHybrid(
                sources,
                "二次函数",
                listOf(embedding(1, "二次函数的图像是抛物线。", "[1.0,0.0]")),
                FloatArray(0),
            ),
        )
        assertEquals(
            expected,
            SourceRetrieval.retrieveHybrid(
                sources,
                "二次函数",
                emptyList(),
                floatArrayOf(1f, 0f),
            ),
        )
    }

    @Test
    fun retrieveHybridGuardsAndIgnoresUnknownOrBlankEmbeddings() {
        val sources = listOf(source(1, "数学笔记", "二次函数的图像是抛物线。"))
        val queryVector = floatArrayOf(1f, 0f)

        assertTrue(
            SourceRetrieval.retrieveHybrid(emptyList(), "二次函数", emptyList(), queryVector)
                .isEmpty(),
        )
        assertTrue(
            SourceRetrieval.retrieveHybrid(sources, "二次函数", emptyList(), queryVector, limit = 0)
                .isEmpty(),
        )
        assertTrue(
            SourceRetrieval.retrieveHybrid(sources, "二次函数", emptyList(), queryVector, limit = -1)
                .isEmpty(),
        )

        // embeddings for unknown sources / blank chunks are skipped, then
        // hybrid degrades to plain keyword retrieval
        val expected = SourceRetrieval.retrieve(sources, "二次函数")
        assertEquals(
            expected,
            SourceRetrieval.retrieveHybrid(
                sources,
                "二次函数",
                listOf(
                    embedding(999, "二次函数的图像是抛物线。", "[1.0,0.0]"),
                    embedding(1, "   ", "[1.0,0.0]"),
                ),
                queryVector,
            ),
        )
    }

    /**
     * Vector ranking goes through VectorMath.fromJson, which parses with
     * org.json — an Android stub in JVM unit tests (parse fails, vector is
     * empty, cosine is 0). Ignored until a real org.json test dependency
     * is added.
     */
    @Ignore("VectorMath.fromJson uses org.json, an Android stub in JVM unit tests")
    @Test
    fun retrieveHybridRanksByCosineSimilarity() {
        val sources = listOf(source(1, "资料", "占位内容"))
        val results = SourceRetrieval.retrieveHybrid(
            sources = sources,
            query = "zzzz", // no keyword hits: ranking is purely vector
            embeddings = listOf(
                embedding(1, "chunk aligned", "[1.0,0.0]"),
                embedding(1, "chunk orthogonal", "[0.0,1.0]"),
            ),
            queryVector = floatArrayOf(1f, 0f),
        )
        assertEquals(1, results.size)
        assertEquals("chunk aligned", results[0].text)
        assertEquals(0.7, results[0].score, 1e-9)
    }
}
