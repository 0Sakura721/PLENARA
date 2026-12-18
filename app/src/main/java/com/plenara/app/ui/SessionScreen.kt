package com.plenara.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.modelList
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val depthLabels = listOf("入门", "基础", "进阶", "深入", "专家")

private val exampleGoals = listOf(
"我想搞懂傅里叶变换",
"帮我备考英语四级",
"从零学 Python",
"解释量子纠缠",
)

/** Attachment waiting on the capability/size gate dialog. */
private data class PendingGate(
    /** "image" / "audio" / "video". */
    val kind: String,
    val path: String,
    val name: String,
    val tooLarge: Boolean,
)

/** Max width of the conversation column on wide screens. */
private val ChatMaxWidth = 760.dp

/**
* Learning session screen. Compact windows are a single chat column with a
* history toggle; Medium/Expanded windows get a Telegram-style two-pane
* layout (session list on the left, conversation on the right). The root
* Scaffold already applied system-bar padding, so no status-bar padding is
* added here; only the keyboard inset is handled locally.
*/
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionScreen(
viewModel: PlenaraViewModel,
onOpenSettings: () -> Unit,
modifier: Modifier = Modifier,
) {
val sessions by viewModel.sessions.collectAsState()
val currentSessionId by viewModel.currentSessionId.collectAsState()
val messages by viewModel.messages.collectAsState()
val streamingText by viewModel.streamingText.collectAsState()
val isStreaming by viewModel.isStreaming.collectAsState()
val error by viewModel.error.collectAsState()
val settings by viewModel.settings.collectAsState()
val prefs by viewModel.prefs.collectAsState()
val selectedMode by viewModel.selectedMode.collectAsState()
val selectedDepth by viewModel.selectedDepth.collectAsState()
val planStates by viewModel.planStates.collectAsState()
val quizAttempts by viewModel.quizAttempts.collectAsState()
val sources by viewModel.sources.collectAsState()
val selectedRoundtable by viewModel.selectedRoundtable.collectAsState()
val selectedSourceIds by viewModel.selectedSourceIds.collectAsState()
val webSearchOn by viewModel.webSearchOn.collectAsState()
val streamingSpeakerName by viewModel.streamingSpeakerName.collectAsState()
val streamingSpeakerColor by viewModel.streamingSpeakerColor.collectAsState()
val streamingReasoning by viewModel.streamingReasoning.collectAsState()
val streamingModelName by viewModel.streamingModelName.collectAsState()
val streamingStartedAt by viewModel.streamingStartedAt.collectAsState()
val selectedConfigId by viewModel.selectedConfigId.collectAsState()
val queueWaiting by viewModel.queueWaiting.collectAsState()
val streamingToolNames by viewModel.streamingToolNames.collectAsState()
val summarizing by viewModel.summarizing.collectAsState()
val bottomBarInset = LocalBottomBarInset.current

val adaptive = LocalAdaptive.current
val context = LocalContext.current
val clipboard = LocalClipboardManager.current
val haptic = LocalHapticFeedback.current
val tts = rememberTtsSpeaker()

var input by remember { mutableStateOf("")}
var showHistory by remember { mutableStateOf(false)}
// Landscape / short windows start with the 学习方式 section collapsed so
// the conversation keeps most of the height; the user can re-expand it.
var showLearnSettings by remember { mutableStateOf(!adaptive.shortHeight)}
var searchQuery by remember { mutableStateOf("")}
var headerMenuExpanded by remember { mutableStateOf(false)}
var pendingImagePath by remember { mutableStateOf<String?>(null)}
var pendingAttachmentName by remember { mutableStateOf<String?>(null)}
var pendingAttachmentText by remember { mutableStateOf<String?>(null)}
var renameTarget by remember { mutableStateOf<SessionEntity?>(null)}
var renameText by remember { mutableStateOf("")}
var deleteTarget by remember { mutableStateOf<SessionEntity?>(null)}
var editTarget by remember { mutableStateOf<MessageEntity?>(null)}
var editText by remember { mutableStateOf("")}
var showSourcesDialog by remember { mutableStateOf(false)}
var showDrawingPad by remember { mutableStateOf(false)}
var pendingMediaPath by remember { mutableStateOf<String?>(null)}
var pendingMediaKind by remember { mutableStateOf<String?>(null)}
var pendingMediaName by remember { mutableStateOf<String?>(null)}
var gateTarget by remember { mutableStateOf<PendingGate?>(null)}

val listState = rememberLazyListState()
val currentSession = sessions.firstOrNull { it.id == currentSessionId}
// Effective model config: session-bound, else selector, else default.
val boundConfigId = currentSession?.configId ?: selectedConfigId
val effectiveConfig = prefs.profiles.firstOrNull { it.id == boundConfigId }
    ?: prefs.activeProfile()
val effectiveModel = effectiveConfig?.modelList()?.firstOrNull() ?: ""
val isDeepSeek = effectiveConfig?.let { DeepSeek.isDeepSeek(it.baseUrl) }
    ?: DeepSeek.isDeepSeek(settings.baseUrl)
val effectiveConfigured = effectiveConfig != null &&
    effectiveConfig.baseUrl.isNotBlank() && effectiveModel.isNotBlank() &&
    (effectiveConfig.encryptedKey.isNotBlank() ||
        (effectiveConfig.advanced.keyPoolEnabled &&
            effectiveConfig.keyPool.any { it.encryptedKey.isNotBlank() }))
val lastUserMessageId = messages.lastOrNull { it.role == "user"}?.id
val lastAssistantMessageId = messages.lastOrNull { it.role == "assistant"}?.id

LaunchedEffect(adaptive.shortHeight) {
if (adaptive.shortHeight) showLearnSettings = false
}

val hasSummary = !currentSession?.summary.isNullOrBlank()
LaunchedEffect(messages.size, streamingText.length, isStreaming, hasSummary) {
val target = messages.size + (if (hasSummary) 1 else 0) +
    if (isStreaming) 1 else 0
if (target > 0) listState.animateScrollToItem(target - 1)
}

// 保持屏幕常亮
DisposableEffect(prefs.keepScreenOn) {
val window = (context as? Activity)?.window
if (prefs.keepScreenOn) {
window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
} else {
window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}
onDispose {
window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}
}

// 自动朗读新回复（打开历史会话时不朗读旧消息）
var lastSpokenId by remember { mutableStateOf<Long?>(null)}
LaunchedEffect(messages, prefs.autoTts) {
val lastAssistant = messages.lastOrNull { it.role == "assistant"}
val seen = lastSpokenId
if (seen == null) {
lastSpokenId = lastAssistant?.id?: -1L
} else if (lastAssistant!= null && lastAssistant.id > seen) {
if (prefs.autoTts) {
tts.speak(cleanForSpeech(lastAssistant.content))
}
lastSpokenId = lastAssistant.id
}
}

// Attachment acceptance + capability gate (识图/音频解析/视频解析).
fun acceptAttachment(kind: String, path: String, name: String) {
    if (kind == "image") {
        pendingImagePath = path
    } else {
        pendingMediaPath = path
        pendingMediaKind = kind
        pendingMediaName = name
    }
}

fun onAttachmentPicked(kind: String, path: String, name: String, size: Long) {
    val config = effectiveConfig
    val enabled = when (kind) {
        "image" -> config?.visionEnabled ?: true
        "audio" -> config?.audioEnabled ?: true
        else -> config?.videoEnabled ?: true
    }
    when {
        !enabled -> gateTarget = PendingGate(kind, path, name, false)
        kind != "image" && size > 10L * 1024 * 1024 ->
            gateTarget = PendingGate(kind, path, name, true)
        else -> acceptAttachment(kind, path, name)
    }
}

fun copyPickedFile(uri: Uri, dirName: String): Triple<String, String, Long>? {
    return try {
        val displayName = queryDisplayName(context, uri) ?: "附件"
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.filesDir, dirName)
        dir.mkdirs()
        val file = File(dir, "${System.currentTimeMillis()}_$safeName")
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            file.outputStream().use { output -> inputStream.copyTo(output) }
        }
        if (file.exists() && file.length() > 0) {
            Triple(file.absolutePath, displayName, file.length())
        } else {
            null
        }
    } catch (e: Exception) {
        null
    }
}

val imageLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        copyPickedFile(uri, "images")?.let { (path, name, size) ->
            onAttachmentPicked("image", path, name, size)
        }
    }
}

val audioLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        copyPickedFile(uri, "attachments")?.let { (path, name, size) ->
            onAttachmentPicked("audio", path, name, size)
        }
    }
}

val videoLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        copyPickedFile(uri, "attachments")?.let { (path, name, size) ->
            onAttachmentPicked("video", path, name, size)
        }
    }
}

val fileLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.OpenDocument(),
) { uri: Uri? ->
if (uri!= null) {
try {
val text = context.contentResolver.openInputStream(uri)
?.bufferedReader()?.use { it.readText()}
if (text!= null) {
pendingAttachmentName = queryDisplayName(context, uri)?: "附件"
pendingAttachmentText = text.take(20000)
}
} catch (e: Exception) {
// 读取失败则忽略
}
}
}

val saveMarkdownLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.CreateDocument("text/markdown"),
) { uri: Uri? ->
if (uri!= null) {
val markdown = viewModel.currentSessionMarkdown()?: ""
try {
context.contentResolver.openOutputStream(uri)?.use { output ->
output.write(markdown.toByteArray(Charsets.UTF_8))
}
} catch (e: Exception) {
// 写入失败则忽略
}
}
}

val speechLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.StartActivityForResult(),
) { result ->
if (result.resultCode == Activity.RESULT_OK) {
val spoken = result.data
?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
?.firstOrNull()
if (!spoken.isNullOrBlank()) {
input = if (input.isBlank()) spoken else input + spoken
}
}
}

fun doSend() {
val body = input.trim()
if (body.isEmpty() && pendingAttachmentText == null &&
    pendingImagePath == null && pendingMediaPath == null
) return
val finalText = buildString {
val attachmentText = pendingAttachmentText
if (attachmentText!= null) {
append("【附件：").append(pendingAttachmentName ?: "附件").append("】\n")
append(attachmentText)
append("\n\n")
}
append(body)
}
if (prefs.hapticsEnabled) {
haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
}
viewModel.send(finalText, pendingImagePath, pendingMediaPath, pendingMediaKind)
input = ""
pendingImagePath = null
pendingAttachmentName = null
pendingAttachmentText = null
pendingMediaPath = null
pendingMediaKind = null
pendingMediaName = null
}

val filteredSessions = sessions.filter {
searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true)
}
val modeName = SystemPrompt.MODES.firstOrNull { it.id == selectedMode}?.name
?: selectedMode
val headerSubtitle = if (selectedRoundtable) {
val names = prefs.tutors.filter { it.enabled}.joinToString("、") { it.name}
if (names.isBlank()) "圆桌导师" else "圆桌 · $names"
 } else if (effectiveConfigured && effectiveConfig != null) {
val configLabel = effectiveConfig.name.ifBlank { "模型配置" }
if (isDeepSeek) {
"$modeName · $configLabel · ${DeepSeek.displayName(effectiveModel)} · 思考${DeepSeek.thinkingLabel(prefs.deepSeekThinking)}" +
if (prefs.smartRouting) " · 智能路由" else ""
} else {
"$modeName · $configLabel · $effectiveModel"
}
} else {
modeName
}
val headerTitle = currentSession?.title?: "新学习"
// Conversation rows share this centered, width-capped modifier on wide
// screens; on phones it is simply full width.
val centered = Modifier.widthIn(max = ChatMaxWidth).fillMaxWidth()
// Two-pane only when the conversation keeps a usable width after the
// navigation rail/side panel and the session list are subtracted.
val showSessionPane = adaptive.widthDp >= 760f

