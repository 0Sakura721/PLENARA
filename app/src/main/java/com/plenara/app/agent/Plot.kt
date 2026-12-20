package com.plenara.app.agent

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.json.JSONArray
import org.json.JSONObject

// ===========================================================================
// plenara-plot: interactive function plot block (model-authored JSON).
//
// Block body schema (all fields optional except at least one drawable):
//   {
//     "title": "二次函数",
//     "xMin": -10, "xMax": 10,          // or "xRange": [-10, 10]
//     "yMin": -5, "yMax": 5,            // or "yRange": [-5, 5]; omit = auto
//     "functions": [{"expr": "a*x^2 + b", "label": "抛物线"}],
//     "points":    [{"x": 1, "y": 2, "label": "顶点"}],
//     "segments":  [{"x1": 0, "y1": 0, "x2": 1, "y2": 1, "label": "切线"}],
//     "params":    [{"name": "a", "min": -3, "max": 3, "value": 1, "step": 0.1}]
//   }
//
// Expressions are evaluated by [ExprEvaluator] (recursive descent, no code
// execution). Anything malformed degrades: bad entries are dropped, a body
// with nothing drawable parses to null and the caller falls back to a code
// block (or a streaming placeholder while the JSON is still incomplete).
// ===========================================================================

data class PlotFunction(val expr: String, val label: String)

data class PlotPoint(val x: Double, val y: Double, val label: String)

data class PlotSegment(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    val label: String,
)

data class PlotParam(
    val name: String,
    val min: Double,
    val max: Double,
    val value: Double,
    val step: Double,
)

data class PlotData(
    val title: String,
    val xMin: Double,
    val xMax: Double,
    /** Null = auto-fit from sampled values (per side). */
    val yMin: Double?,
    val yMax: Double?,
    val functions: List<PlotFunction>,
    val points: List<PlotPoint>,
    val segments: List<PlotSegment>,
    val params: List<PlotParam>,
)

object PlotParser {

    private const val MAX_BODY_CHARS = 32_768
    private const val MAX_FUNCTIONS = 6
    private const val MAX_POINTS = 24
    private const val MAX_SEGMENTS = 24
    private const val MAX_PARAMS = 6
    private const val COORD_LIMIT = 1e6
    private const val MIN_WIDTH = 1e-6
    private val PARAM_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val RESERVED_NAMES = setOf(
        "x", "pi", "e",
        "sin", "cos", "tan", "asin", "acos", "atan",
        "sqrt", "abs", "ln", "log", "log2", "exp",
    )

    fun parse(body: String): PlotData? {
        val text = body.trim()
        if (text.isEmpty() || text.length > MAX_BODY_CHARS) return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null

        val params = parseParams(root.optJSONArray("params"))
        val paramNames = params.map { it.name }.toSet()
        val functions = parseFunctions(root.optJSONArray("functions"), paramNames)
        val points = parsePoints(root.optJSONArray("points"))
        val segments = parseSegments(root.optJSONArray("segments"))
        if (functions.isEmpty() && points.isEmpty() && segments.isEmpty()) {
            return null
        }

        val (xMin, xMax) = parseXDomain(root)
        val (yMin, yMax) = parseYDomain(root)
        return PlotData(
            title = root.optString("title").trim().take(80),
            xMin = xMin,
            xMax = xMax,
            yMin = yMin,
            yMax = yMax,
            functions = functions,
            points = points,
            segments = segments,
            params = params,
        )
    }

    /** Finite number field, or null when absent / JSON null / non-numeric. */
    private fun num(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val value = obj.optDouble(key, Double.NaN)
        return value.takeIf { it.isFinite() }
    }

    private fun rangePair(root: JSONObject, key: String): Pair<Double?, Double?> {
        val array = root.optJSONArray(key) ?: return null to null
        fun at(index: Int): Double? {
            if (index >= array.length() || array.isNull(index)) return null
            return array.optDouble(index, Double.NaN).takeIf { it.isFinite() }
        }
        return at(0) to at(1)
    }

    private fun parseXDomain(root: JSONObject): Pair<Double, Double> {
        val (rangeMin, rangeMax) = rangePair(root, "xRange")
        var min = (num(root, "xMin") ?: rangeMin ?: -10.0)
            .coerceIn(-COORD_LIMIT, COORD_LIMIT)
        var max = (num(root, "xMax") ?: rangeMax ?: 10.0)
            .coerceIn(-COORD_LIMIT, COORD_LIMIT)
        if (max <= min) {
            // Reversed / degenerate domain: fall back to the default window.
            min = -10.0
            max = 10.0
        } else if (max - min < MIN_WIDTH) {
            val center = (min + max) / 2
            min = center - MIN_WIDTH / 2
            max = center + MIN_WIDTH / 2
        }
        return min to max
    }

