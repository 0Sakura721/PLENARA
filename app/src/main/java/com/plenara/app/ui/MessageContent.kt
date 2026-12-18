package com.plenara.app.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.plenara.app.agent.AudioData
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.CardData
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.PlanData
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.TasksData
import com.plenara.app.data.QuizAttemptEntity
import java.io.ByteArrayInputStream
import java.io.File
import org.json.JSONArray
import kotlinx.coroutines.delay

@Immutable
private sealed interface Segment {
    @Immutable
    data class Plain(val text: String) : Segment
    @Immutable
    data class Code(val language: String, val code: String) : Segment
    @Immutable
    data class Widget(val html: String) : Segment
    @Immutable
    data class Quiz(val body: String) : Segment
    @Immutable
    data class Cards(val body: String) : Segment
    @Immutable
    data class Plan(val body: String) : Segment
    @Immutable
    data class Deck(val body: String) : Segment
    @Immutable
    data class Audio(val body: String) : Segment
    @Immutable
    data class Tasks(val body: String) : Segment
}

// ---------------------------------------------------------------------------
// v0.7.0 PERF: bounded parse caches (recycled bubbles / re-entry hits)
// ---------------------------------------------------------------------------

// BoundedParseCache is defined once in Markdown.kt (same package).

private val segmentCache = BoundedParseCache<List<Segment>>(128)
private val quizCache = BoundedParseCache<QuizData?>(64)
private val cardsCache = BoundedParseCache<List<CardData>>(64)
private val planCache = BoundedParseCache<PlanData?>(64)
private val deckCache = BoundedParseCache<DeckData?>(64)
private val audioCache = BoundedParseCache<AudioData?>(64)
private val tasksCache = BoundedParseCache<TasksData?>(64)
private val toolChipCache = BoundedParseCache<List<ToolChipInfo>>(64)
private val widgetHtmlCache = BoundedParseCache<String>(32)

private fun parseSegmentsCached(raw: String): List<Segment> =
    segmentCache.getOrPut(raw) { parseSegments(raw) }

/**
 * Splits a reply into plain Markdown and fenced blocks. Line-based so a
 * still-streaming reply with an unclosed fence renders sensibly instead of
 * leaking raw backticks into the bubble.
 */
private fun parseSegments(raw: String): List<Segment> {
    val text = MemoryParser.stripForDisplay(raw)
    val lines = text.replace("\r\n", "\n").split('\n')
    val segments = mutableListOf<Segment>()
    val plain = StringBuilder()

    fun flushPlain() {
        val chunk = plain.toString().trim()
        if (chunk.isNotEmpty()) segments += Segment.Plain(chunk)
        plain.clear()
    }

    var i = 0
    while (i < lines.size) {
        val trimmed = lines[i].trim()
        if (trimmed.startsWith("```")) {
            flushPlain()
            val language = trimmed.removePrefix("```").trim().lowercase()
            val body = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                body.appendLine(lines[i])
                i++
            }
            if (i < lines.size) i++ // closing fence, if present
            val content = body.toString().trimEnd('\n')
            segments += when (language) {
                "html" -> Segment.Widget(content.trim())
                "plenara-quiz" -> Segment.Quiz(content)
                "plenara-cards" -> Segment.Cards(content)
                "plenara-plan" -> Segment.Plan(content)
                "plenara-deck" -> Segment.Deck(content)
                "plenara-audio" -> Segment.Audio(content)
                "plenara-tasks" -> Segment.Tasks(content)
                else -> Segment.Code(language, content)
            }
        } else {
            plain.appendLine(lines[i])
            i++
        }
    }
    flushPlain()
    if (segments.isEmpty() && text.isNotBlank()) segments += Segment.Plain(text)
    return segments
}

/**
 * Renders an assistant message: Markdown text, styled code blocks with a
 * copy button, model-generated HTML widgets in a sandboxed WebView, and
 * interactive quiz / flashcard / study-plan cards. plenara-memory blocks
 * are stripped before display.
 */
