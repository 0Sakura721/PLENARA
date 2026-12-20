package com.plenara.app

import com.plenara.app.agent.ExprEvaluator
import com.plenara.app.agent.PlotParser
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * plenara-plot parsing + expression evaluation. Robolectric supplies the
 * real org.json (mirrors BlockParserTest); the evaluator is pure Kotlin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlotTest {

    private fun eval(
        expr: String,
        x: Double = 0.0,
        params: Map<String, Double> = emptyMap(),
    ): Double {
        val fn = ExprEvaluator.compile(expr, params.keys)
        assertNotNull("should compile: $expr", fn)
        return fn!!(x, params)
    }

    // ---- evaluator: arithmetic & precedence ----

    @Test
    fun arithmeticPrecedence() {
        assertEquals(7.0, eval("1+2*3"), 1e-9)
        assertEquals(9.0, eval("(1+2)*3"), 1e-9)
        assertEquals(2.5, eval("10/4"), 1e-9)
        assertEquals(1.0, eval("10-3-3-3"), 1e-9)
        assertEquals(-5.0, eval("-(2+3)"), 1e-9)
        assertEquals(5.0, eval("--5"), 1e-9)
        assertEquals(3.0, eval("x+1", x = 2.0), 1e-9)
        assertEquals(1500.0, eval("1.5e3"), 1e-9)
        assertEquals(0.5, eval(".5"), 1e-9)
    }

    @Test
    fun powerIsRightAssociativeAndBindsTighterThanUnary() {
        assertEquals(512.0, eval("2^3^2"), 1e-9)
        assertEquals(-9.0, eval("-x^2", x = 3.0), 1e-9)
        assertEquals(9.0, eval("(-x)^2", x = 3.0), 1e-9)
        assertEquals(0.25, eval("x^-2", x = 2.0), 1e-9)
        assertEquals(8.0, eval("2**3"), 1e-9)
        assertEquals(18.0, eval("2x^2", x = 3.0), 1e-9)
    }

    @Test
    fun implicitMultiplication() {
        assertEquals(6.0, eval("2x", x = 3.0), 1e-9)
        assertEquals(8.0, eval("2(x+1)", x = 3.0), 1e-9)
        assertEquals(8.0, eval("(x+1)(x-1)", x = 3.0), 1e-9)
        assertEquals(6.0, eval("a x", x = 3.0, params = mapOf("a" to 2.0)), 1e-9)
        // Multi-letter run splits when every letter is known: ax = a*x.
        assertEquals(6.0, eval("ax", x = 3.0, params = mapOf("a" to 2.0)), 1e-9)
        assertEquals(6.0, eval("2ax", x = 3.0, params = mapOf("a" to 1.0)), 1e-9)
        // Implicit multiplication shares '*' precedence, left-associative.
        assertEquals(1.5, eval("1/2x", x = 3.0), 1e-9)
        assertEquals(2 * sin(1.0), eval("2sin(x)", x = 1.0), 1e-9)
    }

    @Test
    fun functionsAndConstants() {
        assertEquals(1.0, eval("sin(pi/2)"), 1e-9)
        assertEquals(1.0, eval("cos(0)"), 1e-9)
        assertEquals(0.0, eval("tan(0)"), 1e-9)
        assertEquals(PI / 2, eval("asin(1)"), 1e-9)
        assertEquals(0.0, eval("acos(1)"), 1e-9)
        assertEquals(PI / 4, eval("atan(1)"), 1e-9)
        assertEquals(3.0, eval("sqrt(9)"), 1e-9)
        assertEquals(3.0, eval("abs(-3)"), 1e-9)
        assertEquals(1.0, eval("ln(e)"), 1e-9)
        assertEquals(2.0, eval("log(100)"), 1e-9)
        assertEquals(3.0, eval("log2(8)"), 1e-9)
        assertEquals(Math.E, eval("exp(1)"), 1e-9)
        assertEquals(PI, eval("π"), 1e-9)
        assertEquals(6.0, eval("2×3"), 1e-9)
        assertEquals(2.0, eval("6÷3"), 1e-9)
    }

    @Test
    fun paramsAreLookedUpAndMissingParamIsNaN() {
        val fn = ExprEvaluator.compile("a*x+b", setOf("a", "b"))
        assertNotNull(fn)
        assertEquals(7.0, fn!!(3.0, mapOf("a" to 2.0, "b" to 1.0)), 1e-9)
        assertTrue(fn(3.0, mapOf("a" to 2.0)).isNaN())
    }

    @Test
    fun nonFiniteResultsBecomeNaN() {
        assertTrue(eval("1/0").isNaN())
        assertTrue(eval("0/0").isNaN())
        assertTrue(eval("sqrt(-1)").isNaN())
        assertTrue(eval("ln(-1)").isNaN())
        assertTrue(eval("exp(10000)").isNaN())
    }

    @Test
    fun invalidExpressionsDoNotCompile() {
        val invalid = listOf(
            "", "   ", "2+", "(x+1", "x+1)", "foo(x)", "y+1", "sin x",
            "sin()", "2..3", "x^^2", "@", "x,", "a+1",
        )
        for (expr in invalid) {
            assertNull("should not compile: $expr", ExprEvaluator.compile(expr, emptySet()))
        }
        // Length cap.
        assertNull(ExprEvaluator.compile("1+".repeat(120) + "1", emptySet()))
        // Nesting cap.
        val deep = "(".repeat(40) + "x" + ")".repeat(40)
        assertNull(ExprEvaluator.compile(deep, emptySet()))
        val shallow = "(".repeat(10) + "x" + ")".repeat(10)
        assertNotNull(ExprEvaluator.compile(shallow, emptySet()))
    }

    // ---- parser ----

    @Test
    fun parseValidPlot() {
        val plot = PlotParser.parse(
            """
            {"title":"抛物线","xMin":-5,"xMax":5,
             "functions":[{"expr":"a*x^2","label":"y=a·x²"}],
             "points":[{"x":0,"y":0,"label":"顶点"}],
             "segments":[{"x1":-1,"y1":1,"x2":1,"y2":1,"label":"弦"}],
             "params":[{"name":"a","min":-3,"max":3,"value":1,"step":0.1}]}
            """.trimIndent(),
        )
        assertNotNull(plot)
        assertEquals("抛物线", plot!!.title)
        assertEquals(-5.0, plot.xMin, 1e-9)
        assertEquals(5.0, plot.xMax, 1e-9)
        assertNull(plot.yMin)
        assertNull(plot.yMax)
        assertEquals(1, plot.functions.size)
        assertEquals("a*x^2", plot.functions[0].expr)
        assertEquals(1, plot.points.size)
        assertEquals(1, plot.segments.size)
        assertEquals(1, plot.params.size)
        assertEquals(0.1, plot.params[0].step, 1e-9)
    }

    @Test
    fun parseDefaultsAndRangeForms() {
        val plot = PlotParser.parse("""{"functions":["sin(x)"]}""")
        assertNotNull(plot)
        assertEquals(-10.0, plot!!.xMin, 1e-9)
        assertEquals(10.0, plot.xMax, 1e-9)
        // String function form; label defaults to the expression.
        assertEquals("sin(x)", plot.functions[0].label)

        val ranged = PlotParser.parse(
            """{"xRange":[0,6.28],"yRange":[-1.5,1.5],"functions":["cos(x)"]}""",
        )
        assertEquals(0.0, ranged!!.xMin, 1e-9)
        assertEquals(6.28, ranged.xMax, 1e-9)
        assertEquals(-1.5, ranged.yMin!!, 1e-9)
        assertEquals(1.5, ranged.yMax!!, 1e-9)
    }

    @Test
    fun parseClampsDomainsAndParams() {
        // Reversed x domain falls back to the default window.
        val reversed = PlotParser.parse(
            """{"xMin":5,"xMax":-5,"functions":["x"]}""",
        )
        assertEquals(-10.0, reversed!!.xMin, 1e-9)
        assertEquals(10.0, reversed.xMax, 1e-9)

        // Reversed y domain becomes auto-fit.
        val reversedY = PlotParser.parse(
            """{"yMin":5,"yMax":-5,"functions":["x"]}""",
        )
        assertNull(reversedY!!.yMin)
        assertNull(reversedY.yMax)

        // Param value clamped into range; bad step falls back to range/100.
        val clamped = PlotParser.parse(
            """{"functions":["a*x"],"params":[
                {"name":"a","min":0,"max":2,"value":99,"step":-1}]}""",
        )
        assertEquals(2.0, clamped!!.params[0].value, 1e-9)
        assertEquals(0.02, clamped.params[0].step, 1e-9)

        // Missing value defaults to the midpoint.
        val midpoint = PlotParser.parse(
            """{"functions":["a*x"],"params":[{"name":"a","min":0,"max":4}]}""",
        )
        assertEquals(2.0, midpoint!!.params[0].value, 1e-9)
    }

    @Test
    fun parseCapsCollectionsAndDropsBadEntries() {
        val manyFunctions = (1..8).joinToString(",") { """{"expr":"x+$it"}""" }
        val capped = PlotParser.parse("""{"functions":[$manyFunctions]}""")
        assertEquals(6, capped!!.functions.size)

        val manyPoints = (1..30).joinToString(",") { """{"x":$it,"y":$it}""" }
        val cappedPoints = PlotParser.parse("""{"points":[$manyPoints]}""")
        assertEquals(24, cappedPoints!!.points.size)

        // Invalid expression dropped, valid sibling kept; reserved /
        // duplicate / degenerate params dropped.
        val mixed = PlotParser.parse(
            """{"functions":[{"expr":"foo(x)"},{"expr":"x"}],
               "params":[{"name":"x","min":0,"max":1},
                         {"name":"a","min":0,"max":1},
                         {"name":"a","min":0,"max":2},
                         {"name":"b","min":1,"max":1}]}""",
        )
        assertEquals(1, mixed!!.functions.size)
        assertEquals(listOf("a"), mixed.params.map { it.name })
    }

    @Test
    fun parseMalformedReturnsNull() {
        assertNull(PlotParser.parse(""))
        assertNull(PlotParser.parse("not json"))
        assertNull(PlotParser.parse("[]"))
        assertNull(PlotParser.parse("{}"))
        assertNull(PlotParser.parse("""{"title":"只有标题"}"""))
        assertNull(PlotParser.parse("""{"functions":[{"expr":"foo(x)"}]}"""))
        assertNull(PlotParser.parse("""{"functions":[""" ))
        // Points-only plot is drawable.
        assertNotNull(PlotParser.parse("""{"points":[{"x":1,"y":2}]}"""))
    }
}
