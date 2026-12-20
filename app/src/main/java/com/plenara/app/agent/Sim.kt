package com.plenara.app.agent

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

// ===========================================================================
// plenara-sim: interactive physics experiment block (model-authored JSON).
//
// Block body schema:
//   {
//     "title": "斜抛运动",
//     "kind": "projectile",          // projectile|pendulum|spring|circuit|
//                                    // circuit-series|circuit-parallel|
//                                    // optics|wave|custom
//     "params": [
//       {"name":"v0","label":"初速度","min":1,"max":50,"value":20,
//        "step":0.5,"unit":"m/s"}
//     ],
//     "expr": "a*sin(x - t)",        // custom only: y = f(x, t)
//     "note": "观察射程随角度的变化"
//   }
//
// Robustness contract (mirrors plenara-plot): missing params fall back to
// per-kind defaults, common aliases are canonicalized (velocity->v0,
// theta->angle, U->voltage, f->focal for optics, lambda->wavelength...),
// values/ranges/steps are clamped into physical domains, shorthand forms
// ("params" as an object map, or top-level numeric fields) are accepted,
// an unknown kind degrades to custom when a valid expr is present, and
// anything malformed parses to null so the caller falls back to a code
// block (or a streaming placeholder while the JSON is incomplete).
// ===========================================================================

data class SimParam(
    val name: String,
    val label: String,
    val min: Double,
    val max: Double,
    val value: Double,
    val step: Double,
    val unit: String = "",
)

data class SimSpec(
    val title: String,
    val kind: String,
    val params: List<SimParam>,
    val expr: String? = null,
    val note: String = "",
)

object SimParser {

    private const val MAX_BODY_CHARS = 32_768
    private const val MAX_PARAMS = 8
    private const val COORD_LIMIT = 1e6
    private val PARAM_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val RESERVED_NAMES = setOf(
        "x", "pi", "e",
        "sin", "cos", "tan", "asin", "acos", "atan",
        "sqrt", "abs", "ln", "log", "log2", "exp",
    )

    val KNOWN_KINDS = setOf(
        "projectile", "pendulum", "spring",
        "circuit", "circuit-series", "circuit-parallel",
        "optics", "wave", "custom",
    )

    private val KIND_ALIASES = mapOf(
        "projectile-motion" to "projectile",
        "throw" to "projectile",
        "oblique-throw" to "projectile",
        "simple-pendulum" to "pendulum",
        "spring-oscillator" to "spring",
        "harmonic" to "spring",
        "series-circuit" to "circuit-series",
        "parallel-circuit" to "circuit-parallel",
        "lens" to "optics",
        "thin-lens" to "optics",
        "convex-lens" to "optics",
        "waves" to "wave",
        "superposition" to "wave",
        "function" to "custom",
        "expression" to "custom",
    )

    /** Alias -> canonical param name, per kind family ("" = any kind). */
    private val PARAM_ALIASES: Map<String, Map<String, String>> = mapOf(
        "projectile" to mapOf(
            "velocity" to "v0", "speed" to "v0",
            "initialVelocity" to "v0", "v" to "v0",
            "theta" to "angle", "launchAngle" to "angle",
            "gravity" to "g",
        ),
        "pendulum" to mapOf(
            "L" to "length", "ropeLength" to "length",
            "theta" to "angle0", "angle" to "angle0",
            "initialAngle" to "angle0", "gravity" to "g",
        ),
        "spring" to mapOf(
            "springConstant" to "k", "stiffness" to "k",
            "m" to "mass", "A" to "amplitude", "amp" to "amplitude",
        ),
        "circuit" to mapOf(
            "U" to "voltage", "V" to "voltage", "emf" to "voltage",
            "r1" to "R1", "r2" to "R2",
        ),
        "optics" to mapOf(
            "f" to "focal", "focalLength" to "focal",
            "do" to "objectDistance", "u" to "objectDistance",
            "objectDist" to "objectDistance", "distance" to "objectDistance",
        ),
        "wave" to mapOf(
            "A" to "amplitude", "amp" to "amplitude",
            "lambda" to "wavelength", "freq" to "frequency",
            "f" to "frequency",
            "A2" to "amplitude2", "amp2" to "amplitude2",
            "secondAmplitude" to "amplitude2",
        ),
    )

