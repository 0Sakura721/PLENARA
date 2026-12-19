package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * PLENARA's own lightweight Markdown renderer (no external dependency).
 *
 * Supports headings, bold/italic/strikethrough, inline code, links,
 * ordered/unordered lists, blockquotes, horizontal rules, tables,
 * code fences (```plenara-diagram renders a native diagram), and
 * $...$ / $$...$$ formulas typeset natively by [FormulaText] (inline
 * formulas are embedded as inline content so they flow with the text).
 * Unmatched markers render literally. Text color inherits
 * [LocalContentColor] so it works inside chat bubbles in both themes.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    baseStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val blocks = remember(text) { parseBlocksCached(wrapBareLatex(text)) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        blocks.forEach { block -> RenderBlock(block, baseStyle) }
    }
}

// ---------------------------------------------------------------------------
// Block model + parser
// ---------------------------------------------------------------------------

@Immutable
private sealed interface MdBlock {
    @Immutable
    data class Heading(val level: Int, val text: String) : MdBlock
    @Immutable
    data class Paragraph(val text: String) : MdBlock
    @Immutable
    data class ListBlock(val items: List<ListItem>) : MdBlock
    @Immutable
    data class Quote(val text: String) : MdBlock
    @Immutable
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    @Immutable
    data class CodeFence(val code: String, val language: String = "") : MdBlock
    @Immutable
    data class Formula(val text: String) : MdBlock
    @Immutable
    data object Rule : MdBlock
}

@Immutable
private data class ListItem(val indent: Int, val marker: String, val text: String)

private val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
private val ruleRegex = Regex("""^\s*(-{3,}|\*{3,}|_{3,})\s*$""")
private val listItemRegex = Regex("""^(\s*)([-*+•]|\d{1,3}[.)])\s+(.*)$""")
private val tableSeparatorCellRegex = Regex("""^:?-{1,}:?$""")

private fun splitTableRow(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

private fun isTableSeparator(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('-')) return false
    val cells = splitTableRow(trimmed)
    return cells.isNotEmpty() && cells.all { tableSeparatorCellRegex.matches(it) }
}

private fun isTableStart(lines: List<String>, index: Int): Boolean =
    index + 1 < lines.size &&
        lines[index].contains('|') &&
        lines[index].isNotBlank() &&
        isTableSeparator(lines[index + 1])

private fun isSpecialLine(lines: List<String>, index: Int): Boolean {
    val line = lines[index]
    val trimmed = line.trim()
    return trimmed.startsWith("```") ||
        trimmed.startsWith("$$") ||
        trimmed.startsWith(">") ||
        headingRegex.matches(trimmed) ||
        ruleRegex.matches(line) ||
        listItemRegex.matches(line) ||
        isTableStart(lines, index)
}

private fun parseBlocks(text: String): List<MdBlock> {
    val lines = text.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> i++

            trimmed.startsWith("```") -> {
                val language = trimmed.removePrefix("```").trim().lowercase()
                val body = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    body.appendLine(lines[i])
                    i++
                }
                if (i < lines.size) i++ // closing fence
                blocks += MdBlock.CodeFence(body.toString().trimEnd('\n'), language)
            }

            trimmed.startsWith("$$") -> {
                val singleLine = trimmed.length > 4 && trimmed.endsWith("$$")
                if (singleLine) {
                    blocks += MdBlock.Formula(trimmed.removePrefix("$$").removeSuffix("$$").trim())
                    i++
                } else {
                    val body = StringBuilder(trimmed.removePrefix("$$"))
                    i++
                    while (i < lines.size && !lines[i].contains("$$")) {
                        body.append('\n').append(lines[i])
                        i++
                    }
                    if (i < lines.size) {
                        body.append('\n').append(lines[i].substringBefore("$$"))
                        i++
                    }
                    blocks += MdBlock.Formula(body.toString().trim())
                }
            }

            headingRegex.matches(trimmed) -> {
                val match = headingRegex.matchEntire(trimmed)!!
                blocks += MdBlock.Heading(
                    level = match.groupValues[1].length,
                    text = match.groupValues[2].trim().trimEnd('#').trim(),
                )
                i++
            }

            ruleRegex.matches(line) -> {
                blocks += MdBlock.Rule
                i++
            }

            isTableStart(lines, i) -> {
                val header = splitTableRow(lines[i])
                i += 2 // header + separator
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    val cells = splitTableRow(lines[i])
                    rows += List(header.size) { idx -> cells.getOrElse(idx) { "" } }
                    i++
                }
                blocks += MdBlock.Table(header, rows)
            }

            trimmed.startsWith(">") -> {
                val body = StringBuilder()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(lines[i].trim().removePrefix(">").trim())
                    i++
                }
                blocks += MdBlock.Quote(body.toString())
            }

            listItemRegex.matches(line) -> {
                val items = mutableListOf<ListItem>()
                while (i < lines.size) {
                    val match = listItemRegex.matchEntire(lines[i]) ?: break
                    val indent = (match.groupValues[1].length / 2).coerceAtMost(4)
                    val rawMarker = match.groupValues[2]
                    val marker = if (rawMarker.first().isDigit()) rawMarker else "•"
                    items += ListItem(indent, marker, match.groupValues[3].trim())
                    i++
                }
                blocks += MdBlock.ListBlock(items)
            }

            else -> {
                val body = StringBuilder(line.trim())
                i++
                while (i < lines.size && lines[i].isNotBlank() && !isSpecialLine(lines, i)) {
                    body.append('\n').append(lines[i].trim())
                    i++
                }
                blocks += MdBlock.Paragraph(body.toString())
            }
        }
    }
    return blocks
}

