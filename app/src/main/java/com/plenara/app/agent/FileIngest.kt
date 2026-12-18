package com.plenara.app.agent

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Original on-device document text extraction for the 资料库 import:
 * DOCX / PPTX / XLSX / EPUB are parsed as ZIP + XML by hand (no new
 * dependencies), CSV / JSON / Markdown / plain text are decoded directly.
 * PDF and images are NOT handled here (see [isPdf]; they need the
 * render/OCR path in the ViewModel).
 *
 * Safety limits guard against zip bombs and runaway memory: input size,
 * entry count, per-entry and total uncompressed size, extracted length.
 * Never throws; failures come back as [IngestResult.error] in Chinese.
 */
object FileIngest {

    data class IngestResult(
        val title: String,
        val text: String,
        val error: String? = null,
    )

    private const val MAX_INPUT_BYTES = 32 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 2_000
    private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_UNCOMPRESSED = 96 * 1024 * 1024
    private const val MAX_TEXT_CHARS = 500_000
    private const val MAX_CSV_ROWS = 5_000
    private const val MAX_TABLE_ROWS = 2_000
    private const val MAX_TABLE_COLS = 64

    private val SUPPORTED_EXTENSIONS = setOf(
        "docx", "pptx", "xlsx", "epub", "csv", "json", "md", "markdown", "txt", "text",
    )

    /** True when [extractText] can handle this file name. PDF is excluded. */
    fun isSupported(fileName: String): Boolean = extensionOf(fileName) in SUPPORTED_EXTENSIONS

    /** True for PDF files, which go through the separate render/OCR path. */
    fun isPdf(fileName: String): Boolean = extensionOf(fileName) == "pdf"

    fun extractText(fileName: String, bytes: ByteArray): IngestResult {
        val title = titleOf(fileName)
        if (bytes.isEmpty()) {
            return IngestResult(title, "", "文件是空的，未导入。")
        }
        if (bytes.size > MAX_INPUT_BYTES) {
            return IngestResult(title, "", "文件过大（超过 32 MB），未导入。")
        }
        val ext = extensionOf(fileName)
        return try {
            val (resolvedTitle, rawText) = when (ext) {
                "docx" -> title to extractDocx(bytes)
                "pptx" -> title to extractPptx(bytes)
                "xlsx" -> title to extractXlsx(bytes)
                "epub" -> extractEpub(bytes, title)
                "csv" -> title to extractCsv(decodeText(bytes))
                "json" -> title to extractJson(decodeText(bytes))
                "md", "markdown", "txt", "text" -> title to decodeText(bytes)
                "pdf" -> return IngestResult(title, "", "PDF 文件需通过专用通道导入。")
                else -> return IngestResult(
                    title,
                    "",
                    "暂不支持这种文件格式。支持 PDF、Word、PowerPoint、Excel、" +
                        "EPUB、CSV、JSON、Markdown、文本和图片。",
                )
            }
            val text = normalizeText(rawText)
            if (text.isBlank()) {
                IngestResult(resolvedTitle, "", "未能从文件中提取到文本（可能是空文件或扫描件）。")
            } else if (text.length > MAX_TEXT_CHARS) {
                IngestResult(
                    resolvedTitle,
                    text.take(MAX_TEXT_CHARS) + "\n\n（内容过长，已截断）",
                )
            } else {
                IngestResult(resolvedTitle, text)
            }
        } catch (e: IngestException) {
            IngestResult(title, "", e.message)
        } catch (e: Exception) {
            IngestResult(title, "", "文件解析失败：${e.message ?: "文件可能已损坏"}")
        }
    }

    private class IngestException(message: String) : Exception(message)

