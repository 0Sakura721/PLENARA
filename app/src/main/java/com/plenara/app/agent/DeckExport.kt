package com.plenara.app.agent

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One plain-text paragraph of a slide body, for PPTX text frames. */
data class DeckParagraph(
    val text: String,
    /** Indent level 0..4 (headings and nested list items go deeper). */
    val level: Int = 0,
    val bullet: Boolean = false,
    val bold: Boolean = false,
)

/**
 * Deck （讲义） export, pure logic with no Android dependency so it is
 * unit-testable on the JVM:
 *
 * - [toPptx]: a minimal but complete OOXML presentation (cover slide +
 *   one slide per deck page, speaker notes as notes slides), generated
 *   as a zip of hand-written XML parts. No third-party library.
 * - [toHtml]: one self-contained offline HTML file (inline CSS/JS only,
 *   no external requests): arrow-key / button paging, notes toggle,
 *   print stylesheet that lays every slide out.
 *
 * All user text is escaped for its target format; control characters
 * that are illegal in XML are dropped. Output is deterministic (fixed
 * zip timestamps) so identical decks export byte-identical files.
 */
object DeckExport {

    const val PPTX_MIME =
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    const val HTML_MIME = "text/html"
    const val MP4_MIME = "video/mp4"

    /** Hard caps so a pathological deck cannot produce an unbounded file. */
    const val MAX_SLIDES = 300
    const val MAX_PARAGRAPHS_PER_SLIDE = 120
    const val MAX_PARAGRAPH_CHARS = 2_000

    private const val FALLBACK_TITLE = "未命名讲义"
    private const val FALLBACK_SLIDE_TITLE = "未命名页面"

    /** Suggested file name for [extension] ("pptx" / "html"), sanitized. */
    fun fileName(deck: DeckData, extension: String): String {
        val base = deck.title.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
            .trim('-', '.')
            .take(80)
            .trim('-', '.')
            .ifBlank { "讲义" }
        val ext = extension.trim().trimStart('.').lowercase()
            .filter { it.isLetterOrDigit() }
            .ifBlank { "pptx" }
        return "$base.$ext"
    }

