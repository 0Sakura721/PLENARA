package com.plenara.app.agent

/**
* v0.17 Block C 纯逻辑：讲义编辑撤销/重做 + 整课生成中途引导。
*
* 本文件不依赖 Android / org.json，可在普通 JVM 单测里跑：
* - [UndoStack] 通用定容快照栈（push 清 redo、超容丢最旧）；
* - [DeckSnapshot] + [DeckUndoCodec] 讲义快照与长度前缀编解码，
* ViewModel 把编码串按 deckId 存进 SharedPreferences（不改 DB
* schema、不做迁移，讲义行本身仍是唯一真源）；
* - [LessonSteering] 中途引导状态机：指令只对「尚未开始」的章节
* 生效，跳过本节是一次性标记，生成结束后未生效的指令转成
* 追问建议而不是被丢掉。
*/

/** 通用撤销栈。[capacity] 为 undo 深度上限（redo 同限）。 */
class UndoStack<T>(val capacity: Int = DEFAULT_CAPACITY) {

init {
require(capacity > 0) { "capacity must be positive"}
}

private val undoDeque = ArrayDeque<T>()
private val redoDeque = ArrayDeque<T>()

val canUndo: Boolean get() = undoDeque.isNotEmpty()
val canRedo: Boolean get() = redoDeque.isNotEmpty()
val undoDepth: Int get() = undoDeque.size
val redoDepth: Int get() = redoDeque.size

/** 最近一次可撤销的快照（不弹出），供 UI 显示撤销标签。 */
fun peekUndo(): T? = undoDeque.lastOrNull()

/** 最近一次可重做的快照（不弹出），供 UI 显示重做标签。 */
fun peekRedo(): T? = redoDeque.lastOrNull()

/** 旧到新顺序的 undo 快照（持久化用）。 */
val undoSnapshots: List<T> get() = undoDeque.toList()

/** 旧到新顺序的 redo 快照（持久化用）。 */
val redoSnapshots: List<T> get() = redoDeque.toList()

/**
* 记录一次新编辑前的状态。新编辑使 redo 分支失效（标准语义），
* 超过 [capacity] 时丢最旧的快照。
*/
fun push(snapshot: T) {
undoDeque.addLast(snapshot)
trimToCapacity(undoDeque)
redoDeque.clear()
}

/**
* 撤销：把当前状态压入 redo，返回要恢复的快照；无可撤销时
* 返回 null 且不改变任何状态。
*/
fun undo(current: T): T? {
if (undoDeque.isEmpty()) return null
redoDeque.addLast(current)
trimToCapacity(redoDeque)
return undoDeque.removeLast()
}

/**
* 重做：把当前状态压回 undo，返回要恢复的快照；无可重做时
* 返回 null 且不改变任何状态。
*/
fun redo(current: T): T? {
if (redoDeque.isEmpty()) return null
undoDeque.addLast(current)
trimToCapacity(undoDeque)
return redoDeque.removeLast()
}

fun clear() {
undoDeque.clear()
redoDeque.clear()
}

/** 丢弃最旧的 undo 快照（持久化体积裁剪用）；空时返回 false。 */
fun dropOldestUndo(): Boolean =
if (undoDeque.isEmpty()) false else {
undoDeque.removeFirst()
true
}

/** 丢弃最旧的 redo 快照（持久化体积裁剪用）；空时返回 false。 */
fun dropOldestRedo(): Boolean =
if (redoDeque.isEmpty()) false else {
redoDeque.removeFirst()
true
}

/** 从持久化快照恢复（旧到新）；超容时只留最近的。 */
fun restore(undo: List<T>, redo: List<T>) {
undoDeque.clear()
redoDeque.clear()
undoDeque.addAll(undo.takeLast(capacity))
redoDeque.addAll(redo.takeLast(capacity))
}

private fun trimToCapacity(deque: ArrayDeque<T>) {
while (deque.size > capacity) deque.removeFirst()
}

companion object {
const val DEFAULT_CAPACITY = 30
}
}

/**
* 一份讲义在某次编辑前的完整可恢复状态。[label] 是那次编辑的
* 中文名（「重排页面」「删除第 3 页」…），撤销按钮与提示都用它。
* 只存内容字段：sessionId / deletedAt / createdAt 恢复时保留
* 当前行原值，撤销永远不会把回收站里的讲义复活。
*/
data class DeckSnapshot(
val title: String,
val status: String,
val outlineJson: String,
val pagesJson: String,
val label: String,
val atEpochMs: Long = 0L,
)

