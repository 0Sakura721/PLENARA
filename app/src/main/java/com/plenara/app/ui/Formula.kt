package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ===========================================================================
// PLENARA native formula typesetting (v0.10.0, no external dependency).
//
// A recursive-descent parser turns a practical LaTeX subset into a node
// tree, which is laid out with plain Compose Row/Column/Box: fractions get
// a real rule, roots a vinculum, scripts sit raised/lowered, big operators
// take limits above/below in display mode, matrices align in a grid.
//
// Supported: \frac \dfrac \tfrac, \sqrt, \sqrt[n], ^ _ scripts (braced or
// single token), Greek letters (lower + upper), \sum \prod \int \oint \lim
// with limits, \infty \pm \mp \times \div \leq \geq \neq \approx
// \rightarrow \leftarrow \Rightarrow \Leftrightarrow \cdot \cdots \ldots
// \in \notin \subset \cup \cap \forall \exists \partial \nabla \angle
// \perp \parallel \propto \sim \equiv \oplus \otimes, matrices
// (matrix/pmatrix/bmatrix/vmatrix/Bmatrix/cases, & columns, \\ rows),
// \text \mathrm \mathbf \mathit \operatorname, \left( \right) and other
// delimiters, \bar \hat \vec \dot accents, spacing commands, plain
// characters and digits.
//
// Anything outside the subset (or malformed input) falls back to the raw
// source in italic — rendering never crashes and never shows a blank.
// ===========================================================================

/**
 * Renders [latex] as a typeset formula. In [displayMode] big operators
 * place their limits above/below and fractions keep full size; inline mode
 * shrinks fractions/scripts so the formula sits inside a text line.
 * [color] defaults to [LocalContentColor].
 */
@Composable
fun FormulaText(
    latex: String,
    modifier: Modifier = Modifier,
    displayMode: Boolean = false,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = 16.sp,
) {
    val resolvedColor = if (color == Color.Unspecified) LocalContentColor.current else color
    val node = remember(latex) { parseFormulaCached(latex) }
    if (node == null) {
        // Unsupported / malformed: show the source itself, styled, never blank.
        Text(
            text = latex,
            modifier = modifier,
            style = TextStyle(
                color = resolvedColor,
                fontSize = fontSize,
                fontStyle = FontStyle.Italic,
                fontFamily = FontFamily.Serif,
            ),
        )
    } else {
        FxRender(node, resolvedColor, fontSize, displayMode, modifier)
    }
}

/**
 * Rough (width, height) of the typeset formula in em (multiples of the
 * font size), used by Markdown to reserve an inline-content placeholder.
 * Falls back to a text-length estimate when the formula does not parse.
 */
internal fun estimateFormulaSizeEm(latex: String): Pair<Float, Float> {
    val node = parseFormulaCached(latex)
        ?: return (latex.length * 0.5f).coerceIn(1f, 40f) to 1.2f
    val (w, h) = measureEm(node, displayMode = false)
    return w.coerceIn(0.6f, 42f) to h.coerceIn(1.05f, 7f)
}

// ---------------------------------------------------------------------------
// Node tree
// ---------------------------------------------------------------------------

private sealed interface FxNode {
    data class Row(val children: List<FxNode>) : FxNode
    /** Literal run; [italic] for variables, upright for digits/operators. */
    data class TextRun(val text: String, val italic: Boolean, val bold: Boolean = false) : FxNode
    data class Frac(val numerator: FxNode, val denominator: FxNode) : FxNode
    data class Sqrt(val index: FxNode?, val body: FxNode) : FxNode
    /** Base with super/subscript; [limits] puts them above/below in display mode. */
    data class Script(
        val base: FxNode,
        val sup: FxNode?,
        val sub: FxNode?,
        val limits: Boolean,
    ) : FxNode
    data class Matrix(val rows: List<List<FxNode>>, val bracket: Char?) : FxNode
    data class Accent(val body: FxNode, val mark: String) : FxNode
    data class Space(val em: Float) : FxNode
}

private class FxParseException(message: String) : Exception(message)

// ---------------------------------------------------------------------------
// Symbol tables
// ---------------------------------------------------------------------------