@Composable
fun MessageContent(
    raw: String,
    modifier: Modifier = Modifier,
    messageId: Long = 0,
    /** JSON array of {"name","label"} tool calls, if any. */
    toolCallsJson: String? = null,
    attachmentPath: String? = null,
    attachmentKind: String? = null,
    widgetsEnabled: Boolean = true,
    quizAttempt: QuizAttemptEntity? = null,
    planChecked: Set<Int> = emptySet(),
    onQuizAnswer: (quiz: QuizData, selected: Int, correct: Boolean) -> Unit = { _, _, _ -> },
    onPlanToggle: (index: Int, checked: Boolean) -> Unit = { _, _ -> },
) {
    val segments = remember(raw) { parseSegmentsCached(raw) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ToolCallChips(toolCallsJson)
        AttachmentIndicator(attachmentPath, attachmentKind)
        segments.forEach { segment ->
            when (segment) {
                is Segment.Plain -> MarkdownText(
                    text = segment.text,
                    modifier = Modifier.padding(vertical = 2.dp),
                )

                is Segment.Code -> CodeBlock(language = segment.language, code = segment.code)

                is Segment.Widget -> {
                    if (widgetsEnabled) {
                        WidgetCard(html = segment.html)
                    } else {
                        CodeBlock(language = "html", code = segment.html)
                    }
                }

                is Segment.Quiz -> {
                    val quiz = remember(segment.body) {
                        quizCache.getOrPut(segment.body) { BlockParser.parseQuiz(segment.body) }
                    }
                    if (quiz != null) {
                        // Key state by message so recycled bubbles don't leak answers.
                        key(messageId) {
                            QuizCard(
                                quiz = quiz,
                                attempt = quizAttempt,
                                onAnswer = { selected, correct, _ ->
                                    onQuizAnswer(quiz, selected, correct)
                                },
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    } else {
                        CodeBlock(language = "plenara-quiz", code = segment.body)
                    }
                }

                is Segment.Cards -> {
                    val cards = remember(segment.body) {
                        cardsCache.getOrPut(segment.body) { BlockParser.parseCards(segment.body) }
                    }
                    if (!cards.isNullOrEmpty()) {
                        CardsPreview(
                            cards = cards,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        CodeBlock(language = "plenara-cards", code = segment.body)
                    }
                }

                is Segment.Plan -> {
                    val plan = remember(segment.body) {
                        planCache.getOrPut(segment.body) { BlockParser.parsePlan(segment.body) }
                    }
                    if (plan != null) {
                        PlanCard(
                            plan = plan,
                            checked = planChecked,
                            onToggle = onPlanToggle,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        CodeBlock(language = "plenara-plan", code = segment.body)
                    }
                }

                is Segment.Deck -> {
                    val deck = remember(segment.body) {
                        deckCache.getOrPut(segment.body) { BlockParser.parseDeck(segment.body) }
                    }
                    if (deck != null) {
                        DeckCard(deck = deck, modifier = Modifier.padding(vertical = 4.dp))
                    } else {
                        CodeBlock(language = "plenara-deck", code = segment.body)
                    }
                }

                is Segment.Audio -> {
                    val audio = remember(segment.body) {
                        audioCache.getOrPut(segment.body) { BlockParser.parseAudio(segment.body) }
                    }
                    if (audio != null) {
                        AudioCard(audio = audio, modifier = Modifier.padding(vertical = 4.dp))
                    } else {
                        CodeBlock(language = "plenara-audio", code = segment.body)
                    }
                }

                is Segment.Tasks -> {
                    val tasks = remember(segment.body) {
                        tasksCache.getOrPut(segment.body) { BlockParser.parseTasks(segment.body) }
                    }
                    if (tasks != null) {
                        TasksCard(tasks = tasks, modifier = Modifier.padding(vertical = 4.dp))
                    } else {
                        CodeBlock(language = "plenara-tasks", code = segment.body)
                    }
                }
            }
        }
    }
}

/** One tool-call timeline record parsed from toolCallsJson. */
private data class ToolChipInfo(
    val label: String,
    val args: String = "",
    val result: String = "",
    val ok: Boolean = true,
    val durationMs: Long = 0,
)

/**
 * Expandable tool timeline for native tool calls made while
 * producing this reply: chips row, tap to expand per-tool detail
 * (args summary, result summary, duration, success/failure).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolCallChips(toolCallsJson: String?) {
    val items = remember(toolCallsJson) {
        if (toolCallsJson.isNullOrBlank()) {
            emptyList()
        } else {
            toolChipCache.get(toolCallsJson) ?: runCatching {
                val array = JSONArray(toolCallsJson)
                (0 until array.length()).mapNotNull { index ->
                    val obj = array.optJSONObject(index)
                        ?: return@mapNotNull null
                    val label = obj.optString("label")
                        .takeIf { it.isNotBlank() }
                        ?: obj.optString("name")
                            .takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    ToolChipInfo(
                        label = label,
                        args = obj.optString("args"),
                        result = obj.optString("result"),
                        ok = obj.optBoolean("ok", true),
                        durationMs = obj.optLong("ms", 0),
                    )
                }
            }.getOrDefault(emptyList()).also { parsed ->
                toolChipCache.put(toolCallsJson, value = parsed)
            }
        }
    }
    if (items.isEmpty()) return
    var expanded by remember(toolCallsJson) { mutableStateOf(false) }
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clickable { expanded = !expanded },
        ) {
            items.forEach { item ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (item.ok) {
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                                    .copy(alpha = 0.8f)
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "工具 · ${item.label}" +
                            if (item.ok) "" else "（失败）",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.ok) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                    )
                }
            }
            Text(
                text = if (expanded) "收起" else "详情",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (expanded) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                items.forEach { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = 0.5f),
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = item.label +
                                if (item.durationMs > 0) {
                                    " · ${item.durationMs}ms"
                                } else {
                                    ""
                                } +
                                if (item.ok) "" else " · 失败",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (item.args.isNotBlank()) {
                            Text(
                                text = "参数：${item.args}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        if (item.result.isNotBlank()) {
                            Text(
                                text = item.result,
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
}

/** Filename chip for an audio/video attachment on a message. */
@Composable
fun AttachmentIndicator(attachmentPath: String?, attachmentKind: String?) {
    if (attachmentPath.isNullOrBlank() || attachmentKind.isNullOrBlank()) return
    val label = if (attachmentKind == "audio") "音频附件" else "视频附件"
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = "$label：${File(attachmentPath).name}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Display-only summary of a plenara-tasks block (persisted by the ViewModel). */
@Composable
private fun TasksCard(tasks: TasksData, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("已排入每日任务", style = MaterialTheme.typography.titleSmall)
            if (tasks.goal.isNotBlank()) {
                Text(
                    tasks.goal,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            tasks.tasks.forEach { task ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when {
                            task.daysFromNow <= 0 -> "今天"
                            task.daysFromNow == 1 -> "明天"
                            else -> "${task.daysFromNow}天后"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(task.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "可在「今日」里查看和完成这些任务。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .border(
                width = 0.6.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "代码" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                },
            ) {
                Text(text = if (copied) "已复制" else "复制")
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            SelectionContainer {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun WidgetCard(html: String) {
    var fullscreen by remember(html) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 0.6.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(18.dp),
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "互动演示",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { fullscreen = true }) { Text("全屏") }
        }
        WidgetWebView(
            html = html,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
        )
    }
    if (fullscreen) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                // Full-screen dialog lives outside the Scaffold: apply the
                // system-bar insets here so controls never clip under the
                // status bar or gesture / 3-button navigation bar.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(bottom = 36.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxSize(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "互动演示",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { fullscreen = false }) { Text("关闭") }
                    }
                    WidgetWebView(
                        html = html,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
                }
            }
        }
    }
}

/** Sandboxed WebView for model-generated HTML widgets (card and fullscreen). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WidgetWebView(html: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.setSupportMultipleWindows(false)
            webViewClient = object : WebViewClient() {
                // Sandbox: the widget may not reach the network at all.
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse =
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean = true
            }
        }
    }
    DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }
    val document = remember(html) {
        widgetHtmlCache.getOrPut(html) { wrapWidgetHtml(html) }
    }
    AndroidView(
        factory = { webView },
        update = { view ->
            if (view.tag != document) {
                view.tag = document
                view.loadDataWithBaseURL(null, document, "text/html", "utf-8", null)
            }
        },
        modifier = modifier,
    )
}

private fun wrapWidgetHtml(html: String): String {
    val csp = "<meta http-equiv=\"Content-Security-Policy\" " +
        "content=\"default-src 'none'; script-src 'unsafe-inline'; " +
        "style-src 'unsafe-inline'; img-src data:; font-src data:\">"
    val viewport = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
    val baseStyle = "<style>body{font-family:sans-serif;margin:12px;color:#14201f;" +
        "background:#fdfcf8}input[type=range]{width:100%}</style>"
    return if (html.contains("<html", ignoreCase = true)) {
        // Inject sandbox headers right after <head> when present.
        val headEnd = html.indexOf('>', html.indexOf("<head", ignoreCase = true))
        if (html.contains("<head", ignoreCase = true) && headEnd >= 0) {
            html.substring(0, headEnd + 1) + csp + viewport + baseStyle + html.substring(headEnd + 1)
        } else {
            html
        }
    } else {
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\">$csp$viewport$baseStyle</head>" +
            "<body>$html</body></html>"
    }
}
