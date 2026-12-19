package com.plenara.app.agent

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DeckExport 纯 JVM 测试：PPTX zip 结构与 XML 合法性、备注页、转义、
 * 离线 HTML（无外部引用）与 HTML 转义。DeckExport 无 Android 依赖，
 * 不需要 Robolectric。
 */
class DeckExportTest {

    private fun deck(
        title: String = "光合作用",
        slides: List<SlideData> = listOf(
            SlideData(
                title = "什么是光合作用",
                body = "植物利用**光能**合成有机物。\n\n- 原料：水与二氧化碳\n- 产物：葡萄糖与氧气",
                note = "先提问：植物的重量从哪来？",
            ),
            SlideData(
                title = "反应式",
                body = "```\n6CO2 + 6H2O -> C6H12O6 + 6O2\n```\n\n| 阶段 | 场所 |\n| --- | --- |\n| 光反应 | 类囊体 |",
                note = "",
            ),
        ),
    ) = DeckData(title = title, slides = slides)

    /** Unzips the pptx into entry name -> UTF-8 text. */
    private fun unzip(bytes: ByteArray): Map<String, String> {
        val entries = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return entries
    }

    private fun assertWellFormedXml(name: String, xml: String) {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // Throws on malformed XML; the test fails with the part name.
        try {
            factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        } catch (e: Exception) {
            throw AssertionError("malformed XML in $name: ${e.message}", e)
        }
    }

    // ---- PPTX structure ----