    /** Physical domain clamp per canonical param: (floor, ceiling). */
    private val DOMAINS = mapOf(
        "v0" to (0.0 to 500.0),
        "angle" to (0.0 to 90.0),
        "angle0" to (0.0 to 85.0),
        "g" to (0.1 to 100.0),
        "length" to (0.05 to 20.0),
        "k" to (0.1 to 5000.0),
        "mass" to (0.01 to 200.0),
        "amplitude" to (0.0 to 100.0),
        "amplitude2" to (0.0 to 100.0),
        "voltage" to (0.0 to 1000.0),
        "R1" to (0.1 to 100_000.0),
        "R2" to (0.1 to 100_000.0),
        "focal" to (-200.0 to 200.0),
        "objectDistance" to (0.1 to 500.0),
        "wavelength" to (0.1 to 100.0),
        "frequency" to (0.0 to 100.0),
        "parallel" to (0.0 to 1.0),
        "mode" to (0.0 to 1.0),
    )

    private fun defaults(kind: String): List<SimParam> = when (kind) {
        "projectile" -> listOf(
            SimParam("v0", "初速度", 1.0, 50.0, 20.0, 0.5, "m/s"),
            SimParam("angle", "抛射角", 0.0, 90.0, 45.0, 1.0, "°"),
            SimParam("g", "重力加速度", 1.0, 25.0, 9.8, 0.1, "m/s²"),
        )
        "pendulum" -> listOf(
            SimParam("length", "摆长", 0.2, 3.0, 1.0, 0.05, "m"),
            SimParam("angle0", "初始摆角", 5.0, 80.0, 40.0, 1.0, "°"),
            SimParam("g", "重力加速度", 1.0, 25.0, 9.8, 0.1, "m/s²"),
        )
        "spring" -> listOf(
            SimParam("k", "劲度系数", 5.0, 200.0, 50.0, 1.0, "N/m"),
            SimParam("mass", "质量", 0.1, 5.0, 1.0, 0.1, "kg"),
            SimParam("amplitude", "振幅", 0.05, 1.0, 0.4, 0.01, "m"),
        )
        "circuit", "circuit-series", "circuit-parallel" -> listOf(
            SimParam("voltage", "电源电压", 1.0, 24.0, 12.0, 0.5, "V"),
            SimParam("R1", "电阻 R1", 1.0, 100.0, 10.0, 1.0, "Ω"),
            SimParam("R2", "电阻 R2", 1.0, 100.0, 20.0, 1.0, "Ω"),
        )
        "optics" -> listOf(
            SimParam("focal", "焦距", 2.0, 30.0, 10.0, 0.5, "cm"),
            SimParam("objectDistance", "物距", 2.0, 60.0, 30.0, 0.5, "cm"),
        )
        "wave" -> listOf(
            SimParam("amplitude", "振幅", 0.1, 3.0, 1.0, 0.1, ""),
            SimParam("wavelength", "波长", 1.0, 12.0, 4.0, 0.1, "m"),
            SimParam("frequency", "频率", 0.1, 3.0, 0.5, 0.05, "Hz"),
            SimParam("amplitude2", "第二列波振幅", 0.0, 3.0, 0.5, 0.1, ""),
        )
        else -> emptyList()
    }

    private fun defaultTitle(kind: String): String = when (kind) {
        "projectile" -> "斜抛运动"
        "pendulum" -> "单摆"
        "spring" -> "弹簧振子"
        "circuit", "circuit-series" -> "串联电路"
        "circuit-parallel" -> "并联电路"
        "optics" -> "透镜成像"
        "wave" -> "波的叠加"
        else -> "互动实验"
    }

    fun parse(json: String): SimSpec? {
        val text = json.trim()
        if (text.isEmpty() || text.length > MAX_BODY_CHARS) return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null

        val rawKind = root.optString("kind").trim().lowercase()
            .ifBlank { root.optString("type").trim().lowercase() }
        val expr = root.optString("expr").trim()
            .ifBlank { root.optString("expression").trim() }
            .takeIf { it.isNotEmpty() && it.length <= ExprEvaluator.MAX_EXPR_CHARS }
        var kind = KIND_ALIASES[rawKind] ?: rawKind
        if (kind !in KNOWN_KINDS) {
            // Unknown kind: only salvageable as a custom curve.
            if (expr == null) return null
            kind = "custom"
        }

        val provided = parseProvidedParams(root, kind)
        val params = mergeWithDefaults(kind, provided)
        if (kind == "custom") {
            if (expr == null) return null
            val names = params.map { it.name }.toSet() + "t"
            if (ExprEvaluator.compile(expr, names) == null) return null
        }

        return SimSpec(
            title = root.optString("title").trim().take(80)
                .ifBlank { defaultTitle(kind) },
            kind = kind,
            params = params,
            expr = expr,
            note = root.optString("note").trim().take(300),
        )
    }

