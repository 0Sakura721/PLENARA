package com.plenara.app.agent

import org.json.JSONArray
import org.json.JSONObject

// ===========================================================================
// 老师操作界面 / 动作编排 (v0.17.0 Block B)
//
// The teacher is not just a narrator: a lecture segment may carry an
// action script the stage executes step by step — speak, spotlight an
// element, move the laser, write on the whiteboard, open a simulation
// and drag its sliders, show a plot, ask the learner, pause.
//
// Protocol: the model emits one fenced block inside lecture material
// (the slide note of a plenara-deck, or a teacher reply):
//
//   ```plenara-actions
//   [
//     {"type":"spotlight","element":1},
//     {"type":"say","text":"先看这个定义。"},
//     {"type":"laser","x":0.62,"y":0.35},
//     {"type":"board","kind":"formula","text":"a_n=a_1+(n-1)d","x":0.06,"y":0.08},
//     {"type":"board","kind":"arrow","x":0.3,"y":0.3,"x2":0.55,"y2":0.3},
//     {"type":"sim","spec":{"title":"斜抛运动","kind":"projectile","params":[...]}},
//     {"type":"setParam","name":"angle","value":60},
//     {"type":"plot","spec":{"title":"二次函数","functions":[{"expr":"x^2"}]}},
//     {"type":"ask","question":"你觉得角度再大一点，射程会怎样？"},
//     {"type":"pause","seconds":2},
//     {"type":"highlight","element":2}
//   ]
//   ```
//
// Coordinates are relative (0..1) to the stage / whiteboard. Parsing is
// tolerant in the house style: unknown or malformed actions are dropped
// one by one, numbers are clamped, text is capped, and nothing here can
// crash the lesson. No actions at all = the pre-existing classroom flow,
// unchanged.
//
// This file is pure logic: the sealed action model, the tolerant parser,
// and [ActionPlayer], the playback state machine (queue / pause /
// interrupt / skip / ask). The Compose stage that executes actions lives
// in ui/ClassroomUi.kt; the whiteboard renderer in ui/Whiteboard.kt.
// ===========================================================================

/** What a whiteboard entry draws. */
enum class BoardKind(val id: String) {
    TEXT("text"),
    FORMULA("formula"),
    SHAPE("shape"),
    ARROW("arrow"),
    ;

    companion object {
        fun fromId(raw: String?): BoardKind? = when (
            raw?.trim()?.lowercase()
        ) {
            "text", "label", "note" -> TEXT
            "formula", "math", "latex", "equation" -> FORMULA
            "shape", "rect", "rectangle", "circle", "box", "line" -> SHAPE
            "arrow", "vector" -> ARROW
            else -> null
        }
    }
}

/**
 * One item the teacher puts on the whiteboard. [x]/[y] is the anchor
 * (top-left for text/formula/shape, tail for arrow) in 0..1 board
 * coordinates; [x2]/[y2] is the far corner / arrow head. [shape] is
 * "rect" | "circle" | "line" for [BoardKind.SHAPE]; [text] doubles as
 * the shape's label.
 */
data class BoardItem(
    val kind: BoardKind,
    val text: String = "",
    val x: Float = 0.06f,
    val y: Float = 0.08f,
    val x2: Float = 0.4f,
    val y2: Float = 0.34f,
    val shape: String = "rect",
) {
    /** Short Chinese label for point-and-ask context chips. */
    fun contextLabel(): String {
        val body = text.trim().take(28)
        return when (kind) {
            BoardKind.TEXT -> if (body.isEmpty()) "白板文字" else "白板「$body」"
            BoardKind.FORMULA ->
                if (body.isEmpty()) "白板公式" else "白板公式「$body」"
            BoardKind.SHAPE -> {
                val name = when (shape) {
                    "circle" -> "圆"
                    "line" -> "线段"
                    else -> "方框"
                }
                if (body.isEmpty()) "白板上的$name" else "白板$name「$body」"
            }
            BoardKind.ARROW ->
                if (body.isEmpty()) "白板上的箭头" else "白板箭头「$body」"
        }
    }
}

/** One teacher operation on the classroom stage. */
sealed interface ClassAction {

    /** Short Chinese label for the action progress readout. */
    val label: String

