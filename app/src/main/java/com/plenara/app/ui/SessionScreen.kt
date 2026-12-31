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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.plenara.app.LessonSteeringUiState
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.SteeringKind
import com.plenara.app.agent.ThinkTags
import com.plenara.app.agent.BackgroundTaskStatus
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.modelList
import com.plenara.app.net.TtsModelConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
 * 外部预填请求（v0.11.0 包二）：分享文本 / 图片先落到输入框与附件区，
 * 不自动发送，用户确认后再点发送。[id] 每次唯一，消费后由调用方清空，
 * 旋转/重组不会重播。
 */
data class SessionPrefill(
    val id: Long,
    val text: String? = null,
    val imagePath: String? = null,
)

/**
* Learning session screen. Compact windows are a single chat column with a
* history toggle; Medium/Expanded windows get a Telegram-style two-pane
* layout (session list on the left, conversation on the right). The root
* Scaffold already applied system-bar padding, so no status-bar padding is
* added here; only the keyboard inset is handled locally.
*/
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
viewModel: PlenaraViewModel,
onOpenSettings: () -> Unit,
onOpenDeckLibrary: () -> Unit = {},
onOpenPbl: () -> Unit = {},
modifier: Modifier = Modifier,
prefillRequest: SessionPrefill? = null,
onPrefillConsumed: () -> Unit = {},
focusInputRequestId: Long = 0L,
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
    val askRequest by viewModel.askRequest.collectAsState()
    val agentPlan by viewModel.agentPlan.collectAsState()
val summarizing by viewModel.summarizing.collectAsState()
val reviewing by viewModel.reviewing.collectAsState()
val contextSnapshot by viewModel.contextSnapshot.collectAsState()
val lessonOutline by viewModel.lessonOutline.collectAsState()
val backgroundTasks by viewModel.backgroundTasks.collectAsState()
val lessonSteering by viewModel.lessonSteering.collectAsState()
var followupsDismissedFor by remember { mutableLongStateOf(0L) }
val bottomBarInset = LocalBottomBarInset.current

val adaptive = LocalAdaptive.current
val context = LocalContext.current
val clipboard = LocalClipboardManager.current
val haptic = LocalHapticFeedback.current
val ttsModelConfig by viewModel.ttsModelConfig.collectAsState()
val tts = rememberTtsSpeaker(
    modelConfig = ttsModelConfig,
    onModelFallback = { reason -> viewModel.notify(reason) },
)

// v0.19 草稿归 ViewModel（按会话 key，含未建会话 -1）：旋转不丢、
// 进程回收后未建会话草稿从 SharedPreferences 恢复、已有会话从
// SessionEntity.draft 恢复。input 仍是本地文本状态、是打字唯一
// 来源（键盘稳定性红线）：每次按键只同步镜像到 ViewModel 并
// 防抖落盘，ViewModel 的值绝不回流覆盖输入框。
// draftOwnerKey 记录 input 当前属于哪个会话；会话切换 effect
// 完成前打的字仍归旧会话，绝不串到新会话。
var draftOwnerKey by remember {
    mutableLongStateOf(currentSessionId ?: -1L)
}
var input by remember {
    mutableStateOf(viewModel.composerDraft(currentSessionId).orEmpty())
}
fun draftOwnerSessionId(): Long? =
    draftOwnerKey.takeIf { it != -1L }
fun updateInput(text: String) {
    input = text
    viewModel.onDraftChanged(draftOwnerSessionId(), text)
}
fun flushCurrentDraft() {
    viewModel.flushDraft(draftOwnerSessionId(), input)
}
// 会话切换（含从今日页/小部件等外部入口切换）时恢复目标会话草稿；
// 切走前先把旧会话草稿立即落盘，防抖还没到点也不能丢。恢复值读
// ViewModel 草稿表（同步、最新），不读可能滞后的 sessions 行——
// 旧实现切走切回防抖窗口内会用旧 DB 草稿覆盖最后几个字。
LaunchedEffect(currentSessionId, sessions) {
    val ownerKey = currentSessionId ?: -1L
    if (ownerKey == draftOwnerKey) return@LaunchedEffect
    if (draftOwnerKey == -1L && currentSessionId != null && isStreaming) {
        // 发送时新建的会话：发送后新打的内容归这个会话，
        // 由 ViewModel 把未建会话草稿认领过去，输入框不动。
        input = viewModel.claimNewSessionDraft(currentSessionId)
        draftOwnerKey = ownerKey
        return@LaunchedEffect
    }
    val targetDraft = viewModel.composerDraft(currentSessionId)
    if (currentSessionId != null && targetDraft == null) {
        // 会话行还没从数据库回流、草稿表也还没种子化，
        // 等 sessions 更新再恢复，不能先把输入框清空。
        return@LaunchedEffect
    }
    viewModel.flushDraft(draftOwnerSessionId(), input)
    input = targetDraft.orEmpty()
    draftOwnerKey = ownerKey
}
// 切后台 / 组合销毁（旋转、进程回收前）时把当前归属的草稿立即
// 落盘。只写归属会话：销毁时 currentSessionId 可能已经指向
// 别的会话，写错 key 会把文本串过去。
val latestDraftOwnerKey by rememberUpdatedState(draftOwnerKey)
val latestDraftInput by rememberUpdatedState(input)
val draftLifecycleOwner = LocalLifecycleOwner.current
DisposableEffect(draftLifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) {
            viewModel.flushDraft(
                latestDraftOwnerKey.takeIf { it != -1L },
                latestDraftInput,
            )
        }
    }
    draftLifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
        draftLifecycleOwner.lifecycle.removeObserver(observer)
        viewModel.flushDraft(
            latestDraftOwnerKey.takeIf { it != -1L },
            latestDraftInput,
        )
    }
}
// v0.11.0 包二：小部件快捷提问 / 分享预填后聚焦输入框并弹键盘。
val inputFocusRequester = remember { FocusRequester() }
val keyboardController = LocalSoftwareKeyboardController.current
suspend fun focusComposerInput() {
    // 等一帧让学习页完成布局（冷启动/页签切换后输入框才挂载），
    // 不用 delay 阻塞，点击路径立即可交互。
    withFrameNanos { }
    runCatching { inputFocusRequester.requestFocus() }
    keyboardController?.show()
}
var showHistory by remember { mutableStateOf(false)}
    androidx.activity.compose.BackHandler(showHistory && LocalPageVisible.current) { showHistory = false }
var showControlSheet by remember { mutableStateOf(false)}
var showModelSheet by remember { mutableStateOf(false)}
var showAttachSheet by remember { mutableStateOf(false)}
var showWholeLessonForm by rememberSaveable { mutableStateOf(false)}
var wholeLessonTopic by rememberSaveable { mutableStateOf("")}
var wholeLessonMinutes by rememberSaveable { mutableIntStateOf(30)}
var wholeLessonDepth by rememberSaveable { mutableIntStateOf(1)}
    var showVoiceChat by remember { mutableStateOf(false) }
var showSetupWizard by remember { mutableStateOf(false)}
EnsureDefaultConfig(viewModel)
var searchQuery by rememberSaveable { mutableStateOf("")}
var headerMenuExpanded by remember { mutableStateOf(false)}
var pendingImagePath by remember { mutableStateOf<String?>(null)}
var pendingAttachmentName by remember { mutableStateOf<String?>(null)}
var pendingAttachmentText by remember { mutableStateOf<String?>(null)}
var renameTarget by remember { mutableStateOf<SessionEntity?>(null)}
var renameText by remember { mutableStateOf("")}
var deleteTarget by remember { mutableStateOf<SessionEntity?>(null)}
var editTarget by remember { mutableStateOf<MessageEntity?>(null)}
var deleteMessageTarget by remember { mutableStateOf<MessageEntity?>(null)}
var interruptedHintDismissedFor by remember { mutableLongStateOf(0L) }
var editText by remember { mutableStateOf("")}
var showSourcesDialog by remember { mutableStateOf(false)}
var showContextInspector by remember { mutableStateOf(false)}
var showDrawingPad by remember { mutableStateOf(false)}
var pendingMediaPath by remember { mutableStateOf<String?>(null)}
var pendingMediaKind by remember { mutableStateOf<String?>(null)}
var pendingMediaName by remember { mutableStateOf<String?>(null)}
var gateTarget by remember { mutableStateOf<PendingGate?>(null)}
// 隐藏保活页不抢焦点：只有学习页可见时才消费聚焦/预填请求；
// 聚焦请求记下已处理 id，页签切回时不重播弹键盘。
val sessionPageVisible = LocalPageVisible.current
var handledFocusRequestId by remember { mutableLongStateOf(0L) }
LaunchedEffect(focusInputRequestId, sessionPageVisible) {
    if (sessionPageVisible && focusInputRequestId != 0L &&
        focusInputRequestId != handledFocusRequestId
    ) {
        handledFocusRequestId = focusInputRequestId
        focusComposerInput()
    }
}
LaunchedEffect(prefillRequest?.id, sessionPageVisible) {
    if (!sessionPageVisible) return@LaunchedEffect
    val request = prefillRequest ?: return@LaunchedEffect
    val text = request.text?.takeIf { it.isNotBlank() }
    if (text != null) {
        // 已有草稿不覆盖：分享内容接在草稿后面。
        updateInput(if (input.isBlank()) text else input.trimEnd() + "\n" + text)
    }
    request.imagePath?.let { pendingImagePath = it }
    onPrefillConsumed()
    focusComposerInput()
}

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

val hasSummary = !currentSession?.summary.isNullOrBlank()
// Stick to the bottom only while the reader is already near it; scrolling
// up to re-read history is never yanked back down by new tokens.
val nearBottom by remember {
    derivedStateOf {
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()
        lastVisible == null || info.totalItemsCount == 0 ||
            lastVisible.index >= info.totalItemsCount - 2
    }
}
var prevMessageCount by remember(currentSessionId) { mutableIntStateOf(-1) }
LaunchedEffect(messages.size, hasSummary) {
    val target = messages.size + (if (hasSummary) 1 else 0) +
        if (isStreaming) 1 else 0
    val firstLoad = prevMessageCount < 0
    val grew = messages.size > prevMessageCount
    prevMessageCount = messages.size
    if (target > 0 && (firstLoad || (grew && nearBottom) ||
            messages.lastOrNull()?.role == "user")
    ) {
        listState.animateScrollToItem(target - 1)
    }
}
LaunchedEffect(streamingText.length, isStreaming) {
    if (isStreaming && nearBottom) {
        val target = messages.size + (if (hasSummary) 1 else 0) + 1
        if (target > 0) listState.scrollToItem(target - 1)
    }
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

val ioScope = rememberCoroutineScope()
val imageLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        ioScope.launch(Dispatchers.IO) {
            val picked = copyPickedFile(uri, "images")
            withContext(Dispatchers.Main) {
                if (picked != null) {
                    val (path, name, size) = picked
                    onAttachmentPicked("image", path, name, size)
                } else {
                    viewModel.notify("附件读取失败，换个文件再试")
                }
            }
        }
    }
}

val audioLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        ioScope.launch(Dispatchers.IO) {
            val picked = copyPickedFile(uri, "attachments")
            withContext(Dispatchers.Main) {
                if (picked != null) {
                    val (path, name, size) = picked
                    onAttachmentPicked("audio", path, name, size)
                } else {
                    viewModel.notify("附件读取失败，换个文件再试")
                }
            }
        }
    }
}

val videoLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.GetContent(),
) { uri: Uri? ->
    if (uri != null) {
        ioScope.launch(Dispatchers.IO) {
            val picked = copyPickedFile(uri, "attachments")
            withContext(Dispatchers.Main) {
                if (picked != null) {
                    val (path, name, size) = picked
                    onAttachmentPicked("video", path, name, size)
                } else {
                    viewModel.notify("附件读取失败，换个文件再试")
                }
            }
        }
    }
}

val fileLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.OpenDocument(),
) { uri: Uri? ->
if (uri!= null) {
ioScope.launch(Dispatchers.IO) {
try {
val text = context.contentResolver.openInputStream(uri)
?.bufferedReader()?.use { it.readText()}
if (text!= null) {
val displayName = queryDisplayName(context, uri)?: "附件"
withContext(Dispatchers.Main) {
pendingAttachmentName = displayName
pendingAttachmentText = text.take(20000)
}
}
} catch (e: Exception) {
withContext(Dispatchers.Main) {
    viewModel.notify("文件读取失败，换个文件再试")
}
}
}
}
}

val saveMarkdownLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.CreateDocument("text/markdown"),
) { uri: Uri? ->
if (uri!= null) {
ioScope.launch(Dispatchers.IO) {
val markdown = renderPlenaraBlocksForExport(
viewModel.currentSessionMarkdown()?: "",
)
try {
val stream = context.contentResolver.openOutputStream(uri)
if (stream == null) {
    withContext(Dispatchers.Main) {
        viewModel.notify("导出失败：无法写入所选文件")
    }
} else {
    stream.use { output ->
        output.write(markdown.toByteArray(Charsets.UTF_8))
    }
    withContext(Dispatchers.Main) {
        viewModel.notify("已导出 Markdown")
    }
}
} catch (e: Exception) {
withContext(Dispatchers.Main) {
    viewModel.notify("导出失败：写入出错")
}
}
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
updateInput(if (input.isBlank()) spoken else input + spoken)
}
}
}

fun launchSpeech() {
val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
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
viewModel.notify("这台设备没有语音识别服务，可以打字输入")
}
}