    private fun familyOf(kind: String): String =
        if (kind.startsWith("circuit")) "circuit" else kind

    private fun canonicalName(kind: String, raw: String): String {
        val aliases = PARAM_ALIASES[familyOf(kind)].orEmpty()
        return aliases[raw] ?: raw
    }

    private fun num(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optDouble(key, Double.NaN).takeIf { it.isFinite() }
    }

    /**
     * Params explicitly given by the model: array form, object-map form,
     * plus top-level numeric shorthand for canonical names. Later forms
     * only fill names not already seen (array wins).
     */
    private fun parseProvidedParams(
        root: JSONObject,
        kind: String,
    ): List<SimParam> {
        val out = mutableListOf<SimParam>()
        val seen = mutableSetOf<String>()

        fun add(param: SimParam) {
            if (out.size >= MAX_PARAMS) return
            if (!seen.add(param.name)) return
            out += clampParam(param)
        }

        val array: JSONArray? = root.optJSONArray("params")
        if (array != null) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val rawName = obj.optString("name").trim()
                if (!PARAM_NAME.matches(rawName)) continue
                val name = canonicalName(kind, rawName)
                if (name in RESERVED_NAMES) continue
                // t is the animation clock in custom exprs, never a slider.
                if (kind == "custom" && name == "t") continue
                val fallback = defaults(kind).firstOrNull { it.name == name }
                var min = num(obj, "min") ?: fallback?.min ?: 0.0
                var max = num(obj, "max") ?: fallback?.max ?: 10.0
                if (max < min) {
                    val swap = min; min = max; max = swap
                }
                if (max - min < 1e-9) max = min + 1.0
                val value = num(obj, "value") ?: num(obj, "default")
                    ?: fallback?.value ?: (min + max) / 2
                val step = num(obj, "step") ?: fallback?.step
                    ?: (max - min) / 100
                add(
                    SimParam(
                        name = name,
                        label = obj.optString("label").trim().take(40)
                            .ifBlank { fallback?.label ?: name },
                        min = min,
                        max = max,
                        value = value,
                        step = step,
                        unit = obj.optString("unit").trim().take(16)
                            .ifBlank { fallback?.unit ?: "" },
                    ),
                )
            }
        }

        val map = root.optJSONObject("params")
        if (map != null) {
            val keys = map.keys()
            while (keys.hasNext()) {
                val rawName = keys.next()
                if (!PARAM_NAME.matches(rawName)) continue
                val name = canonicalName(kind, rawName)
                if (name in RESERVED_NAMES) continue
                if (kind == "custom" && name == "t") continue
                val value = num(map, rawName) ?: continue
                val fallback = defaults(kind).firstOrNull { it.name == name }
                add(
                    SimParam(
                        name = name,
                        label = fallback?.label ?: name,
                        min = fallback?.min ?: minOf(0.0, value * 2),
                        max = fallback?.max ?: maxOf(10.0, value * 2),
                        value = value,
                        step = fallback?.step ?: 0.1,
                        unit = fallback?.unit ?: "",
                    ),
                )
            }
        }

        // Top-level shorthand: {"kind":"projectile","v0":25,"angle":30}
        for (fallback in defaults(kind)) {
            val value = num(root, fallback.name) ?: continue
            add(fallback.copy(value = value))
        }
        return out
    }

    /** Provided params first (model order), missing defaults appended. */
    private fun mergeWithDefaults(
        kind: String,
        provided: List<SimParam>,
    ): List<SimParam> {
        if (kind == "custom") return provided.take(MAX_PARAMS)
        val providedNames = provided.map { it.name }.toSet()
        val merged = provided.toMutableList()
        for (fallback in defaults(kind)) {
            if (fallback.name !in providedNames &&
                merged.size < MAX_PARAMS
            ) {
                merged += fallback
            }
        }
        return merged
    }

    /** Clamp range/value/step into the physical domain of known params. */
    private fun clampParam(param: SimParam): SimParam {
        val domain = DOMAINS[param.name]
        var min = param.min.coerceIn(-COORD_LIMIT, COORD_LIMIT)
        var max = param.max.coerceIn(-COORD_LIMIT, COORD_LIMIT)
        if (domain != null) {
            min = min.coerceIn(domain.first, domain.second)
            max = max.coerceIn(domain.first, domain.second)
        }
        if (max - min < 1e-9) {
            // Degenerate after clamping: widen inside the domain if any.
            if (domain != null) {
                min = domain.first
                max = domain.second
            } else {
                max = min + 1.0
            }
        }
        val value = param.value.coerceIn(min, max)
        val step = if (param.step.isFinite() && param.step > 0 &&
            param.step <= max - min
        ) {
            param.step
        } else {
            (max - min) / 100
        }
        return param.copy(min = min, max = max, value = value, step = step)
    }
}