Row(modifier = modifier.fillMaxSize()) {
// ---- Left pane: session list (Medium / Expanded only) ----
if (showSessionPane) {
Column(
modifier = Modifier
.width(if (adaptive.isExpanded) 300.dp else 272.dp)
.fillMaxHeight()
.background(MaterialTheme.colorScheme.surface),
) {
Row(
modifier = Modifier
.fillMaxWidth()
.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
verticalAlignment = Alignment.CenterVertically,
) {
Text(
text = "会话",
style = MaterialTheme.typography.titleMedium,
fontWeight = FontWeight.SemiBold,
modifier = Modifier.weight(1f),
)
TextButton(
onClick = { viewModel.newSession(); showHistory = false},
enabled =!isStreaming,
) { Text("新建")}
}
SessionListContent(
sessions = filteredSessions,
hasAnySession = sessions.isNotEmpty(),
searchQuery = searchQuery,
onSearchChange = { searchQuery = it},
currentSessionId = currentSessionId,
onOpen = { viewModel.openSession(it.id); showHistory = false},
onPin = { viewModel.togglePin(it)},
onRename = {
renameTarget = it
renameText = it.title
},
onDelete = { deleteTarget = it},
listModifier = Modifier.weight(1f),
)
}
Box(
modifier = Modifier
.fillMaxHeight()
.width(0.6.dp)
.background(
MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
),
)
}

// ---- Right pane / single column: conversation ----
Column(
modifier = Modifier
.weight(1f)
.fillMaxHeight()
.padding(bottom = bottomBarInset),
horizontalAlignment = Alignment.CenterHorizontally,
) {
// 顶栏（Telegram 风格：头像 + 标题 + 副标题，底部发丝线）
Row(
modifier = Modifier
.fillMaxWidth()
.background(MaterialTheme.colorScheme.surface)
.padding(horizontal = 12.dp, vertical = 6.dp),
verticalAlignment = Alignment.CenterVertically,
) {
ChatAvatar(name = headerTitle, size = 40.dp)
Spacer(Modifier.width(10.dp))
Column(modifier = Modifier.weight(1f)) {
Text(
text = headerTitle,
style = MaterialTheme.typography.titleMedium,
fontWeight = FontWeight.SemiBold,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
)
Text(
text = headerSubtitle,
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
)
}
if (!showSessionPane) {
TextButton(onClick = { showHistory =!showHistory}) {
Text(if (showHistory) "收起" else "历史")
}
TextButton(
onClick = {
viewModel.newSession()
showHistory = false
},
enabled =!isStreaming,
) { Text("新建")}
}
Box {
TextButton(onClick = { headerMenuExpanded = true}) { Text("更多")}
DropdownMenu(
expanded = headerMenuExpanded,
onDismissRequest = { headerMenuExpanded = false},
) {
DropdownMenuItem(
text = { Text("重命名")},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
currentSession?.let {
renameTarget = it
renameText = it.title
}
},
)
DropdownMenuItem(
text = {
Text(
if (currentSession?.pinned == true) {
"取消置顶"
} else {
"置顶"
},
)
},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
currentSession?.let { viewModel.togglePin(it)}
},
)
DropdownMenuItem(
text = { Text("导出 Markdown（分享）")},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
val markdown = viewModel.currentSessionMarkdown()
if (markdown!= null) {
val shareIntent = Intent(Intent.ACTION_SEND).apply {
type = "text/plain"
putExtra(
Intent.EXTRA_SUBJECT,
currentSession?.title?: "PLENARA 学习记录",
)
putExtra(Intent.EXTRA_TEXT, markdown)
}
context.startActivity(
Intent.createChooser(shareIntent, "分享会话"),
)
}
},
)
DropdownMenuItem(
text = { Text("保存为文件")},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
val name = (currentSession?.title
?: "PLENARA 学习记录") + ".md"
saveMarkdownLauncher.launch(name)
},
)
DropdownMenuItem(
text = { Text("立即总结此前对话")},
enabled = currentSession!= null && !isStreaming && !summarizing,
onClick = {
headerMenuExpanded = false
viewModel.summarizeNow()
},
)
DropdownMenuItem(
text = { Text("删除会话")},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
deleteTarget = currentSession
},
)
}
}
}
HairlineDivider(indent = 0.dp)