/**
* [UndoStack] of [DeckSnapshot] 的长度前缀编解码。讲义 JSON 里
* 什么字符都可能出现，长度前缀比分隔符/转义更不容易写错；
* 解码对损坏数据宽容（返回空栈），一份坏历史不能拖垮讲义库。
*/
object DeckUndoCodec {

/** 单份讲义撤销历史的持久化字符上限（约 600K 字符）。 */
const val MAX_HISTORY_CHARS = 600_000

private const val HEADER = "PLENARA-DECK-UNDO-1\n"

fun encode(stack: UndoStack<DeckSnapshot>): String {
val undo = stack.undoSnapshots
val redo = stack.redoSnapshots
return buildString {
append(HEADER)
append(undo.size).append('\n')
undo.forEach { appendSnapshot(it)}
append(redo.size).append('\n')
redo.forEach { appendSnapshot(it)}
}
}

fun decode(text: String?): UndoStack<DeckSnapshot> {
val stack = UndoStack<DeckSnapshot>()
if (text.isNullOrEmpty() ||!text.startsWith(HEADER)) return stack
return runCatching {
val reader = Reader(text, HEADER.length)
val undo = List(reader.readCount()) { reader.readSnapshot()}
val redo = List(reader.readCount()) { reader.readSnapshot()}
stack.restore(undo, redo)
stack
}.getOrDefault(UndoStack())
}

/**
* 把历史裁到 [maxChars] 以内：先丢最旧的 undo，再丢最旧的
* redo，至少保留一条（单条本身超限时原样保留，撤销一次的
* 价值大于体积）。返回是否裁剪过。
*/
fun trimToChars(
stack: UndoStack<DeckSnapshot>,
maxChars: Int = MAX_HISTORY_CHARS,
): Boolean {
var trimmed = false
while (encode(stack).length > maxChars &&
stack.undoDepth + stack.redoDepth > 1
) {
val dropped = if (stack.undoDepth > 1 || stack.redoDepth == 0) {
stack.dropOldestUndo()
} else {
stack.dropOldestRedo()
}
if (!dropped) break
trimmed = true
}
return trimmed
}

private fun StringBuilder.appendSnapshot(snapshot: DeckSnapshot) {
appendField(snapshot.label)
appendField(snapshot.title)
appendField(snapshot.status)
appendField(snapshot.outlineJson)
appendField(snapshot.pagesJson)
appendField(snapshot.atEpochMs.toString())
}

private fun StringBuilder.appendField(value: String) {
append(value.length).append(':').append(value)
}

private class Reader(private val text: String, private var pos: Int) {

fun readCount(): Int {
val end = text.indexOf('\n', pos)
require(end > pos) { "missing count"}
val count = text.substring(pos, end).toInt()
require(count in 0..UndoStack.DEFAULT_CAPACITY) { "bad count"}
pos = end + 1
return count
}

fun readSnapshot(): DeckSnapshot {
val label = readField()
val title = readField()
val status = readField()
val outlineJson = readField()
val pagesJson = readField()
val at = readField().toLongOrNull()?: 0L
return DeckSnapshot(
title = title,
status = status,
outlineJson = outlineJson,
pagesJson = pagesJson,
label = label,
atEpochMs = at,
)
}

fun readField(): String {
val colon = text.indexOf(':', pos)
require(colon > pos) { "missing field length"}
val length = text.substring(pos, colon).toInt()
require(length >= 0) { "bad field length"}
val start = colon + 1
require(start + length <= text.length) { "field overruns"}
pos = start + length
return text.substring(start, start + length)
}
}
}

// ---- 整课生成中途引导（steering） ----

/** 快捷引导类型；[directive] 是写进剩余章节 prompt 的指令。 */
enum class SteeringKind(val label: String, val directive: String) {
SIMPLER(
"更简单",
"用更简单的语言、更小的步子讲：先给直觉再给定义，" +
"术语出现时立刻用一句话解释，避免公式堆叠",
),
MORE_EXAMPLES(
"加例子",
"每节至少加一个贴近生活的具体例子，并用例子验证本节结论",
),
DIFFERENT_ANGLE(
"换角度",
"换一个切入角度重新组织讲解，不要沿用前面的讲法顺序与比喻",
),

/** 一次性标记：跳过下一个尚未开始的章节，不进 prompt。 */
SKIP_SECTION("跳过本节", ""),

/** 自由文本：指令正文就是学习者输入。 */
FREE_TEXT("自由引导", ""),
;

companion object {
/** 进度区快捷 chip 的顺序。 */
val QUICK: List<SteeringKind> = listOf(
SIMPLER, MORE_EXAMPLES, DIFFERENT_ANGLE, SKIP_SECTION,
)
}
}

/** 一条已提交的引导。[appliedFromSection] 为首次生效的节序号（0 起）。 */
data class SteeringInstruction(
val kind: SteeringKind,
val text: String = "",
val submittedAtSection: Int = -1,
val appliedFromSection: Int? = null,
) {
/** UI 展示名：自由文本显示原文，快捷指令显示标签。 */
val displayText: String
get() = if (kind == SteeringKind.FREE_TEXT) {
text.ifBlank { kind.label}
} else {
kind.label
}

/** 写进 prompt 的指令正文。 */
val directiveText: String
get() = if (kind == SteeringKind.FREE_TEXT) text else kind.directive
}