private val fxSymbols: Map<String, String> = mapOf(
    // Greek, lowercase
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
    "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
    "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
    "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ",
    "upsilon" to "υ", "phi" to "φ", "varphi" to "φ", "chi" to "χ",
    "psi" to "ψ", "omega" to "ω",
    // Greek, uppercase
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
    "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
    "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    // Relations / operators / misc
    "infty" to "∞", "pm" to "±", "mp" to "∓", "times" to "×",
    "div" to "÷", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
    "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡",
    "sim" to "∼", "simeq" to "≃", "propto" to "∝",
    "rightarrow" to "→", "to" to "→", "leftarrow" to "←",
    "leftrightarrow" to "↔", "Rightarrow" to "⇒", "Leftarrow" to "⇐",
    "Leftrightarrow" to "⇔", "mapsto" to "↦", "uparrow" to "↑",
    "downarrow" to "↓",
    "cdot" to "·", "cdots" to "⋯", "ldots" to "…", "dots" to "…",
    "vdots" to "⋮", "ddots" to "⋱",
    "in" to "∈", "notin" to "∉", "subset" to "⊂", "supset" to "⊃",
    "subseteq" to "⊆", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩",
    "emptyset" to "∅", "forall" to "∀", "exists" to "∃",
    "partial" to "∂", "nabla" to "∇", "angle" to "∠",
    "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
    "oplus" to "⊕", "otimes" to "⊗", "circ" to "∘", "degree" to "°",
    "prime" to "′", "ell" to "ℓ", "hbar" to "ℏ",
    "because" to "∵", "therefore" to "∴",
    "cong" to "≅", "ll" to "≪", "gg" to "≫",
    "langle" to "⟨", "rangle" to "⟩",
    "{" to "{", "}" to "}", "%" to "%", "$" to "$", "&" to "&",
    "#" to "#", "_" to "_", "|" to "‖",
)

/** Big operators that take limits; value is the glyph. */
private val fxBigOps: Map<String, String> = mapOf(
    "sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮",
    "iint" to "∬", "bigcup" to "⋃", "bigcap" to "⋂",
)

/** Function names rendered upright (lim also takes limits). */
private val fxFunctions: Set<String> = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
    "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "min", "max",
    "sup", "inf", "det", "gcd", "deg", "dim", "ker", "arg",
)

/** Commands that only affect sizing/style hints we can safely ignore. */
private val fxNoOps: Set<String> = setOf(
    "displaystyle", "textstyle", "scriptstyle", "limits", "nolimits",
    "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr",
    "biggl", "biggr", "Biggl", "Biggr", "left", "right", "middle",
    "centering", "quad", "qquad",
)

private val fxAccents: Map<String, String> = mapOf(
    "bar" to "‾", "hat" to "^", "vec" to "→", "dot" to "˙",
    "ddot" to "¨", "tilde" to "~", "overline" to "‾",
)

// ---------------------------------------------------------------------------
// Parser (recursive descent; throws FxParseException on anything unknown)
// ---------------------------------------------------------------------------

private class FxParser(private val src: String) {
    private var pos = 0
    private var depth = 0

    fun parseAll(): FxNode {
        val node = parseSequence(stopAt = emptySet())
        skipSpaces()
        if (pos < src.length) throw FxParseException("trailing input at $pos")
        return node
    }

    private fun peek(): Char? = src.getOrNull(pos)

    private fun skipSpaces() {
        while (pos < src.length && src[pos] == ' ') pos++
    }

    /**
     * Parses a run of atoms until EOF or a char in [stopAt] (not consumed).
     * `}` and `&` always stop; `\\` stops only when [stopAt] contains '\\'.
     */
    private fun parseSequence(stopAt: Set<Char>): FxNode {
        if (++depth > 28) throw FxParseException("too deep")
        try {
            val children = mutableListOf<FxNode>()
            while (true) {
                skipSpaces()
                val c = peek() ?: break
                if (c == '}' || c == '&') break
                if (c == ']' && ']' in stopAt) break
                if (c == '\\' && src.startsWith("\\end", pos)) break
                if (c == '\\' && '\\' in stopAt && src.getOrNull(pos + 1) == '\\') break
                val atom = parseAtomWithScripts()
                if (atom != null) children += atom
            }
            return when (children.size) {
                0 -> FxNode.Space(0f)
                1 -> children[0]
                else -> FxNode.Row(mergeTextRuns(children))
            }
        } finally {
            depth--
        }
    }