// 学习方式与深度
Row(
modifier = centered.padding(horizontal = 12.dp),
verticalAlignment = Alignment.CenterVertically,
) {
Text(
"学习方式",
style = MaterialTheme.typography.labelLarge,
modifier = Modifier.weight(1f),
)
if (!showLearnSettings) {
Text(
text = modeName,
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
)
}
TextButton(onClick = { showLearnSettings =!showLearnSettings}) {
Text(if (showLearnSettings) "收起" else "展开")
}
}
if (showLearnSettings) {
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
items(SystemPrompt.MODES, key = { it.id}) { mode ->
FilterChip(
selected = selectedMode == mode.id,
onClick = { viewModel.setMode(mode.id)},
label = { Text(mode.name)},
)
}
}
SystemPrompt.MODES.firstOrNull { it.id == selectedMode}?.let { mode ->
Text(
mode.description,
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(horizontal = 16.dp, vertical = 2.dp),
)
}
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("深度", style = MaterialTheme.typography.labelLarge)
}
items(depthLabels.indices.toList(), key = { it}) { depth ->
FilterChip(
selected = selectedDepth == depth,
onClick = { viewModel.setDepth(depth)},
label = { Text(depthLabels[depth])},
)
}
}
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
FilterChip(
selected = selectedRoundtable,
onClick = { viewModel.setRoundtable(!selectedRoundtable)},
label = { Text("圆桌")},
)
}
item {
FilterChip(
selected = selectedSourceIds.isNotEmpty(),
onClick = { showSourcesDialog = true},
label = {
Text(
if (selectedSourceIds.isEmpty()) {
"资料"
} else {
"资料 · 已选 ${selectedSourceIds.size}"
},
)
},
)
}
item {
FilterChip(
selected = webSearchOn,
onClick = { viewModel.setWebSearchOn(!webSearchOn)},
label = { Text("联网")},
)
}
}
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("模型配置", style = MaterialTheme.typography.labelLarge)
}
item {
val activeName = prefs.activeProfile()?.name?.ifBlank { null }
FilterChip(
selected = boundConfigId == null,
onClick = { viewModel.setSessionConfig(null) },
label = {
Text(
if (activeName != null) {
"跟随默认（$activeName）"
} else {
"跟随默认"
},
)
},
)
}
items(prefs.profiles, key = { it.id }) { profile ->
FilterChip(
selected = boundConfigId == profile.id,
onClick = { viewModel.setSessionConfig(profile.id) },
label = { Text(profile.name.ifBlank { "未命名配置" }) },
)
}
}
if (prefs.profiles.isEmpty()) {
Text(
"还没有模型配置，去「我的」里添加一个。",
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(horizontal = 16.dp, vertical = 2.dp),
)
}
if (isDeepSeek) {
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("思考", style = MaterialTheme.typography.labelLarge)
}
items(DeepSeek.THINKING_LEVELS, key = { it.first}) { (level, label) ->
FilterChip(
selected = prefs.deepSeekThinking == level,
onClick = {
viewModel.updatePrefs { it.copy(deepSeekThinking = level)}
},
label = { Text(label)},
)
}
item {
FilterChip(
selected = prefs.smartRouting,
onClick = {
viewModel.updatePrefs {
it.copy(smartRouting = !it.smartRouting)
}
},
label = { Text("智能路由")},
)
}
}
Text(
if (prefs.smartRouting) {
"智能路由：日常用 Flash，深度讲解/刷题/考试冲刺自动升级 Pro + 最高思考。"
} else {
"思考越高想得越深、越慢也越贵；日常学习用「高」即可，难题开「最高」。"
},
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(horizontal = 16.dp, vertical = 2.dp),
)
}
if (selectedRoundtable) {
val enabledTutors = prefs.tutors.filter { it.enabled}
if (enabledTutors.isEmpty()) {
Text(
"还没有启用的导师，去「我的」里启用至少两位导师。",
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(
horizontal = 16.dp,
vertical = 2.dp,
),
)
} else {
LazyRow(
modifier = centered.padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
items(enabledTutors, key = { it.id}) { tutor ->
AssistChip(
onClick = {
val mention = "@" + tutor.name + " "
if (!input.contains("@" + tutor.name)) {
input = mention + input
}
},
label = {
Row(verticalAlignment = Alignment.CenterVertically) {
Box(
modifier = Modifier
.size(8.dp)
.clip(CircleShape)
.background(Color(tutor.colorArgb)),
)
Spacer(Modifier.width(6.dp))
Text(tutor.name + "（" + tutor.role + "）")
}
},
)
}
}
Text(
"点导师名字可以 @ 他，让他这一轮先发言。",
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(
horizontal = 16.dp,
vertical = 2.dp,
),
)
}
}
if (!prefs.searchEnabled) {
Text(
"联网搜索需要在「我的」里先开启并配置搜索服务，开启前打开「联网」不会生效。",
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = centered.padding(horizontal = 16.dp, vertical = 2.dp),
)
}
}

            // 历史会话面板（Compact 单栏时展开；宽屏已有左侧列表栏）
            if (showHistory && !showSessionPane) {
                Column(
                    modifier = centered
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(bottom = 6.dp),
                ) {
                    SessionListContent(
                        sessions = filteredSessions,
                        hasAnySession = sessions.isNotEmpty(),
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        currentSessionId = currentSessionId,
                        onOpen = {
                            viewModel.openSession(it.id)
                            showHistory = false
                        },
                        onPin = { viewModel.togglePin(it) },
                        onRename = {
                            renameTarget = it
                            renameText = it.title
                        },
                        onDelete = { deleteTarget = it },
                        listModifier = Modifier.heightIn(max = 320.dp),
                    )
                }
                HairlineDivider(indent = 0.dp)
            }

            // 错误提示
            error?.let { message ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = centered.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Row {
                            if (effectiveConfigured && messages.isNotEmpty()) {
                                TextButton(onClick = { viewModel.retryLast() }) {
                                    Text("重试")
                                }
                            }
                            if (!effectiveConfigured) {
                                TextButton(onClick = onOpenSettings) { Text("去设置") }
                            }
                            TextButton(onClick = { viewModel.dismissError() }) {
                                Text("关闭")
                            }
                        }
                    }
                }
            }

            // 消息区（聊天背景 + 居中限宽的消息列）
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                ChatBackground(
                    style = prefs.chatBackground,
                    modifier = Modifier.fillMaxSize(),
                )
                if (messages.isEmpty() && !isStreaming) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = ChatMaxWidth)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "你想真正搞懂什么？",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "说出一个目标、贴一道题，或报一个主题。PLENARA 会先判断你的起点，" +
                                "再讲解、提问、模拟、检查，随你的表现调整节奏。",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            exampleGoals.forEach { goal ->
                                AssistChip(
                                    onClick = { input = goal },
                                    label = { Text(goal) },
                                )
                            }
                        }
                        if (!effectiveConfigured) {
                            Button(
                                onClick = onOpenSettings,
                                modifier = Modifier.padding(top = 16.dp),
                            ) { Text("先配置模型") }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = ChatMaxWidth)
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        contentPadding = PaddingValues(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        currentSession?.summary
                            ?.takeIf { it.isNotBlank() }
                            ?.let { summary ->
                                item(key = "summary") {
                                    SummaryCard(
                                        summary = summary,
                                        summarizing = summarizing,
                                        onSave = { viewModel.saveSummary(it) },
                                        onRegenerate = {
                                            viewModel.regenerateSummary()
                                        },
                                    )
                                }
                            }
                        items(messages, key = { it.id }) { message ->
                            MessageRow(
                                viewModel = viewModel,
                                message = message,
                                bubbleStyle = prefs.bubbleStyle,
                                cornerRadius = prefs.cornerRadius,
                                showAvatar = prefs.showAvatar,
                                showTimestamp = prefs.showTimestamp,
                                widgetsEnabled = prefs.widgetsEnabled,
                                isLastUser = message.id == lastUserMessageId,
                                isLastAssistant = message.id == lastAssistantMessageId,
                                isDeepSeek = isDeepSeek,
                                reasoningDisplay = prefs.reasoningDisplay,
                                quizAttempt = quizAttempts[message.id],
                                planChecked = planStates[message.id] ?: emptySet(),
                                onCopy = {
                                    clipboard.setText(
                                        AnnotatedString(
                                            MemoryParser.stripForDisplay(message.content),
                                        ),
                                    )
                                },
                                onSpeak = {
                                    tts.speak(cleanForSpeech(message.content))
                                },
                                onEditRequest = {
                                    editTarget = message
                                    editText = message.content
                                },
                            )
                        }
                        if (isStreaming) {
                            item(key = "streaming") {
                                StreamingBubble(
                                    speakerName = streamingSpeakerName,
                                    speakerColor = streamingSpeakerColor,
                                    text = streamingText,
                                    reasoning = streamingReasoning,
                                    modelName = streamingModelName,
                                    startedAt = streamingStartedAt,
                                    reasoningDisplay = prefs.reasoningDisplay,
                                    cornerRadius = prefs.cornerRadius,
                                    showAvatar = prefs.showAvatar,
                                )
                            }
                        }
                    }
                }
            }

            // 本会话用量（DeepSeek 等返回 usage 时显示）
            val sessionPrompt = messages.sumOf { it.promptTokens }
            val sessionCompletion = messages.sumOf { it.completionTokens }
            if (sessionPrompt > 0 || sessionCompletion > 0) {
                val sessionCacheHit = messages.sumOf { it.cacheHitTokens }
                val sessionCacheMiss = messages.sumOf { it.cacheMissTokens }
                val hitRate = DeepSeek.cacheHitRate(sessionCacheHit, sessionCacheMiss)
                Text(
                    "本会话用量：输入 ${DeepSeek.formatTokens(sessionPrompt)} · " +
                        "输出 ${DeepSeek.formatTokens(sessionCompletion)} tokens" +
                        (hitRate?.let { " · 缓存命中 $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = centered.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            // 排队 / 工具调用 / 总结状态
            if (queueWaiting > 0 || streamingToolNames.isNotEmpty() ||
                summarizing
            ) {
                FlowRow(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (queueWaiting > 0) {
                        StatusChip("排队中 · 前面还有 $queueWaiting 个请求")
                    }
                    if (summarizing) {
                        StatusChip("正在总结此前对话…")
                    }
                    streamingToolNames.forEach { label ->
                        StatusChip("工具 · $label")
                    }
                }
            }

            // 快捷动作与快捷指令
            LazyRow(
                modifier = centered.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    AssistChip(
                        onClick = {
                            if (!isStreaming) {
                                viewModel.send(
                                    "请把我们正在聊的主题整理成一份讲义，用 plenara-deck 代码块输出" +
                                        "（包含 title 和 slides，每页含 title、body、note），页数适中、要点清晰。",
                                )
                            }
                        },
                        enabled = !isStreaming,
                        label = { Text("生成讲义") },
                    )
                }
                item {
                    AssistChip(
                        onClick = {
                            if (!isStreaming) {
                                viewModel.send(
                                    "请把我们正在聊的主题写成一段音频讲解脚本，用 plenara-audio 代码块输出" +
                                        "（包含 title 和 lines，每行含 speaker、text），口语化、适合朗读。",
                                )
                            }
                        },
                        enabled = !isStreaming,
                        label = { Text("音频讲解") },
                    )
                }
                item {
                    AssistChip(
                        onClick = { showDrawingPad = true },
                        enabled = !isStreaming,
                        label = { Text("画板") },
                    )
                }
                item {
                    AssistChip(
                        onClick = { viewModel.saveSessionAsSource() },
                        enabled = messages.isNotEmpty(),
                        label = { Text("存为资料") },
                    )
                }
                items(prefs.quickPrompts) { prompt ->
                    AssistChip(
                        onClick = {
                            if (!isStreaming) {
                                if (prefs.hapticsEnabled) {
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove,
                                    )
                                }
                                viewModel.send(prompt)
                            }
                        },
                        label = { Text(prompt) },
                    )
                }
            }

            // 待发送附件预览
            if (pendingImagePath != null || pendingAttachmentName != null ||
                pendingMediaPath != null
            ) {
                Row(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pendingImagePath?.let { path ->
                        val bitmap = remember(path) {
                            try {
                                BitmapFactory.decodeFile(path)?.asImageBitmap()
                            } catch (e: Exception) {
                                null
                            }
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "待发送图片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("已添加图片", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { pendingImagePath = null }) {
                            Text("移除")
                        }
                    }
                    pendingMediaName?.let { name ->
                        Text(
                            (if (pendingMediaKind == "audio") {
                                "音频："
                            } else {
                                "视频："
                            }) + name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(
                            onClick = {
                                pendingMediaPath = null
                                pendingMediaKind = null
                                pendingMediaName = null
                            },
                        ) { Text("移除") }
                    }
                    pendingAttachmentName?.let { name ->
                        Text(
                            "附件：$name",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(
                            onClick = {
                                pendingAttachmentName = null
                                pendingAttachmentText = null
                            },
                        ) { Text("移除") }
                    }
                }
            }

            // 输入区（imePadding 让键盘不遮挡输入框）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LazyRow(
                    modifier = centered.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        TextButton(onClick = { imageLauncher.launch("image/*") }) {
                            Text("图片")
                        }
                    }
                    item {
                        TextButton(
                            onClick = {
                                fileLauncher.launch(
                                    arrayOf(
                                        "text/plain",
                                        "text/markdown",
                                        "text/*",
                                        "application/json",
                                    ),
                                )
                            },
                        ) { Text("文件") }
                    }
                    item {
                        TextButton(onClick = { audioLauncher.launch("audio/*") }) {
                            Text("音频")
                        }
                    }
                    item {
                        TextButton(onClick = { videoLauncher.launch("video/*") }) {
                            Text("视频")
                        }
                    }
                    item {
                        TextButton(
                            onClick = {
                                val intent = Intent(
                                    RecognizerIntent.ACTION_RECOGNIZE_SPEECH,
                                ).apply {
                                    putExtra(
                                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                                    )
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话")
                                }
                                try {
                                    speechLauncher.launch(intent)
                                } catch (e: ActivityNotFoundException) {
                                    // 设备没有语音识别服务时忽略
                                }
                            },
                        ) { Text("语音") }
                    }
                    if (prefs.autoTts) {
                        item {
                            TextButton(onClick = { tts.stop() }) {
                                Text("停止朗读")
                            }
                        }
                    }
                }
                Row(
                    modifier = centered.padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = 12.dp,
                    ),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("说说你想学什么，或贴一道题…") },
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = 0.55f),
                            unfocusedBorderColor = MaterialTheme.colorScheme
                                .outlineVariant,
                        ),
                        modifier = Modifier.weight(1f),
                        maxLines = 5,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (isStreaming) {
                        Button(onClick = { viewModel.stopGeneration() }) {
                            Text("停止")
                        }
                    } else {
                        Button(
                            onClick = { doSend() },
                            enabled = input.isNotBlank() ||
                                pendingAttachmentText != null ||
                                pendingImagePath != null ||
                                pendingMediaPath != null,
                        ) { Text("发送") }
                    }
                }
            }
        }
    }

    // 附件能力/大小门控对话框
    gateTarget?.let { gate ->
        val capabilityLabel = when (gate.kind) {
            "image" -> "识图"
            "audio" -> "音频解析"
            else -> "视频解析"
        }
        val kindLabel = when (gate.kind) {
            "image" -> "图片"
            "audio" -> "音频"
            else -> "视频"
        }
        AlertDialog(
            onDismissRequest = { gateTarget = null },
            title = {
                Text(
                    if (gate.tooLarge) {
                        "附件太大了"
                    } else {
                        "当前配置未启用$capabilityLabel"
                    },
                )
            },
            text = {
                Text(
                    if (gate.tooLarge) {
                        "「${gate.name}」超过 10MB，无法发送给模型。" +
                            "可以只把文件名作为备注发给模型，或取消后换个小一点的文件。"
                    } else {
                        "当前模型配置没有开启$capabilityLabel，模型看不到这个" +
                            "${kindLabel}的内容。去「我的 → 模型配置」开启" +
                            "$capabilityLabel 后再发送，或只把文件名作为备注发给模型。"
                    },
                )
            },
            confirmButton = {
                Row {
                    if (!gate.tooLarge) {
                        TextButton(
                            onClick = {
                                acceptAttachment(gate.kind, gate.path, gate.name)
                                gateTarget = null
                                onOpenSettings()
                            },
                        ) { Text("去开启") }
                    }
                    TextButton(
                        onClick = {
                            val note = "【${kindLabel}附件：${gate.name}】"
                            input = if (input.isBlank()) {
                                note
                            } else {
                                input + "\n" + note
                            }
                            gateTarget = null
                        },
                    ) { Text("作为文件名备注发送") }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        runCatching { File(gate.path).delete() }
                        gateTarget = null
                    },
                ) { Text("取消") }
            },
        )
    }

    // 资料选择对话框
    if (showSourcesDialog) {
        AlertDialog(
            onDismissRequest = { showSourcesDialog = false },
            title = { Text("选择资料") },
            text = {
                if (sources.isEmpty()) {
                    Text(
                        "资料库还是空的。先去「资料库」添加文件或粘贴文本，" +
                            "之后就能在这里勾选，让回答基于你的资料。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Column {
                        Text(
                            "勾选后，本会话的回答会参考这些资料。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(sources, key = { it.id }) { source ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.toggleSourceSelection(source.id)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = source.id in selectedSourceIds,
                                        onCheckedChange = {
                                            viewModel.toggleSourceSelection(source.id)
                                        },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            source.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            source.origin + " · " +
                                                source.content.length + " 字",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSourcesDialog = false }) { Text("完成") }
            },
        )
    }

    // 手写画板
    if (showDrawingPad) {
        DrawingPadDialog(
            onDismiss = { showDrawingPad = false },
            onSend = { file ->
                showDrawingPad = false
                viewModel.send(
                    "这是我的手写过程，请帮我看看对不对、卡在哪一步。",
                    file.absolutePath,
                )
            },
        )
    }

    // 重命名对话框
    renameTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("会话标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val title = renameText.trim()
                        if (title.isNotEmpty()) {
                            viewModel.renameSession(session.id, title)
                        }
                        renameTarget = null
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            },
        )
    }

    // 删除确认对话框
    deleteTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除会话？") },
            text = { Text("确定要删除「${session.title}」吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSession(session.id)
                        deleteTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    // 编辑重发对话框
    editTarget?.let { message ->
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("编辑重发") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    label = { Text("消息内容") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = editText.trim()
                        if (text.isNotEmpty()) {
                            viewModel.editAndResend(message, text)
                        }
                        editTarget = null
                    },
                ) { Text("重新发送") }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("取消") }
            },
        )
    }
}