// ---------------------------------------------------------------------------
// v0.7.0 PERF: bounded parse caches + streaming prefix reuse
// ---------------------------------------------------------------------------

/**
 * Bounded, thread-safe LRU keyed by content hash + length. The full source
 * text is stored alongside the value and verified on hit, so a hash
 * collision can never serve a wrong parse. Oversized inputs bypass the
 * cache entirely to bound memory.
 */
internal class BoundedParseCache<T>(private val maxEntries: Int) {
    private class Entry<T>(val source: String, val extra: Any?, val value: T)

    private val map =
        object : LinkedHashMap<Long, Entry<T>>(maxEntries, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<Long, Entry<T>>?,
            ): Boolean = size > maxEntries
        }

    private fun keyOf(source: String, extra: Any?): Long =
        (source.length.toLong() shl 32) xor
            (source.hashCode().toLong() and 0xFFFF_FFFFL) xor
            ((extra?.hashCode() ?: 0).toLong() * -7046029254386353131L)

    fun get(source: String, extra: Any? = null): T? = synchronized(map) {
        val entry = map[keyOf(source, extra)] ?: return@synchronized null
        if (entry.source == source && entry.extra == extra) entry.value else null
    }

    fun put(source: String, extra: Any? = null, value: T) {
        if (source.length > MAX_CACHED_TEXT_CHARS) return
        synchronized(map) { map[keyOf(source, extra)] = Entry(source, extra, value) }
    }

    fun getOrPut(source: String, parse: () -> T): T {
        get(source)?.let { return it }
        val parsed = parse()
        // Cache successful parses only; nulls (still-streaming or invalid
        // blocks) do not take slots from real content.
        if (parsed != null) put(source, value = parsed)
        return parsed
    }
}

private const val MAX_CACHED_TEXT_CHARS = 64 * 1024
private val blockCache = BoundedParseCache<List<MdBlock>>(128)
private val inlineCache = BoundedParseCache<InlineBuilt>(256)

/** Inline parse result: styled text plus inline-formula payloads by id. */
private class InlineBuilt(
    val annotated: AnnotatedString,
    val formulas: Map<String, String>,
)

/**
 * Last index <= [limit] that ends a complete block: the start of the line
 * following a blank line that is not inside a code fence or a $$ formula
 * block. Splitting at that index parses identically to parsing the whole
 * text, because every block construct in [parseBlocks] ends at a blank
 * line. Returns -1 when no such boundary exists.
 */
private fun lastStableBoundary(text: String, limit: Int): Int {
    val end = limit.coerceIn(0, text.length)
    var boundary = -1
    var inFence = false
    var inFormula = false
    var lineStart = 0
    while (lineStart < end) {
        val newline = text.indexOf('\n', lineStart)
        val lineEnd = if (newline == -1 || newline > end) end else newline
        val trimmed = text.substring(lineStart, lineEnd).trim()
        when {
            trimmed.startsWith("```") -> inFence = !inFence
            inFormula && trimmed.contains("$$") -> inFormula = false
            !inFence && trimmed.startsWith("$$") -> {
                val singleLine = trimmed.length > 4 && trimmed.endsWith("$$")
                if (!singleLine) inFormula = !inFormula
            }
            !inFence && !inFormula && trimmed.isEmpty() -> {
                // Boundary is the start of the next line, if within limit.
                val next = lineEnd + 1
                if (next <= end) boundary = next
            }
        }
        if (newline == -1 || newline >= end) break
        lineStart = newline + 1
    }
    return boundary
}