    /** Coalesce adjacent literal runs with the same style into one Text. */
    private fun mergeTextRuns(children: List<FxNode>): List<FxNode> {
        val out = mutableListOf<FxNode>()
        for (child in children) {
            val last = out.lastOrNull()
            if (child is FxNode.TextRun && last is FxNode.TextRun &&
                child.italic == last.italic && child.bold == last.bold
            ) {
                out[out.lastIndex] = last.copy(text = last.text + child.text)
            } else {
                out += child
            }
        }
        return out
    }

    /** One atom plus any following ^/_ scripts. Null = consumed no-op. */
    private fun parseAtomWithScripts(): FxNode? {
        var base = parseAtom() ?: return null
        var sup: FxNode? = null
        var sub: FxNode? = null
        var limits = base is FxNode.TextRun && base.text in fxBigOpGlyphs ||
            base is FxNode.TextRun && base.text == "lim"
        while (true) {
            skipSpaces()
            val c = peek() ?: break
            if (c != '^' && c != '_') break
            pos++
            // \limits / \nolimits may sit between operator and script.
            skipLimitsHint()?.let { limits = it }
            val script = parseScriptArgument()
            if (c == '^') sup = script else sub = script
        }
        if (sup == null && sub == null) return base
        return FxNode.Script(base, sup, sub, limits)
    }

    private fun skipLimitsHint(): Boolean? {
        skipSpaces()
        return when {
            src.startsWith("\\limits", pos) -> {
                pos += "\\limits".length; true
            }
            src.startsWith("\\nolimits", pos) -> {
                pos += "\\nolimits".length; false
            }
            else -> null
        }
    }

    /** Script argument: a {group}, a command, or a single character. */
    private fun parseScriptArgument(): FxNode {
        skipSpaces()
        val c = peek() ?: throw FxParseException("script without argument")
        return when {
            c == '{' -> parseGroup()
            c == '\\' -> parseAtom() ?: FxNode.Space(0f)
            else -> {
                pos++
                literalNode(c)
            }
        }
    }

    private fun parseGroup(): FxNode {
        // Caller guarantees src[pos] == '{'.
        pos++
        val inner = parseSequence(stopAt = emptySet())
        if (peek() != '}') throw FxParseException("unclosed group")
        pos++
        return inner
    }

    /** Raw {text} contents for \text and friends (no math parsing inside). */
    private fun parseRawGroup(): String {
        skipSpaces()
        if (peek() != '{') throw FxParseException("expected {")
        pos++
        val start = pos
        var nest = 1
        while (pos < src.length) {
            when (src[pos]) {
                '{' -> nest++
                '}' -> {
                    nest--
                    if (nest == 0) {
                        val raw = src.substring(start, pos)
                        pos++
                        return raw
                    }
                }
            }
            pos++
        }
        throw FxParseException("unclosed raw group")
    }

    private fun literalNode(c: Char): FxNode = when {
        c.isLetter() -> FxNode.TextRun(c.toString(), italic = true)
        c in "+-=<>≤≥≠≈" -> FxNode.TextRun(" $c ", italic = false)
        c == ',' -> FxNode.TextRun(", ", italic = false)
        else -> FxNode.TextRun(c.toString(), italic = false)
    }

    private fun parseAtom(): FxNode? {
        val c = peek() ?: throw FxParseException("unexpected end")
        return when {
            c == '{' -> parseGroup()
            c == '\\' -> parseCommand()
            c == '~' -> {
                pos++; FxNode.Space(0.3f)
            }
            else -> {
                pos++; literalNode(c)
            }
        }
    }