/**
 * Search field + Telegram-style session rows, shared by the wide left pane
 * and the compact history panel. [listModifier] sizes the list (weight in
 * the pane, height-capped in the panel).
 */
@Composable
private fun SessionListContent(
    sessions: List<SessionEntity>,
    hasAnySession: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    currentSessionId: Long?,
    onOpen: (SessionEntity) -> Unit,
    onPin: (SessionEntity) -> Unit,
    onRename: (SessionEntity) -> Unit,
    onDelete: (SessionEntity) -> Unit,
    listModifier: Modifier = Modifier,
) {
    PillSearchField(
        value = searchQuery,
        onValueChange = onSearchChange,
        placeholder = "搜索会话",
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )
    if (sessions.isEmpty()) {
        Text(
            text = if (!hasAnySession) "还没有历史会话。" else "没有找到匹配的会话。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    } else {
        LazyColumn(modifier = listModifier.fillMaxWidth()) {
            items(sessions, key = { it.id }) { session ->
                SessionListRow(
                    session = session,
                    selected = session.id == currentSessionId,
                    onOpen = { onOpen(session) },
                    onPin = { onPin(session) },
                    onRename = { onRename(session) },
                    onDelete = { onDelete(session) },
                )
                HairlineDivider()
            }
        }
    }
}

/** One chat-list row with a trailing ⋯ menu for pin / rename / delete. */
@Composable
private fun SessionListRow(
    session: SessionEntity,
    selected: Boolean,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(session.id) { mutableStateOf(false) }
    val modeName = SystemPrompt.MODES.firstOrNull { it.id == session.mode }?.name
        ?: session.mode
    val subtitle = if (session.roundtable) "圆桌 · $modeName" else modeName
    val timeText = remember(session.updatedAt) { formatSessionTime(session.updatedAt) }
    TelegramListRow(
        title = session.title,
        subtitle = subtitle,
        time = timeText,
        badge = if (session.pinned) "置顶" else null,
        avatarName = session.title,
        selected = selected,
        onClick = onOpen,
        trailing = {
            Box {
                TextButton(onClick = { menuExpanded = true }) { Text("⋯") }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (session.pinned) "取消置顶" else "置顶") },
                        onClick = {
                            menuExpanded = false
                            onPin()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("重命名") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("删除") },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        },
    )
}