/**
* 中途引导状态（不可变，转换都返回新状态）。
*
* 语义：
* - [instructions] 对所有尚未开始的章节持续生效，直到整课结束
* 或取消后被保留给续生成；
* - [skipPending] 只消费一次，跳过下一个尚未开始的章节；
* - [followUp] 是生成结束后未生效指令转成的追问建议。
*/
data class LessonSteeringState(
val instructions: List<SteeringInstruction> = emptyList(),
val skipPending: Boolean = false,
val skippedSections: List<Int> = emptyList(),
val followUp: String? = null,
) {
val pendingInstructions: List<SteeringInstruction>
get() = instructions.filter { it.appliedFromSection == null}

val hasAnything: Boolean
get() = instructions.isNotEmpty() || skipPending ||
followUp!= null
}

object LessonSteering {

const val MAX_INSTRUCTIONS = 8
const val MAX_TEXT_CHARS = 200

/**
* 加入一条引导。[currentSection] 是正在生成（或下一个待生成）
* 的节序号，仅作记录与展示。
*
* - 跳过本节：只置一次性标记，重复点不叠加；
* - 快捷指令同类去重：重复点「更简单」是刷新而不是堆两条，
* 且重新标为待生效（下一节 prompt 会再次带上）；
* - 自由文本空白忽略，超长截断；总数超限丢最旧的。
*/
fun add(
state: LessonSteeringState,
kind: SteeringKind,
text: String = "",
currentSection: Int = -1,
): LessonSteeringState {
if (kind == SteeringKind.SKIP_SECTION) {
return state.copy(skipPending = true, followUp = null)
}
val cleanText = text.trim().take(MAX_TEXT_CHARS)
if (kind == SteeringKind.FREE_TEXT && cleanText.isEmpty()) {
return state
}
val kept = if (kind == SteeringKind.FREE_TEXT) {
state.instructions
} else {
state.instructions.filterNot { it.kind == kind}
}
val instruction = SteeringInstruction(
kind = kind,
text = if (kind == SteeringKind.FREE_TEXT) cleanText else "",
submittedAtSection = currentSection,
)
return state.copy(
instructions = (kept + instruction).takeLast(MAX_INSTRUCTIONS),
followUp = null,
)
}

/**
* 章节开始前消费跳过标记。返回 (是否跳过, 新状态)；跳过的
* 节序号记入 [LessonSteeringState.skippedSections]。
*/
fun consumeSkip(
state: LessonSteeringState,
sectionIndex: Int,
): Pair<Boolean, LessonSteeringState> =
if (!state.skipPending) {
false to state
} else {
true to state.copy(
skipPending = false,
skippedSections = state.skippedSections + sectionIndex,
)
}

/** 剩余章节 prompt 尾部的引导块；无指令时为空串。 */
fun promptBlock(state: LessonSteeringState): String {
if (state.instructions.isEmpty()) return ""
return buildString {
appendLine("【中途引导】学习者在生成途中提出了以下要求，剩余内容必须遵守：")
state.instructions.forEach { instruction ->
appendLine("- ${instruction.directiveText}")
}
}.trimEnd()
}

/** 把尚未生效的指令标为从 [sectionIndex] 节起生效。 */
fun markApplied(
state: LessonSteeringState,
sectionIndex: Int,
): LessonSteeringState {
if (state.pendingInstructions.isEmpty()) return state
return state.copy(
instructions = state.instructions.map { instruction ->
if (instruction.appliedFromSection == null) {
instruction.copy(appliedFromSection = sectionIndex)
} else {
instruction
}
},
)
}

/**
* 生成正常结束：还没来得及生效的指令（以及没消费掉的跳过
* 标记）转成追问建议，不静默丢弃；全部已生效则无追问。
*/
fun finish(state: LessonSteeringState): LessonSteeringState {
val pending = state.pendingInstructions.map { it.displayText} +
if (state.skipPending) listOf(SteeringKind.SKIP_SECTION.label)
else emptyList()
return state.copy(
skipPending = false,
followUp = if (pending.isEmpty()) {
null
} else {
"刚才的引导还没来得及用上（${pending.joinToString("、")}），" +
"要不要按这个方向再讲一遍或补一节？"
},
)
}

/** 生成已结束时新提交的引导，直接转成追问建议文案。 */
fun followUpText(kind: SteeringKind, text: String = ""): String {
val cleanText = text.trim().take(MAX_TEXT_CHARS)
val what = when {
kind == SteeringKind.FREE_TEXT && cleanText.isNotEmpty() ->
cleanText
kind == SteeringKind.SKIP_SECTION -> "跳过刚才那一节"
else -> kind.label
}
return "整课已经生成完了。按「$what」再讲一遍或补一节，怎么样？"
}
}