// ===========================================================================
// Pure physics. Every function guards its denominators / domains so a
// slider at an extreme can never produce Infinity in a readout (NaN only
// where the quantity is genuinely undefined, e.g. image at infinity).
// Angles are degrees at this boundary (what the sliders show).
// ===========================================================================

data class SimCircuitResult(
    val totalResistance: Double,
    val totalCurrent: Double,
    val current1: Double,
    val current2: Double,
    val voltage1: Double,
    val voltage2: Double,
    val power1: Double,
    val power2: Double,
    val totalPower: Double,
)

data class SimOpticsResult(
    /** Signed image distance; NaN = image at infinity (object at focus). */
    val imageDistance: Double,
    /** Signed magnification m = -di/do; negative = inverted. */
    val magnification: Double,
    /** 成像性质， e.g. "实像 · 倒立 · 放大". */
    val nature: String,
)

object SimPhysics {

    private fun positive(value: Double, floor: Double): Double =
        if (value.isFinite()) maxOf(value, floor) else floor

    // -- projectile ---------------------------------------------------------

    fun projectileRange(v0: Double, angleDeg: Double, g: Double): Double {
        val gg = positive(g, 0.1)
        return v0 * v0 * sin(2 * Math.toRadians(angleDeg)) / gg
    }

    fun projectileMaxHeight(v0: Double, angleDeg: Double, g: Double): Double {
        val vy = v0 * sin(Math.toRadians(angleDeg))
        return vy * vy / (2 * positive(g, 0.1))
    }

    fun projectileFlightTime(v0: Double, angleDeg: Double, g: Double): Double =
        2 * v0 * sin(Math.toRadians(angleDeg)) / positive(g, 0.1)

    /** Position at time t (clamped to the flight), x right / y up. */
    fun projectilePosition(
        v0: Double,
        angleDeg: Double,
        g: Double,
        t: Double,
    ): Pair<Double, Double> {
        val rad = Math.toRadians(angleDeg)
        val gg = positive(g, 0.1)
        val tt = t.coerceIn(0.0, projectileFlightTime(v0, angleDeg, g)
            .coerceAtLeast(0.0))
        return (v0 * cos(rad) * tt) to
            (v0 * sin(rad) * tt - 0.5 * gg * tt * tt)
    }

    fun projectileVelocity(
        v0: Double,
        angleDeg: Double,
        g: Double,
        t: Double,
    ): Pair<Double, Double> {
        val rad = Math.toRadians(angleDeg)
        return (v0 * cos(rad)) to
            (v0 * sin(rad) - positive(g, 0.1) * t.coerceAtLeast(0.0))
    }

    // -- pendulum (small-angle period; energy split is exact in theta) -----

    fun pendulumPeriod(length: Double, g: Double): Double =
        2 * PI * sqrt(positive(length, 0.01) / positive(g, 0.1))

    fun pendulumFrequency(length: Double, g: Double): Double =
        1.0 / pendulumPeriod(length, g)

    /** Speed at the lowest point, from energy conservation. */
    fun pendulumMaxSpeed(
        length: Double,
        angle0Deg: Double,
        g: Double,
    ): Double {
        val drop = positive(length, 0.01) *
            (1 - cos(Math.toRadians(angle0Deg)))
        return sqrt(2 * positive(g, 0.1) * drop)
    }

    /** Swing angle at time t (harmonic approximation). */
    fun pendulumAngleAt(
        length: Double,
        angle0Deg: Double,
        g: Double,
        t: Double,
    ): Double {
        val omega = sqrt(positive(g, 0.1) / positive(length, 0.01))
        return angle0Deg * cos(omega * t)
    }