    private fun parseYDomain(root: JSONObject): Pair<Double?, Double?> {
        val (rangeMin, rangeMax) = rangePair(root, "yRange")
        var min = (num(root, "yMin") ?: rangeMin)
            ?.coerceIn(-COORD_LIMIT, COORD_LIMIT)
        var max = (num(root, "yMax") ?: rangeMax)
            ?.coerceIn(-COORD_LIMIT, COORD_LIMIT)
        if (min != null && max != null) {
            when {
                max < min -> {
                    // Reversed explicit domain is a model error: auto-fit.
                    min = null
                    max = null
                }
                max - min < MIN_WIDTH -> {
                    val center = (min + max) / 2
                    min = center - MIN_WIDTH / 2
                    max = center + MIN_WIDTH / 2
                }
            }
        }
        return min to max
    }

    private fun parseParams(array: JSONArray?): List<PlotParam> {
        if (array == null) return emptyList()
        val seen = mutableSetOf<String>()
        val out = mutableListOf<PlotParam>()
        for (i in 0 until array.length()) {
            if (out.size >= MAX_PARAMS) break
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (!PARAM_NAME.matches(name) || name in RESERVED_NAMES) continue
            if (!seen.add(name)) continue
            val rawMin = num(obj, "min") ?: continue
            val rawMax = num(obj, "max") ?: continue
            val min = rawMin.coerceIn(-COORD_LIMIT, COORD_LIMIT)
            val max = rawMax.coerceIn(-COORD_LIMIT, COORD_LIMIT)
            if (max - min < 1e-9) continue
            val value = (num(obj, "value") ?: (min + max) / 2)
                .coerceIn(min, max)
            val rawStep = num(obj, "step")
            val step = if (rawStep != null && rawStep > 0 && rawStep <= max - min) {
                rawStep
            } else {
                (max - min) / 100
            }
            out += PlotParam(name, min, max, value, step)
        }
        return out
    }

    private fun parseFunctions(
        array: JSONArray?,
        paramNames: Set<String>,
    ): List<PlotFunction> {
        if (array == null) return emptyList()
        val out = mutableListOf<PlotFunction>()
        for (i in 0 until array.length()) {
            if (out.size >= MAX_FUNCTIONS) break
            val obj = array.optJSONObject(i)
            val expr = when {
                obj != null -> obj.optString("expr").trim()
                    .ifBlank { obj.optString("expression").trim() }
                else -> array.optString(i).trim()
            }
            if (expr.isEmpty() || expr.length > ExprEvaluator.MAX_EXPR_CHARS) {
                continue
            }
            // Drop functions that do not compile (unknown identifier,
            // syntax error) instead of failing the whole plot.
            if (ExprEvaluator.compile(expr, paramNames) == null) continue
            val label = obj?.optString("label")?.trim()?.take(60)
                .orEmpty()
                .ifBlank { expr }
            out += PlotFunction(expr, label)
        }
        return out
    }

    private fun coord(obj: JSONObject, key: String): Double? =
        num(obj, key)?.coerceIn(-COORD_LIMIT, COORD_LIMIT)

    private fun parsePoints(array: JSONArray?): List<PlotPoint> {
        if (array == null) return emptyList()
        val out = mutableListOf<PlotPoint>()
        for (i in 0 until array.length()) {
            if (out.size >= MAX_POINTS) break
            val obj = array.optJSONObject(i) ?: continue
            val x = coord(obj, "x") ?: continue
            val y = coord(obj, "y") ?: continue
            out += PlotPoint(x, y, obj.optString("label").trim().take(60))
        }
        return out
    }

    private fun parseSegments(array: JSONArray?): List<PlotSegment> {
        if (array == null) return emptyList()
        val out = mutableListOf<PlotSegment>()
        for (i in 0 until array.length()) {
            if (out.size >= MAX_SEGMENTS) break
            val obj = array.optJSONObject(i) ?: continue
            val x1 = coord(obj, "x1") ?: continue
            val y1 = coord(obj, "y1") ?: continue
            val x2 = coord(obj, "x2") ?: continue
            val y2 = coord(obj, "y2") ?: continue
            out += PlotSegment(
                x1, y1, x2, y2,
                obj.optString("label").trim().take(60),
            )
        }
        return out
    }
}