    /** Speak [text]: subtitle caption + TTS (or reading-time pacing). */
    data class Say(val text: String) : ClassAction {
        override val label: String = "讲授"
    }

    /** Move the spotlight to slide element [element] (0 = title). */
    data class Spotlight(val element: Int) : ClassAction {
        override val label: String = "聚光"
    }

    /** Laser pointer at relative stage position ([x], [y]) in 0..1. */
    data class Laser(val x: Float, val y: Float) : ClassAction {
        override val label: String = "激光笔"
    }

    /** Spotlight [element] and mark it as the highlighted point. */
    data class Highlight(val element: Int) : ClassAction {
        override val label: String = "高亮"
    }

    /** Write/draw [item] on the whiteboard (stepwise, stays up). */
    data class Board(val item: BoardItem) : ClassAction {
        override val label: String = "板书"
    }

    /** Wipe the whiteboard. */
    data object ClearBoard : ClassAction {
        override val label: String = "擦白板"
    }

    /** Open the simulation panel with [spec]. */
    data class Sim(val spec: SimSpec) : ClassAction {
        override val label: String = "打开仿真"
    }

    /** Close the simulation panel. */
    data object CloseSim : ClassAction {
        override val label: String = "收起仿真"
    }

    /**
     * Teacher drags a simulation parameter: the learner sees the
     * slider move (fed to SimCard as externalParams + a fresh nonce).
     */
    data class SetParam(val name: String, val value: Double) : ClassAction {
        override val label: String = "调参"
    }

    /** Show a function plot (reuses the plenara-plot card). */
    data class Plot(val spec: PlotData) : ClassAction {
        override val label: String = "函数图像"
    }

    /** Ask the learner; playback waits for the answer, then resumes. */
    data class Ask(val question: String) : ClassAction {
        override val label: String = "提问"
    }

    /** Hold the stage for [seconds] (clamped at parse time). */
    data class Pause(val seconds: Double) : ClassAction {
        override val label: String = "停顿"
    }
}

/** Result of stripping plenara-actions blocks out of model text. */
data class ExtractedActions(
    /** The text with every actions block removed (safe to show/speak). */
    val cleanText: String,
    val actions: List<ClassAction>,
)

object ClassActionParser {

    const val BLOCK_LANGUAGE = "plenara-actions"

    private const val MAX_BODY_CHARS = 65_536
    private const val MAX_ACTIONS = 64
    private const val MAX_SAY_CHARS = 600
    private const val MAX_QUESTION_CHARS = 240
    private const val MAX_BOARD_CHARS = 240
    private const val MAX_ELEMENT = 63
    private const val MAX_PAUSE_SECONDS = 15.0