    private fun parseCommand(): FxNode? {
        // Caller guarantees src[pos] == '\\'.
        pos++
        val first = peek() ?: throw FxParseException("dangling backslash")
        if (!first.isLetter()) {
            // Single-character command: \, \; \! \{ \| \\ etc.
            pos++
            return when (first) {
                ',' -> FxNode.Space(0.18f)
                ';', ':' -> FxNode.Space(0.3f)
                '!' -> FxNode.Space(0f)
                ' ' -> FxNode.Space(0.3f)
                '\\' -> throw FxParseException("row break outside matrix")
                else -> fxSymbols[first.toString()]?.let {
                    FxNode.TextRun(it, italic = false)
                } ?: FxNode.TextRun(first.toString(), italic = false)
            }
        }
        val start = pos
        while (pos < src.length && src[pos].isLetter()) pos++
        val name = src.substring(start, pos)
        return when {
            name in fxSymbols -> {
                val glyph = fxSymbols.getValue(name)
                // Greek letters are variables (italic); symbols upright.
                FxNode.TextRun(glyph, italic = glyph.length == 1 && glyph[0] in 'α'..'ω')
            }
            name in fxBigOps -> FxNode.TextRun(fxBigOps.getValue(name), italic = false)
            name == "lim" -> FxNode.TextRun("lim", italic = false)
            name in fxFunctions -> FxNode.TextRun(name, italic = false)
            name == "frac" || name == "dfrac" || name == "tfrac" -> {
                val num = parseScriptArgument()
                val den = parseScriptArgument()
                FxNode.Frac(num, den)
            }
            name == "binom" -> {
                val top = parseScriptArgument()
                val bottom = parseScriptArgument()
                FxNode.Matrix(listOf(listOf(top), listOf(bottom)), bracket = '(')
            }
            name == "sqrt" -> {
                skipSpaces()
                val index = if (peek() == '[') {
                    pos++
                    val inner = parseSequence(stopAt = setOf(']'))
                    if (peek() != ']') throw FxParseException("unclosed sqrt index")
                    pos++
                    inner
                } else {
                    null
                }
                FxNode.Sqrt(index, parseScriptArgument())
            }
            name == "text" || name == "textrm" || name == "operatorname" ->
                FxNode.TextRun(parseRawGroup(), italic = false)
            name == "mathrm" -> FxNode.TextRun(parseRawGroup(), italic = false)
            name == "mathbf" || name == "boldsymbol" ->
                FxNode.TextRun(parseRawGroup(), italic = false, bold = true)
            name == "mathit" -> FxNode.TextRun(parseRawGroup(), italic = true)
            name == "mathbb" || name == "mathcal" || name == "mathfrak" ->
                FxNode.TextRun(parseRawGroup(), italic = false)
            name in fxAccents -> FxNode.Accent(
                parseScriptArgument(),
                fxAccents.getValue(name),
            )
            name == "begin" -> parseEnvironment()
            name == "end" -> throw FxParseException("stray \\end")
            name == "quad" -> FxNode.Space(1f)
            name == "qquad" -> FxNode.Space(2f)
            name in fxNoOps -> null
            else -> throw FxParseException("unsupported command \\$name")
        }
    }

    private fun parseEnvironment(): FxNode {
        val env = parseRawGroup().trim()
        val bracket: Char? = when (env) {
            "matrix", "array" -> null
            "pmatrix" -> '('
            "bmatrix" -> '['
            "Bmatrix" -> '{'
            "vmatrix" -> '|'
            "Vmatrix" -> '‖'
            "cases" -> '{'
            else -> throw FxParseException("unsupported environment $env")
        }
        // array takes a column-spec group like {cc}; swallow it.
        if (env == "array") {
            skipSpaces()
            if (peek() == '{') parseRawGroup()
        }
        val rows = mutableListOf<List<FxNode>>()
        var row = mutableListOf<FxNode>()
        while (true) {
            skipSpaces()
            if (src.startsWith("\\end", pos)) {
                pos += "\\end".length
                val endEnv = parseRawGroup().trim()
                if (endEnv != env) throw FxParseException("mismatched \\end{$endEnv}")
                if (row.isNotEmpty()) rows += row
                break
            }
            if (pos >= src.length) throw FxParseException("unclosed environment")
            row += parseSequence(stopAt = setOf('\\'))
            skipSpaces()
            when {
                peek() == '&' -> pos++
                src.startsWith("\\\\", pos) -> {
                    pos += 2
                    // Optional spacing arg \\[4pt] — swallow.
                    skipSpaces()
                    if (peek() == '[') {
                        val close = src.indexOf(']', pos)
                        if (close >= 0) pos = close + 1
                    }
                    rows += row
                    row = mutableListOf()
                }
                src.startsWith("\\end", pos) -> Unit // handled at loop top
                pos >= src.length -> throw FxParseException("unclosed environment")
                else -> throw FxParseException("expected & or \\\\ in matrix")
            }
        }
        if (rows.isEmpty()) throw FxParseException("empty matrix")
        val cols = rows.maxOf { it.size }
        val padded = rows.map { r -> r + List(cols - r.size) { FxNode.Space(0f) } }
        return FxNode.Matrix(padded, bracket)
    }