    /** Escapes text for HTML content and double-quoted attributes. */
    fun escapeHtml(text: String): String = buildString(text.length + 16) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /**
     * Escapes text for XML content/attributes and drops characters that
     * are illegal in XML 1.0 (most C0 controls, lone surrogates are kept
     * only as valid pairs by the UTF-8 encoder).
     */
    fun escapeXml(text: String): String = buildString(text.length + 16) {
        for (c in text) {
            when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c == '\'' -> append("&apos;")
                c == '\t' || c == '\n' || c == '\r' -> append(' ')
                c.code < 0x20 || c.code == 0xFFFE || c.code == 0xFFFF -> Unit
                else -> append(c)
            }
        }
    }

    /**
     * Flattens slide Markdown to plain paragraphs for PPTX: headings
     * become bold paragraphs, list items keep their nesting as levels,
     * code fences / quotes / tables stay readable, inline markup
     * (bold, code, links, images) is unwrapped to its text.
     */
    fun slideParagraphs(body: String): List<DeckParagraph> {
        val out = mutableListOf<DeckParagraph>()
        val lines = body.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var inFence = false
        for (raw in lines) {
            if (out.size >= MAX_PARAGRAPHS_PER_SLIDE) break
            val trimmed = raw.trim()
            when {
                trimmed.startsWith("```") -> inFence = !inFence
                inFence -> if (trimmed.isNotEmpty()) {
                    out += paragraph(trimmed, level = 1)
                }
                trimmed.isEmpty() -> Unit
                trimmed.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) -> Unit
                trimmed.matches(Regex("#{1,6}\\s+.*")) -> {
                    val hashes = trimmed.takeWhile { it == '#' }.length
                    out += paragraph(
                        inlinePlain(trimmed.drop(hashes).trim()),
                        level = (hashes - 1).coerceIn(0, 4),
                        bold = true,
                    )
                }
                trimmed.startsWith(">") -> out += paragraph(
                    inlinePlain(trimmed.removePrefix(">").trim()),
                    level = 1,
                )
                trimmed.matches(Regex("\\s*[-*+]\\s+.*")) -> {
                    val indent = raw.takeWhile { it == ' ' || it == '\t' }
                        .fold(0) { acc, c -> acc + if (c == '\t') 2 else 1 }
                    val item = trimmed.replace(Regex("^[-*+]\\s+"), "")
                        .replace(Regex("^\\[[ xX]]\\s+"), "")
                    out += paragraph(
                        inlinePlain(item),
                        level = (indent / 2).coerceIn(0, 4),
                        bullet = true,
                    )
                }
                trimmed.matches(Regex("\\d{1,3}[.)]\\s+.*")) -> {
                    val indent = raw.takeWhile { it == ' ' || it == '\t' }
                        .fold(0) { acc, c -> acc + if (c == '\t') 2 else 1 }
                    // Keep the number as text: PPTX auto-numbering would
                    // renumber across interrupted lists.
                    out += paragraph(
                        inlinePlain(trimmed),
                        level = (indent / 2).coerceIn(0, 4),
                    )
                }
                trimmed.contains('|') && trimmed.all { it in "|-: " } -> Unit
                trimmed.contains('|') -> out += paragraph(
                    inlinePlain(
                        trimmed.removePrefix("|").removeSuffix("|")
                            .split('|').joinToString(" · ") { it.trim() },
                    ),
                    level = 0,
                )
                else -> out += paragraph(inlinePlain(trimmed), level = 0)
            }
        }
        return out.filter { it.text.isNotBlank() }
    }

    private fun paragraph(
        text: String,
        level: Int,
        bullet: Boolean = false,
        bold: Boolean = false,
    ): DeckParagraph {
        val capped = if (text.length > MAX_PARAGRAPH_CHARS) {
            text.take(MAX_PARAGRAPH_CHARS) + "…"
        } else {
            text
        }
        return DeckParagraph(capped, level, bullet, bold)
    }

    /** Unwraps inline Markdown to plain text (formulas keep their source). */
    private fun inlinePlain(text: String): String {
        var plain = text
        plain = Regex("!\\[([^]]*)]\\([^)]*\\)").replace(plain) {
            it.groupValues[1].ifBlank { "图片" }
        }
        plain = Regex("\\[([^]]+)]\\([^)]*\\)").replace(plain) { it.groupValues[1] }
        plain = Regex("`([^`]+)`").replace(plain) { it.groupValues[1] }
        plain = Regex("\\*\\*([^*]+)\\*\\*").replace(plain) { it.groupValues[1] }
        plain = Regex("__([^_]+)__").replace(plain) { it.groupValues[1] }
        plain = Regex("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)").replace(plain) {
            it.groupValues[1]
        }
        plain = Regex("~~([^~]+)~~").replace(plain) { it.groupValues[1] }
        return plain.trim()
    }

    // -------------------------------------------------------------------
    // PPTX (minimal OOXML)
    // -------------------------------------------------------------------

    /**
     * Builds the .pptx bytes: cover slide + content slides (capped at
     * [MAX_SLIDES]) + a notes slide for every page that has a speaker
     * note. An empty deck still yields a valid one-slide file.
     */
    fun toPptx(deck: DeckData): ByteArray {
        val title = deck.title.trim().ifBlank { FALLBACK_TITLE }
        val slides = deck.slides.take(MAX_SLIDES)
        // Slide 1 is the cover; content slides follow.
        val slideCount = slides.size + 1
        val cleanNotes = slides.map { Classroom.cleanSlideText(it.note) }
        val notesIndexes = slides.indices.filter { cleanNotes[it].isNotBlank() }

        val parts = LinkedHashMap<String, String>()
        parts["[Content_Types].xml"] = contentTypesXml(slideCount, notesIndexes)
        parts["_rels/.rels"] = rootRelsXml()
        parts["docProps/core.xml"] = corePropsXml(title)
        parts["docProps/app.xml"] = appPropsXml(slideCount)
        parts["ppt/presentation.xml"] = presentationXml(slideCount)
        parts["ppt/_rels/presentation.xml.rels"] = presentationRelsXml(slideCount)
        parts["ppt/theme/theme1.xml"] = themeXml()
        parts["ppt/slideMasters/slideMaster1.xml"] = slideMasterXml()
        parts["ppt/slideMasters/_rels/slideMaster1.xml.rels"] = slideMasterRelsXml()
        parts["ppt/slideLayouts/slideLayout1.xml"] = slideLayoutXml()
        parts["ppt/slideLayouts/_rels/slideLayout1.xml.rels"] = slideLayoutRelsXml()
        parts["ppt/notesMasters/notesMaster1.xml"] = notesMasterXml()
        parts["ppt/notesMasters/_rels/notesMaster1.xml.rels"] = notesMasterRelsXml()

        parts["ppt/slides/slide1.xml"] = coverSlideXml(title, slides.size)
        parts["ppt/slides/_rels/slide1.xml.rels"] = slideRelsXml(notesIndex = null)
        slides.forEachIndexed { index, slide ->
            val slideNo = index + 2
            parts["ppt/slides/slide$slideNo.xml"] =
                contentSlideXml(slide, index, slides.size, title)
            parts["ppt/slides/_rels/slide$slideNo.xml.rels"] =
                slideRelsXml(notesIndex = index.takeIf { cleanNotes[index].isNotBlank() })
        }
        notesIndexes.forEach { index ->
            val notesNo = index + 1
            parts["ppt/notesSlides/notesSlide$notesNo.xml"] =
                notesSlideXml(cleanNotes[index])
            parts["ppt/notesSlides/_rels/notesSlide$notesNo.xml.rels"] =
                notesSlideRelsXml(slideNo = index + 2)
        }

        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for ((name, xml) in parts) {
                val entry = ZipEntry(name)
                // Fixed DOS-epoch timestamp: deterministic output.
                entry.time = 315_532_800_000L
                zip.putNextEntry(entry)
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    private const val XML_DECL =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val NS_P =
        "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val NS_A =
        "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val NS_R =
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val REL_BASE =
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PKG_REL_NS =
        "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val CT_NS =
        "http://schemas.openxmlformats.org/package/2006/content-types"

    // 16:9 slide size in EMU (13.333 x 7.5 inch).
    private const val SLIDE_CX = 12_192_000
    private const val SLIDE_CY = 6_858_000

    private const val COLOR_INK = "1A1C1E"
    private const val COLOR_MUTED = "5F6368"
    private const val COLOR_ACCENT = "0E7C86"
    private const val FONT = "Microsoft YaHei"

    private fun contentTypesXml(slideCount: Int, notesIndexes: List<Int>): String {
        val overrides = buildString {
            append(
                "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"" +
                    "application/vnd.openxmlformats-officedocument." +
                    "presentationml.presentation.main+xml\"/>",
            )
            append(
                "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" " +
                    "ContentType=\"application/vnd.openxmlformats-officedocument." +
                    "presentationml.slideMaster+xml\"/>",
            )
            append(
                "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" " +
                    "ContentType=\"application/vnd.openxmlformats-officedocument." +
                    "presentationml.slideLayout+xml\"/>",
            )
            append(
                "<Override PartName=\"/ppt/notesMasters/notesMaster1.xml\" " +
                    "ContentType=\"application/vnd.openxmlformats-officedocument." +
                    "presentationml.notesMaster+xml\"/>",
            )
            append(
                "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"" +
                    "application/vnd.openxmlformats-officedocument.theme+xml\"/>",
            )
            append(
                "<Override PartName=\"/docProps/core.xml\" ContentType=\"" +
                    "application/vnd.openxmlformats-package.core-properties+xml\"/>",
            )
            append(
                "<Override PartName=\"/docProps/app.xml\" ContentType=\"" +
                    "application/vnd.openxmlformats-officedocument." +
                    "extended-properties+xml\"/>",
            )
            for (n in 1..slideCount) {
                append(
                    "<Override PartName=\"/ppt/slides/slide$n.xml\" " +
                        "ContentType=\"application/vnd.openxmlformats-" +
                        "officedocument.presentationml.slide+xml\"/>",
                )
            }
            for (index in notesIndexes) {
                append(
                    "<Override PartName=\"/ppt/notesSlides/notesSlide${index + 1}.xml\" " +
                        "ContentType=\"application/vnd.openxmlformats-" +
                        "officedocument.presentationml.notesSlide+xml\"/>",
                )
            }
        }
        return XML_DECL +
            "<Types xmlns=\"$CT_NS\">" +
            "<Default Extension=\"rels\" ContentType=\"" +
            "application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            overrides + "</Types>"
    }

    private fun rootRelsXml(): String = XML_DECL +
        "<Relationships xmlns=\"$PKG_REL_NS\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL_BASE/officeDocument\" " +
        "Target=\"ppt/presentation.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"" +
        "http://schemas.openxmlformats.org/package/2006/relationships/" +
        "metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
        "<Relationship Id=\"rId3\" Type=\"$REL_BASE/extended-properties\" " +
        "Target=\"docProps/app.xml\"/>" +
        "</Relationships>"

    private fun corePropsXml(title: String): String = XML_DECL +
        "<cp:coreProperties " +
        "xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\">" +
        "<dc:title>${escapeXml(title)}</dc:title>" +
        "<dc:creator>COGNARA</dc:creator>" +
        "<cp:lastModifiedBy>COGNARA</cp:lastModifiedBy>" +
        "</cp:coreProperties>"

    private fun appPropsXml(slideCount: Int): String = XML_DECL +
        "<Properties " +
        "xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">" +
        "<Application>COGNARA</Application><Slides>$slideCount</Slides>" +
        "</Properties>"

    private fun presentationXml(slideCount: Int): String {
        val slideIds = buildString {
            for (n in 1..slideCount) {
                append("<p:sldId id=\"${255 + n}\" r:id=\"rId${9 + n}\"/>")
            }
        }
        return XML_DECL +
            "<p:presentation xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\">" +
            "<p:sldMasterIdLst>" +
            "<p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>" +
            "</p:sldMasterIdLst>" +
            "<p:notesMasterIdLst>" +
            "<p:notesMasterId r:id=\"rId2\"/>" +
            "</p:notesMasterIdLst>" +
            "<p:sldIdLst>$slideIds</p:sldIdLst>" +
            "<p:sldSz cx=\"$SLIDE_CX\" cy=\"$SLIDE_CY\" type=\"screen16x9\"/>" +
            "<p:notesSz cx=\"6858000\" cy=\"9144000\"/>" +
            "</p:presentation>"
    }

    private fun presentationRelsXml(slideCount: Int): String {
        val slideRels = buildString {
            for (n in 1..slideCount) {
                append(
                    "<Relationship Id=\"rId${9 + n}\" Type=\"$REL_BASE/slide\" " +
                        "Target=\"slides/slide$n.xml\"/>",
                )
            }
        }
        return XML_DECL +
            "<Relationships xmlns=\"$PKG_REL_NS\">" +
            "<Relationship Id=\"rId1\" Type=\"$REL_BASE/slideMaster\" " +
            "Target=\"slideMasters/slideMaster1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"$REL_BASE/notesMaster\" " +
            "Target=\"notesMasters/notesMaster1.xml\"/>" +
            "<Relationship Id=\"rId3\" Type=\"$REL_BASE/theme\" " +
            "Target=\"theme/theme1.xml\"/>" +
            slideRels + "</Relationships>"
    }

    private fun themeXml(): String = XML_DECL +
        "<a:theme xmlns:a=\"$NS_A\" name=\"COGNARA\">" +
        "<a:themeElements>" +
        "<a:clrScheme name=\"COGNARA\">" +
        "<a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1>" +
        "<a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>" +
        "<a:dk2><a:srgbClr val=\"1F3864\"/></a:dk2>" +
        "<a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2>" +
        "<a:accent1><a:srgbClr val=\"$COLOR_ACCENT\"/></a:accent1>" +
        "<a:accent2><a:srgbClr val=\"ED7D31\"/></a:accent2>" +
        "<a:accent3><a:srgbClr val=\"A5A5A5\"/></a:accent3>" +
        "<a:accent4><a:srgbClr val=\"FFC000\"/></a:accent4>" +
        "<a:accent5><a:srgbClr val=\"5B9BD5\"/></a:accent5>" +
        "<a:accent6><a:srgbClr val=\"70AD47\"/></a:accent6>" +
        "<a:hlink><a:srgbClr val=\"0563C1\"/></a:hlink>" +
        "<a:folHlink><a:srgbClr val=\"954F72\"/></a:folHlink>" +
        "</a:clrScheme>" +
        "<a:fontScheme name=\"COGNARA\">" +
        "<a:majorFont><a:latin typeface=\"$FONT\"/>" +
        "<a:ea typeface=\"$FONT\"/><a:cs typeface=\"\"/></a:majorFont>" +
        "<a:minorFont><a:latin typeface=\"$FONT\"/>" +
        "<a:ea typeface=\"$FONT\"/><a:cs typeface=\"\"/></a:minorFont>" +
        "</a:fontScheme>" +
        "<a:fmtScheme name=\"COGNARA\">" +
        "<a:fillStyleLst>" +
        "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>" +
        "<a:gradFill rotWithShape=\"1\"><a:gsLst>" +
        "<a:gs pos=\"0\"><a:schemeClr val=\"phClr\">" +
        "<a:tint val=\"50000\"/></a:schemeClr></a:gs>" +
        "<a:gs pos=\"100000\"><a:schemeClr val=\"phClr\"/></a:gs>" +
        "</a:gsLst><a:lin ang=\"5400000\" scaled=\"0\"/></a:gradFill>" +
        "<a:solidFill><a:schemeClr val=\"phClr\">" +
        "<a:shade val=\"80000\"/></a:schemeClr></a:solidFill>" +
        "</a:fillStyleLst>" +
        "<a:lnStyleLst>" +
        lnStyle(6350) + lnStyle(12700) + lnStyle(19050) +
        "</a:lnStyleLst>" +
        "<a:effectStyleLst>" +
        "<a:effectStyle><a:effectLst/></a:effectStyle>" +
        "<a:effectStyle><a:effectLst/></a:effectStyle>" +
        "<a:effectStyle><a:effectLst/></a:effectStyle>" +
        "</a:effectStyleLst>" +
        "<a:bgFillStyleLst>" +
        "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>" +
        "<a:solidFill><a:schemeClr val=\"phClr\">" +
        "<a:tint val=\"95000\"/></a:schemeClr></a:solidFill>" +
        "<a:solidFill><a:schemeClr val=\"phClr\">" +
        "<a:tint val=\"90000\"/></a:schemeClr></a:solidFill>" +
        "</a:bgFillStyleLst>" +
        "</a:fmtScheme>" +
        "</a:themeElements></a:theme>"

    private fun lnStyle(width: Int): String =
        "<a:ln w=\"$width\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\">" +
            "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>" +
            "<a:prstDash val=\"solid\"/></a:ln>"

    private fun clrMapXml(): String =
        "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" " +
            "accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" " +
            "accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" " +
            "hlink=\"hlink\" folHlink=\"folHlink\"/>"

    private fun slideMasterXml(): String = XML_DECL +
        "<p:sldMaster xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\">" +
        "<p:cSld><p:spTree>" +
        "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/>" +
        "<p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>" +
        "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
        "</p:spTree></p:cSld>" +
        clrMapXml() +
        "<p:sldLayoutIdLst>" +
        "<p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/>" +
        "</p:sldLayoutIdLst>" +
        "<p:txStyles>" +
        "<p:titleStyle><a:lvl1pPr><a:defRPr sz=\"4000\" b=\"1\"/></a:lvl1pPr>" +
        "</p:titleStyle>" +
        "<p:bodyStyle><a:lvl1pPr><a:defRPr sz=\"2400\"/></a:lvl1pPr>" +
        "</p:bodyStyle>" +
        "<p:otherStyle><a:lvl1pPr><a:defRPr sz=\"1800\"/></a:lvl1pPr>" +
        "</p:otherStyle>" +
        "</p:txStyles></p:sldMaster>"

    private fun slideMasterRelsXml(): String = XML_DECL +
        "<Relationships xmlns=\"$PKG_REL_NS\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL_BASE/slideLayout\" " +
        "Target=\"../slideLayouts/slideLayout1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"$REL_BASE/theme\" " +
        "Target=\"../theme/theme1.xml\"/>" +
        "</Relationships>"

    private fun slideLayoutXml(): String = XML_DECL +
        "<p:sldLayout xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\" " +
        "type=\"blank\" preserve=\"1\">" +
        "<p:cSld name=\"Blank\"><p:spTree>" +
        "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/>" +
        "<p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>" +
        "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
        "</p:spTree></p:cSld>" +
        "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>" +
        "</p:sldLayout>"

    private fun slideLayoutRelsXml(): String = XML_DECL +
        "<Relationships xmlns=\"$PKG_REL_NS\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL_BASE/slideMaster\" " +
        "Target=\"../slideMasters/slideMaster1.xml\"/>" +
        "</Relationships>"

    private fun notesMasterXml(): String = XML_DECL +
        "<p:notesMaster xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\">" +
        "<p:cSld><p:spTree>" +
        "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/>" +
        "<p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>" +
        "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
        "</p:spTree></p:cSld>" +
        clrMapXml() +
        "</p:notesMaster>"

    private fun notesMasterRelsXml(): String = XML_DECL +
        "<Relationships xmlns=\"$PKG_REL_NS\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL_BASE/theme\" " +
        "Target=\"../theme/theme1.xml\"/>" +
        "</Relationships>"

    private fun slideRelsXml(notesIndex: Int?): String {
        val notesRel = if (notesIndex != null) {
            "<Relationship Id=\"rId2\" Type=\"$REL_BASE/notesSlide\" " +
                "Target=\"../notesSlides/notesSlide${notesIndex + 1}.xml\"/>"
        } else {
            ""
        }
        return XML_DECL +
            "<Relationships xmlns=\"$PKG_REL_NS\">" +
            "<Relationship Id=\"rId1\" Type=\"$REL_BASE/slideLayout\" " +
            "Target=\"../slideLayouts/slideLayout1.xml\"/>" +
            notesRel + "</Relationships>"
    }

    private fun notesSlideRelsXml(slideNo: Int): String = XML_DECL +
        "<Relationships xmlns=\"$PKG_REL_NS\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL_BASE/slide\" " +
        "Target=\"../slides/slide$slideNo.xml\"/>" +
        "</Relationships>"

    /** One text run paragraph. [sizePt] is in points (stored x100). */
    private fun textParagraphXml(
        text: String,
        sizePt: Int,
        bold: Boolean = false,
        color: String = COLOR_INK,
        level: Int = 0,
        bullet: Boolean = false,
        align: String? = null,
        spaceBeforePt: Int = 0,
    ): String {
        val alignAttr = if (align != null) " algn=\"$align\"" else ""
        val bulletXml = if (bullet) {
            "<a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/>"
        } else {
            "<a:buNone/>"
        }
        val spaceXml = if (spaceBeforePt > 0) {
            "<a:spcBef><a:spcPts val=\"${spaceBeforePt * 100}\"/></a:spcBef>"
        } else {
            ""
        }
        val boldAttr = if (bold) " b=\"1\"" else ""
        return "<a:p>" +
            "<a:pPr lvl=\"${level.coerceIn(0, 8)}\"$alignAttr>" +
            "<a:lnSpc><a:spcPct val=\"115000\"/></a:lnSpc>" +
            spaceXml + bulletXml + "</a:pPr>" +
            "<a:r><a:rPr lang=\"zh-CN\" sz=\"${sizePt * 100}\"$boldAttr>" +
            "<a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill>" +
            "<a:latin typeface=\"$FONT\"/><a:ea typeface=\"$FONT\"/>" +
            "</a:rPr><a:t>${escapeXml(text)}</a:t></a:r>" +
            "<a:endParaRPr lang=\"zh-CN\" sz=\"${sizePt * 100}\"/>" +
            "</a:p>"
    }

    private fun textBoxXml(
        id: Int,
        name: String,
        x: Int,
        y: Int,
        cx: Int,
        cy: Int,
        paragraphs: List<String>,
        anchorMiddle: Boolean = false,
    ): String {
        val anchor = if (anchorMiddle) " anchor=\"ctr\"" else ""
        val body = paragraphs.ifEmpty {
            listOf("<a:p><a:endParaRPr lang=\"zh-CN\"/></a:p>")
        }.joinToString("")
        return "<p:sp>" +
            "<p:nvSpPr><p:cNvPr id=\"$id\" name=\"${escapeXml(name)}\"/>" +
            "<p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/>" +
            "<a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>" +
            "<a:noFill/><a:ln><a:noFill/></a:ln></p:spPr>" +
            "<p:txBody><a:bodyPr wrap=\"square\"$anchor>" +
            "<a:normAutofit/></a:bodyPr><a:lstStyle/>" +
            body + "</p:txBody></p:sp>"
    }

    private fun accentBarXml(id: Int, x: Int, y: Int, cx: Int, cy: Int): String =
        "<p:sp>" +
            "<p:nvSpPr><p:cNvPr id=\"$id\" name=\"Accent\"/>" +
            "<p:cNvSpPr/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/>" +
            "<a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>" +
            "<a:solidFill><a:srgbClr val=\"$COLOR_ACCENT\"/></a:solidFill>" +
            "<a:ln><a:noFill/></a:ln></p:spPr></p:sp>"

    private fun slideShellXml(shapes: List<String>): String = XML_DECL +
        "<p:sld xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\">" +
        "<p:cSld>" +
        "<p:bg><p:bgPr><a:solidFill>" +
        "<a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:effectLst/>" +
        "</p:bgPr></p:bg>" +
        "<p:spTree>" +
        "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/>" +
        "<p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/>" +
        "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
        shapes.joinToString("") +
        "</p:spTree></p:cSld>" +
        "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>" +
        "</p:sld>"

    private fun coverSlideXml(title: String, slideCount: Int): String {
        val subtitle = if (slideCount > 0) {
            "共 $slideCount 页 · COGNARA 讲义"
        } else {
            "暂无页面 · COGNARA 讲义"
        }
        return slideShellXml(
            listOf(
                accentBarXml(2, 0, 0, 228_600, SLIDE_CY),
                textBoxXml(
                    id = 3,
                    name = "Title",
                    x = 1_143_000,
                    y = 2_286_000,
                    cx = 10_363_200,
                    cy = 1_828_800,
                    paragraphs = listOf(
                        textParagraphXml(title, sizePt = 40, bold = true),
                    ),
                ),
                textBoxXml(
                    id = 4,
                    name = "Subtitle",
                    x = 1_143_000,
                    y = 4_343_400,
                    cx = 10_363_200,
                    cy = 685_800,
                    paragraphs = listOf(
                        textParagraphXml(
                            subtitle,
                            sizePt = 18,
                            color = COLOR_MUTED,
                        ),
                    ),
                ),
            ),
        )
    }

    private fun contentSlideXml(
        slide: SlideData,
        index: Int,
        total: Int,
        deckTitle: String,
    ): String {
        val slideTitle = slide.title.trim().ifBlank { FALLBACK_SLIDE_TITLE }
        val paragraphs = slideParagraphs(slide.body)
        val totalChars = paragraphs.sumOf { it.text.length }
        // Shrink body type as the page fills so text stays on the slide;
        // normAutofit handles the rest in the renderer.
        val bodyPt = when {
            paragraphs.size > 18 || totalChars > 1_600 -> 14
            paragraphs.size > 12 || totalChars > 1_000 -> 16
            paragraphs.size > 8 || totalChars > 600 -> 18
            paragraphs.size > 5 || totalChars > 320 -> 20
            else -> 22
        }
        val bodyParagraphs = if (paragraphs.isEmpty()) {
            listOf(
                textParagraphXml(
                    "（本页暂无正文）",
                    sizePt = bodyPt,
                    color = COLOR_MUTED,
                ),
            )
        } else {
            paragraphs.map { paragraph ->
                textParagraphXml(
                    text = paragraph.text,
                    sizePt = if (paragraph.bold) bodyPt + 2 else bodyPt,
                    bold = paragraph.bold,
                    level = paragraph.level,
                    bullet = paragraph.bullet,
                    spaceBeforePt = if (paragraph.bold) 10 else 4,
                )
            }
        }
        return slideShellXml(
            listOf(
                accentBarXml(2, 685_800, 548_640, 91_440, 731_520),
                textBoxXml(
                    id = 3,
                    name = "Title",
                    x = 914_400,
                    y = 457_200,
                    cx = 10_972_800,
                    cy = 914_400,
                    paragraphs = listOf(
                        textParagraphXml(slideTitle, sizePt = 30, bold = true),
                    ),
                    anchorMiddle = true,
                ),
                textBoxXml(
                    id = 4,
                    name = "Body",
                    x = 914_400,
                    y = 1_554_480,
                    cx = 10_972_800,
                    cy = 4_572_000,
                    paragraphs = bodyParagraphs,
                ),
                textBoxXml(
                    id = 5,
                    name = "Footer",
                    x = 914_400,
                    y = 6_309_360,
                    cx = 8_686_800,
                    cy = 365_760,
                    paragraphs = listOf(
                        textParagraphXml(
                            deckTitle,
                            sizePt = 11,
                            color = COLOR_MUTED,
                        ),
                    ),
                ),
                textBoxXml(
                    id = 6,
                    name = "PageNumber",
                    x = 10_363_200,
                    y = 6_309_360,
                    cx = 914_400,
                    cy = 365_760,
                    paragraphs = listOf(
                        textParagraphXml(
                            "${index + 1} / $total",
                            sizePt = 11,
                            color = COLOR_MUTED,
                            align = "r",
                        ),
                    ),
                ),
            ),
        )
    }

    private fun notesSlideXml(note: String): String {
        val paragraphs = slideParagraphs(note).ifEmpty {
            listOf(DeckParagraph(note.trim().take(MAX_PARAGRAPH_CHARS)))
        }
        val body = paragraphs.joinToString("") { paragraph ->
            textParagraphXml(
                text = paragraph.text,
                sizePt = 14,
                bold = paragraph.bold,
                level = paragraph.level,
                bullet = paragraph.bullet,
                spaceBeforePt = 4,
            )
        }
        return XML_DECL +
            "<p:notes xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\">" +
            "<p:cSld><p:spTree>" +
            "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/>" +
            "<p:nvPr/></p:nvGrpSpPr>" +
            "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/>" +
            "<a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/>" +
            "<a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
            // Slide image placeholder (renderer fills in the thumbnail).
            "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Slide Image\"/>" +
            "<p:cNvSpPr><a:spLocks noGrp=\"1\" noRot=\"1\" noChangeAspect=\"1\"/>" +
            "</p:cNvSpPr><p:nvPr><p:ph type=\"sldImg\"/></p:nvPr></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"685800\" y=\"685800\"/>" +
            "<a:ext cx=\"5486400\" cy=\"3086100\"/></a:xfrm></p:spPr></p:sp>" +
            // Notes body placeholder.
            "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Notes\"/>" +
            "<p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr>" +
            "<p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"685800\" y=\"4114800\"/>" +
            "<a:ext cx=\"5486400\" cy=\"4114800\"/></a:xfrm></p:spPr>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/>" + body +
            "</p:txBody></p:sp>" +
            "</p:spTree></p:cSld>" +
            "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>" +
            "</p:notes>"
    }

    // -------------------------------------------------------------------
    // Offline single-file HTML
    // -------------------------------------------------------------------

    /**
     * One HTML file that works fully offline: inline CSS/JS, no external
     * fonts/images/scripts. Cover + one section per slide; buttons and
     * arrow keys page through, notes can be toggled, printing lays out
     * every slide. User links stay as anchors (never auto-loaded).
     */
    fun toHtml(deck: DeckData, includeNotes: Boolean = true): String {
        val title = deck.title.trim().ifBlank { FALLBACK_TITLE }
        val slides = deck.slides.take(MAX_SLIDES)
        val sectionCount = slides.size + 1
        return buildString {
            appendLine("<!DOCTYPE html>")
            appendLine("<html lang=\"zh-CN\">")
            appendLine("<head>")
            appendLine("<meta charset=\"utf-8\">")
            appendLine(
                "<meta name=\"viewport\" content=\"width=device-width, " +
                    "initial-scale=1\">",
            )
            appendLine("<title>${escapeHtml(title)}</title>")
            appendLine("<style>$HTML_CSS</style>")
            appendLine("</head>")
            appendLine("<body>")
            appendLine("<div id=\"progress\"></div>")
            appendLine("<main id=\"deck\">")
            appendLine("<section class=\"slide cover\">")
            appendLine("<h1>${escapeHtml(title)}</h1>")
            val metaText = if (slides.isEmpty()) {
                "暂无页面 · COGNARA 讲义"
            } else {
                "共 ${slides.size} 页 · COGNARA 讲义"
            }
            appendLine("<p class=\"meta\">$metaText</p>")
            appendLine("</section>")
            slides.forEachIndexed { index, slide ->
                appendLine("<section class=\"slide\">")
                appendLine(
                    "<h2>${index + 1}. " +
                        escapeHtml(
                            slide.title.trim().ifBlank { FALLBACK_SLIDE_TITLE },
                        ) +
                        "</h2>",
                )
                if (slide.body.isNotBlank()) {
                    appendLine(markdownToHtml(slide.body))
                }
                val cleanNote = Classroom.cleanSlideText(slide.note)
                if (includeNotes && cleanNote.isNotBlank()) {
                    appendLine("<aside class=\"note\">")
                    appendLine("<div class=\"note-title\">讲者备注</div>")
                    appendLine(markdownToHtml(cleanNote))
                    appendLine("</aside>")
                }
                appendLine("</section>")
            }
            appendLine("</main>")
            appendLine("<nav id=\"bar\">")
            appendLine("<button id=\"prev\" type=\"button\">上一页</button>")
            appendLine("<span id=\"counter\">1 / $sectionCount</span>")
            appendLine("<button id=\"next\" type=\"button\">下一页</button>")
            if (includeNotes && slides.any { it.note.isNotBlank() }) {
                appendLine(
                    "<button id=\"notes\" type=\"button\">讲者备注</button>",
                )
            }
            appendLine("<button id=\"print\" type=\"button\">打印</button>")
            appendLine("</nav>")
            appendLine("<script>$HTML_JS</script>")
            appendLine("</body>")
            appendLine("</html>")
        }
    }

    private const val HTML_CSS =
        ":root{color-scheme:light dark}" +
            "*{box-sizing:border-box}" +
            "body{margin:0;font-family:-apple-system,'Segoe UI','Microsoft YaHei'," +
            "'PingFang SC',sans-serif;background:#f4f6f7;color:#1a1c1e;" +
            "line-height:1.7;font-size:17px}" +
            "#progress{position:fixed;top:0;left:0;height:3px;width:0;" +
            "background:#0e7c86;z-index:10;transition:width .18s ease}" +
            "#deck{max-width:880px;margin:0 auto;padding:32px 20px 96px}" +
            ".slide{display:none;background:#fff;border-radius:16px;" +
            "padding:36px 40px;box-shadow:0 2px 14px rgba(0,0,0,.08);" +
            "min-height:60vh}" +
            ".slide.active{display:block}" +
            ".cover{text-align:left;padding-top:18vh}" +
            "h1{font-size:38px;line-height:1.3;margin:0 0 14px}" +
            "h2{font-size:27px;line-height:1.35;margin:0 0 18px;" +
            "border-left:5px solid #0e7c86;padding-left:14px}" +
            "h3{font-size:21px}h4,h5,h6{font-size:18px}" +
            ".meta{color:#5f6368}" +
            "p{margin:10px 0}ul,ol{margin:10px 0;padding-left:26px}" +
            "li{margin:5px 0}" +
            "blockquote{margin:12px 0;padding:6px 16px;color:#444;" +
            "border-left:3px solid #b9c4c6}" +
            "code{font-family:ui-monospace,Consolas,monospace;" +
            "background:#eef2f3;padding:1px 5px;border-radius:4px;" +
            "font-size:.92em}" +
            "pre{background:#eef2f3;padding:14px 16px;border-radius:10px;" +
            "white-space:pre-wrap;word-break:break-word;overflow:auto}" +
            "pre code{background:none;padding:0}" +
            "table{border-collapse:collapse;margin:14px 0;width:100%}" +
            "th,td{border:1px solid #c9d2d4;padding:7px 10px;" +
            "text-align:left;vertical-align:top}" +
            "th{background:#eef2f3}" +
            ".formula{font-family:Georgia,serif;font-style:italic;" +
            "background:#f3f7f7;padding:1px 5px;border-radius:4px}" +
            "div.formula{display:block;text-align:center;padding:12px;" +
            "margin:14px 0}" +
            ".note{display:none;margin-top:24px;padding:14px 18px;" +
            "background:#f5f5f0;border-left:3px solid #c9a227;" +
            "border-radius:0 10px 10px 0}" +
            "body.show-notes .note{display:block}" +
            ".note-title{font-weight:700;font-size:14px;color:#6b5a12;" +
            "margin-bottom:6px}" +
            "hr{border:none;border-top:1px solid #d5dcde;margin:22px 0}" +
            "a{color:#0b6e7a}" +
            "#bar{position:fixed;left:0;right:0;bottom:0;display:flex;gap:10px;" +
            "align-items:center;justify-content:center;padding:12px;" +
            "background:rgba(255,255,255,.92);backdrop-filter:blur(8px);" +
            "border-top:1px solid #dde3e4}" +
            "#bar button{font:inherit;font-size:15px;padding:8px 18px;" +
            "border-radius:999px;border:1px solid #0e7c86;background:#0e7c86;" +
            "color:#fff;cursor:pointer}" +
            "#bar button:disabled{opacity:.35;cursor:default}" +
            "#counter{color:#5f6368;font-size:15px;min-width:64px;" +
            "text-align:center}" +
            "@media (prefers-color-scheme:dark){" +
            "body{background:#12181a;color:#e6eaeb}" +
            ".slide{background:#1c2426;box-shadow:none}" +
            ".meta,#counter{color:#9fb0b3}blockquote{color:#c3ced0}" +
            "code,pre,th{background:#273335}" +
            "th,td{border-color:#3a474a}.formula{background:#22302f}" +
            ".note{background:#2a2a1e}.note-title{color:#d8bc55}" +
            "a{color:#5fc6d1}" +
            "#bar{background:rgba(18,24,26,.92);border-top-color:#2c383b}}" +
            "@media print{#bar,#progress{display:none}" +
            "body{background:#fff;color:#111}" +
            "#deck{max-width:none;padding:0}" +
            ".slide{display:block;box-shadow:none;border-radius:0;" +
            "min-height:0;page-break-after:always;padding:24px 8px}" +
            ".slide:last-of-type{page-break-after:auto}" +
            ".note{display:block}}"

    // Static script: no user text is ever interpolated into it.
    private const val HTML_JS =
        "(function(){" +
            "var slides=document.querySelectorAll('.slide');" +
            "var i=0;" +
            "var counter=document.getElementById('counter');" +
            "var prev=document.getElementById('prev');" +
            "var next=document.getElementById('next');" +
            "var bar=document.getElementById('progress');" +
            "function show(n){" +
            "i=Math.max(0,Math.min(slides.length-1,n));" +
            "for(var k=0;k<slides.length;k++){" +
            "slides[k].classList.toggle('active',k===i);}" +
            "counter.textContent=(i+1)+' / '+slides.length;" +
            "prev.disabled=i===0;next.disabled=i===slides.length-1;" +
            "bar.style.width=((i+1)/slides.length*100)+'%';" +
            "window.scrollTo(0,0);}" +
            "prev.addEventListener('click',function(){show(i-1);});" +
            "next.addEventListener('click',function(){show(i+1);});" +
            "document.addEventListener('keydown',function(e){" +
            "if(e.key==='ArrowRight'||e.key===' '||e.key==='PageDown')" +
            "{e.preventDefault();show(i+1);}" +
            "else if(e.key==='ArrowLeft'||e.key==='PageUp')" +
            "{e.preventDefault();show(i-1);}" +
            "else if(e.key==='Home'){show(0);}" +
            "else if(e.key==='End'){show(slides.length-1);}});" +
            "var notes=document.getElementById('notes');" +
            "if(notes){notes.addEventListener('click',function(){" +
            "document.body.classList.toggle('show-notes');});}" +
            "document.getElementById('print')" +
            ".addEventListener('click',function(){window.print();});" +
            "show(0);})();"

    /** Inline Markdown to HTML; text is escaped before any markup. */
    private fun inlineHtml(text: String): String {
        var html = escapeHtml(text)
        html = Regex("`([^`]+)`").replace(html) {
            "<code>${it.groupValues[1]}</code>"
        }
        html = Regex("\\$\\$([^$]+)\\$\\$").replace(html) {
            "<span class=\"formula\">$$${it.groupValues[1]}$$</span>"
        }
        html = Regex("\\$([^$\\n]+)\\$").replace(html) {
            "<span class=\"formula\">$${it.groupValues[1]}$</span>"
        }
        html = Regex("\\*\\*([^*]+)\\*\\*").replace(html) {
            "<strong>${it.groupValues[1]}</strong>"
        }
        html = Regex("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)").replace(html) {
            "<em>${it.groupValues[1]}</em>"
        }
        html = Regex("!\\[([^]]*)]\\(([^)]+)\\)").replace(html) {
            it.groupValues[1].ifBlank { "图片" }
        }
        // Only http(s) links become anchors; the URL was HTML-escaped
        // above, so it cannot break out of the attribute.
        html = Regex("\\[([^]]+)]\\((https?://[^)\\s]+)\\)").replace(html) {
            "<a href=\"${it.groupValues[2]}\" rel=\"noopener noreferrer\">" +
                "${it.groupValues[1]}</a>"
        }
        html = Regex("\\[([^]]+)]\\([^)]+\\)").replace(html) {
            it.groupValues[1]
        }
        return html
    }

    /**
     * Small block-level Markdown to HTML: headings, paragraphs, flat
     * lists, blockquotes, code fences, tables, display formulas.
     * Anything unrecognised stays readable paragraph text.
     */
    private fun markdownToHtml(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = StringBuilder()
        var i = 0

        fun isTableRow(line: String): Boolean = line.contains('|')

        fun isTableSeparator(line: String): Boolean =
            line.contains('|') && line.contains('-') &&
                line.trim().all { it in "|-: " }

        fun tableCells(line: String): List<String> =
            line.trim().removePrefix("|").removeSuffix("|")
                .split('|').map { it.trim() }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> i++

                trimmed.startsWith("```") -> {
                    val code = StringBuilder()
                    i++
                    while (i < lines.size &&
                        !lines[i].trim().startsWith("```")
                    ) {
                        code.appendLine(lines[i])
                        i++
                    }
                    if (i < lines.size) i++
                    out.appendLine(
                        "<pre><code>" +
                            escapeHtml(code.toString().trimEnd()) +
                            "</code></pre>",
                    )
                }

                trimmed.startsWith("$$") -> {
                    val formula = StringBuilder(trimmed)
                    i++
                    if (!trimmed.endsWith("$$") || trimmed.length < 4) {
                        while (i < lines.size) {
                            formula.append('\n').append(lines[i].trim())
                            val closed = lines[i].trim().endsWith("$$")
                            i++
                            if (closed) break
                        }
                    }
                    out.appendLine(
                        "<div class=\"formula\">" +
                            escapeHtml(formula.toString()) + "</div>",
                    )
                }

                isTableRow(line) && i + 1 < lines.size &&
                    isTableSeparator(lines[i + 1]) -> {
                    val header = tableCells(line)
                    i += 2
                    out.appendLine("<table><thead><tr>")
                    header.forEach {
                        out.appendLine("<th>${inlineHtml(it)}</th>")
                    }
                    out.appendLine("</tr></thead><tbody>")
                    while (i < lines.size && isTableRow(lines[i]) &&
                        lines[i].isNotBlank()
                    ) {
                        out.appendLine("<tr>")
                        tableCells(lines[i]).forEach { cell ->
                            out.appendLine("<td>${inlineHtml(cell)}</td>")
                        }
                        out.appendLine("</tr>")
                        i++
                    }
                    out.appendLine("</tbody></table>")
                }

                Regex("#{1,6}\\s+.*").matches(trimmed) -> {
                    val level = trimmed.takeWhile { it == '#' }.length
                    val headingLevel = (level + 1).coerceIn(3, 6)
                    val text = trimmed.drop(level).trim()
                    out.appendLine(
                        "<h$headingLevel>${inlineHtml(text)}</h$headingLevel>",
                    )
                    i++
                }

                trimmed.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) -> {
                    out.appendLine("<hr>")
                    i++
                }

                trimmed.startsWith(">") -> {
                    val quote = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) {
                        quote += lines[i].trim().removePrefix(">").trim()
                        i++
                    }
                    out.appendLine(
                        "<blockquote>" +
                            inlineHtml(quote.joinToString(" ")) +
                            "</blockquote>",
                    )
                }

                trimmed.matches(Regex("[-*+]\\s+.*")) -> {
                    out.appendLine("<ul>")
                    while (i < lines.size &&
                        lines[i].trim().matches(Regex("[-*+]\\s+.*"))
                    ) {
                        val item = lines[i].trim()
                            .replace(Regex("^[-*+]\\s+"), "")
                            .replace(Regex("^\\[[ xX]]\\s+"), "")
                        out.appendLine("<li>${inlineHtml(item)}</li>")
                        i++
                    }
                    out.appendLine("</ul>")
                }

                trimmed.matches(Regex("\\d{1,3}[.)]\\s+.*")) -> {
                    out.appendLine("<ol>")
                    while (i < lines.size &&
                        lines[i].trim().matches(Regex("\\d{1,3}[.)]\\s+.*"))
                    ) {
                        val item = lines[i].trim()
                            .replace(Regex("^\\d{1,3}[.)]\\s+"), "")
                        out.appendLine("<li>${inlineHtml(item)}</li>")
                        i++
                    }
                    out.appendLine("</ol>")
                }

                else -> {
                    val paragraph = mutableListOf<String>()
                    while (i < lines.size) {
                        val current = lines[i].trim()
                        if (current.isEmpty() ||
                            current.startsWith("```") ||
                            current.startsWith("$$") ||
                            current.startsWith(">") ||
                            current.matches(Regex("#{1,6}\\s+.*")) ||
                            current.matches(Regex("[-*+]\\s+.*")) ||
                            current.matches(Regex("\\d{1,3}[.)]\\s+.*")) ||
                            current.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) ||
                            (isTableRow(lines[i]) && i + 1 < lines.size &&
                                isTableSeparator(lines[i + 1]))
                        ) {
                            break
                        }
                        paragraph += current
                        i++
                    }
                    if (paragraph.isNotEmpty()) {
                        out.appendLine(
                            "<p>" +
                                paragraph.joinToString("<br>") { inlineHtml(it) } +
                                "</p>",
                        )
                    }
                }
            }
        }
        return out.toString().trimEnd()
    }
}