fun doSend() {
if (!effectiveConfigured) {
    // Keep input + attachments; guide to fill the key instead of
    // silently clearing everything for a rejected send.
    viewModel.notify("还没有配置模型，先去「我的」填 API Key，输入已保留")
    return
}
if (viewModel.isGenerationBusy()) return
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
viewModel.flushDraft(draftOwnerSessionId(), "")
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
onClick = { flushCurrentDraft(); viewModel.newSession(); showHistory = false},
enabled =!isStreaming,
) { Text("新建")}
}
SessionListContent(
sessions = filteredSessions,
hasAnySession = sessions.isNotEmpty(),
searchQuery = searchQuery,
onSearchChange = { searchQuery = it},
currentSessionId = currentSessionId,
onOpen = { flushCurrentDraft(); viewModel.openSession(it.id); showHistory = false},
onPin = { viewModel.togglePin(it)},
onRename = {
renameTarget = it
renameText = it.title
},
onDelete = { deleteTarget = it},
autoDeleteDefaultDays = prefs.autoDeleteDefaultDays,
autoDeleteHard = prefs.autoDeleteHard,
onSetAutoDelete = { session, days ->
    viewModel.setSessionAutoDeleteDays(session.id, days)
},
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
.padding(bottom = if (WindowInsets.isImeVisible) 0.dp else bottomBarInset),
horizontalAlignment = Alignment.CenterHorizontally,
) {
// 顶栏（Telegram 风格：头像 + 标题 + 副标题，底部发丝线）
Row(
modifier = Modifier
.fillMaxWidth()
.background(MaterialTheme.colorScheme.surfaceContainerLow)
.padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
verticalAlignment = Alignment.CenterVertically,
) {
// v0.16 状态胶囊：绿点 + 会话名 + 模式，点按展开/收起历史。
Row(
modifier = Modifier
.weight(1f)
.clip(CircleShape)
.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.58f))
.border(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.34f), CircleShape)
.plenaraPressScaleClickable(prefs.motionLevel) {
if (!showSessionPane) showHistory = !showHistory
}
.padding(horizontal = 13.dp, vertical = 8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
Box(
modifier = Modifier.size(8.dp).clip(CircleShape)
.background(if (isStreaming) MaterialTheme.colorScheme.primary else Color(0xFF2FBF71)),
)
Spacer(Modifier.width(8.dp))
Column(modifier = Modifier.weight(1f, fill = false)) {
Text(
text = headerTitle,
style = MaterialTheme.typography.titleSmall.copy(letterSpacing = (-0.2).sp),
fontWeight = FontWeight.SemiBold,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
)
Text(
text = headerSubtitle,
style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
maxLines = 1,
overflow = TextOverflow.Ellipsis,
)
}
}
Spacer(Modifier.width(8.dp))
// v0.16 模型胶囊：当前模型 + 思考深度，点开选择模型面板。
HeaderPillButton(
text = (if (effectiveModel.isBlank()) "选择模型" else
    if (isDeepSeek) DeepSeek.displayName(effectiveModel) else effectiveModel) +
    " · 思考" + DeepSeek.thinkingLabel(prefs.deepSeekThinking) + " ▾",
primary = true,
motionLevel = prefs.motionLevel,
) { if (effectiveConfigured) showModelSheet = true else showSetupWizard = true }
Spacer(Modifier.width(6.dp))
Box {
HeaderPillButton(
text = "更多",
motionLevel = prefs.motionLevel,
) { headerMenuExpanded = true }
DropdownMenu(
expanded = headerMenuExpanded,
onDismissRequest = { headerMenuExpanded = false},
) {
if (!showSessionPane) {
DropdownMenuItem(
text = { Text(if (showHistory) "收起历史会话" else "历史会话") },
onClick = { headerMenuExpanded = false; showHistory = !showHistory },
)
}
DropdownMenuItem(
text = { Text("新建会话") },
enabled = !isStreaming,
onClick = {
headerMenuExpanded = false
flushCurrentDraft()
viewModel.newSession()
showHistory = false
},
)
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
val shareTitle = currentSession?.title?: "COGNARA 学习记录"
// 块渲染（JSON 解析）放后台线程，点击不卡；分享面板回主线程打开。
ioScope.launch {
val markdown = withContext(Dispatchers.Default) {
viewModel.currentSessionMarkdown()
?.let { renderPlenaraBlocksForExport(it) }
}
if (markdown!= null) {
val shareIntent = Intent(Intent.ACTION_SEND).apply {
type = "text/plain"
putExtra(Intent.EXTRA_SUBJECT, shareTitle)
putExtra(Intent.EXTRA_TEXT, markdown)
}
context.startActivity(
Intent.createChooser(shareIntent, "分享会话"),
)
}
}
},
)
DropdownMenuItem(
text = { Text("保存为文件")},
enabled = currentSession!= null,
onClick = {
headerMenuExpanded = false
val name = (currentSession?.title
?: "COGNARA 学习记录") + ".md"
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
text = { Text("本轮上下文")},
enabled = contextSnapshot != null,
onClick = {
headerMenuExpanded = false
showContextInspector = true
},
)
SessionAutoDeleteMenuSection(
currentDays = currentSession?.autoDeleteDays ?: 0,
enabled = currentSession != null,
onSelect = { days ->
currentSession?.let { viewModel.setSessionAutoDeleteDays(it.id, days) }
},
onDone = { headerMenuExpanded = false },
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
HorizontalDivider(
thickness = 0.7.dp,
color = MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
)
// 紧凑摘要行：模式 · 深度 · 思考 · 模型/配置，点按打开全部控制项
Row(
modifier = centered
.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
.clip(RoundedCornerShape(14.dp))
.background(
if (effectiveConfigured) {
MaterialTheme.colorScheme.surfaceContainerLow
} else {
MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
},
)
.border(
width = 0.8.dp,
color = if (effectiveConfigured) {
MaterialTheme.colorScheme.outline.copy(alpha = 0.34f)
} else {
MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
},
shape = RoundedCornerShape(14.dp),
)
.plenaraPressScaleClickable(prefs.motionLevel) {
if (effectiveConfigured) {
showControlSheet = true
} else {
showSetupWizard = true
}
}
.padding(horizontal = 13.dp, vertical = 8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
Text(
text = if (effectiveConfigured) {
buildString {
append(modeName)
append(" · ")
append(depthLabels.getOrElse(selectedDepth) { "" })
if (selectedRoundtable) append(" · 圆桌")
if (selectedSourceIds.isNotEmpty()) {
append(" · 资料 ${selectedSourceIds.size}")
}
if (webSearchOn) append(" · 联网")
if (isDeepSeek) {
append(" · 思考")
append(DeepSeek.thinkingLabel(prefs.deepSeekThinking))
if (prefs.smartRouting) append(" · 智能路由")
}

}
} else {
"还没填 API 密钥，点按填入就可以开始"
},
style = MaterialTheme.typography.labelMedium,
fontWeight = FontWeight.SemiBold,
color = if (effectiveConfigured) {
MaterialTheme.colorScheme.onSurfaceVariant
} else {
MaterialTheme.colorScheme.onErrorContainer
},
maxLines = 1,
overflow = TextOverflow.Ellipsis,
modifier = Modifier.weight(1f),
)
Text(
text = if (effectiveConfigured) "调整 ›" else "填入密钥 ›",
style = MaterialTheme.typography.labelMedium,
fontWeight = FontWeight.SemiBold,
color = MaterialTheme.colorScheme.primary,
)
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
                            flushCurrentDraft()
                            viewModel.openSession(it.id)
                            showHistory = false
                        },
                        onPin = { viewModel.togglePin(it) },
                        onRename = {
                            renameTarget = it
                            renameText = it.title
                        },
                        onDelete = { deleteTarget = it },
                        autoDeleteDefaultDays = prefs.autoDeleteDefaultDays,
                        autoDeleteHard = prefs.autoDeleteHard,
                        onSetAutoDelete = { session, days ->
                            viewModel.setSessionAutoDeleteDays(session.id, days)
                        },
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
                        containerColor = MaterialTheme.colorScheme.errorContainer
                            .copy(alpha = 0.88f),
                    ),
                    border = BorderStroke(
                        0.8.dp,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.36f),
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
                                TextButton(onClick = { showSetupWizard = true }) {
                                    Text("填入 API 密钥开始")
                                }
                            }
                            TextButton(onClick = { viewModel.dismissError() }) {
                                Text("关闭")
                            }
                        }
                    }
                }
            }

            // 生成中断恢复提示：最后一轮只有用户消息、没有回复且不在
            // 生成中，多半是生成被中断或进程被系统回收。已落库消息
            // 完整保留，提示可重试继续；刚发送的 3 秒内不打扰。
            val lastMessage = messages.lastOrNull()
            if (!isStreaming && error == null && queueWaiting == 0 &&
                lastMessage != null && lastMessage.role == "user" &&
                System.currentTimeMillis() - lastMessage.createdAt > 3_000 &&
                interruptedHintDismissedFor != lastMessage.id
            ) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme
                            .surfaceContainerLow,
                    ),
                    border = BorderStroke(
                        0.8.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = centered.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "上一轮回复可能没有完成（生成被中断或应用被系统回收）。" +
                                "已保存的消息都在，点重试可以继续这一轮。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row {
                            TextButton(onClick = { viewModel.retryLast() }) {
                                Text("重试")
                            }
                            TextButton(
                                onClick = {
                                    interruptedHintDismissedFor = lastMessage.id
                                },
                            ) { Text("知道了") }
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
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                EmptyStateIllustration(
                                    accent = Color(prefs.accentColor),
                                )
                                Text(
                                    StudyCabinLogic.greetingForHour(
                                        java.time.LocalTime.now().hour,
                                    ) + "，今天想真正搞懂什么？",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 16.dp),
                                )
                                Text(
                                    "说出一个目标、贴一道题，或报一个主题。COGNARA 会先判断你的起点，" +
                                        "再讲解、提问、模拟、检查，随你的表现调整节奏。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                        .copy(alpha = 0.92f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .widthIn(max = 420.dp)
                                        .padding(top = 8.dp),
                                )
                                // v0.16 模式筹码行：点选学习方式/深度。
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 16.dp),
                                ) {
                                    items(SystemPrompt.MODES, key = { it.id }) { mode ->
                                        FilterChip(
                                            selected = selectedMode == mode.id,
                                            onClick = { viewModel.setMode(mode.id) },
                                            label = { Text(mode.name) },
                                        )
                                    }
                                    item {
                                        AssistChip(
                                            onClick = { showControlSheet = true },
                                            label = {
                                                Text(
                                                    "深度 · " + depthLabels
                                                        .getOrElse(selectedDepth) { "" },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        // 建议卡片网格：点一下直接开始（未配置时先填入输入框）
                        exampleGoals.chunked(2).forEachIndexed { rowIndex, rowGoals ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowGoals.forEachIndexed { colIndex, goal ->
                                    PlenaraEntrance(
                                        index = 1 + rowIndex * 2 + colIndex,
                                        motionLevel = prefs.motionLevel,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(
                                                    MaterialTheme.colorScheme
                                                        .surfaceContainerLow,
                                                )
                                                .border(
                                                    width = 0.9.dp,
                                                    color = MaterialTheme.colorScheme
                                                        .outline
                                                        .copy(alpha = 0.36f),
                                                    shape = RoundedCornerShape(18.dp),
                                                )
                                                .plenaraPressScaleClickable(
                                                    prefs.motionLevel,
                                                ) {
                                                    if (effectiveConfigured) {
                                                        if (prefs.hapticsEnabled) {
                                                            haptic.performHapticFeedback(
                                                                HapticFeedbackType
                                                                    .TextHandleMove,
                                                            )
                                                        }
                                                        viewModel.send(goal)
                                                    } else {
                                                        updateInput(goal)
                                                    }
                                                }
                                                .padding(15.dp),
                                        ) {
                                            PIconChip(
                                                kind = listOf(
                                                    PIconKind.Target,
                                                    PIconKind.Book,
                                                    PIconKind.Code,
                                                    PIconKind.Spark,
                                                )[(rowIndex * 2 + colIndex) % 4],
                                                color = avatarColorFor(goal),
                                                size = 32.dp,
                                            )
                                            Text(
                                                goal,
                                                style = MaterialTheme.typography
                                                    .titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(top = 12.dp),
                                            )
                                            Text(
                                                "点按开始",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                                    .copy(alpha = 0.82f),
                                                modifier = Modifier.padding(top = 4.dp),
                                            )
                                        }
                                    }
                                }
                                repeat(2 - rowGoals.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        if (!effectiveConfigured) {
                            Button(
                                onClick = { showSetupWizard = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(top = 6.dp),
                            ) { Text("填入 API 密钥开始") }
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
                        contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        currentSession?.summary
                            ?.takeIf { it.isNotBlank() }
                            ?.let { summary ->
                                item(key = "summary", contentType = "summary") {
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
                        itemsIndexed(
                            messages,
                            key = { _, it -> it.id },
                            contentType = { _, it -> it.role },
                        ) { index, message ->
                            // Visual grouping only: same role + speaker
                            // within 5 minutes reads as one block.
                            val prev = messages.getOrNull(index - 1)
                            val next = messages.getOrNull(index + 1)
                            fun groupedWith(other: MessageEntity?): Boolean =
                                other != null && other.role == message.role &&
                                    other.speakerName == message.speakerName &&
                                    kotlin.math.abs(
                                        other.createdAt - message.createdAt,
                                    ) < 5 * 60 * 1000
                            val groupedTop = groupedWith(prev)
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
                                classroomEnabled = prefs.classroomModeEnabled,
                                ttsModelConfig = ttsModelConfig,
                                quizAttempt = quizAttempts[message.id],
                                quizResultsJson = prefs.quizResultsJson,
                                onAskAboutDeck = { text ->
                                    // Append, never clobber an existing draft.
                                    val quote = "关于讲义这部分：\n> " +
                                        text.take(300) + "\n\n我的问题："
                                    updateInput(
                                        if (input.isBlank()) quote
                                        else input.trimEnd() + "\n\n" + quote,
                                    )
                                    ioScope.launch { focusComposerInput() }
                                },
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
                                onDeleteRequest = { deleteMessageTarget = message },
                                motionLevel = prefs.motionLevel,
                                entrance = message.id == lastUserMessageId ||
                                    message.id == lastAssistantMessageId,
                                topGap = when {
                                    index == 0 ->
                                        if (currentSession?.summary
                                                .isNullOrBlank()
                                        ) {
                                            0.dp
                                        } else {
                                            12.dp
                                        }
                                    groupedTop -> 3.dp
                                    else -> 14.dp
                                },
                                groupedTop = groupedTop,
                                groupEnd = !groupedWith(next),
                            )
                        }
                        item(key = "followups", contentType = "followups") {
                    // v0.12 回复后建议追问 chips：模型 plenara-followups 块优先，
                    // 没有时本地按主题生成 3 条；点一下直接发送，可关闭。
                    val lastAssistantForFollowups = messages.lastOrNull()
                        ?.takeIf {
                            it.role == "assistant" && it.speakerName != "系统"
                        }
                    if (prefs.followupSuggestionsEnabled && !isStreaming &&
                        lastAssistantForFollowups != null &&
                        followupsDismissedFor != lastAssistantForFollowups.id
                    ) {
                        val followups = remember(lastAssistantForFollowups.id) {
                            parseFollowupSuggestions(lastAssistantForFollowups.content)
                                .ifEmpty {
                                    val topic = messages.lastOrNull { it.role == "user" }
                                        ?.content?.trim()?.take(18).orEmpty()
                                    if (topic.isBlank()) {
                                        listOf("举个例子", "出道题考我", "总结一下要点")
                                    } else {
                                        listOf(
                                            "举个例子说明「$topic」",
                                            "出道题考考我",
                                            "总结一下要点，再告诉我下一步学什么",
                                        )
                                    }
                                }
                        }
                        if (followups.isNotEmpty()) {
                            Column(
                                modifier = Modifier.padding(top = 10.dp),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    followups.forEach { suggestion ->
                                        AssistChip(
                                            onClick = { viewModel.send(suggestion) },
                                            label = {
                                                Text(
                                                    suggestion,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Visible,
                                                )
                                            },
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = {
                                            followupsDismissedFor =
                                                lastAssistantForFollowups.id
                                        },
                                    ) { Text("关闭") }
                                }
                            }
                        }
                    }
                        }
                        if (isStreaming) {
                            item(key = "streaming", contentType = "streaming") {
                                Box(modifier = Modifier.padding(top = 14.dp)) {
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
                                    motionLevel = prefs.motionLevel,
                                )
                                }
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
                        " · 缓存命中 ${hitRate ?: "—"}",
                    style = MaterialTheme.typography.labelSmall
                        .copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = 0.72f),
                    modifier = centered.padding(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = 0.dp,
                    ),
                )
            }


            // v0.10.0: 模型任务计划进度
            if (agentPlan.isNotEmpty()) {
                var planExpanded by remember { mutableStateOf(false) }
                val doneCount = agentPlan.count { it.status == "done" }
                Column(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        )
                        .border(
                            0.8.dp,
                            MaterialTheme.colorScheme.outline
                                .copy(alpha = 0.34f),
                            RoundedCornerShape(16.dp),
                        )
                        .clickable { planExpanded = !planExpanded }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "任务计划 $doneCount/${agentPlan.size}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (planExpanded) "收起" else "展开",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.fillMaxWidth().height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(
                                if (agentPlan.isEmpty()) 0f
                                else doneCount.toFloat() / agentPlan.size,
                            ).height(4.dp).clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    if (planExpanded) {
                        Spacer(Modifier.height(8.dp))
                        agentPlan.forEach { step ->
                            Text(
                                when (step.status) {
                                    "done" -> "✓ ${step.title}"
                                    "doing" -> "● ${step.title}"
                                    else -> "○ ${step.title}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (step.status == "done") {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            // v0.10.0: ask_user 结构化提问卡
            askRequest?.let { request ->
                var freeText by remember(request) { mutableStateOf("") }
                Column(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        )
                        .border(
                            0.9.dp,
                            MaterialTheme.colorScheme.primary
                                .copy(alpha = 0.55f),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(16.dp),
                ) {
                    Text(
                        "导师想确认一下",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        request.question,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    request.options.forEach { option ->
                        Box(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    MaterialTheme.colorScheme
                                        .surfaceContainerHigh.copy(alpha = 0.55f),
                                )
                                .border(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.32f),
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable { viewModel.answerAsk(option) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(option, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = freeText,
                            onValueChange = { freeText = it },
                            placeholder = { Text("或自己输入…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.answerAsk(freeText) },
                            enabled = freeText.isNotBlank(),
                        ) { Text("回答") }
                    }
                    TextButton(onClick = { viewModel.cancelAsk() }) {
                        Text("跳过，你看着办")
                    }
                }
            }

            // 排队 / 工具调用 / 总结状态
            if (queueWaiting > 0 || streamingToolNames.isNotEmpty() ||
                summarizing || reviewing
            ) {
                FlowRow(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (queueWaiting > 0) {
                        StatusChip("排队中 · 前面还有 $queueWaiting 个请求")
                    }
                    if (summarizing) {
                        StatusChip("正在总结此前对话…")
                    }
                    if (reviewing) {
                        StatusChip("正在复核答案…")
                    }
                    streamingToolNames.forEach { label ->
                        StatusChip("工具 · $label")
                    }
                }
            }

            // v0.12 后台任务进度（整课/长生成/单页重生成），可取消
            val runningTasks = backgroundTasks.filter {
                it.status == BackgroundTaskStatus.RUNNING
            }
            if (runningTasks.isNotEmpty()) {
                Column(
                    modifier = centered.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    runningTasks.forEach { task ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    MaterialTheme.colorScheme
                                        .surfaceContainerLow,
                                )
                                .border(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.34f),
                                    RoundedCornerShape(14.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    task.title + if (task.progressPercent in 0..100) {
                                        " · ${task.progressPercent}%"
                                    } else {
                                        ""
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                if (task.detail.isNotBlank()) {
                                    Text(
                                        task.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    viewModel.cancelBackgroundTask(task.taskId)
                                },
                            ) { Text("取消") }
                        }
                    }
                }
            }

            // v0.17 整课中途引导：生成中可改方向（对剩余章节生效），
            // 停止后可带引导续生成，结束后迟到的引导转追问建议。
            // 输入为本地状态；键盘避让靠下方输入区已有的 imePadding，
            // 这里不再叠加，避免键盘反复开合/跳动。
            lessonSteering?.takeIf { steering ->
                steering.active || steering.followUp != null ||
                    steering.resumableDeckId != null
            }?.let { steering ->
                LessonSteeringCard(
                    steering = steering,
                    modifier = centered.padding(
                        horizontal = 12.dp, vertical = 4.dp,
                    ),
                    onSubmit = { kind, text ->
                        viewModel.submitLessonSteering(kind, text)
                    },
                    onResume = {
                        steering.resumableDeckId?.let { deckId ->
                            viewModel.resumeLessonGeneration(deckId)
                        }
                    },
                    onDismissFollowUp = {
                        viewModel.dismissLessonFollowUp()
                    },
                    onFillFollowUp = { text ->
                        updateInput(text)
                        viewModel.dismissLessonFollowUp()
                    },
                )
            }

            // v0.12 @资料/@文件夹 建议：输入 @ 后点选插入，发送时注入原文
            val mentionToken = remember(input) {
                val at = input.lastIndexOf('@')
                if (at < 0) {
                    null
                } else {
                    val tail = input.substring(at + 1)
                    if (tail.any { it.isWhitespace() }) null else tail
                }
            }
            if (mentionToken != null) {
                val folderSuggestions = prefs.sourceFolders.filter {
                    mentionToken.isEmpty() ||
                        it.name.contains(mentionToken, ignoreCase = true)
                }
                val sourceSuggestions = sources.filter {
                    mentionToken.isEmpty() ||
                        it.title.contains(mentionToken, ignoreCase = true)
                }.take(6)
                if (folderSuggestions.isNotEmpty() ||
                    sourceSuggestions.isNotEmpty()
                ) {
                    LazyRow(
                        modifier = centered.padding(
                            horizontal = 12.dp, vertical = 4.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            folderSuggestions,
                            key = { "folder-" + it.id },
                            contentType = { "mention" },
                        ) { folder ->
                            AssistChip(
                                onClick = {
                                    val at = input.lastIndexOf('@')
                                    updateInput(
                                        input.substring(0, at) +
                                            "@" + folder.name + " ",
                                    )
                                },
                                label = { Text("@文件夹 · " + folder.name) },
                            )
                        }
                        items(
                            sourceSuggestions,
                            key = { "source-" + it.id },
                            contentType = { "mention" },
                        ) { source ->
                            AssistChip(
                                onClick = {
                                    val at = input.lastIndexOf('@')
                                    updateInput(
                                        input.substring(0, at) +
                                            "@" + source.title + " ",
                                    )
                                },
                                label = {
                                    Text(
                                        "@" + source.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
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
                        val bitmap = rememberDownsampledBitmap(path, maxDim = 160)
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "待发送图片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.outline
                                            .copy(alpha = 0.36f),
                                        RoundedCornerShape(10.dp),
                                    ),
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

            // 输入区：+ 附件 | 输入胶囊 | 语音/发送变形按钮
            // （imePadding 让键盘不遮挡输入框；输入是本地状态，不逐字进 VM）
            val canSend = input.isNotBlank() || pendingAttachmentText != null ||
                pendingImagePath != null || pendingMediaPath != null
            HorizontalDivider(
                thickness = 0.7.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Bottom,
            ) {
                Row(
                    modifier = centered.padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = 10.dp,
                        top = 8.dp,
                    ),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerHigh
                                    .copy(alpha = 0.72f),
                            )
                            .border(
                                0.8.dp,
                                MaterialTheme.colorScheme.outline
                                    .copy(alpha = 0.36f),
                                CircleShape,
                            )
                            .plenaraPressScaleClickable(prefs.motionLevel) {
                                showAttachSheet = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        PIcon(
                            kind = PIconKind.Plus,
                            color = MaterialTheme.colorScheme.primary,
                            size = 22.dp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { updateInput(it) },
                        placeholder = {
                            Text(
                                "说说你想学什么，或贴一道题…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        shape = RoundedCornerShape(26.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme
                                .surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme
                                .surfaceContainer,
                            focusedTextColor = MaterialTheme.colorScheme
                                .onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme
                                .onSurface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                                .copy(alpha = 0.78f),
                            unfocusedBorderColor = MaterialTheme.colorScheme
                                .outline.copy(alpha = 0.48f),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(inputFocusRequester),
                        maxLines = 5,
                    )
                    Spacer(Modifier.width(8.dp))
                    val sendPrimary = MaterialTheme.colorScheme.primary
                    // Flat send fill (v0.11.3): solid deepened primary.
                    val sendBrush = remember(sendPrimary) {
                        val flat = blendColor(sendPrimary, Color(0xFF0A1220), 0.10f)
                        Brush.linearGradient(listOf(flat, flat))
                    }
                    AnimatedContent(
                        modifier = Modifier.padding(bottom = 4.dp),
                        targetState = when {
                            isStreaming -> "stop"
                            canSend -> "send"
                            else -> "mic"
                        },
                        transitionSpec = {
                            val ms = when (prefs.motionLevel) {
                                "off" -> 0
                                "light" -> 90
                                else -> 130
                            }
                            (fadeIn(tween(ms)) +
                                scaleIn(tween(ms), initialScale = 0.85f)) togetherWith
                                (fadeOut(tween(ms)) +
                                    scaleOut(tween(ms), targetScale = 0.85f))
                        },
                        label = "sendMorph",
                    ) { mode ->
                        when (mode) {
                            "stop" -> Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        MaterialTheme.colorScheme.errorContainer,
                                    )
                                    .border(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.error
                                            .copy(alpha = 0.34f),
                                        RoundedCornerShape(999.dp),
                                    )
                                    .plenaraPressScaleClickable(
                                        prefs.motionLevel,
                                    ) { viewModel.stopGeneration() }
                                    .padding(horizontal = 18.dp, vertical = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "停止",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme
                                        .onErrorContainer,
                                )
                            }
                            "send" -> Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(sendBrush)
                                    .border(
                                        0.8.dp,
                                        Color.White.copy(alpha = 0.22f),
                                        RoundedCornerShape(999.dp),
                                    )
                                    .plenaraPressScaleClickable(
                                        prefs.motionLevel,
                                    ) { doSend() }
                                    .padding(horizontal = 18.dp, vertical = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PIcon(
                                        kind = PIconKind.Send,
                                        color = Color.White,
                                        size = 16.dp,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "发送",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                    )
                                }
                            }
                            else -> Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.primaryContainer
                                            .copy(alpha = 0.88f),
                                    )
                                    .border(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.primary
                                            .copy(alpha = 0.30f),
                                        CircleShape,
                                    )
                                    .plenaraPressScaleClickable(
                                        prefs.motionLevel,
                                    ) { launchSpeech() },
                                contentAlignment = Alignment.Center,
                            ) {
                                PIcon(
                                    kind = PIconKind.Mic,
                                    color = MaterialTheme.colorScheme
                                        .onPrimaryContainer,
                                    size = 21.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }


    // 学习控制面板：摘要行点开，全部控制项都在这里（≤2 次点按可达）
    if (showControlSheet) {
        ModalBottomSheet(
            onDismissRequest = { showControlSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .padding(bottom = 20.dp),
            ) {
                Text(
                    "学习设置",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                // Chip palette: tonal unselected, primary-tinted selected,
                // so chips stay legible on the sheet in the light theme.
                val chipColors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme
                        .surfaceContainerHigh.copy(alpha = 0.62f),
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme
                        .primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme
                        .onPrimaryContainer,
                )
                val assistColors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme
                        .surfaceContainerHigh.copy(alpha = 0.62f),
                    labelColor = MaterialTheme.colorScheme.onSurface,
                )
                val assistBorder = BorderStroke(
                    0.8.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.36f),
                )
                SheetSectionTitle("学习方式")

LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
items(SystemPrompt.MODES, key = { it.id}, contentType = { "mode" }) { mode ->
FilterChip(
colors = chipColors,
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
modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
)
}
LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("深度", style = MaterialTheme.typography.labelLarge)
}
items(depthLabels.indices.toList(), key = { it}, contentType = { "depth" }) { depth ->
FilterChip(
colors = chipColors,
selected = selectedDepth == depth,
onClick = { viewModel.setDepth(depth)},
label = { Text(depthLabels[depth])},
)
}
}
LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
FilterChip(
colors = chipColors,
selected = selectedRoundtable,
onClick = { viewModel.setRoundtable(!selectedRoundtable)},
label = { Text("圆桌")},
)
}
item {
FilterChip(
colors = chipColors,
selected = prefs.roundtableClassmateEnabled,
onClick = {
    viewModel.updatePrefs {
        it.copy(
            roundtableClassmateEnabled =
                !it.roundtableClassmateEnabled,
        )
    }
},
label = { Text("AI 同学") },
)
}
item {
FilterChip(
colors = chipColors,
selected = selectedSourceIds.isNotEmpty(),
onClick = { showControlSheet = false; showSourcesDialog = true},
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
colors = chipColors,
selected = webSearchOn,
onClick = { viewModel.setWebSearchOn(!webSearchOn)},
label = { Text("联网")},
)
}
}
LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("模型配置", style = MaterialTheme.typography.labelLarge)
}
item {
val activeName = prefs.activeProfile()?.name?.ifBlank { null }
FilterChip(
colors = chipColors,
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
items(prefs.profiles, key = { it.id }, contentType = { "config" }) { profile ->
FilterChip(
colors = chipColors,
selected = boundConfigId == profile.id,
onClick = { viewModel.setSessionConfig(profile.id) },
label = { Text(profile.name.ifBlank { "未命名配置" }) },
)
}
}
if (prefs.profiles.isEmpty() || !effectiveConfigured) {
Button(
onClick = { showControlSheet = false; showSetupWizard = true },
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
.heightIn(min = 48.dp),
) { Text("填入 API 密钥开始") }
}
if (isDeepSeek) {
LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
item {
Text("思考", style = MaterialTheme.typography.labelLarge)
}
items(DeepSeek.THINKING_LEVELS, key = { it.first}, contentType = { "thinking" }) { (level, label) ->
FilterChip(
colors = chipColors,
selected = prefs.deepSeekThinking == level,
onClick = {
viewModel.updatePrefs { it.copy(deepSeekThinking = level)}
},
label = { Text(label)},
)
}
item {
FilterChip(
colors = chipColors,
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
modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
)
}
if (selectedRoundtable) {
val enabledTutors = prefs.tutors.filter { it.enabled}
if (enabledTutors.isEmpty()) {
Text(
"还没有启用的导师，去「我的」里启用至少两位导师。",
style = MaterialTheme.typography.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = Modifier.fillMaxWidth().padding(
horizontal = 16.dp,
vertical = 2.dp,
),
)
} else {
LazyRow(
modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically,
) {
items(enabledTutors, key = { it.id}, contentType = { "tutor" }) { tutor ->
AssistChip(
colors = assistColors,
border = assistBorder,
onClick = {
val mention = "@" + tutor.name + " "
if (!input.contains("@" + tutor.name)) {
updateInput(mention + input)
}
showControlSheet = false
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
modifier = Modifier.fillMaxWidth().padding(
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
modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
)
}

                SheetSectionTitle("快速操作")
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        prefs.quickPrompts,
                        key = { it },
                        contentType = { "quickPrompt" },
                    ) { prompt ->
                        AssistChip(
colors = assistColors,
border = assistBorder,
                            onClick = {
                                if (!isStreaming) {
                                    if (prefs.hapticsEnabled) {
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove,
                                        )
                                    }
                                    showControlSheet = false
                                    viewModel.send(prompt)
                                }
                            },
                            enabled = !isStreaming,
                            label = { Text(prompt) },
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
colors = assistColors,
border = assistBorder,
                        onClick = {
                            showControlSheet = false
                            showAttachSheet = true
                        },
                        label = { Text("附件与生成…") },
                    )
                    AssistChip(
colors = assistColors,
border = assistBorder,
                        onClick = {
                            showControlSheet = false
                            onOpenSettings()
                        },
                        label = { Text("模型配置详情") },
                    )
                }
            }
        }
    }


    // v0.16 选择模型面板：配置卡片 + 思考深度分段 + 管理模型。
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .padding(bottom = 20.dp),
            ) {
                Text(
                    "选择模型",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                val activeName = prefs.activeProfile()?.name?.ifBlank { null }
                ModelChoiceRow(
                    title = if (activeName != null) "跟随默认（$activeName）" else "跟随默认",
                    subtitle = "使用「我的」里设定的默认配置",
                    selected = boundConfigId == null,
                    motionLevel = prefs.motionLevel,
                ) { viewModel.setSessionConfig(null) }
                prefs.profiles.forEach { profile ->
                    val modelName = profile.modelList().firstOrNull().orEmpty()
                    ModelChoiceRow(
                        title = profile.name.ifBlank { "未命名配置" },
                        subtitle = if (DeepSeek.isDeepSeek(profile.baseUrl)) {
                            DeepSeek.displayName(modelName)
                        } else {
                            modelName.ifBlank { "未填模型" }
                        },
                        selected = boundConfigId == profile.id,
                        motionLevel = prefs.motionLevel,
                    ) { viewModel.setSessionConfig(profile.id) }
                }
                SheetSectionTitle("思考深度")
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        DeepSeek.THINKING_OFF to "不思考",
                        DeepSeek.THINKING_LOW to "低",
                        DeepSeek.THINKING_HIGH to "高",
                        DeepSeek.THINKING_MAX to "最高",
                    ).forEach { (level, label) ->
                        val selected = prefs.deepSeekThinking == level
                        Box(
                            modifier = Modifier.weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent,
                                )
                                .plenaraPressScaleClickable(prefs.motionLevel) {
                                    viewModel.updatePrefs {
                                        it.copy(
                                            deepSeekThinking = level,
                                            reasoningEnabled =
                                                level != DeepSeek.THINKING_OFF,
                                            reasoningEffort = when (level) {
                                                DeepSeek.THINKING_LOW -> "low"
                                                DeepSeek.THINKING_MAX -> "high"
                                                else -> "medium"
                                            },
                                        )
                                    }
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
                Text(
                    "思考越深想得越久也越贵；日常学习用「高」，难题开「最高」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = { showModelSheet = false; onOpenSettings() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("管理模型") }
            }
        }
    }

    // + 面板：附件与生成动作
    if (showVoiceChat) {
        val latestAssistant = messages.lastOrNull { it.role == "assistant" }
            ?.content.orEmpty()
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showVoiceChat = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
            ),
        ) {
        VoiceChatScreen(
            onClose = { showVoiceChat = false },
            onSendText = { viewModel.send(it) },
            streamingText = if (isStreaming) streamingText else latestAssistant,
            isGenerating = isStreaming,
            onStop = { viewModel.stopGeneration() },
            modifier = Modifier.fillMaxSize(),
        )
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .padding(bottom = 20.dp),
            ) {
                Text(
                    "添加与生成",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                AttachSheetRow(PIconKind.Image, "图片", "拍题或截图，让导师看图讲解") {
                    showAttachSheet = false
                    imageLauncher.launch("image/*")
                }
                AttachSheetRow(PIconKind.Note, "文件", "导入文本 / Markdown 作为提问材料") {
                    showAttachSheet = false
                    fileLauncher.launch(
                        arrayOf(
                            "text/plain",
                            "text/markdown",
                            "text/*",
                            "application/json",
                        ),
                    )
                }
                AttachSheetRow(PIconKind.Mic, "音频", "上传录音文件解析") {
                    showAttachSheet = false
                    audioLauncher.launch("audio/*")
                }
                AttachSheetRow(PIconKind.Eye, "视频", "上传视频文件解析") {
                    showAttachSheet = false
                    videoLauncher.launch("video/*")
                }
                AttachSheetRow(PIconKind.Mic, "语音输入", "说话转成文字填入输入框") {
                    showAttachSheet = false
                    launchSpeech()
                }
                AttachSheetRow(PIconKind.Message, "语音对话", "和导师连续语音对话，可打断") {
                    showAttachSheet = false
                    showVoiceChat = true
                }
                AttachSheetRow(PIconKind.Spark, "手写画板", "写下推导过程，请导师检查") {
                    showAttachSheet = false
                    showDrawingPad = true
                }
                SheetSectionTitle("生成")
                AttachSheetRow(
                    PIconKind.Target,
                    "生成整课",
                    "一轮产出讲义、测验、闪卡和音频讲解",
                    enabled = !isStreaming,
                ) {
                    showAttachSheet = false
                    wholeLessonTopic = input.trim()
                    wholeLessonDepth = selectedDepth.coerceIn(
                        0,
                        depthLabels.lastIndex,
                    )
                    showWholeLessonForm = true
                }
                AttachSheetRow(
                    PIconKind.Book,
                    "生成讲义",
                    "把正在聊的主题整理成讲义",
                    enabled = !isStreaming,
                ) {
                    showAttachSheet = false
                    viewModel.send(
                        "请把我们正在聊的主题整理成一份讲义，用 plenara-deck 代码块输出" +
                            "（包含 title 和 slides，每页含 title、body、note），页数适中、要点清晰。",
                    )
                }
                AttachSheetRow(
                    PIconKind.Book,
                    "讲义库",
                    "打开已保存的讲义，逐页重生成与重排",
                ) {
                    showAttachSheet = false
                    onOpenDeckLibrary()
                }
                AttachSheetRow(
                    PIconKind.Flag,
                    "项目式学习",
                    "讨论、计划、动手、复盘，把主题做成作品",
                ) {
                    showAttachSheet = false
                    onOpenPbl()
                }
                AttachSheetRow(
                    PIconKind.Mic,
                    "音频讲解",
                    "生成一段适合朗读的讲解脚本",
                    enabled = !isStreaming,
                ) {
                    showAttachSheet = false
                    viewModel.send(
                        "请把我们正在聊的主题写成一段音频讲解脚本，用 plenara-audio 代码块输出" +
                            "（包含 title 和 lines，每行含 speaker、text），口语化、适合朗读。",
                    )
                }
                AttachSheetRow(
                    PIconKind.Sources,
                    "存为资料",
                    "把本会话存入资料库，之后可引用",
                    enabled = messages.isNotEmpty(),
                ) {
                    showAttachSheet = false
                    viewModel.saveSessionAsSource()
                }
                if (prefs.autoTts) {
                    AttachSheetRow(PIconKind.Check, "停止朗读", "停止当前自动朗读") {
                        showAttachSheet = false
                        tts.stop()
                    }
                }
            }
        }
    }

    // 生成整课表单：主题预填当前输入，选时长与深度后先出大纲确认，
    // 再逐节生成落讲义库。不自动聚焦输入框，避免键盘反复弹起。
    if (showWholeLessonForm) {
        ModalBottomSheet(
            onDismissRequest = { showWholeLessonForm = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    Text(
                        "生成整课",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "先生成大纲供你增删改确认，再逐节生成讲义落入讲义库，" +
                            "最后配测验、闪卡和音频讲解。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                OutlinedTextField(
                    value = wholeLessonTopic,
                    onValueChange = { wholeLessonTopic = it },
                    label = { Text("主题") },
                    placeholder = { Text("例如：傅里叶变换的直观理解") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 1,
                    maxLines = 3,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "预计学习时长",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(15, 30, 45, 60).forEach { minutes ->
                            FilterChip(
                                selected = wholeLessonMinutes == minutes,
                                onClick = { wholeLessonMinutes = minutes },
                                label = { Text("$minutes 分钟") },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "深度",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        depthLabels.forEachIndexed { depth, label ->
                            FilterChip(
                                selected = wholeLessonDepth == depth,
                                onClick = { wholeLessonDepth = depth },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { showWholeLessonForm = false },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            val topic = wholeLessonTopic.trim()
                            if (topic.isNotEmpty() && !isStreaming) {
                                showWholeLessonForm = false
                                if (topic == input.trim()) updateInput("")
                                viewModel.requestLessonOutline(
                                    topic = topic,
                                    minutes = wholeLessonMinutes,
                                    depthLabel = depthLabels.getOrElse(
                                        wholeLessonDepth,
                                    ) { "基础" },
                                )
                            }
                        },
                        enabled = wholeLessonTopic.isNotBlank() && !isStreaming,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("先看大纲")
                    }
                }
            }
        }
    }

    // v0.12 整课大纲确认：增删改/上下移后逐节生成落讲义库。
    // 编辑状态为本地状态（键盘稳定性），确认时才写回 ViewModel。
    lessonOutline?.takeIf { LocalPageVisible.current }?.let { draft ->
        var editedSections by remember(draft.topic, draft.loading) {
            mutableStateOf(draft.sections)
        }
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissLessonOutline() },
            sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = true,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "整课大纲 · ${draft.topic}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "约 ${draft.minutes} 分钟 · ${draft.depthLabel}。" +
                        "改好大纲后逐节生成讲义，落入讲义库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.loading) {
                    Text(
                        "正在生成大纲…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                draft.error?.let { errorText ->
                    Text(
                        errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                editedSections.forEachIndexed { index, section ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            .border(
                                0.8.dp,
                                MaterialTheme.colorScheme.outline
                                    .copy(alpha = 0.34f),
                                RoundedCornerShape(14.dp),
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "第 ${index + 1} 节",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (index > 0) {
                                        editedSections =
                                            editedSections.toMutableList()
                                                .also {
                                                    it.add(
                                                        index - 1,
                                                        it.removeAt(index),
                                                    )
                                                }
                                    }
                                },
                                enabled = index > 0,
                            ) { Text("上移") }
                            TextButton(
                                onClick = {
                                    if (index < editedSections.lastIndex) {
                                        editedSections =
                                            editedSections.toMutableList()
                                                .also {
                                                    it.add(
                                                        index + 1,
                                                        it.removeAt(index),
                                                    )
                                                }
                                    }
                                },
                                enabled = index < editedSections.lastIndex,
                            ) { Text("下移") }
                            TextButton(
                                onClick = {
                                    editedSections =
                                        editedSections.filterIndexed { i, _ ->
                                            i != index
                                        }
                                },
                            ) {
                                Text(
                                    "删除",
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        OutlinedTextField(
                            value = section.title,
                            onValueChange = { value ->
                                editedSections =
                                    editedSections.mapIndexed { i, item ->
                                        if (i == index) {
                                            item.copy(title = value)
                                        } else {
                                            item
                                        }
                                    }
                            },
                            label = { Text("节标题") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = section.goal,
                            onValueChange = { value ->
                                editedSections =
                                    editedSections.mapIndexed { i, item ->
                                        if (i == index) {
                                            item.copy(goal = value)
                                        } else {
                                            item
                                        }
                                    }
                            },
                            label = { Text("本节目标") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        editedSections = editedSections +
                            com.plenara.app.LessonOutlineSection(
                                title = "新的一节",
                                goal = "",
                            )
                    },
                    enabled = !draft.loading && editedSections.size < 16,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("添加一节") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.dismissLessonOutline() },
                        modifier = Modifier.weight(1f),
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            viewModel.updateLessonOutline(editedSections)
                            viewModel.confirmLessonOutline()
                        },
                        enabled = !draft.loading &&
                            editedSections.any { it.title.isNotBlank() },
                        modifier = Modifier.weight(1f),
                    ) { Text("按大纲生成") }
                }
            }
        }
    }

    if (showSetupWizard) {
        SetupWizardSheet(
            viewModel = viewModel,
            onDismiss = { showSetupWizard = false },
        )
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
                            updateInput(
                                if (input.isBlank()) {
                                    note
                                } else {
                                    input + "\n" + note
                                },
                            )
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

    // 本轮上下文检视器
    if (showContextInspector) {
        val snapshot = contextSnapshot
        AlertDialog(
            onDismissRequest = { showContextInspector = false },
            title = { Text("本轮上下文") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = snapshot?.text
                            ?: "还没有发送过消息，发送一轮后这里会显示" +
                                "实际发给模型的内容构成。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        snapshot?.let {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(
                                    it.text,
                                ),
                            )
                        }
                    },
                    enabled = snapshot != null,
                ) { Text("复制") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showContextInspector = false },
                ) { Text("关闭") }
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
                            items(sources, key = { it.id }, contentType = { "source" }) { source ->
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
            text = {
                Text(
                    "确定要删除「${session.title}」吗？" +
                        trashRetentionText(prefs.trashRetentionDays),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSession(session.id)
                        deleteTarget = null
                    },
                ) { Text("移入回收站") }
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

    // 删除消息确认（无恢复接口，不提供假撤销）
    deleteMessageTarget?.let { message ->
        AlertDialog(
            onDismissRequest = { deleteMessageTarget = null },
            title = { Text("删除这条消息？") },
            text = { Text("删除后无法恢复，也不会进入回收站。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMessage(message)
                        deleteMessageTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteMessageTarget = null }) {
                    Text("取消")
                }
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
    autoDeleteDefaultDays: Int = 0,
    autoDeleteHard: Boolean = false,
    onSetAutoDelete: (SessionEntity, Int) -> Unit = { _, _ -> },
    listModifier: Modifier = Modifier,
) {
    if (autoDeleteDefaultDays > 0) {
        Text(
            text = "新建会话默认 " + autoDeleteDaysLabel(autoDeleteDefaultDays) +
                "后自动过期" +
                if (autoDeleteHard) {
                    "并直接永久删除，可在会话菜单里单独调整。"
                } else {
                    "并移入回收站，可在会话菜单里单独调整。"
                },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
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
            items(sessions, key = { it.id }, contentType = { "session" }) { session ->
                SessionListRow(
                    session = session,
                    selected = session.id == currentSessionId,
                    onOpen = { onOpen(session) },
                    onPin = { onPin(session) },
                    onRename = { onRename(session) },
                    onDelete = { onDelete(session) },
                    onSetAutoDelete = { days -> onSetAutoDelete(session, days) },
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
    onSetAutoDelete: (Int) -> Unit = {},
) {
    var menuExpanded by remember(session.id) { mutableStateOf(false) }
    // 自动过期倒计时：按最后活动时间 updatedAt 推算剩余天数。
    val autoDeleteRemainDays = remember(session.updatedAt, session.autoDeleteDays) {
        if (session.autoDeleteDays > 0) {
            sessionAutoDeleteRemainingDays(session, System.currentTimeMillis())
        } else {
            null
        }
    }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                autoDeleteRemainDays?.let { remainDays ->
                    PBadge(
                        text = when {
                            remainDays <= 0 -> "已到期"
                            remainDays == 1L -> "1 天内过期"
                            else -> "剩 $remainDays 天"
                        },
                        color = if (remainDays <= 1) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.width(2.dp))
                }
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
                    SessionAutoDeleteMenuSection(
                        currentDays = session.autoDeleteDays,
                        onSelect = onSetAutoDelete,
                        onDone = { menuExpanded = false },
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
            }
        },
    )
}

/** 自动过期天数文案：0 = 关，其余为 1 / 7 / 30 天。 */
private fun autoDeleteDaysLabel(days: Int): String = when (days) {
    0 -> "关"
    1 -> "1 天"
    7 -> "7 天"
    30 -> "30 天"
    else -> "$days 天"
}

/** 距自动过期的剩余天数（向上取整，已到期为 0）。 */
private fun sessionAutoDeleteRemainingDays(
    session: SessionEntity,
    now: Long,
): Long {
    val remainMs = session.updatedAt +
        session.autoDeleteDays * 86_400_000L - now
    return if (remainMs <= 0) {
        0
    } else {
        (remainMs + 86_399_999L) / 86_400_000L
    }
}

/** 回收站保留文案：0 = 永不自动清理。 */
internal fun trashRetentionText(retentionDays: Int): String =
    if (retentionDays <= 0) {
        "将移入回收站，可随时恢复，不会自动清理。"
    } else {
        "将移入回收站，保留 $retentionDays 天内可恢复，逾期自动清理。"
    }

/**
 * 「自动过期」菜单段：点开后在同一菜单内展开关 / 1 / 7 / 30 天，
 * 当前值带勾选图标。列表项菜单与顶栏更多菜单共用。
 */
@Composable
private fun SessionAutoDeleteMenuSection(
    currentDays: Int,
    onSelect: (Int) -> Unit,
    onDone: () -> Unit,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    DropdownMenuItem(
        text = {
            Text("自动过期 · " + autoDeleteDaysLabel(currentDays))
        },
        enabled = enabled,
        onClick = { expanded = !expanded },
        trailingIcon = {
            Text(
                if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
    if (expanded) {
        listOf(0, 1, 7, 30).forEach { days ->
            DropdownMenuItem(
                text = { Text("　" + autoDeleteDaysLabel(days)) },
                enabled = enabled,
                onClick = {
                    onSelect(days)
                    onDone()
                },
                trailingIcon = if (days == currentDays) {
                    {
                        PIcon(
                            kind = PIconKind.Check,
                            size = 18.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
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

/** Compact tonal pill for the conversation header actions. */

/** v0.16 选择模型面板的一行配置卡片。 */
@Composable
private fun ModelChoiceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    motionLevel: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) scheme.primaryContainer.copy(alpha = 0.55f)
                else scheme.surfaceContainerLow,
            )
            .border(
                0.8.dp,
                if (selected) scheme.primary.copy(alpha = 0.55f)
                else scheme.outline.copy(alpha = 0.34f),
                RoundedCornerShape(16.dp),
            )
            .plenaraPressScaleClickable(motionLevel) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (selected) {
            Text("✓", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = scheme.primary)
        }
    }
}

@Composable
private fun HeaderPillButton(
    text: String,
    motionLevel: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(CircleShape)
            .background(
                if (primary) {
                    scheme.primaryContainer.copy(alpha = 0.82f)
                } else {
                    scheme.surfaceContainerHigh.copy(alpha = 0.58f)
                },
            )
            .border(
                0.8.dp,
                if (primary) {
                    scheme.primary.copy(alpha = 0.34f)
                } else {
                    scheme.outline.copy(alpha = 0.34f)
                },
                CircleShape,
            )
            .plenaraPressScaleClickable(motionLevel, enabled = enabled) {
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = (if (primary) scheme.primary else scheme.onSurfaceVariant)
                .copy(alpha = if (enabled) 1f else 0.45f),
            maxLines = 1,
        )
    }
}

/**
 * Bubble shape based on the user's radius. The tail-side bottom corner
 * only pinches on the last bubble of a group; grouped neighbours get a
 * softened corner instead, so a block reads as one shape.
 */
private fun bubbleShape(
    cornerRadius: Float,
    isUser: Boolean,
    tail: Boolean = true,
    groupedTop: Boolean = false,
): RoundedCornerShape {
    val base = cornerRadius.coerceIn(6f, 28f).dp
    val soft = (base.value * 0.62f).dp
    val tailCorner = if (tail) 5.dp else soft
    val topTailCorner = if (groupedTop) soft else base
    return if (isUser) {
        RoundedCornerShape(
            topStart = base,
            topEnd = topTailCorner,
            bottomEnd = tailCorner,
            bottomStart = base,
        )
    } else {
        RoundedCornerShape(
            topStart = topTailCorner,
            topEnd = base,
            bottomEnd = base,
            bottomStart = tailCorner,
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
    motionLevel: String = "standard",
) {
    val (visibleText, thinkText) = remember(text) { ThinkTags.split(text) }
    val shownReasoning = listOf(reasoning, thinkText)
        .filter { it.isNotBlank() }.joinToString("\n")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        if (showAvatar) {
            GradientRingAvatar(
                name = speakerName ?: "COGNARA",
                size = 32.dp,
                colorArgb = if (speakerColor != 0L) speakerColor else null,
            )
            Spacer(Modifier.width(7.dp))
        }
        val shape = bubbleShape(cornerRadius, isUser = false)
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = 0.9.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.36f),
                    shape = shape,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            speakerName?.let { name ->
                SpeakerLabel(name = name, colorArgb = speakerColor)
                Spacer(Modifier.height(4.dp))
            }
            if (shownReasoning.isNotBlank() && reasoningDisplay != "hidden") {
                ReasoningCard(
                    reasoning = shownReasoning,
                    streaming = visibleText.isBlank(),
                    startedAt = startedAt,
                    defaultExpanded = visibleText.isBlank(),
                    style = reasoningDisplay,
                    motionLevel = motionLevel,
                )
                Spacer(Modifier.height(6.dp))
            }
            if (visibleText.isBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 3.dp),
                ) {
                    TypingDots(motionLevel = motionLevel)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (shownReasoning.isNotBlank()) {
                            "正在思考…"
                        } else {
                            "思考中…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    modelName?.takeIf { it.isNotBlank() }?.let { model ->
                        Spacer(Modifier.width(8.dp))
                        Text(
                            DeepSeek.displayName(model),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                .copy(alpha = 0.7f),
                        )
                    }
                }
            } else {
                MarkdownText(text = MemoryParser.stripForDisplay(visibleText))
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
    classroomEnabled: Boolean = true,
    ttsModelConfig: TtsModelConfig? = null,
    quizAttempt: QuizAttemptEntity?,
    quizResultsJson: String = "{}",
    onAskAboutDeck: ((String) -> Unit)? = null,
    planChecked: Set<Int>,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onEditRequest: () -> Unit,
    onDeleteRequest: () -> Unit = {},
    motionLevel: String = "standard",
    entrance: Boolean = false,
    topGap: Dp = 14.dp,
    groupedTop: Boolean = false,
    groupEnd: Boolean = true,
) {
    val isUser = message.role == "user"
    val context = LocalContext.current
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    val timeText = remember(message.createdAt) {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(message.createdAt))
    }

    PlenaraEntrance(
        index = 0,
        motionLevel = if (entrance) motionLevel else "off",
    ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = topGap),
        verticalAlignment = Alignment.Top,
    ) {
        if (!isUser && showAvatar) {
            if (groupedTop) {
                // Keep the bubble column aligned inside a group.
                Spacer(Modifier.width(43.dp))
            } else {
                GradientRingAvatar(
                    name = message.speakerName ?: "COGNARA",
                    size = 32.dp,
                    colorArgb = if (message.speakerColor != 0L) {
                        message.speakerColor
                    } else {
                        null
                    },
                )
                Spacer(Modifier.width(7.dp))
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        ) {
            val shape = bubbleShape(cornerRadius, isUser, groupEnd, groupedTop)
            val bubbleModifier = when (bubbleStyle) {
                "card" -> Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(cornerRadius.coerceIn(6f, 28f).dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        width = 0.9.dp,
                        color = MaterialTheme.colorScheme.outline
                            .copy(alpha = 0.36f),
                        shape = RoundedCornerShape(
                            cornerRadius.coerceIn(6f, 28f).dp,
                        ),
                    )
                    .padding(
                        start = 14.dp, end = 14.dp, top = 10.dp, bottom = 8.dp,
                    )
                "minimal" -> Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp, horizontal = 2.dp)
                else -> {
                    // Flat user bubble (v0.11.3): solid deepened primary.
                    val userFlat = blendColor(
                        MaterialTheme.colorScheme.primary,
                        Color(0xFF0A1220), 0.10f,
                    )
                    val userBrush = Brush.linearGradient(
                        listOf(userFlat, userFlat),
                    )
                    val base = Modifier
                        .fillMaxWidth(if (isUser) 0.84f else 1f)
                        .clip(shape)
                        .then(
                            if (isUser) {
                                Modifier.background(userBrush)
                            } else {
                                Modifier.background(
                                    MaterialTheme.colorScheme
                                        .surfaceContainerLow,
                                )
                            },
                        )
                    val bordered = if (isUser) {
                        base.border(
                            width = 0.8.dp,
                            color = Color.White.copy(alpha = 0.16f),
                            shape = shape,
                        )
                    } else {
                        base.border(
                            width = 0.9.dp,
                            color = MaterialTheme.colorScheme.outline
                                .copy(alpha = 0.36f),
                            shape = shape,
                        )
                    }
                    bordered.padding(
                        start = 14.dp, end = 14.dp, top = 10.dp, bottom = 8.dp,
                    )
                }
            }
            Column(modifier = bubbleModifier) {
                if (!isUser) {
                    message.speakerName?.let { speakerName ->
                        SpeakerLabel(
                            name = speakerName,
                            colorArgb = message.speakerColor,
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                }
                message.imagePath?.let { path ->
                    val bitmap = rememberDownsampledBitmap(path, maxDim = 900)
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant
                                        .copy(alpha = 0.6f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "图片加载中…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (!isUser && !message.reasoning.isNullOrBlank() &&
                    reasoningDisplay != "hidden"
                ) {
                    ReasoningCard(
                        reasoning = message.reasoning,
                        streaming = false,
                        startedAt = 0L,
                        defaultExpanded = false,
                        reasoningTokens = message.reasoningTokens,
                        style = reasoningDisplay,
                        motionLevel = motionLevel,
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
                        MarkdownText(
                            text = message.content,
                            baseStyle = MaterialTheme.typography.bodyLarge
                                .copy(
                                    color = if (bubbleStyle == "minimal" ||
                                        bubbleStyle == "card"
                                    ) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        Color.White
                                    },
                                ),
                        )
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
                            onQuizResult = { identity, result ->
                                viewModel.recordQuizResult(identity, result)
                            },
                            onShortAnswerGrade = { quiz, answer ->
                                viewModel.gradeShortAnswer(quiz, answer)
                            },
                            restoredQuizResultFor = { identity, quiz ->
                                viewModel.restoredQuizResult(
                                    identity, quiz, quizResultsJson,
                                )
                            },
                            onAskAboutDeck = onAskAboutDeck,
                            viewModel = viewModel,
                            classroomEnabled = classroomEnabled,
                            ttsModelConfig = ttsModelConfig,
                            onPlanToggle = { index, checked ->
                                viewModel.togglePlanStep(message.id, index, checked)
                            },
                            onFileAction = { action, name, path, _ ->
                                if (action == "save") {
                                    viewModel.saveGeneratedToSources(name, path)
                                } else {
                                    runCatching {
                                        val file = java.io.File(path)
                                        val uri = androidx.core.content.FileProvider
                                            .getUriForFile(
                                                context,
                                                context.packageName + ".fileprovider",
                                                file,
                                            )
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "*/*"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                            )
                                        }
                                        context.startActivity(
                                            Intent.createChooser(intent, "分享文件"),
                                        )
                                    }
                                }
                            },
                            onSaveImageToLibrary = { path, prompt ->
                                viewModel.addSource(
                                    "生成图片",
                                    "图片文件：$path\n\n描述：$prompt",
                                    "笔记",
                                )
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
                            append(" · 缓存命中 ${hitRate ?: "—"}")
                        }
                    }
                    Text(
                        text = usageText,
                        style = MaterialTheme.typography.labelSmall
                            .copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = 0.66f),
                        modifier = Modifier.padding(top = 7.dp),
                    )
                }
                // Bubble footer: 更多 menu (left) + timestamp / read
                // ticks (right), all muted so content stays primary.
                // Keeping 更多 inside the bubble removes the stray
                // button row that used to break the message rhythm.
                val onGradient = isUser && bubbleStyle != "minimal" &&
                    bubbleStyle != "card"
                val footerColor = if (onGradient) {
                    Color.White.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = 0.72f)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Text(
                            text = "更多",
                            style = MaterialTheme.typography.labelSmall
                                .copy(fontSize = 11.sp, lineHeight = 14.sp),
                            color = footerColor,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { menuExpanded = true }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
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
                                    onDeleteRequest()
                                },
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (showTimestamp) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall
                                .copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                            color = footerColor,
                        )
                    }
                    if (isUser) {
                        Text(
                            text = " ✓✓",
                            style = MaterialTheme.typography.labelSmall
                                .copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                            color = if (onGradient) {
                                Color.White.copy(alpha = 0.88f)
                            } else {
                                MaterialTheme.colorScheme.primary
                                    .copy(alpha = 0.8f)
                            },
                        )
                    }
                }
            }
            if (bubbleStyle == "minimal") {
                HorizontalDivider(
                    modifier = Modifier.padding(top = 2.dp),
                    thickness = 0.7.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                        .copy(alpha = 0.55f),
                )
            }
        }
        if (isUser && showAvatar) {
            if (groupedTop) {
                Spacer(Modifier.width(43.dp))
            } else {
                Spacer(Modifier.width(7.dp))
                // Same 36dp column as the ringed assistant avatar.
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ChatAvatar(name = "我", size = 32.dp)
                }
            }
        }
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
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

/**
 * Parses a plenara-followups block (JSON string array) from a reply;
 * empty when absent/malformed so the caller falls back to local
 * suggestions. At most 3, each capped for chip display.
 */
private fun parseFollowupSuggestions(content: String): List<String> {
    val block = Regex(
        "```plenara-followups\\s*\\n(.*?)```",
        setOf(RegexOption.DOT_MATCHES_ALL),
    ).find(content)?.groupValues?.get(1)?.trim() ?: return emptyList()
    return runCatching {
        val array = org.json.JSONArray(block)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) add(item.take(60))
            }
        }.take(3)
    }.getOrDefault(emptyList())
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
 * Chain-of-thought display (v0.12.1).
 * style=stream: DeepSeek-style dot + 正在思考, streaming text with a
 * bright tail fading into dimmer older text, auto-collapses to
 * 已思考（用时 X 秒）› when done. style=collapsed: old card.
 */
@Composable
private fun ReasoningCard(
    reasoning: String,
    streaming: Boolean,
    startedAt: Long,
    defaultExpanded: Boolean,
    reasoningTokens: Int = 0,
    style: String = "stream",
    motionLevel: String = "standard",
) {
    var expanded by remember(defaultExpanded) { mutableStateOf(defaultExpanded) }
    var finishedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(streaming) {
        if (streaming) {
            expanded = true
        } else {
            if (startedAt > 0L) {
                finishedSeconds =
                    ((System.currentTimeMillis() - startedAt) / 1000)
                        .coerceAtLeast(1)
            }
            if (!defaultExpanded) expanded = false
        }
    }
    var elapsedSeconds by remember(startedAt) { mutableLongStateOf(0L) }
    LaunchedEffect(streaming, startedAt) {
        if (streaming && startedAt > 0L) {
            while (true) {
                elapsedSeconds =
                    ((System.currentTimeMillis() - startedAt) / 1000)
                        .coerceAtLeast(0)
                delay(500)
            }
        }
    }
    val header = when {
        streaming -> "正在思考" +
            if (elapsedSeconds > 0) " · ${elapsedSeconds}s" else ""
        finishedSeconds > 0 -> "已思考（用时 ${finishedSeconds} 秒）"
        reasoningTokens > 0 ->
            "已思考 · ${DeepSeek.formatTokens(reasoningTokens)} tokens"
        else -> "已思考"
    }
    if (style == "collapsed") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = 0.52f),
                )
                .border(
                    0.8.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.30f),
                    RoundedCornerShape(14.dp),
                )
                .clickable { expanded = !expanded }
                .padding(horizontal = 11.dp, vertical = 9.dp),
        ) {
            Text(
                text = header + if (expanded) "  ▾" else "  ▸",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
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
        return
    }
    // Stream style: no card, dot + header, fading tail while streaming.
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp, horizontal = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = if (streaming) 1f else 0.45f,
                        ),
                    ),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = header + if (expanded) "  ▾" else "  ›",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            val base = MaterialTheme.colorScheme.onSurfaceVariant
            val text = reasoning.trim()
            val annotated = remember(text, streaming, motionLevel) {
                if (!streaming || motionLevel == "off" || text.length < 80) {
                    AnnotatedString(text)
                } else {
                    // Bright tail: last chars near full alpha, older dim.
                    buildAnnotatedString {
                        val tailStart = (text.length - 160).coerceAtLeast(0)
                        withStyle(SpanStyle(color = base.copy(alpha = 0.55f))) {
                            append(text.substring(0, tailStart))
                        }
                        val tail = text.substring(tailStart)
                        val step = (tail.length / 8).coerceAtLeast(1)
                        var i = 0
                        var band = 0
                        while (i < tail.length) {
                            val end = minOf(i + step, tail.length)
                            val alpha = 0.6f + 0.4f * (band / 7f)
                            withStyle(
                                SpanStyle(color = base.copy(alpha = alpha)),
                            ) { append(tail.substring(i, end)) }
                            i = end
                            band++
                        }
                    }
                }
            }
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodySmall,
                color = base,
                modifier = Modifier.padding(start = 14.dp, top = 4.dp),
            )
        }
    }
}

/** Small pill for queue / tool / summarizing status. */
/**
 * v0.17 中途引导卡（整课生成进度区）。快捷 chip 与自由文本都只对
 * 尚未开始的章节生效；已提交的引导以标签展示生效起点。停止后
 * 显示续生成入口，结束后迟到的引导显示为追问建议。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessonSteeringCard(
    steering: LessonSteeringUiState,
    modifier: Modifier = Modifier,
    onSubmit: (SteeringKind, String) -> Unit,
    onResume: () -> Unit,
    onDismissFollowUp: () -> Unit,
    onFillFollowUp: (String) -> Unit,
) {
    var steeringText by remember(steering.topic, steering.deckId) {
        mutableStateOf("")
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                0.8.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(
                kind = PIconKind.Compass,
                color = MaterialTheme.colorScheme.primary,
                size = 18.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "中途引导",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    steering.active &&
                        steering.sectionIndex >= steering.totalSections ->
                        "讲义已完成，正在生成测验/闪卡"
                    steering.active ->
                        "正在生成第 ${steering.sectionIndex + 1}/" +
                            "${steering.totalSections} 节 · 对剩余章节生效"
                    steering.resumableDeckId != null ->
                        "已停止 · 还剩 ${steering.remainingSections} 节"
                    else -> "整课已生成"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (steering.instructionLabels.isNotEmpty() ||
            steering.skipPending
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                steering.instructionLabels.forEach { label ->
                    StatusChip("引导 · $label")
                }
                if (steering.skipPending) {
                    StatusChip("引导 · 将跳过下一节")
                }
            }
        }
        steering.followUp?.let { followUp ->
            Text(
                text = followUp,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onFillFollowUp(followUp) }) {
                    Text("填入输入框")
                }
                TextButton(onClick = onDismissFollowUp) {
                    Text("知道了")
                }
            }
        }
        if (steering.resumableDeckId != null && !steering.active) {
            OutlinedButton(
                onClick = onResume,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "继续生成剩余 ${steering.remainingSections} 节" +
                        if (steering.instructionLabels.isEmpty() &&
                            !steering.skipPending
                        ) {
                            ""
                        } else {
                            "（带上已提交的引导）"
                        },
                )
            }
        }
        if (steering.active || steering.resumableDeckId != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SteeringKind.QUICK.forEach { kind ->
                    AssistChip(
                        onClick = { onSubmit(kind, "") },
                        enabled = kind != SteeringKind.SKIP_SECTION ||
                            !steering.skipPending,
                        label = { Text(kind.label) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = steeringText,
                    onValueChange = { steeringText = it },
                    placeholder = { Text("或说说想怎么改…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSubmit(SteeringKind.FREE_TEXT, steeringText)
                        steeringText = ""
                    },
                    enabled = steeringText.isNotBlank(),
                ) { Text("引导") }
            }
        }
    }
}

@Composable
private fun StatusChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                MaterialTheme.colorScheme.surfaceContainerLow,
            )
            .border(
                0.8.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
                RoundedCornerShape(999.dp),
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            0.8.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 8.dp)) {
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

/** Small accent section title inside bottom sheets. */
@Composable
private fun SheetSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** One tappable row in the + (attach / generate) sheet. */
@Composable
private fun AttachSheetRow(
    icon: PIconKind,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIconChip(
            kind = icon,
            color = avatarColorFor(title)
                .copy(alpha = if (enabled) 1f else 0.4f),
            size = 38.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        PIcon(
            kind = PIconKind.ChevronRight,
            color = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = 0.62f),
            size = 17.dp,
        )
    }
}

/** Avatar wrapped in a flat accent ring (tutor / header). */
@Composable
private fun GradientRingAvatar(
    name: String,
    size: androidx.compose.ui.unit.Dp,
    colorArgb: Long? = null,
    accentArgb: Long? = null,
) {
    val ringColor = when {
        colorArgb != null && colorArgb != 0L -> Color(colorArgb)
        accentArgb != null -> Color(accentArgb)
        else -> avatarColorFor(name)
    }
    val ringBrush = remember(ringColor) {
        Brush.linearGradient(listOf(ringColor, ringColor))
    }
    Box(
        modifier = Modifier
            .size(size + 4.dp)
            .clip(CircleShape)
            .background(ringBrush)
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChatAvatar(name = name, size = size, colorArgb = colorArgb)
    }
}

/** Three bouncing dots while waiting for the first token. */
@Composable
private fun TypingDots(motionLevel: String) {
    val color = MaterialTheme.colorScheme.primary
    if (motionLevel == "off" || !LocalPageVisible.current) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .size(6.5.dp)
                        .clip(CircleShape)
                        .background(
                            color.copy(alpha = 0.42f + index * 0.2f),
                        ),
                )
            }
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "typing")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { index ->
            val offset by transition.animateFloat(
                initialValue = 0f,
                targetValue = -3.5f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 420,
                        delayMillis = index * 130,
                    ),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "typingDot$index",
            )
            Box(
                modifier = Modifier
                    .graphicsLayer { translationY = offset }
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.55f + index * 0.18f)),
            )
        }
    }
}

/**
 * Original Canvas illustration for the empty session state: an open book
 * with rising sparkles in the accent color. Cheap static drawing.
 */
@Composable
private fun EmptyStateIllustration(accent: Color) {
    val primary = MaterialTheme.colorScheme.primary
    val soft = MaterialTheme.colorScheme.primaryContainer
    val sparkA = MaterialTheme.colorScheme.wrongColor
    val sparkB = MaterialTheme.colorScheme.growthColor
    val sparkC = MaterialTheme.colorScheme.reviewColor
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp),
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        // Halo
        drawCircle(color = soft.copy(alpha = 0.52f), radius = 50.dp.toPx(), center = Offset(cx, cy))
        drawCircle(
            color = accent.copy(alpha = 0.34f),
            radius = 50.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 1.2.dp.toPx()),
        )
        // Open book: two page quads + spine
        val bookW = 76.dp.toPx()
        val bookH = 47.dp.toPx()
        val left = cx - bookW / 2f
        val top = cy - bookH / 2f + 8.dp.toPx()
        drawRect(
            color = primary.copy(alpha = 0.30f),
            topLeft = Offset(left, top),
            size = Size(bookW / 2f, bookH),
        )
        drawRect(
            color = primary.copy(alpha = 0.48f),
            topLeft = Offset(cx, top),
            size = Size(bookW / 2f, bookH),
        )
        drawLine(
            color = primary,
            start = Offset(cx, top),
            end = Offset(cx, top + bookH),
            strokeWidth = 2.dp.toPx(),
        )
        // Text lines on pages
        repeat(3) { row ->
            val y = top + 12.dp.toPx() + row * 13.dp.toPx()
            drawLine(
                color = primary.copy(alpha = 0.65f),
                start = Offset(left + 9.dp.toPx(), y),
                end = Offset(cx - 9.dp.toPx(), y),
                strokeWidth = 2.5.dp.toPx(),
            )
            drawLine(
                color = primary.copy(alpha = 0.65f),
                start = Offset(cx + 9.dp.toPx(), y),
                end = Offset(left + bookW - 9.dp.toPx(), y),
                strokeWidth = 2.5.dp.toPx(),
            )
        }
        // Sparkles
        listOf(
            Offset(cx - 52.dp.toPx(), cy - 42.dp.toPx()) to 5.dp.toPx(),
            Offset(cx + 48.dp.toPx(), cy - 50.dp.toPx()) to 6.dp.toPx(),
            Offset(cx + 62.dp.toPx(), cy - 18.dp.toPx()) to 4.dp.toPx(),
            Offset(cx - 64.dp.toPx(), cy - 8.dp.toPx()) to 4.dp.toPx(),
        ).forEachIndexed { index, (center, radius) ->
            val sparkColor = when (index % 3) {
                0 -> sparkA
                1 -> sparkB
                else -> sparkC
            }
            drawCircle(color = sparkColor, radius = radius, center = center)
        }
    }
}

/**
 * Decodes [path] downsampled to roughly [maxDim] px on the long edge, off
 * the main thread. Null while loading or when the file is unreadable.
 */
@Composable
private fun rememberDownsampledBitmap(path: String, maxDim: Int): ImageBitmap? {
    val state = produceState<ImageBitmap?>(
        initialValue = null,
        key1 = path,
        key2 = maxDim,
    ) {
        // Reset on key change so the previous bitmap isn't shown while loading.
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                var width = bounds.outWidth
                var height = bounds.outHeight
                while (width > maxDim || height > maxDim) {
                    sample *= 2
                    width /= 2
                    height /= 2
                }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                }
                BitmapFactory.decodeFile(path, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return state.value
}