    private fun extensionOf(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.length - 1) return ""
        return base.substring(dot + 1).lowercase()
    }

    private fun titleOf(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        return stem.trim().ifBlank { "未命名资料" }
    }

    // ------------------------------------------------------------------ ZIP

    /**
     * Reads the wanted entries of a zip archive into memory (keys are
     * lowercased entry names), enforcing entry-count and uncompressed-size
     * limits over the whole archive, including skipped entries.
     */
    private fun readZipEntries(
        bytes: ByteArray,
        wanted: (String) -> Boolean,
    ): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        var entryCount = 0
        var totalUncompressed = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        throw IngestException("文件内部条目过多，已停止解析。")
                    }
                    val name = entry.name.replace('\\', '/').trimStart('/').lowercase()
                    val keep = !entry.isDirectory && wanted(name)
                    val out = if (keep) ByteArrayOutputStream() else null
                    val buffer = ByteArray(16 * 1024)
                    var entryBytes = 0L
                    while (true) {
                        val read = zip.read(buffer)
                        if (read <= 0) break
                        entryBytes += read
                        totalUncompressed += read
                        if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED) {
                            throw IngestException("文件解压后过大，已停止解析。")
                        }
                        if (keep) {
                            if (entryBytes > MAX_ENTRY_BYTES) {
                                throw IngestException("文件内部内容过大，已停止解析。")
                            }
                            out!!.write(buffer, 0, read)
                        }
                    }
                    if (keep) result[name] = out!!.toByteArray()
                    zip.closeEntry()
                }
            }
        } catch (e: IngestException) {
            throw e
        } catch (e: Exception) {
            throw IngestException("无法读取该文件，它可能不是有效的 Office / EPUB 文档。")
        }
        if (entryCount == 0) {
            throw IngestException("无法读取该文件，它可能不是有效的 Office / EPUB 文档。")
        }
        return result
    }

    // ----------------------------------------------------------------- DOCX

    private fun extractDocx(bytes: ByteArray): String {
        val entries = readZipEntries(bytes) { it == "word/document.xml" }
        val document = entries["word/document.xml"]
            ?: throw IngestException("这不是有效的 Word 文档（缺少正文）。")
        val xml = decodeText(document)
        val out = StringBuilder()
        val token = Regex(
            """(</w:p>)|(<w:tab\b[^>]*/>)|(<w:br\b[^>]*/>)|(<w:cr\b[^>]*/>)""" +
                """|<w:t(?:\s[^>]*)?>(.*?)</w:t>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        for (match in token.findAll(xml)) {
            when {
                match.groupValues[1].isNotEmpty() -> out.append('\n')
                match.groupValues[2].isNotEmpty() -> out.append('\t')
                match.groupValues[3].isNotEmpty() -> out.append('\n')
                match.groupValues[4].isNotEmpty() -> out.append('\n')
                else -> out.append(decodeXmlEntities(match.groupValues[5]))
            }
        }
        return out.toString()
    }

    // ----------------------------------------------------------------- PPTX

    private fun extractPptx(bytes: ByteArray): String {
        val slideName = Regex("""ppt/slides/slide(\d+)\.xml""")
        val entries = readZipEntries(bytes) { slideName.matches(it) }
        if (entries.isEmpty()) {
            throw IngestException("这不是有效的 PowerPoint 文档（缺少幻灯片）。")
        }
        val slides = entries.entries.sortedBy { (name, _) ->
            slideName.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
        }
        val out = StringBuilder()
        val token = Regex(
            """(</a:p>)|<a:t(?:\s[^>]*)?>(.*?)</a:t>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        slides.forEachIndexed { index, (_, content) ->
            val xml = decodeText(content)
            val slideText = StringBuilder()
            for (match in token.findAll(xml)) {
                if (match.groupValues[1].isNotEmpty()) {
                    slideText.append('\n')
                } else {
                    slideText.append(decodeXmlEntities(match.groupValues[2]))
                }
            }
            val cleaned = slideText.toString().trim()
            if (cleaned.isNotEmpty()) {
                if (out.isNotEmpty()) out.append("\n\n")
                out.append("## 第 ${index + 1} 页\n").append(cleaned)
            }
        }
        return out.toString()
    }

    // ----------------------------------------------------------------- XLSX

    private fun extractXlsx(bytes: ByteArray): String {
        val entries = readZipEntries(bytes) { name ->
            name == "xl/sharedstrings.xml" ||
                name == "xl/workbook.xml" ||
                name == "xl/_rels/workbook.xml.rels" ||
                (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
        }
        val sheetPaths = entries.keys.filter {
            it.startsWith("xl/worksheets/") && it.endsWith(".xml")
        }
        if (sheetPaths.isEmpty()) {
            throw IngestException("这不是有效的 Excel 文档（缺少工作表）。")
        }
        val sharedStrings = entries["xl/sharedstrings.xml"]
            ?.let { parseSharedStrings(decodeText(it)) }
            ?: emptyList()
        val sheetNames = parseSheetNames(entries)
        // Workbook order first, then any remaining sheets by file name.
        val ordered = sheetNames.keys.filter { it in sheetPaths } +
            sheetPaths.filter { it !in sheetNames.keys }.sorted()
        val out = StringBuilder()
        ordered.forEachIndexed { index, path ->
            val rows = parseSheet(decodeText(entries.getValue(path)), sharedStrings)
            if (rows.isEmpty()) return@forEachIndexed
            if (out.isNotEmpty()) out.append("\n\n")
            out.append("## ").append(sheetNames[path] ?: "工作表 ${index + 1}").append('\n')
            out.append(rows.joinToString("\n") { it.joinToString("\t") })
        }
        return out.toString()
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val itemRegex = Regex("""<si\b[^>]*>(.*?)</si>""", RegexOption.DOT_MATCHES_ALL)
        val textRegex = Regex("""<t(?:\s[^>]*)?>(.*?)</t>""", RegexOption.DOT_MATCHES_ALL)
        return itemRegex.findAll(xml).map { item ->
            textRegex.findAll(item.groupValues[1])
                .joinToString("") { decodeXmlEntities(it.groupValues[1]) }
        }.toList()
    }

    /** Maps worksheet entry path -> display name, via workbook.xml + rels. */
    private fun parseSheetNames(entries: Map<String, ByteArray>): Map<String, String> {
        val workbook = entries["xl/workbook.xml"]?.let { decodeText(it) } ?: return emptyMap()
        val rels = entries["xl/_rels/workbook.xml.rels"]?.let { decodeText(it) } ?: ""
        val targets = HashMap<String, String>()
        for (match in Regex("""<Relationship\b[^>]*>""").findAll(rels)) {
            val tag = match.value
            val id = xmlAttr(tag, "Id") ?: continue
            val target = xmlAttr(tag, "Target") ?: continue
            val normalized = when {
                target.startsWith("/") -> target.trimStart('/').lowercase()
                target.startsWith("xl/") -> target.lowercase()
                else -> "xl/" + target.lowercase()
            }
            targets[id] = normalized
        }
        val names = LinkedHashMap<String, String>()
        for (match in Regex("""<sheet\b[^>]*>""").findAll(workbook)) {
            val tag = match.value
            val name = xmlAttr(tag, "name") ?: continue
            val relId = xmlAttr(tag, "r:id") ?: xmlAttr(tag, "id") ?: continue
            val path = targets[relId] ?: continue
            names[path] = decodeXmlEntities(name)
        }
        return names
    }

    private fun parseSheet(xml: String, sharedStrings: List<String>): List<List<String>> {
        val rowRegex = Regex("""<row\b[^>]*>(.*?)</row>""", RegexOption.DOT_MATCHES_ALL)
        val cellRegex = Regex(
            """<c\b([^>]*?)(/>|>(.*?)</c>)""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val valueRegex = Regex("""<v\b[^>]*>(.*?)</v>""", RegexOption.DOT_MATCHES_ALL)
        val inlineRegex = Regex("""<t(?:\s[^>]*)?>(.*?)</t>""", RegexOption.DOT_MATCHES_ALL)
        val rows = mutableListOf<List<String>>()
        for (rowMatch in rowRegex.findAll(xml)) {
            if (rows.size >= MAX_TABLE_ROWS) break
            val cells = sortedMapOf<Int, String>()
            var nextColumn = 0
            for (cellMatch in cellRegex.findAll(rowMatch.groupValues[1])) {
                val attrs = cellMatch.groupValues[1]
                val inner = cellMatch.groupValues[3]
                val ref = xmlAttr(attrs, "r")
                val column = ref?.let { columnIndexOf(it) } ?: nextColumn
                nextColumn = column + 1
                if (column >= MAX_TABLE_COLS) continue
                val type = xmlAttr(attrs, "t") ?: "n"
                val rawValue = valueRegex.find(inner)?.groupValues?.get(1)?.trim()
                val value = when (type) {
                    "s" -> rawValue?.toIntOrNull()
                        ?.let { sharedStrings.getOrNull(it) } ?: ""
                    "inlineStr" -> inlineRegex.findAll(inner)
                        .joinToString("") { decodeXmlEntities(it.groupValues[1]) }
                    "b" -> if (rawValue == "1") "TRUE" else "FALSE"
                    "str", "e" -> decodeXmlEntities(rawValue ?: "")
                    else -> formatNumber(rawValue ?: "")
                }
                cells[column] = value.replace('\t', ' ').replace('\n', ' ').trim()
            }
            if (cells.values.all { it.isEmpty() }) continue
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            rows += List(width) { cells[it] ?: "" }
        }
        return rows
    }

    private fun columnIndexOf(cellRef: String): Int? {
        var index = 0
        var seen = false
        for (ch in cellRef) {
            if (ch !in 'A'..'Z' && ch !in 'a'..'z') break
            seen = true
            index = index * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return if (seen) index - 1 else null
    }

    private fun formatNumber(raw: String): String {
        if (raw.isEmpty()) return ""
        // 3.0 -> 3, keep other representations as stored.
        return if (Regex("""-?\d+\.0+""").matches(raw)) raw.substringBefore('.') else raw
    }

    // ----------------------------------------------------------------- EPUB

    private fun extractEpub(bytes: ByteArray, fallbackTitle: String): Pair<String, String> {
        val meta = readZipEntries(bytes) { name ->
            name == "meta-inf/container.xml" || name.endsWith(".opf")
        }
        val container = meta["meta-inf/container.xml"]?.let { decodeText(it) }
        val opfPath = container
            ?.let { Regex("""full-path\s*=\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
            ?.lowercase()
            ?: meta.keys.firstOrNull { it.endsWith(".opf") }
            ?: throw IngestException("这不是有效的 EPUB 电子书（缺少目录文件）。")
        val opfBytes = meta[opfPath]
            ?: readZipEntries(bytes) { it == opfPath }[opfPath]
            ?: throw IngestException("这不是有效的 EPUB 电子书（缺少目录文件）。")
        val opf = decodeText(opfBytes)
        val opfDir = opfPath.substringBeforeLast('/', "")
        val title = Regex(
            """<dc:title\b[^>]*>(.*?)</dc:title>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(opf)?.groupValues?.get(1)
            ?.let { decodeXmlEntities(stripTags(it)).trim() }
            ?.takeIf { it.isNotBlank() }
            ?: fallbackTitle

        val manifest = HashMap<String, String>()
        for (match in Regex("""<item\b[^>]*>""").findAll(opf)) {
            val tag = match.value
            val id = xmlAttr(tag, "id") ?: continue
            val href = xmlAttr(tag, "href") ?: continue
            val mediaType = xmlAttr(tag, "media-type") ?: ""
            val lowerHref = href.lowercase()
            if (mediaType.contains("html") || lowerHref.endsWith(".xhtml") ||
                lowerHref.endsWith(".html") || lowerHref.endsWith(".htm")
            ) {
                manifest[id] = resolveEpubPath(opfDir, href)
            }
        }
        val spinePaths = Regex("""<itemref\b[^>]*>""").findAll(opf)
            .mapNotNull { xmlAttr(it.value, "idref")?.let { id -> manifest[id] } }
            .toList()
        val chapterPaths = spinePaths.ifEmpty { manifest.values.sorted() }
        if (chapterPaths.isEmpty()) {
            throw IngestException("这不是有效的 EPUB 电子书（缺少正文章节）。")
        }
        val wanted = chapterPaths.toSet()
        val chapters = readZipEntries(bytes) { it in wanted }
        val out = StringBuilder()
        for (path in chapterPaths) {
            val content = chapters[path] ?: continue
            val text = xhtmlToText(decodeText(content)).trim()
            if (text.isEmpty()) continue
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(text)
            if (out.length > MAX_TEXT_CHARS) break
        }
        return title to out.toString()
    }

    private fun resolveEpubPath(opfDir: String, href: String): String {
        val decoded = percentDecode(href.substringBefore('#'))
        val joined = if (opfDir.isEmpty()) decoded else "$opfDir/$decoded"
        val parts = mutableListOf<String>()
        for (part in joined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += part
            }
        }
        return parts.joinToString("/").lowercase()
    }

    private fun percentDecode(text: String): String {
        if (!text.contains('%')) return text
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            if (text[i] == '%' && i + 2 < text.length) {
                val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.write(hex)
                    i += 3
                    continue
                }
            }
            bytes.write(text[i].toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun xhtmlToText(xhtml: String): String {
        var text = xhtml
        text = Regex(
            """<(script|style)\b[^>]*>.*?</\1>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        ).replace(text, " ")
        text = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE).replace(text) { match ->
            val alt = xmlAttr(match.value, "alt")?.let { decodeXmlEntities(it).trim() }
            if (alt.isNullOrBlank()) "" else "\n[图片：$alt]\n"
        }
        text = Regex("""<br\b[^>]*>""", RegexOption.IGNORE_CASE).replace(text, "\n")
        text = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE).replace(text, "\n- ")
        text = Regex(
            """</(p|div|h[1-6]|li|tr|section|article|blockquote|pre)>""",
            RegexOption.IGNORE_CASE,
        ).replace(text, "\n")
        text = stripTags(text)
        return decodeXmlEntities(text)
    }

    private fun stripTags(html: String): String =
        Regex("""<[^>]*>""").replace(html, "")

    // ------------------------------------------------------------ CSV / JSON

    private fun extractCsv(text: String): String {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        fun endCell() {
            row += cell.toString().trim()
            cell.clear()
        }
        fun endRow() {
            endCell()
            if (row.any { it.isNotEmpty() }) rows += row
            row = mutableListOf()
        }
        while (i < text.length && rows.size < MAX_CSV_ROWS) {
            val ch = text[i]
            when {
                inQuotes && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    cell.append('"')
                    i += 2
                }
                ch == '"' && (inQuotes || cell.isEmpty()) -> {
                    inQuotes = !inQuotes
                    i++
                }
                !inQuotes && ch == ',' -> {
                    if (row.size < MAX_TABLE_COLS) endCell() else cell.clear()
                    i++
                }
                !inQuotes && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    endRow()
                    i++
                }
                else -> {
                    if (cell.length < 2_000) cell.append(ch)
                    i++
                }
            }
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows.joinToString("\n") { it.joinToString("\t") }
    }

    private fun extractJson(text: String): String {
        val trimmed = text.trim()
        val pretty = runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> trimmed
            }
        }.getOrDefault(trimmed)
        return pretty
    }

    // ----------------------------------------------------------------- text

    /** BOM-aware decode; strict UTF-8 with GBK fallback for legacy files. */
    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val strictUtf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            String(bytes, Charset.forName("GBK"))
        }
    }

    private fun normalizeText(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace('\r', '\n')
            // Keep tabs (TSV from CSV/XLSX) and inner spacing (code in md/txt).
            .replace('\u00A0', ' ')
            .replace('\u3000', ' ')
            .lines()
            .joinToString("\n") { it.trimEnd().trimStart(' ') }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    /** Attribute value from a raw XML/HTML tag or attribute string. */
    private fun xmlAttr(tag: String, name: String): String? {
        val pattern = Regex(
            """(?:^|\s)${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)')""",
        )
        val match = pattern.find(tag) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }
    }

    private fun decodeXmlEntities(text: String): String {
        if (!text.contains('&')) return text
        return Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z]+);""").replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x") ->
                    body.substring(2).toIntOrNull(16)?.let { codePointToString(it) }
                        ?: match.value
                body.startsWith("#") ->
                    body.substring(1).toIntOrNull()?.let { codePointToString(it) }
                        ?: match.value
                else -> when (body) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    else -> match.value
                }
            }
        }
    }

    private fun codePointToString(codePoint: Int): String? {
        if (codePoint <= 0 || codePoint > 0x10FFFF || codePoint in 0xD800..0xDFFF) {
            return null
        }
        return String(Character.toChars(codePoint))
    }
}