    private companion object {
        val fxBigOpGlyphs: Set<String> = fxBigOps.values.toSet()
    }
}

private val formulaCache = BoundedParseCache<FxNode>(128)

private fun parseFormulaCached(latex: String): FxNode? {
    val trimmed = latex.trim()
    if (trimmed.isEmpty() || trimmed.length > 2000) return null
    formulaCache.get(trimmed)?.let { return it }
    val node = runCatching { FxParser(trimmed).parseAll() }.getOrNull() ?: return null
    formulaCache.put(trimmed, value = node)
    return node
}

// ---------------------------------------------------------------------------
// Size estimation (em units, for inline placeholders)
// ---------------------------------------------------------------------------

private fun measureEm(node: FxNode, displayMode: Boolean): Pair<Float, Float> = when (node) {
    is FxNode.TextRun -> {
        var w = 0f
        for (c in node.text) {
            w += when {
                c == ' ' -> 0.28f
                c.isDigit() -> 0.52f
                c in "∑∏∫∮∬⋃⋂" -> 0.95f
                c in "()[]{}|" -> 0.38f
                c in "+-=<>≤≥≠≈→←⇒⇔" -> 0.72f
                c in ".,:;'" -> 0.3f
                c.code > 0x2E7F -> 1f // CJK
                else -> 0.56f
            }
        }
        w to 1.12f
    }
    is FxNode.Space -> node.em to 1f
    is FxNode.Row -> {
        var w = 0f
        var h = 1f
        for (child in node.children) {
            val (cw, ch) = measureEm(child, displayMode)
            w += cw
            h = maxOf(h, ch)
        }
        w to h
    }
    is FxNode.Frac -> {
        val scale = if (displayMode) 0.92f else 0.84f
        val (nw, nh) = measureEm(node.numerator, displayMode)
        val (dw, dh) = measureEm(node.denominator, displayMode)
        (maxOf(nw, dw) * scale + 0.55f) to ((nh + dh) * scale + 0.28f)
    }
    is FxNode.Sqrt -> {
        val (bw, bh) = measureEm(node.body, displayMode)
        val indexW = node.index?.let { measureEm(it, displayMode).first * 0.62f } ?: 0f
        (bw + 0.72f + indexW) to (bh + 0.3f)
    }
    is FxNode.Script -> {
        val (bw, bh) = measureEm(node.base, displayMode)
        val sup = node.sup?.let { measureEm(it, displayMode) }
        val sub = node.sub?.let { measureEm(it, displayMode) }
        if (node.limits && displayMode) {
            val w = maxOf(bw, (sup?.first ?: 0f) * 0.72f, (sub?.first ?: 0f) * 0.72f)
            val h = bh + ((sup?.second ?: 0f) + (sub?.second ?: 0f)) * 0.72f
            w to h
        } else {
            val scriptW = maxOf(sup?.first ?: 0f, sub?.first ?: 0f) * 0.7f
            val h = maxOf(bh, bh * 0.72f + maxOf(sup?.second ?: 0f, sub?.second ?: 0f) * 0.7f)
            (bw + scriptW + 0.08f) to (h + 0.22f)
        }
    }
    is FxNode.Matrix -> {
        val cols = node.rows.firstOrNull()?.size ?: 0
        var w = if (node.bracket != null) 0.85f else 0.2f
        for (col in 0 until cols) {
            w += node.rows.maxOf { measureEm(it[col], displayMode).first } + 0.7f
        }
        var h = 0.2f
        for (row in node.rows) {
            h += row.maxOf { measureEm(it, displayMode).second } + 0.22f
        }
        w to h
    }
    is FxNode.Accent -> {
        val (bw, bh) = measureEm(node.body, displayMode)
        bw to (bh + 0.42f)
    }
}

// ---------------------------------------------------------------------------
// Rendering
// ---------------------------------------------------------------------------