    /**
     * (kinetic, potential) fractions of total mechanical energy at swing
     * angle [angleDeg], potential zero at the lowest point.
     */
    fun pendulumEnergyFractions(
        angleDeg: Double,
        angle0Deg: Double,
    ): Pair<Double, Double> {
        val total = 1 - cos(Math.toRadians(angle0Deg))
        if (total <= 1e-12) return 0.0 to 1.0
        val potential = ((1 - cos(Math.toRadians(angleDeg))) / total)
            .coerceIn(0.0, 1.0)
        return (1 - potential) to potential
    }

    // -- spring oscillator ----------------------------------------------------

    fun springPeriod(mass: Double, k: Double): Double =
        2 * PI * sqrt(positive(mass, 0.01) / positive(k, 0.1))

    fun springAngularFrequency(mass: Double, k: Double): Double =
        sqrt(positive(k, 0.1) / positive(mass, 0.01))

    fun springMaxAcceleration(
        k: Double,
        mass: Double,
        amplitude: Double,
    ): Double = positive(k, 0.1) * abs(amplitude) / positive(mass, 0.01)

    fun springMaxSpeed(mass: Double, k: Double, amplitude: Double): Double =
        abs(amplitude) * springAngularFrequency(mass, k)

    fun springDisplacement(
        mass: Double,
        k: Double,
        amplitude: Double,
        t: Double,
    ): Double = amplitude * cos(springAngularFrequency(mass, k) * t)

    // -- circuit --------------------------------------------------------------

    fun circuit(
        voltage: Double,
        r1: Double,
        r2: Double,
        parallel: Boolean,
    ): SimCircuitResult {
        val a = positive(r1, 0.01)
        val b = positive(r2, 0.01)
        return if (parallel) {
            val i1 = voltage / a
            val i2 = voltage / b
            SimCircuitResult(
                totalResistance = a * b / (a + b),
                totalCurrent = i1 + i2,
                current1 = i1,
                current2 = i2,
                voltage1 = voltage,
                voltage2 = voltage,
                power1 = voltage * i1,
                power2 = voltage * i2,
                totalPower = voltage * (i1 + i2),
            )
        } else {
            val total = a + b
            val current = voltage / total
            SimCircuitResult(
                totalResistance = total,
                totalCurrent = current,
                current1 = current,
                current2 = current,
                voltage1 = current * a,
                voltage2 = current * b,
                power1 = current * current * a,
                power2 = current * current * b,
                totalPower = voltage * current,
            )
        }
    }

    // -- thin lens --------------------------------------------------------------

    /**
     * 1/f = 1/do + 1/di. f > 0 convex, f < 0 concave; di > 0 real image
     * on the far side, di < 0 virtual image on the object side.
     */
    fun optics(focal: Double, objectDistance: Double): SimOpticsResult {
        val f = if (abs(focal) < 1e-9) 1e-9 else focal
        val dObj = positive(objectDistance, 0.01)
        val denom = dObj - f
        if (abs(denom) < 1e-9) {
            return SimOpticsResult(
                imageDistance = Double.NaN,
                magnification = Double.NaN,
                nature = "不成像（像在无穷远）",
            )
        }
        val di = f * dObj / denom
        val m = -di / dObj
        val nature = buildString {
            append(if (di > 0) "实像" else "虚像")
            append(if (m < 0) " · 倒立" else " · 正立")
            append(
                when {
                    abs(abs(m) - 1.0) < 0.01 -> " · 等大"
                    abs(m) > 1.0 -> " · 放大"
                    else -> " · 缩小"
                },
            )
        }
        return SimOpticsResult(di, m, nature)
    }

    // -- wave -------------------------------------------------------------------

    fun waveSpeed(wavelength: Double, frequency: Double): Double =
        positive(wavelength, 0.01) * frequency

    fun wavePeriod(frequency: Double): Double =
        if (abs(frequency) < 1e-12) Double.NaN else 1.0 / frequency

    /** y = A sin(2π(x/λ − f t)); [direction] -1 = counter-propagating. */
    fun waveY(
        amplitude: Double,
        wavelength: Double,
        frequency: Double,
        x: Double,
        t: Double,
        direction: Double = 1.0,
    ): Double {
        val lambda = positive(wavelength, 0.01)
        return amplitude * sin(2 * PI * (x / lambda - direction * frequency * t))
    }
}