    @Test
    fun pptx_zipStructure_coverContentNotesAndCoreParts() {
        val parts = unzip(DeckExport.toPptx(deck()))
        // Core OOXML parts every reader needs.
        for (required in listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "ppt/presentation.xml",
            "ppt/_rels/presentation.xml.rels",
            "ppt/theme/theme1.xml",
            "ppt/slideMasters/slideMaster1.xml",
            "ppt/slideMasters/_rels/slideMaster1.xml.rels",
            "ppt/slideLayouts/slideLayout1.xml",
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
            "ppt/notesMasters/notesMaster1.xml",
            "docProps/core.xml",
            "docProps/app.xml",
        )) {
            assertTrue("missing part $required", required in parts)
        }
        // Cover + 2 content slides.
        assertTrue("ppt/slides/slide1.xml" in parts)
        assertTrue("ppt/slides/slide2.xml" in parts)
        assertTrue("ppt/slides/slide3.xml" in parts)
        assertFalse("ppt/slides/slide4.xml" in parts)
        // Only the first content slide has a note.
        assertTrue("ppt/notesSlides/notesSlide1.xml" in parts)
        assertFalse("ppt/notesSlides/notesSlide2.xml" in parts)
        // Content types declare every slide / notes part.
        val contentTypes = parts.getValue("[Content_Types].xml")
        assertTrue(contentTypes.contains("/ppt/slides/slide3.xml"))
        assertTrue(contentTypes.contains("/ppt/notesSlides/notesSlide1.xml"))
        assertTrue(contentTypes.contains("presentationml.slide+xml"))
        assertTrue(contentTypes.contains("presentationml.notesSlide+xml"))
        // Presentation lists cover + 2 slides at 16:9.
        val presentation = parts.getValue("ppt/presentation.xml")
        assertEquals(3, Regex("<p:sldId ").findAll(presentation).count())
        assertTrue(presentation.contains("cx=\"12192000\""))
        // Slide 2 rel points at its notes slide; slide 3 has none.
        assertTrue(
            parts.getValue("ppt/slides/_rels/slide2.xml.rels")
                .contains("notesSlide1.xml"),
        )
        assertFalse(
            parts.getValue("ppt/slides/_rels/slide3.xml.rels")
                .contains("notesSlide"),
        )
    }

    @Test
    fun pptx_allPartsAreWellFormedXml() {
        val parts = unzip(DeckExport.toPptx(deck()))
        assertTrue(parts.isNotEmpty())
        for ((name, xml) in parts) {
            assertWellFormedXml(name, xml)
        }
    }

    @Test
    fun pptx_slideTextAndNotesLandInParts() {
        val parts = unzip(DeckExport.toPptx(deck()))
        val cover = parts.getValue("ppt/slides/slide1.xml")
        assertTrue(cover.contains("光合作用"))
        assertTrue(cover.contains("共 2 页"))
        val first = parts.getValue("ppt/slides/slide2.xml")
        assertTrue(first.contains("什么是光合作用"))
        // Markdown bold is unwrapped, list items become bullet paragraphs.
        assertTrue(first.contains("植物利用光能合成有机物。"))
        assertFalse(first.contains("**"))
        assertTrue(first.contains("原料：水与二氧化碳"))
        assertTrue(first.contains("<a:buChar"))
        assertTrue(first.contains("1 / 2"))
        val second = parts.getValue("ppt/slides/slide3.xml")
        assertTrue(second.contains("6CO2 + 6H2O"))
        assertTrue(second.contains("光反应 · 类囊体"))
        val notes = parts.getValue("ppt/notesSlides/notesSlide1.xml")
        assertTrue(notes.contains("先提问：植物的重量从哪来？"))
        assertTrue(notes.contains("type=\"body\""))
        assertTrue(parts.getValue("docProps/core.xml").contains("光合作用"))
    }

    @Test
    fun pptx_emptyDeckStillValidSingleCover() {
        val parts = unzip(DeckExport.toPptx(DeckData("", emptyList())))
        assertTrue("ppt/slides/slide1.xml" in parts)
        assertFalse("ppt/slides/slide2.xml" in parts)
        assertTrue(parts.getValue("ppt/slides/slide1.xml").contains("未命名讲义"))
        assertTrue(parts.getValue("ppt/slides/slide1.xml").contains("暂无页面"))
        for ((name, xml) in parts) assertWellFormedXml(name, xml)
    }

    @Test
    fun pptx_escapesXmlAndDropsControlChars() {
        val evil = deck(
            title = "a<b>&\"c\"'d",
            slides = listOf(
                SlideData(
                    title = "</a:t><script>alert(1)</script>",
                    body = "x < y & \"引号\"\u0001控制符",
                    note = "备注 & <标签>",
                ),
            ),
        )
        val parts = unzip(DeckExport.toPptx(evil))
        for ((name, xml) in parts) assertWellFormedXml(name, xml)
        val slide = parts.getValue("ppt/slides/slide2.xml")
        assertFalse(slide.contains("<script>"))
        assertTrue(slide.contains("&lt;script&gt;"))
        assertTrue(slide.contains("x &lt; y &amp; &quot;引号&quot;控制符"))
        assertTrue(
            parts.getValue("ppt/notesSlides/notesSlide1.xml")
                .contains("备注 &amp; &lt;标签&gt;"),
        )
        assertEquals(
            "a&lt;b&gt;&amp;&quot;c&quot;&apos;d",
            DeckExport.escapeXml("a<b>&\"c\"'d"),
        )
    }

    @Test
    fun pptx_deterministicAndCapped() {
        val many = DeckData(
            title = "大讲义",
            slides = (1..400).map { SlideData("第 $it 页", "正文 $it", "") },
        )
        val first = DeckExport.toPptx(many)
        val second = DeckExport.toPptx(many)
        assertTrue(first.contentEquals(second))
        val parts = unzip(first)
        // Cover + MAX_SLIDES content slides, no more.
        assertTrue("ppt/slides/slide${DeckExport.MAX_SLIDES + 1}.xml" in parts)
        assertFalse("ppt/slides/slide${DeckExport.MAX_SLIDES + 2}.xml" in parts)
    }

    @Test
    fun slideParagraphs_markdownFlattening() {
        val paragraphs = DeckExport.slideParagraphs(
            "# 标题\n\n- 一级\n  - 二级\n1. 第一步\n> 引用\n" +
                "普通 **粗** 与 `码` 与 [链接](https://example.com) 和 ![图](x.png)",
        )
        assertEquals(
            listOf("标题", "一级", "二级", "1. 第一步", "引用",
                "普通 粗 与 码 与 链接 和 图"),
            paragraphs.map { it.text },
        )
        assertTrue(paragraphs[0].bold)
        assertTrue(paragraphs[1].bullet && paragraphs[1].level == 0)
        assertTrue(paragraphs[2].bullet && paragraphs[2].level == 1)
        assertFalse(paragraphs[3].bullet)
        assertEquals(1, paragraphs[4].level)
    }

    // ---- HTML ----

    @Test
    fun html_offlineSingleFileWithPagingAndNotes() {
        val html = DeckExport.toHtml(deck())
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("<title>光合作用</title>"))
        // Cover + 2 slides.
        assertEquals(3, Regex("<section class=\"slide").findAll(html).count())
        assertTrue(html.contains("共 2 页"))
        assertTrue(html.contains("<strong>光能</strong>"))
        assertTrue(html.contains("<li>原料：水与二氧化碳</li>"))
        assertTrue(html.contains("<table>"))
        assertTrue(html.contains("讲者备注"))
        assertTrue(html.contains("先提问：植物的重量从哪来？"))
        assertTrue(html.contains("id=\"counter\""))
        assertTrue(html.contains("ArrowRight"))
        // Offline: nothing external is loaded.
        assertFalse(html.contains("<link"))
        assertFalse(html.contains("src="))
        assertFalse(html.contains("@import"))
        assertFalse(html.contains("url("))
        assertFalse(html.contains("http://"))
        assertFalse(html.contains("https://"))
    }

    @Test
    fun html_escapesUserMarkupEverywhere() {
        val evil = deck(
            title = "<script>alert(1)</script>",
            slides = listOf(
                SlideData(
                    title = "\"><img src=x onerror=alert(1)>",
                    body = "正文 <b>不是粗体</b> & \"引号\" '单引号'\n\n" +
                        "[点我](javascript:alert(1)) 与 " +
                        "[官网](https://example.com/?a=1&b=2)",
                    note = "<iframe src=evil></iframe>",
                ),
            ),
        )
        val html = DeckExport.toHtml(evil)
        assertFalse(html.contains("<script>alert"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(html.contains("<img src=x"))
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"))
        assertTrue(html.contains("&lt;b&gt;不是粗体&lt;/b&gt;"))
        assertTrue(html.contains("&amp; &quot;引号&quot; &#39;单引号&#39;"))
        assertFalse(html.contains("<iframe"))
        // javascript: links never become anchors; https links do, with
        // the ampersand escaped inside the attribute.
        assertFalse(html.contains("href=\"javascript:"))
        assertTrue(
            html.contains("href=\"https://example.com/?a=1&amp;b=2\""),
        )
        assertEquals(
            "&lt;a href=&quot;x&quot;&gt;&amp;&#39;",
            DeckExport.escapeHtml("<a href=\"x\">&'"),
        )
    }

    @Test
    fun html_notesCanBeExcludedAndEmptyDeckWorks() {
        val withoutNotes = DeckExport.toHtml(deck(), includeNotes = false)
        assertFalse(withoutNotes.contains("先提问"))
        assertFalse(withoutNotes.contains("id=\"notes\""))
        val empty = DeckExport.toHtml(DeckData("", emptyList()))
        assertTrue(empty.contains("未命名讲义"))
        assertTrue(empty.contains("暂无页面"))
        assertEquals(1, Regex("<section class=\"slide").findAll(empty).count())
        assertTrue(empty.contains("1 / 1"))
    }

    @Test
    fun fileName_sanitized() {
        assertEquals(
            "光合作用.pptx",
            DeckExport.fileName(deck(), "pptx"),
        )
        assertEquals(
            "a-b-c.html",
            DeckExport.fileName(DeckData("a/b:c", emptyList()), ".html"),
        )
        assertEquals(
            "讲义.pptx",
            DeckExport.fileName(DeckData("///", emptyList()), "pptx"),
        )
    }
}