@Composable
private fun FxRender(
    node: FxNode,
    color: Color,
    fontSize: TextUnit,
    displayMode: Boolean,
    modifier: Modifier = Modifier,
) {
    when (node) {
        is FxNode.TextRun -> Text(
            text = node.text,
            modifier = modifier,
            style = TextStyle(
                color = color,
                fontSize = fontSize,
                lineHeight = fontSize * 1.12f,
                fontFamily = FontFamily.Serif,
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                fontWeight = if (node.bold) FontWeight.Bold else FontWeight.Normal,
            ),
            maxLines = 1,
            softWrap = false,
        )

        is FxNode.Space -> Box(modifier = modifier.width((fontSize.value * node.em).dp))

        is FxNode.Row -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            node.children.forEach { child ->
                FxRender(child, color, fontSize, displayMode)
            }
        }

        is FxNode.Frac -> {
            val scale = if (displayMode) 0.92f else 0.84f
            val innerSize = fontSize * scale
            Column(
                modifier = modifier
                    .width(IntrinsicSize.Max)
                    .padding(horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FxRender(node.numerator, color, innerSize, displayMode)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.5.dp)
                        .height(1.dp)
                        .background(color),
                )
                Box(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FxRender(node.denominator, color, innerSize, displayMode)
                }
            }
        }

        is FxNode.Sqrt -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.Bottom,
        ) {
            if (node.index != null) {
                Box(modifier = Modifier.padding(bottom = (fontSize.value * 0.52f).dp)) {
                    FxRender(node.index, color, fontSize * 0.62f, displayMode)
                }
            }
            Text(
                text = "√",
                style = TextStyle(
                    color = color,
                    fontSize = fontSize * 1.18f,
                    lineHeight = fontSize * 1.18f,
                    fontFamily = FontFamily.Serif,
                ),
                maxLines = 1,
                softWrap = false,
            )
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(color),
                )
                Box(
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FxRender(node.body, color, fontSize, displayMode)
                }
            }
        }

        is FxNode.Script -> {
            val scriptSize = fontSize * 0.7f
            if (node.limits && displayMode) {
                Column(
                    modifier = modifier.width(IntrinsicSize.Max),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    node.sup?.let { FxRender(it, color, scriptSize, displayMode) }
                    FxRender(node.base, color, fontSize * 1.25f, displayMode)
                    node.sub?.let { FxRender(it, color, scriptSize, displayMode) }
                }
            } else {
                Row(
                    modifier = modifier,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FxRender(node.base, color, fontSize, displayMode)
                    Column(
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (node.sup != null) {
                            FxRender(node.sup, color, scriptSize, displayMode)
                        } else {
                            Box(modifier = Modifier.height((fontSize.value * 0.42f).dp))
                        }
                        if (node.sub != null) {
                            FxRender(node.sub, color, scriptSize, displayMode)
                        } else {
                            Box(modifier = Modifier.height((fontSize.value * 0.42f).dp))
                        }
                    }
                }
            }
        }

        is FxNode.Matrix -> {
            val rows = node.rows.size
            val bracketSize = fontSize * (0.55f + rows * 0.62f)
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                node.bracket?.let { open ->
                    FxBracket(open, bracketSize, color)
                }
                // Column-major so each column sizes to its widest cell.
                val cols = node.rows.firstOrNull()?.size ?: 0
                for (col in 0 until cols) {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .padding(horizontal = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        for (row in node.rows) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                FxRender(row[col], color, fontSize, displayMode)
                            }
                        }
                    }
                }
                node.bracket?.let { open ->
                    val close = when (open) {
                        '(' -> ')'
                        '[' -> ']'
                        '{' -> '}'
                        '|' -> '|'
                        '‖' -> '‖'
                        else -> open
                    }
                    FxBracket(close, bracketSize, color)
                }
            }
        }

        is FxNode.Accent -> Column(
            modifier = modifier.width(IntrinsicSize.Max),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = node.mark,
                style = TextStyle(
                    color = color,
                    fontSize = fontSize * 0.72f,
                    lineHeight = fontSize * 0.72f,
                    fontFamily = FontFamily.Serif,
                ),
                maxLines = 1,
                softWrap = false,
            )
            FxRender(node.body, color, fontSize, displayMode)
        }
    }
}

@Composable
private fun FxBracket(glyph: Char, fontSize: TextUnit, color: Color) {
    Text(
        text = glyph.toString(),
        style = TextStyle(
            color = color,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Light,
        ),
        maxLines = 1,
        softWrap = false,
    )
}