/**
 * Streaming prefix state: the last parsed text, its last stable boundary,
 * and the (final) blocks before that boundary. While a reply grows by
 * appends, only the segment between the old and new boundary plus the
 * still-changing tail are parsed; stable blocks are reused as-is.
 * Interleaved static messages simply reset this state (exact-text cache
 * above still serves them), so correctness never depends on it.
 */
private class StreamPrefix(
    val text: String,
    val boundary: Int,
    val prefixBlocks: List<MdBlock>,
)

@Volatile
private var lastStreamPrefix: StreamPrefix? = null

private fun parseBlocksCached(text: String): List<MdBlock> {
    blockCache.get(text)?.let { return it }
    val previous = lastStreamPrefix
    var boundary = -1
    var prefixBlocks: List<MdBlock> = emptyList()
    val blocks = if (
        previous != null &&
        text.length > previous.text.length &&
        text.startsWith(previous.text)
    ) {
        boundary = lastStableBoundary(text, previous.text.length)
        when {
            boundary > previous.boundary && previous.boundary > 0 -> {
                // Boundary advanced: parse only the newly stabilized segment.
                prefixBlocks = previous.prefixBlocks +
                    parseBlocks(text.substring(previous.boundary, boundary))
                prefixBlocks + parseBlocks(text.substring(boundary))
            }
            boundary == previous.boundary && boundary > 0 -> {
                prefixBlocks = previous.prefixBlocks
                prefixBlocks + parseBlocks(text.substring(boundary))
            }
            boundary > 0 -> {
                prefixBlocks = parseBlocks(text.substring(0, boundary))
                prefixBlocks + parseBlocks(text.substring(boundary))
            }
            else -> parseBlocks(text)
        }
    } else {
        boundary = lastStableBoundary(text, text.length)
        if (boundary > 0) {
            prefixBlocks = parseBlocks(text.substring(0, boundary))
            prefixBlocks + parseBlocks(text.substring(boundary))
        } else {
            parseBlocks(text)
        }
    }
    blockCache.put(text, value = blocks)
    if (text.length <= MAX_CACHED_TEXT_CHARS) {
        lastStreamPrefix = StreamPrefix(text, boundary, prefixBlocks)
    }
    return blocks
}

private fun buildInlineCached(
    text: String,
    codeBackground: Color,
    linkColor: Color,
): InlineBuilt {
    // Colors are part of the key (extra) and verified exactly on hit.
    val extra = codeBackground.value to linkColor.value
    inlineCache.get(text, extra)?.let { return it }
    val built = buildInline(text, codeBackground, linkColor)
    inlineCache.put(text, extra, built)
    return built
}

// ---------------------------------------------------------------------------
// Inline parser
// ---------------------------------------------------------------------------

private const val URL_TAG = "URL"
private val linkRegex = Regex("""\[([^\]]+)\]\(([^)\s]+)(?:\s+"[^"]*")?\)""")

private fun buildInline(text: String, codeBackground: Color, linkColor: Color): InlineBuilt {
    val formulas = mutableMapOf<String, String>()
    val annotated = buildAnnotatedString {
        appendInline(text, codeBackground, linkColor, depth = 0, formulas)
    }
    return InlineBuilt(annotated, formulas)
}