/** Chat-list time: HH:mm today, M月d日 otherwise. */
private fun formatSessionTime(timestamp: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = timestamp }
    val now = Calendar.getInstance()
    val sameDay = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "M月d日"
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(timestamp))
}

/** Bubble shape with a small tail-side corner, based on the user's radius. */
private fun bubbleShape(cornerRadius: Float, isUser: Boolean): RoundedCornerShape {
    val base = cornerRadius.coerceIn(6f, 28f).dp
    val tail = 4.dp
    return if (isUser) {
        RoundedCornerShape(
            topStart = base,
            topEnd = base,
            bottomEnd = tail,
            bottomStart = base,
        )
    } else {
        RoundedCornerShape(
            topStart = base,
            topEnd = base,
            bottomEnd = base,
            bottomStart = tail,
        )
    }
}

/** In-progress reply, styled like a finished assistant bubble. */
@Composable
private fun StreamingBubble(
    speakerName: String?,
    speakerColor: Long,
    text: String,
    reasoning: String,
    modelName: String?,
    startedAt: Long,
    reasoningDisplay: String,
    cornerRadius: Float,
    showAvatar: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        if (showAvatar) {
            ChatAvatar(
                name = speakerName ?: "PLENARA",
                size = 32.dp,
                colorArgb = if (speakerColor != 0L) speakerColor else null,
            )
            Spacer(Modifier.width(8.dp))
        }
        val shape = bubbleShape(cornerRadius, isUser = false)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    shape = shape,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            speakerName?.let { name ->
                SpeakerLabel(name = name, colorArgb = speakerColor)
                Spacer(Modifier.height(4.dp))
            }
            if (reasoning.isNotBlank() && reasoningDisplay != "hidden") {
                ReasoningCard(
                    reasoning = reasoning,
                    streaming = text.isBlank(),
                    startedAt = startedAt,
                    defaultExpanded = reasoningDisplay == "expanded" ||
                        text.isBlank(),
                )
                Spacer(Modifier.height(6.dp))
            }
            if (text.isBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (reasoning.isNotBlank()) {
                            "正在思考…"
                        } else {
                            "思考中…"
                        },
                    )
                    modelName?.takeIf { it.isNotBlank() }?.let { model ->
                        Spacer(Modifier.width(8.dp))
                        Text(
                            DeepSeek.displayName(model),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                MarkdownText(text = MemoryParser.stripForDisplay(text))
            }
        }
    }
}