    private val FENCE = Regex(
        "```" + BLOCK_LANGUAGE + "\\s*\\n?(.*?)```",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    /**
     * Finds every plenara-actions block in [text], parses the actions
     * in order, and returns the text with the blocks removed. Text
     * without a block comes back untouched with no actions — the
     * fallback signal for the legacy classroom flow.
     */
    fun extract(text: String): ExtractedActions {
        if (!text.contains(BLOCK_LANGUAGE, ignoreCase = true)) {
            return ExtractedActions(text, emptyList())
        }
        val actions = mutableListOf<ClassAction>()
        val clean = FENCE.replace(text) { match ->
            actions += parseArray(match.groupValues[1])
            ""
        }
        return ExtractedActions(
            cleanText = clean.replace(Regex("\\n{3,}"), "\n\n").trim(),
            actions = actions.take(MAX_ACTIONS),
        )
    }

    /**
     * Parses one actions JSON array. Accepts a bare array, an object
     * wrapping it ({"actions":[...]}), or a single action object.
     * Invalid entries are dropped individually; never throws.
     */
    fun parseArray(json: String): List<ClassAction> {
        val body = json.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        if (body.isEmpty() || body.length > MAX_BODY_CHARS) {
            return emptyList()
        }
        val array: JSONArray = runCatching {
            when {
                body.startsWith("[") -> JSONArray(body)
                body.startsWith("{") -> {
                    val root = JSONObject(body)
                    root.optJSONArray("actions")
                        ?: JSONArray().put(root)
                }
                else -> JSONArray()
            }
        }.getOrNull() ?: return emptyList()

        val actions = mutableListOf<ClassAction>()
        for (i in 0 until array.length()) {
            if (actions.size >= MAX_ACTIONS) break
            val entry = array.optJSONObject(i) ?: continue
            parseAction(entry)?.let { actions += it }
        }
        return actions
    }

    /** One action object; null = drop it and keep teaching. */
    fun parseAction(obj: JSONObject): ClassAction? = runCatching {
        val type = obj.optString("type").trim().lowercase()
            .replace("-", "").replace("_", "").replace(" ", "")
        when (type) {
            "say", "speak", "narrate", "talk" -> {
                val text = firstText(obj, "text", "say", "content")
                    ?.take(MAX_SAY_CHARS)
                text?.let { ClassAction.Say(it) }
            }
            "spotlight", "focus", "point" ->
                elementOf(obj)?.let { ClassAction.Spotlight(it) }
            "highlight", "mark", "emphasize" ->
                elementOf(obj)?.let { ClassAction.Highlight(it) }
            "laser", "pointer", "cursor" -> {
                val x = num(obj, "x") ?: return@runCatching null
                val y = num(obj, "y") ?: return@runCatching null
                ClassAction.Laser(clamp01(x), clamp01(y))
            }
            "board", "whiteboard", "write", "draw" ->
                boardItemOf(obj)?.let { ClassAction.Board(it) }
            "clearboard", "clear", "wipe" -> ClassAction.ClearBoard
            "sim", "simulation", "experiment" -> {
                val specJson = specJsonOf(obj) ?: return@runCatching null
                SimParser.parse(specJson)?.let { ClassAction.Sim(it) }
            }
            "closesim", "hidesim" -> ClassAction.CloseSim
            "setparam", "param", "adjust", "slider" -> {
                val name = firstText(obj, "name", "param", "key")
                    ?: return@runCatching null
                val value = num(obj, "value") ?: num(obj, "to")
                    ?: return@runCatching null
                ClassAction.SetParam(name.take(48), value)
            }
            "plot", "graph", "chart", "function" -> {
                val specJson = specJsonOf(obj) ?: return@runCatching null
                PlotParser.parse(specJson)?.let { ClassAction.Plot(it) }
            }
            "ask", "question", "quizask" -> {
                val question = firstText(obj, "question", "text", "ask")
                    ?.take(MAX_QUESTION_CHARS)
                question?.let { ClassAction.Ask(it) }
            }
            "pause", "wait", "hold", "sleep" -> {
                val seconds = num(obj, "seconds") ?: num(obj, "duration")
                    ?: num(obj, "sec") ?: 1.5
                ClassAction.Pause(
                    seconds.coerceIn(0.2, MAX_PAUSE_SECONDS),
                )
            }
            else -> null
        }
    }.getOrNull()

    private fun boardItemOf(obj: JSONObject): BoardItem? {
        val rawKind = obj.optString("kind").trim().lowercase()
        val text = firstText(obj, "text", "label", "content", "formula")
            ?.take(MAX_BOARD_CHARS).orEmpty()
        // Models sometimes put the shape name in kind or text:
        // {"kind":"circle"} / {"kind":"shape","text":"rect"}.
        var shape = obj.optString("shape").trim().lowercase()
        val kind = BoardKind.fromId(rawKind)
            ?: if (text.isNotEmpty()) BoardKind.TEXT else return null
        if (kind == BoardKind.SHAPE) {
            if (shape.isEmpty()) {
                shape = when (rawKind) {
                    "circle", "line" -> rawKind
                    else -> when (text.lowercase()) {
                        "circle", "rect", "rectangle", "line" ->
                            text.lowercase()
                        else -> "rect"
                    }
                }
            }
            shape = when (shape) {
                "circle", "line" -> shape
                else -> "rect"
            }
        }
        val label = if (kind == BoardKind.SHAPE &&
            text.lowercase() in setOf("circle", "rect", "rectangle", "line")
        ) {
            ""
        } else {
            text
        }
        if (kind == BoardKind.TEXT && label.isEmpty()) return null
        if (kind == BoardKind.FORMULA && label.isEmpty()) return null
        val x = clamp01(num(obj, "x") ?: 0.06)
        val y = clamp01(num(obj, "y") ?: 0.08)
        val defaultX2 = when (kind) {
            BoardKind.ARROW -> (x + 0.28f).coerceAtMost(1f)
            BoardKind.SHAPE -> (x + 0.34f).coerceAtMost(1f)
            else -> (x + 0.6f).coerceAtMost(1f)
        }
        val defaultY2 = when (kind) {
            BoardKind.ARROW -> y
            BoardKind.SHAPE -> (y + 0.26f).coerceAtMost(1f)
            else -> (y + 0.2f).coerceAtMost(1f)
        }
        return BoardItem(
            kind = kind,
            text = label,
            x = x,
            y = y,
            x2 = clamp01(num(obj, "x2") ?: num(obj, "toX") ?: defaultX2.toDouble()),
            y2 = clamp01(num(obj, "y2") ?: num(obj, "toY") ?: defaultY2.toDouble()),
            shape = shape.ifEmpty { "rect" },
        )
    }

    /**
     * The nested spec of a sim/plot action as JSON text: an object or
     * string under "spec" (also "sim"/"plot"/"data"), or — when the
     * model flattened it — the action object itself minus "type".
     */
    private fun specJsonOf(obj: JSONObject): String? {
        for (key in listOf("spec", "sim", "plot", "data", "config")) {
            if (!obj.has(key) || obj.isNull(key)) continue
            obj.optJSONObject(key)?.let { return it.toString() }
            val asText = obj.optString(key).trim()
            if (asText.startsWith("{")) return asText
        }
        val flat = JSONObject(obj.toString())
        flat.remove("type")
        return if (flat.length() > 0) flat.toString() else null
    }

    private fun elementOf(obj: JSONObject): Int? {
        val raw = num(obj, "element") ?: num(obj, "index")
            ?: num(obj, "focus") ?: num(obj, "target") ?: return null
        return raw.toInt().coerceIn(0, MAX_ELEMENT)
    }

    private fun firstText(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.optString(key).trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    /** Finite number field; numeric strings are accepted too. */
    private fun num(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val direct = obj.optDouble(key, Double.NaN)
        if (direct.isFinite()) return direct
        return obj.optString(key).trim().toDoubleOrNull()
            ?.takeIf { it.isFinite() }
    }

    private fun clamp01(value: Double): Float =
        value.coerceIn(0.0, 1.0).toFloat()
}

// ===========================================================================
// Playback state machine
//
// Pull model: the stage reads [ActionPlayer.current], executes it
// (speech and pauses are async on the UI side), then calls advance().
// Interrupt （举手 / point-and-ask) freezes the queue at the current
// action; resume re-executes that same action from its start, so the
// learner never loses the thread and the position is never lost.
// ===========================================================================

enum class ActionPlayerState {
    /** No queue loaded. */
    IDLE,

    /** Executing actions in order. */
    PLAYING,

    /** Learner pressed pause; position preserved. */
    PAUSED,

    /** Learner raised a hand / pointed at something; position kept. */
    INTERRUPTED,

    /** An ask action is on stage, waiting for the learner's answer. */
    AWAITING_ANSWER,

    /** Queue exhausted. */
    FINISHED,
}

class ActionPlayer {

    var state: ActionPlayerState = ActionPlayerState.IDLE
        private set

    private val queue = mutableListOf<ClassAction>()

    /** Index of the action currently on stage (next to execute). */
    var index: Int = 0
        private set

    /** State to return to from INTERRUPTED (PLAYING or AWAITING_ANSWER). */
    private var resumeState: ActionPlayerState =
        ActionPlayerState.PLAYING

    val size: Int get() = queue.size

    /** Actions not yet consumed, including the current one. */
    val remaining: Int get() = (queue.size - index).coerceAtLeast(0)

    /** True while a queue owns the stage (not idle / finished). */
    val isActive: Boolean
        get() = state != ActionPlayerState.IDLE &&
            state != ActionPlayerState.FINISHED

    val isFinished: Boolean
        get() = state == ActionPlayerState.FINISHED

    /** The action on stage, or null when idle/finished. */
    fun current(): ClassAction? =
        if (isActive) queue.getOrNull(index) else null

    /** Loads a fresh queue, replacing any previous one. */
    fun load(actions: List<ClassAction>, autoplay: Boolean = true) {
        queue.clear()
        queue += actions
        index = 0
        resumeState = ActionPlayerState.PLAYING
        state = when {
            actions.isEmpty() -> ActionPlayerState.IDLE
            autoplay -> ActionPlayerState.PLAYING
            else -> ActionPlayerState.PAUSED
        }
    }

    /** Drops the queue entirely (segment skip / leaving the lesson). */
    fun clear() {
        queue.clear()
        index = 0
        resumeState = ActionPlayerState.PLAYING
        state = ActionPlayerState.IDLE
    }

    /**
     * Consumes the current action after the stage finished executing
     * it. Only valid while PLAYING — a late completion callback that
     * lands after pause/interrupt/skip is ignored, which is what makes
     * the UI-side run-token dance safe. Returns the new current.
     */
    fun advance(): ClassAction? {
        if (state != ActionPlayerState.PLAYING) return current()
        index += 1
        if (index >= queue.size) {
            state = ActionPlayerState.FINISHED
            return null
        }
        return queue[index]
    }

    /**
     * Learner-driven skip of the current action, from any live state.
     * Skipping an ask abandons the question and plays on. Returns the
     * new current (null when the queue is exhausted).
     */
    fun skip(): ClassAction? {
        if (!isActive) return null
        index += 1
        if (index >= queue.size) {
            state = ActionPlayerState.FINISHED
            return null
        }
        if (state == ActionPlayerState.AWAITING_ANSWER) {
            state = ActionPlayerState.PLAYING
        }
        return queue[index]
    }

    fun pause() {
        if (state == ActionPlayerState.PLAYING) {
            state = ActionPlayerState.PAUSED
        }
    }

    /**
     * 举手 / point-and-ask: freeze at the current action. Works from
     * PLAYING, PAUSED and AWAITING_ANSWER; the state to come back to
     * is remembered so an interrupted ask is still awaiting its answer
     * after the detour.
     */
    fun interrupt() {
        when (state) {
            ActionPlayerState.PLAYING,
            ActionPlayerState.AWAITING_ANSWER,
            -> {
                resumeState = state
                state = ActionPlayerState.INTERRUPTED
            }
            ActionPlayerState.PAUSED -> {
                resumeState = ActionPlayerState.PLAYING
                state = ActionPlayerState.INTERRUPTED
            }
            else -> Unit
        }
    }

    /** Back from PAUSED / INTERRUPTED to where playback left off. */
    fun resume(): ClassAction? {
        when (state) {
            ActionPlayerState.PAUSED ->
                state = ActionPlayerState.PLAYING
            ActionPlayerState.INTERRUPTED -> state = resumeState
            else -> Unit
        }
        return current()
    }

    /**
     * The stage put an ask action up: hold here (index stays on the
     * ask) until [answerGiven] or [skip].
     */
    fun awaitAnswer() {
        if (state == ActionPlayerState.PLAYING &&
            current() is ClassAction.Ask
        ) {
            state = ActionPlayerState.AWAITING_ANSWER
        }
    }

    /** Learner answered the ask: consume it and play on. */
    fun answerGiven(): ClassAction? {
        if (state != ActionPlayerState.AWAITING_ANSWER) {
            return current()
        }
        state = ActionPlayerState.PLAYING
        index += 1
        if (index >= queue.size) {
            state = ActionPlayerState.FINISHED
            return null
        }
        return queue[index]
    }

    /**
     * Inserts teacher demonstration actions right after the current
     * one (e.g. board/sim moves inside a raised-hand answer), so they
     * play before the lecture queue continues. On an idle/finished
     * player this behaves like a paused [load].
     */
    fun insertNext(actions: List<ClassAction>) {
        if (actions.isEmpty()) return
        if (!isActive) {
            load(actions, autoplay = false)
            return
        }
        queue.addAll(index + 1, actions)
    }

    /** 0..1 progress through the queue, for the action readout. */
    fun progress(): Float = when {
        queue.isEmpty() -> 0f
        state == ActionPlayerState.FINISHED -> 1f
        else -> index.toFloat() / queue.size
    }
}