// ===========================================================================
// Safe expression evaluator: recursive descent over a tiny grammar, compiled
// to a lambda tree. No reflection, no scripting engine, hard caps on length
// and nesting so model-authored text can never blow the stack.
//
// Grammar (loosest to tightest):
//   expr    := term (('+' | '-') term)*
//   term    := unary (('*' | '/' | <implicit>) unary)*
//   unary   := ('-' | '+') unary | power
//   power   := primary ('^' unary)?        // right-associative
//   primary := number | ident | func '(' expr ')' | '(' expr ')'
//
// Notes:
// - Power binds tighter than unary minus: -x^2 = -(x^2), x^-2 works,
//   2^3^2 = 2^(3^2) = 512. '**' is accepted as '^'.
// - Implicit multiplication by adjacency: 2x, 2(x+1), (x+1)(x-1), a x,
//   2sin(x). It has the same precedence as '*' and associates left, so
//   1/2x = (1/2)*x. A multi-letter identifier that is not a known name
//   splits into single letters when every letter is known (ax = a*x
//   when a is a parameter).
// - Identifiers: x, constants pi / π / e, declared parameters, and the
//   functions sin cos tan asin acos atan sqrt abs ln log log2 exp
//   (log is base 10, ln natural; functions require parentheses).
// - '×' '·' multiply, '÷' divides, '−' (U+2212) is a minus.
// - Unknown identifiers / syntax errors compile to null. Evaluation
//   never throws: non-finite results (1/0, sqrt(-1), overflow) are
//   normalized to NaN so renderers can break the curve there.
// ===========================================================================

private typealias ExprNode = (Double, Map<String, Double>) -> Double

object ExprEvaluator {

    const val MAX_EXPR_CHARS = 200
    private const val MAX_DEPTH = 32

    private val FUNCTION_NAMES = setOf(
        "sin", "cos", "tan", "asin", "acos", "atan",
        "sqrt", "abs", "ln", "log", "log2", "exp",
    )

    /**
     * Compiles [expr] to `(x, params) -> y`, or null when the expression
     * is invalid or references an identifier outside x / pi / e /
     * [paramNames] / the built-in functions.
     */
    fun compile(
        expr: String,
        paramNames: Set<String>,
    ): ((Double, Map<String, Double>) -> Double)? {
        val text = expr.trim()
        if (text.isEmpty() || text.length > MAX_EXPR_CHARS) return null
        val tokens = tokenize(text) ?: return null
        if (tokens.isEmpty()) return null
        val parser = Parser(tokens, paramNames)
        val node = parser.parseExpr(0) ?: return null
        if (!parser.atEnd()) return null
        return { x, params ->
            val result = node(x, params)
            if (result.isFinite()) result else Double.NaN
        }
    }

    // -- tokenizer ----------------------------------------------------------

    private sealed interface Token {
        data class Number(val value: Double) : Token
        data class Ident(val name: String) : Token
        data class Op(val symbol: Char) : Token
    }