@Composable
private fun MessageRow(
    viewModel: PlenaraViewModel,
    message: MessageEntity,
    bubbleStyle: String,
    cornerRadius: Float,
    showAvatar: Boolean,
    showTimestamp: Boolean,
    widgetsEnabled: Boolean,
    isLastUser: Boolean,
    isLastAssistant: Boolean,
    isDeepSeek: Boolean,
    reasoningDisplay: String,
    quizAttempt: QuizAttemptEntity?,
    planChecked: Set<Int>,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onEditRequest: () -> Unit,
) {
    val isUser = message.role == "user"
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    val timeText = remember(message.createdAt) {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(message.createdAt))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        if (!isUser && showAvatar) {
            ChatAvatar(
                name = message.speakerName ?: "PLENARA",
                size = 32.dp,
                colorArgb = if (message.speakerColor != 0L) {
                    message.speakerColor
                } else {
                    null
                },
            )
            Spacer(Modifier.width(8.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        ) {
            val shape = bubbleShape(cornerRadius, isUser)
            val bubbleModifier = when (bubbleStyle) {
                "card" -> Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(cornerRadius.coerceIn(6f, 28f).dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                            .copy(alpha = 0.7f),
                        shape = RoundedCornerShape(
                            cornerRadius.coerceIn(6f, 28f).dp,
                        ),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                "minimal" -> Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp, horizontal = 2.dp)
                else -> {
                    val base = Modifier
                        .fillMaxWidth(if (isUser) 0.85f else 0.92f)
                        .clip(shape)
                        .background(
                            if (isUser) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        )
                    val bordered = if (isUser) {
                        base
                    } else {
                        base.border(
                            width = 0.6.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                                .copy(alpha = 0.7f),
                            shape = shape,
                        )
                    }
                    bordered.padding(horizontal = 12.dp, vertical = 10.dp)
                }
            }
            Column(modifier = bubbleModifier) {
                if (!isUser) {
                    message.speakerName?.let { speakerName ->
                        SpeakerLabel(
                            name = speakerName,
                            colorArgb = message.speakerColor,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                message.imagePath?.let { path ->
                    val bitmap = remember(path) {
                        try {
                            BitmapFactory.decodeFile(path)?.asImageBitmap()
                        } catch (e: Exception) {
                            null
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (!isUser && !message.reasoning.isNullOrBlank() &&
                    reasoningDisplay != "hidden"
                ) {
                    ReasoningCard(
                        reasoning = message.reasoning,
                        streaming = false,
                        startedAt = 0L,
                        defaultExpanded = reasoningDisplay == "expanded",
                        reasoningTokens = message.reasoningTokens,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                if (isUser) {
                    AttachmentIndicator(
                        message.attachmentPath, message.attachmentKind,
                    )
                }
                if (message.content.isNotBlank() ||
                    (!isUser && !message.toolCallsJson.isNullOrBlank())
                ) {
                    if (isUser) {
                        MarkdownText(text = message.content)
                    } else {
                        MessageContent(
                            raw = message.content,
                            messageId = message.id,
                            toolCallsJson = message.toolCallsJson,
                            attachmentPath = message.attachmentPath,
                            attachmentKind = message.attachmentKind,
                            widgetsEnabled = widgetsEnabled,
                            quizAttempt = quizAttempt,
                            planChecked = planChecked,
                            onQuizAnswer = { quiz, selected, _ ->
                                viewModel.recordQuizAnswer(message.id, quiz, selected)
                            },
                            onPlanToggle = { index, checked ->
                                viewModel.togglePlanStep(message.id, index, checked)
                            },
                        )
                    }
                }
                // Timestamp (+ read ticks for own messages) inside the
                // bubble's bottom-end corner, Telegram style.
                if (!isUser && (message.promptTokens > 0 ||
                        message.completionTokens > 0 ||
                        !message.modelName.isNullOrBlank())
                ) {
                    val hitRate = DeepSeek.cacheHitRate(
                        message.cacheHitTokens, message.cacheMissTokens,
                    )
                    val usageText = buildString {
                        message.modelName?.takeIf { it.isNotBlank() }?.let {
                            append(DeepSeek.displayName(it))
                        }
                        if (message.promptTokens > 0 ||
                            message.completionTokens > 0
                        ) {
                            if (isNotEmpty()) append(" · ")
                            append("输入 ")
                            append(DeepSeek.formatTokens(message.promptTokens))
                            append(" · 输出 ")
                            append(
                                DeepSeek.formatTokens(message.completionTokens),
                            )
                            if (message.reasoningTokens > 0) {
                                append("（思考 ")
                                append(
                                    DeepSeek.formatTokens(
                                        message.reasoningTokens,
                                    ),
                                )
                                append("）")
                            }
                            append(" tokens")
                            hitRate?.let { append(" · 缓存命中 $it") }
                        }
                    }
                    Text(
                        text = usageText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (bubbleStyle != "minimal" && (showTimestamp || isUser)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showTimestamp) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isUser) {
                            Text(
                                text = " ✓✓",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            if (bubbleStyle == "minimal") {
                HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (bubbleStyle == "minimal" && showTimestamp) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    TextButton(onClick = { menuExpanded = true }) { Text("更多") }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("复制") },
                            onClick = {
                                menuExpanded = false
                                onCopy()
                            },
                        )
                        if (!isUser) {
                            DropdownMenuItem(
                                text = { Text("朗读") },
                                onClick = {
                                    menuExpanded = false
                                    onSpeak()
                                },
                            )
                        }
                        if (isUser && isLastUser) {
                            DropdownMenuItem(
                                text = { Text("编辑重发") },
                                onClick = {
                                    menuExpanded = false
                                    onEditRequest()
                                },
                            )
                        }
                        if (!isUser && isLastAssistant) {
                            DropdownMenuItem(
                                text = { Text("重新生成") },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.regenerate()
                                },
                            )
                            if (isDeepSeek) {
                                DropdownMenuItem(
                                    text = { Text("用 Pro 重答（最高思考）") },
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.regenerateWithPro()
                                    },
                                )
                            }
                        }
                        DropdownMenuItem(
                            text = { Text("删除") },
                            onClick = {
                                menuExpanded = false
                                viewModel.deleteMessage(message)
                            },
                        )
                    }
                }
            }
        }
        if (isUser && showAvatar) {
            Spacer(Modifier.width(8.dp))
            ChatAvatar(name = "我", size = 32.dp)
        }
    }
}

/** Roundtable speaker name in the tutor's color, inside the bubble. */
@Composable
private fun SpeakerLabel(name: String, colorArgb: Long) {
    val color = if (colorArgb != 0L) {
        Color(colorArgb)
    } else {
        MaterialTheme.colorScheme.primary
    }
    Text(
        text = name,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

private fun cleanForSpeech(content: String): String {
    return MemoryParser.stripForDisplay(content)
        .replace(Regex("[#>*`_~|]"), "")
        .take(1000)
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                cursor.getString(index)
            } else {
                null
            }
        } ?: uri.lastPathSegment
    } catch (e: Exception) {
        uri.lastPathSegment
    }
}

/**
 * Collapsible chain-of-thought card (DeepSeek reasoning_content).
 * While streaming it shows a live elapsed timer and stays expanded;
 * once the answer starts / for history it follows the user's
 * reasoningDisplay preference and can be tapped to expand.
 */
@Composable
private fun ReasoningCard(
    reasoning: String,
    streaming: Boolean,
    startedAt: Long,
    defaultExpanded: Boolean,
    reasoningTokens: Int = 0,
) {
    var expanded by remember(reasoning.length == 0, defaultExpanded) {
        mutableStateOf(defaultExpanded)
    }
    // Auto-collapse when the answer starts arriving.
    LaunchedEffect(streaming) {
        if (!streaming && !defaultExpanded) expanded = false
        if (streaming) expanded = true
    }
    var elapsedSeconds by remember(startedAt) { mutableLongStateOf(0L) }
    LaunchedEffect(streaming, startedAt) {
        if (streaming && startedAt > 0L) {
            while (true) {
                elapsedSeconds =
                    ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(0)
                delay(500)
            }
        }
    }
    val header = buildString {
        append(if (streaming) "正在思考" else "思考过程")
        if (streaming && elapsedSeconds > 0) append(" · ${elapsedSeconds}s")
        if (!streaming && reasoningTokens > 0) {
            append(" · ${DeepSeek.formatTokens(reasoningTokens)} tokens")
        }
        append(if (expanded) "  ▾" else "  ▸")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            )
            .clickable { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        if (expanded) {
            Text(
                text = reasoning.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Small pill for queue / tool / summarizing status. */
@Composable
private fun StatusChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/**
 * Collapsible conversation-summary card shown above the messages.
 * 查看/收起 toggles the text; 编辑 opens a dialog; 重新生成 re-summarizes
 * from scratch.
 */
@Composable
private fun SummaryCard(
    summary: String,
    summarizing: Boolean,
    onSave: (String) -> Unit,
    onRegenerate: () -> Unit,
) {
    var expanded by remember(summary) { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var editText by remember(summary) { mutableStateOf(summary) }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
                .copy(alpha = 0.55f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "对话总结",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "收起" else "查看")
                }
                TextButton(
                    onClick = {
                        editText = summary
                        editing = true
                    },
                ) { Text("编辑") }
                TextButton(
                    onClick = onRegenerate,
                    enabled = !summarizing,
                ) { Text(if (summarizing) "总结中…" else "重新生成") }
            }
            if (expanded) {
                MarkdownText(text = summary)
            }
        }
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("编辑对话总结") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    label = { Text("总结内容") },
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(editText)
                        editing = false
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text("取消") }
            },
        )
    }
}
