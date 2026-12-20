package com.plenara.app

import com.plenara.app.agent.SimParser
import com.plenara.app.agent.SimPhysics
import kotlin.math.PI
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * plenara-sim parsing + physics. Robolectric supplies the real org.json
 * (mirrors PlotTest); the physics functions are pure Kotlin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SimTest {

    // ---- physics: projectile ----

    @Test
    fun projectileFormulas() {
        // v0=20, 45°, g=10: range = v0²/g = 40, height = (v0/√2)²/2g = 10.
        assertEquals(40.0, SimPhysics.projectileRange(20.0, 45.0, 10.0), 1e-9)
        assertEquals(10.0, SimPhysics.projectileMaxHeight(20.0, 45.0, 10.0), 1e-9)
        assertEquals(
            2 * 20 * sqrt(0.5) / 10,
            SimPhysics.projectileFlightTime(20.0, 45.0, 10.0),
            1e-9,
        )
        // 30° and 60° give the same range (sin 60 = sin 120).
        assertEquals(
            SimPhysics.projectileRange(20.0, 30.0, 9.8),
            SimPhysics.projectileRange(20.0, 60.0, 9.8),
            1e-9,
        )
        // Position at landing time is (range, 0); past it stays clamped.
        val flight = SimPhysics.projectileFlightTime(20.0, 45.0, 10.0)
        val (x, y) = SimPhysics.projectilePosition(20.0, 45.0, 10.0, flight + 5)
        assertEquals(40.0, x, 1e-9)
        assertEquals(0.0, y, 1e-9)
        // Degenerate g never yields Infinity.
        assertTrue(SimPhysics.projectileRange(20.0, 45.0, 0.0).isFinite())
    }

    // ---- physics: pendulum / spring ----

    @Test
    fun pendulumFormulas() {
        // L=1, g=π² => T=2 s exactly.
        assertEquals(2.0, SimPhysics.pendulumPeriod(1.0, PI * PI), 1e-9)
        assertEquals(0.5, SimPhysics.pendulumFrequency(1.0, PI * PI), 1e-9)
        // Released from 60°, L=1, g=10: vmax = sqrt(2*10*(1-cos60)) = sqrt(10).
        assertEquals(
            sqrt(10.0),
            SimPhysics.pendulumMaxSpeed(1.0, 60.0, 10.0),
            1e-9,
        )
        // At release all potential; at bottom all kinetic.
        val (kTop, pTop) = SimPhysics.pendulumEnergyFractions(60.0, 60.0)
        assertEquals(0.0, kTop, 1e-9)
        assertEquals(1.0, pTop, 1e-9)
        val (kBottom, pBottom) = SimPhysics.pendulumEnergyFractions(0.0, 60.0)
        assertEquals(1.0, kBottom, 1e-9)
        assertEquals(0.0, pBottom, 1e-9)
        assertEquals(
            40.0,
            SimPhysics.pendulumAngleAt(1.0, 40.0, 9.8, 0.0),
            1e-9,
        )
    }

    @Test
    fun springFormulas() {
        // m=1, k=4π² => T=1 s, ω=2π.
        assertEquals(1.0, SimPhysics.springPeriod(1.0, 4 * PI * PI), 1e-9)
        assertEquals(
            2 * PI,
            SimPhysics.springAngularFrequency(1.0, 4 * PI * PI),
            1e-9,
        )
        // a_max = kA/m = 50*0.4/2 = 10.
        assertEquals(
            10.0,
            SimPhysics.springMaxAcceleration(50.0, 2.0, 0.4),
            1e-9,
        )
        assertEquals(
            0.4,
            SimPhysics.springDisplacement(1.0, 50.0, 0.4, 0.0),
            1e-9,
        )
    }

    // ---- physics: circuit / optics / wave ----

    @Test
    fun circuitFormulas() {
        val series = SimPhysics.circuit(12.0, 10.0, 20.0, parallel = false)
        assertEquals(30.0, series.totalResistance, 1e-9)
        assertEquals(0.4, series.totalCurrent, 1e-9)
        assertEquals(4.0, series.voltage1, 1e-9)
        assertEquals(8.0, series.voltage2, 1e-9)
        assertEquals(1.6, series.power1, 1e-9)
        assertEquals(3.2, series.power2, 1e-9)
        assertEquals(4.8, series.totalPower, 1e-9)

        val parallel = SimPhysics.circuit(12.0, 10.0, 20.0, parallel = true)
        assertEquals(20.0 / 3, parallel.totalResistance, 1e-9)
        assertEquals(1.2, parallel.current1, 1e-9)
        assertEquals(0.6, parallel.current2, 1e-9)
        assertEquals(1.8, parallel.totalCurrent, 1e-9)
        assertEquals(12.0, parallel.voltage1, 1e-9)
        assertEquals(14.4, parallel.power1, 1e-9)
        assertEquals(21.6, parallel.totalPower, 1e-9)
    }

    @Test
    fun opticsFormulas() {
        // f=10, do=30 (>2f): di=15, m=-0.5, real inverted diminished.
        val far = SimPhysics.optics(10.0, 30.0)
        assertEquals(15.0, far.imageDistance, 1e-9)
        assertEquals(-0.5, far.magnification, 1e-9)
        assertEquals("实像 · 倒立 · 缩小", far.nature)
        // do=15 (f<do<2f): di=30, m=-2, real inverted magnified.
        val near = SimPhysics.optics(10.0, 15.0)
        assertEquals(30.0, near.imageDistance, 1e-9)
        assertEquals(-2.0, near.magnification, 1e-9)
        assertEquals("实像 · 倒立 · 放大", near.nature)
        // do=5 (<f): di=-10, m=+2, virtual upright magnified.
        val inside = SimPhysics.optics(10.0, 5.0)
        assertEquals(-10.0, inside.imageDistance, 1e-9)
        assertEquals(2.0, inside.magnification, 1e-9)
        assertEquals("虚像 · 正立 · 放大", inside.nature)
        // Object at focus: no image.
        val atFocus = SimPhysics.optics(10.0, 10.0)
        assertTrue(atFocus.imageDistance.isNaN())
        assertTrue(atFocus.nature.contains("无穷远"))
        // Concave lens always virtual upright diminished.
        val concave = SimPhysics.optics(-10.0, 30.0)
        assertEquals(-7.5, concave.imageDistance, 1e-9)
        assertEquals("虚像 · 正立 · 缩小", concave.nature)
    }

    @Test
    fun waveFormulas() {
        assertEquals(2.0, SimPhysics.waveSpeed(4.0, 0.5), 1e-9)
        assertEquals(2.0, SimPhysics.wavePeriod(0.5), 1e-9)
        assertTrue(SimPhysics.wavePeriod(0.0).isNaN())
        // y = A sin(2π(x/λ − ft)): crest at x=λ/4, t=0.
        assertEquals(
            1.5,
            SimPhysics.waveY(1.5, 4.0, 0.5, x = 1.0, t = 0.0),
            1e-9,
        )
        // One period later the same point repeats.
        assertEquals(
            SimPhysics.waveY(1.5, 4.0, 0.5, x = 0.7, t = 0.3),
            SimPhysics.waveY(1.5, 4.0, 0.5, x = 0.7, t = 2.3),
            1e-9,
        )
    }

    // ---- parser: defaults, aliases, clamps ----

    @Test
    fun parserFillsDefaults() {
        val spec = SimParser.parse("""{"kind":"projectile"}""")
        assertNotNull(spec)
        assertEquals("斜抛运动", spec!!.title)
        assertEquals(listOf("v0", "angle", "g"), spec.params.map { it.name })
        assertEquals(20.0, spec.params[0].value, 1e-9)
        assertEquals("m/s", spec.params[0].unit)
    }

    @Test
    fun parserClampsValuesAndDomains() {
        val spec = SimParser.parse(
            """
            {"kind":"projectile","params":[
              {"name":"v0","min":0,"max":10000,"value":99999,"step":-1},
              {"name":"angle","min":0,"max":180,"value":120},
              {"name":"g","min":0,"max":50,"value":0}
            ]}
            """.trimIndent(),
        )
        assertNotNull(spec)
        val byName = spec!!.params.associateBy { it.name }
        // Domain ceilings: v0 <= 500, angle <= 90, g >= 0.1.
        assertEquals(500.0, byName.getValue("v0").max, 1e-9)
        assertEquals(500.0, byName.getValue("v0").value, 1e-9)
        assertTrue(byName.getValue("v0").step > 0)
        assertEquals(90.0, byName.getValue("angle").value, 1e-9)
        assertEquals(0.1, byName.getValue("g").value, 1e-9)
    }

    @Test
    fun parserCanonicalizesAliasesAndShorthand() {
        val aliased = SimParser.parse(
            """{"kind":"projectile","params":{"velocity":25,"theta":30}}""",
        )
        assertNotNull(aliased)
        val aliasedByName = aliased!!.params.associateBy { it.name }
        assertEquals(25.0, aliasedByName.getValue("v0").value, 1e-9)
        assertEquals(30.0, aliasedByName.getValue("angle").value, 1e-9)

        val shorthand = SimParser.parse(
            """{"kind":"optics","focal":8,"objectDistance":24}""",
        )
        assertNotNull(shorthand)
        assertEquals(8.0, shorthand!!.params[0].value, 1e-9)
        assertEquals(24.0, shorthand.params[1].value, 1e-9)

        val circuit = SimParser.parse("""{"kind":"parallel-circuit"}""")
        assertEquals("circuit-parallel", circuit!!.kind)
    }

    @Test
    fun parserCustomAndDegradation() {
        val custom = SimParser.parse(
            """
            {"kind":"custom","title":"行波","expr":"a*sin(x - t)",
             "params":[{"name":"a","min":0,"max":3,"value":1.5,"step":0.1}]}
            """.trimIndent(),
        )
        assertNotNull(custom)
        assertEquals("a*sin(x - t)", custom!!.expr)
        assertEquals(listOf("a"), custom.params.map { it.name })

        // Unknown kind with a valid expr degrades to custom.
        val degraded = SimParser.parse(
            """{"kind":"quantum","expr":"sin(x+t)"}""",
        )
        assertEquals("custom", degraded!!.kind)

        // Unknown kind without expr, malformed JSON, bad expr: null.
        assertNull(SimParser.parse("""{"kind":"quantum"}"""))
        assertNull(SimParser.parse("not json"))
        assertNull(SimParser.parse(""))
        assertNull(SimParser.parse("""{"kind":"custom"}"""))
        assertNull(
            SimParser.parse("""{"kind":"custom","expr":"sin(unknownVar)"}"""),
        )
        assertNull(SimParser.parse("""{"kind":"custom","expr":"x +"}"""))
    }

    @Test
    fun parserKeepsNoteAndTitle() {
        val spec = SimParser.parse(
            """{"kind":"wave","title":"驻波观察","note":"把第二列波振幅调到与第一列相同"}""",
        )
        assertNotNull(spec)
        assertEquals("驻波观察", spec!!.title)
        assertEquals("把第二列波振幅调到与第一列相同", spec.note)
        assertEquals(
            listOf("amplitude", "wavelength", "frequency", "amplitude2"),
            spec.params.map { it.name },
        )
    }
}