private fun AnnotatedString.Builder.appendInline(
    text: String,
    codeBackground: Color,
    linkColor: Color,
    depth: Int,
    formulas: MutableMap<String, String>,
) {
    if (depth > 8) {
        append(text)
        return
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val rest = text.substring(i)
        when {
            // Escaped punctuation: \* \[ etc. render the literal character.
            c == '\\' && i + 1 < text.length && !text[i + 1].isLetterOrDigit() &&
                !text[i + 1].isWhitespace() -> {
                append(text[i + 1])
                i += 2
            }

            c == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground),
                    ) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(c)
                    i++
                }
            }

            rest.startsWith("**") || rest.startsWith("__") -> {
                val marker = rest.substring(0, 2)
                val end = text.indexOf(marker, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInline(text.substring(i + 2, end), codeBackground, linkColor, depth + 1, formulas)
                    }
                    i = end + 2
                } else {
                    append(c)
                    i++
                }
            }

            rest.startsWith("~~") -> {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        appendInline(text.substring(i + 2, end), codeBackground, linkColor, depth + 1, formulas)
                    }
                    i = end + 2
                } else {
                    append(c)
                    i++
                }
            }

            // Image: show the alt text (no network images in bubbles).
            c == '!' && i + 1 < text.length && text[i + 1] == '[' -> {
                val match = linkRegex.find(text, i + 1)
                if (match != null && match.range.first == i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(match.groupValues[1])
                    }
                    i = match.range.last + 1
                } else {
                    append(c)
                    i++
                }
            }

            c == '[' -> {
                val match = linkRegex.find(text, i)
                if (match != null && match.range.first == i) {
                    pushStringAnnotation(URL_TAG, match.groupValues[2])
                    withStyle(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    ) {
                        appendInline(match.groupValues[1], codeBackground, linkColor, depth + 1, formulas)
                    }
                    pop()
                    i = match.range.last + 1
                } else {
                    append(c)
                    i++
                }
            }

            // Inline formula $...$ (also $$...$$ inside a paragraph).
            c == '$' -> {
                val marker = if (rest.startsWith("$$")) "$$" else "$"
                val start = i + marker.length
                val end = text.indexOf(marker, start)
                val inner = if (end > start) text.substring(start, end) else ""
                if (end > start && inner.isNotBlank() &&
                    !inner.first().isWhitespace() && !inner.last().isWhitespace() &&
                    !inner.contains('\n')
                ) {
                    // Typeset natively as inline content (see InlineText);
                    // the alternate text keeps copy/accessibility sensible.
                    val id = "fx${formulas.size}"
                    formulas[id] = inner
                    appendInlineContent(id, inner)
                    i = end + marker.length
                } else {
                    append(c)
                    i++
                }
            }

            rest.startsWith("https://") || rest.startsWith("http://") -> {
                var end = i
                while (end < text.length && !text[end].isWhitespace() &&
                    text[end] != ')' && text[end] != ']'
                ) {
                    end++
                }
                var url = text.substring(i, end)
                // Trim trailing sentence punctuation from the link target.
                while (url.isNotEmpty() && url.last() in ".,;:!?，。；：！？") {
                    url = url.dropLast(1)
                }
                if (url.length > 8) {
                    pushStringAnnotation(URL_TAG, url)
                    withStyle(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    ) { append(url) }
                    pop()
                    i += url.length
                } else {
                    append(c)
                    i++
                }
            }

            (c == '*' || c == '_') && i + 1 < text.length &&
                text[i + 1] != c && !text[i + 1].isWhitespace() -> {
                // Underscore emphasis must not trigger inside words (snake_case).
                val intraword = c == '_' && i > 0 && text[i - 1].isLetterOrDigit()
                val end = if (intraword) -1 else text.indexOf(c, i + 1)
                if (end > i + 1 && !text[end - 1].isWhitespace()) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendInline(text.substring(i + 1, end), codeBackground, linkColor, depth + 1, formulas)
                    }
                    i = end + 1
                } else {
                    append(c)
                    i++
                }
            }

            else -> {
                append(c)
                i++
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Rendering
// ---------------------------------------------------------------------------

@Composable
private fun InlineText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val codeBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val linkColor = MaterialTheme.colorScheme.primary
    val built = remember(text, codeBackground, linkColor) {
        buildInlineCached(text, codeBackground, linkColor)
    }
    val annotated = built.annotated
    val contentColor = LocalContentColor.current
    val effectiveStyle = remember(style, contentColor) {
        if (style.color == Color.Unspecified) style.copy(color = contentColor) else style
    }
    val hasLinks = remember(annotated) {
        annotated.getStringAnnotations(URL_TAG, 0, annotated.length).isNotEmpty()
    }
    if (built.formulas.isEmpty()) {
        if (hasLinks) {
            val uriHandler = LocalUriHandler.current
            ClickableText(
                text = annotated,
                style = effectiveStyle,
                modifier = modifier,
                onClick = { offset ->
                    annotated.getStringAnnotations(URL_TAG, offset, offset)
                        .firstOrNull()
                        ?.let { annotation ->
                            runCatching { uriHandler.openUri(annotation.item) }
                        }
                },
            )
        } else {
            Text(text = annotated, style = effectiveStyle, modifier = modifier)
        }
        return
    }
    // Inline formulas: typeset via inline content placeholders sized from
    // the formula tree estimate. ClickableText has no inlineContent, so
    // links (when present) are resolved from tap position + text layout.
    val formulaFontSize: TextUnit =
        if (effectiveStyle.fontSize.isSpecified) effectiveStyle.fontSize else 16.sp
    val inlineContent = remember(built.formulas, formulaFontSize, effectiveStyle.color) {
        built.formulas.mapValues { (_, latex) ->
            val (widthEm, heightEm) = estimateFormulaSizeEm(latex)
            InlineTextContent(
                Placeholder(
                    width = (widthEm * formulaFontSize.value).sp,
                    height = (heightEm * formulaFontSize.value).sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                ),
            ) {
                FormulaText(
                    latex = latex,
                    displayMode = false,
                    color = effectiveStyle.color,
                    fontSize = formulaFontSize,
                )
            }
        }
    }
    var layout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    val uriHandler = LocalUriHandler.current
    val tapModifier = if (hasLinks) {
        Modifier.pointerInput(annotated) {
            detectTapGestures { position ->
                val offset = layout?.getOffsetForPosition(position) ?: return@detectTapGestures
                annotated.getStringAnnotations(URL_TAG, offset, offset)
                    .firstOrNull()
                    ?.let { annotation ->
                        runCatching { uriHandler.openUri(annotation.item) }
                    }
            }
        }
    } else {
        Modifier
    }
    Text(
        text = annotated,
        style = effectiveStyle,
        modifier = modifier.then(tapModifier),
        inlineContent = inlineContent,
        onTextLayout = { layout = it },
    )
}