    private fun tokenize(text: String): List<Token>? {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && text.getOrNull(i + 1)?.isDigit() == true) -> {
                    var j = i
                    while (j < text.length && (text[j].isDigit() || text[j] == '.')) j++
                    // Scientific notation only when e/E is followed by a
                    // digit (or sign+digit); otherwise e is Euler's number
                    // and multiplies implicitly (2e = 2*e).
                    if (j < text.length && (text[j] == 'e' || text[j] == 'E')) {
                        var k = j + 1
                        if (k < text.length && (text[k] == '+' || text[k] == '-')) k++
                        if (k < text.length && text[k].isDigit()) {
                            while (k < text.length && text[k].isDigit()) k++
                            j = k
                        }
                    }
                    val value = text.substring(i, j).toDoubleOrNull()
                        ?: return null
                    tokens += Token.Number(value)
                    i = j
                }
                c == 'π' -> {
                    tokens += Token.Ident("pi")
                    i++
                }
                c.isLetter() || c == '_' -> {
                    var j = i
                    while (j < text.length &&
                        (text[j].isLetterOrDigit() || text[j] == '_')
                    ) {
                        j++
                    }
                    tokens += Token.Ident(text.substring(i, j))
                    i = j
                }
                c == '*' && text.getOrNull(i + 1) == '*' -> {
                    tokens += Token.Op('^')
                    i += 2
                }
                c == '×' || c == '·' -> {
                    tokens += Token.Op('*')
                    i++
                }
                c == '÷' -> {
                    tokens += Token.Op('/')
                    i++
                }
                c == '−' -> {
                    tokens += Token.Op('-')
                    i++
                }
                c in "+-*/^()," -> {
                    tokens += Token.Op(c)
                    i++
                }
                else -> return null
            }
        }
        return tokens
    }

    // -- parser -------------------------------------------------------------

    private class Parser(
        private val tokens: List<Token>,
        private val paramNames: Set<String>,
    ) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= tokens.size

        private fun peek(): Token? = tokens.getOrNull(pos)

        private fun peekOp(): Char? = (peek() as? Token.Op)?.symbol

        private fun consumeOp(symbol: Char): Boolean {
            if (peekOp() != symbol) return false
            pos++
            return true
        }

        fun parseExpr(depth: Int): ExprNode? {
            if (depth > MAX_DEPTH) return null
            var left = parseTerm(depth) ?: return null
            while (true) {
                val op = peekOp()
                if (op != '+' && op != '-') return left
                pos++
                val right = parseTerm(depth) ?: return null
                val l = left
                left = if (op == '+') {
                    { x, p -> l(x, p) + right(x, p) }
                } else {
                    { x, p -> l(x, p) - right(x, p) }
                }
            }
        }

        private fun parseTerm(depth: Int): ExprNode? {
            var left = parseUnary(depth) ?: return null
            while (true) {
                val op = peekOp()
                val divide = when {
                    op == '*' -> false
                    op == '/' -> true
                    // Adjacent primary start = implicit multiplication.
                    peek() is Token.Number || peek() is Token.Ident ||
                        op == '(' -> false
                    else -> return left
                }
                if (op == '*' || op == '/') pos++
                val right = parseUnary(depth) ?: return null
                val l = left
                left = if (divide) {
                    { x, p -> l(x, p) / right(x, p) }
                } else {
                    { x, p -> l(x, p) * right(x, p) }
                }
            }
        }

        private fun parseUnary(depth: Int): ExprNode? {
            if (depth > MAX_DEPTH) return null
            return when {
                consumeOp('-') -> {
                    val inner = parseUnary(depth + 1) ?: return null
                    ({ x, p -> -inner(x, p) })
                }
                consumeOp('+') -> parseUnary(depth + 1)
                else -> parsePower(depth)
            }
        }

        private fun parsePower(depth: Int): ExprNode? {
            val base = parsePrimary(depth) ?: return null
            if (!consumeOp('^')) return base
            // Exponent is a unary so x^-2 parses; recursion through
            // parseUnary -> parsePower makes ^ right-associative.
            val exponent = parseUnary(depth + 1) ?: return null
            return { x, p -> base(x, p).pow(exponent(x, p)) }
        }

        private fun parsePrimary(depth: Int): ExprNode? {
            if (depth > MAX_DEPTH) return null
            return when (val token = peek()) {
                is Token.Number -> {
                    pos++
                    val value = token.value
                    ({ _, _ -> value })
                }
                is Token.Ident -> parseIdent(token.name, depth)
                is Token.Op -> {
                    if (token.symbol != '(') return null
                    pos++
                    val inner = parseExpr(depth + 1) ?: return null
                    if (!consumeOp(')')) return null
                    inner
                }
                null -> null
            }
        }

        private fun parseIdent(name: String, depth: Int): ExprNode? {
            // Built-in function: requires a parenthesized argument.
            if (name in FUNCTION_NAMES) {
                pos++
                if (!consumeOp('(')) return null
                val arg = parseExpr(depth + 1) ?: return null
                if (!consumeOp(')')) return null
                val fn = functionOf(name)
                return { x, p -> fn(arg(x, p)) }
            }
            val single = singleIdent(name)
            if (single != null) {
                pos++
                return single
            }
            // Split a multi-letter run into single letters when every
            // letter is known: ax = a*x, xy = x*y. Exact names above win,
            // so a parameter literally named "ab" is never split.
            if (name.length > 1) {
                val parts = name.map { singleIdent(it.toString()) }
                if (parts.all { it != null }) {
                    pos++
                    val nodes = parts.filterNotNull()
                    return { x, p ->
                        nodes.fold(1.0) { acc, node -> acc * node(x, p) }
                    }
                }
            }
            return null
        }

        /** Node for x / pi / e / a declared parameter, else null. */
        private fun singleIdent(name: String): ExprNode? = when {
            name == "x" -> ({ x, _ -> x })
            name == "pi" -> ({ _, _ -> PI })
            name == "e" -> ({ _, _ -> Math.E })
            name in paramNames -> ({ _, p -> p[name] ?: Double.NaN })
            else -> null
        }

        private fun functionOf(name: String): (Double) -> Double = when (name) {
            "sin" -> ::sin
            "cos" -> ::cos
            "tan" -> ::tan
            "asin" -> ::asin
            "acos" -> ::acos
            "atan" -> ::atan
            "sqrt" -> ::sqrt
            "abs" -> { v: Double -> abs(v) }
            "ln" -> ::ln
            "log" -> ::log10
            "log2" -> ::log2
            else -> ::exp
        }
    }
}