@Composable
private fun RenderBlock(block: MdBlock, baseStyle: TextStyle) {
    when (block) {
        is MdBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                3 -> MaterialTheme.typography.titleSmall
                else -> MaterialTheme.typography.bodyLarge
            }
            InlineText(
                text = block.text,
                style = style.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
        }

        is MdBlock.Paragraph -> InlineText(text = block.text, style = baseStyle)

        is MdBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            block.items.forEach { item ->
                Row(modifier = Modifier.padding(start = (item.indent * 16).dp)) {
                    Text(
                        text = item.marker,
                        style = baseStyle,
                        modifier = Modifier.widthIn(min = 22.dp),
                    )
                    InlineText(
                        text = item.text,
                        style = baseStyle,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        is MdBlock.Quote -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(vertical = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            )
            InlineText(
                text = block.text,
                style = baseStyle.copy(fontStyle = FontStyle.Italic),
                modifier = Modifier.padding(start = 10.dp),
            )
        }

        is MdBlock.Rule -> HorizontalDivider(
            modifier = Modifier.padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
        )

        is MdBlock.Table -> TableBlock(block)

        is MdBlock.CodeFence -> if (block.language == "plenara-diagram") {
            DiagramView(source = block.code)
        } else Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = block.code,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
        }

        is MdBlock.Formula -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            FormulaText(
                latex = block.text,
                displayMode = true,
                fontSize = 18.sp,
            )
        }
    }
}

@Composable
private fun TableBlock(table: MdBlock.Table) {
    val headerBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val cellStyle = MaterialTheme.typography.bodyMedium
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            Row(modifier = Modifier.background(headerBackground)) {
                table.header.forEach { cell ->
                    InlineText(
                        text = cell,
                        style = cellStyle.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .widthIn(min = 88.dp, max = 220.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            table.rows.forEach { row ->
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                )
                Row {
                    row.forEach { cell ->
                        InlineText(
                            text = cell,
                            style = cellStyle,
                            modifier = Modifier
                                .widthIn(min = 88.dp, max = 220.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}


/** Wrap bare a_{n+1} / x^2 style latex (no $) so it typesets. */
internal fun wrapBareLatex(text: String): String {
    if (text.contains('$') || text.contains("```")) return text
    val pattern = Regex(
        """(?<![A-Za-z0-9_\\])([A-Za-z](?:_\{[^}]{1,24}\}|_[A-Za-z0-9]|\^\{[^}]{1,24}\}|\^[A-Za-z0-9])+)""",
    )
    return pattern.replace(text) { "\$" + it.value + "\$" }
}
