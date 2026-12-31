package com.plenara.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.AudioData
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.CardData
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.PlanData
import com.plenara.app.agent.PlotData
import com.plenara.app.agent.PlotParser
import com.plenara.app.agent.SimParser
import com.plenara.app.agent.SimSpec
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.QuizIdentity
import com.plenara.app.agent.QuizResult
import com.plenara.app.agent.ShortAnswerGrade
import com.plenara.app.agent.TasksData
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.net.TtsModelConfig
import java.io.ByteArrayInputStream
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    @Immutable
    data class Diagram(val body: String) : Segment
    @Immutable
    data class Plot(val body: String) : Segment
    @Immutable
    data class Sim(val body: String) : Segment
    @Immutable
    data class GeneratedFile(val body: String) : Segment
    @Immutable
    data class GeneratedImage(val body: String) : Segment
    /** plenara-ask is rendered by the ask UI elsewhere; skipped here. */
    @Immutable
    data class Ask(val body: String) : Segment
    /** plenara-followups renders as suggestion chips below the bubble. */
    @Immutable
    data class Followups(val body: String) : Segment
}

// ---------------------------------------------------------------------------
// v0.7.0 PERF: bounded parse caches (recycled bubbles / re-entry hits)
// ---------------------------------------------------------------------------

// BoundedParseCache is defined once in Markdown.kt (same package).

private val segmentCache = BoundedParseCache<List<Segment>>(128)
private val quizCache = BoundedParseCache<List<QuizData>>(64)
private val cardsCache = BoundedParseCache<List<CardData>>(64)
private val planCache = BoundedParseCache<PlanData?>(64)
private val deckCache = BoundedParseCache<DeckData?>(64)
private val audioCache = BoundedParseCache<AudioData?>(64)
private val tasksCache = BoundedParseCache<TasksData?>(64)
private val plotCache = BoundedParseCache<PlotData?>(64)
private val simCache = BoundedParseCache<SimSpec?>(64)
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
                "plenara-diagram" -> Segment.Diagram(content)
                "plenara-plot" -> Segment.Plot(content)
                "plenara-sim" -> Segment.Sim(content)
                "plenara-file" -> Segment.GeneratedFile(content)
                "plenara-image" -> Segment.GeneratedImage(content)
                "plenara-ask" -> Segment.Ask(content)
                "plenara-followups" -> Segment.Followups(content)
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
    onQuizAnswer: (
        identity: QuizIdentity,
        quiz: QuizData,
        selected: Int,
        correct: Boolean,
    ) -> Unit = { _, _, _, _ -> },
    /**
     * v0.12 unified quiz result (all types); fires once per answer.
     * v0.19: carries the composite [QuizIdentity] so several
     * questions in one message record independently.
     */
    onQuizResult: ((identity: QuizIdentity, result: QuizResult) -> Unit)? = null,
    /** v0.12 short-answer AI grading; null result degrades to self-grade. */
    onShortAnswerGrade: (suspend (
        quiz: QuizData,
        answer: String,
    ) -> ShortAnswerGrade?)? = null,
    /** v0.12 restored graded result lookup, per composite identity. */
    restoredQuizResultFor: ((identity: QuizIdentity, quiz: QuizData) -> QuizResult?)? = null,
    /** v0.12 deck spotlight ask-about-element callback. */
    onAskAboutDeck: ((String) -> Unit)? = null,
    /** v0.13: enables 进入课堂 on deck cards when non-null. */
    viewModel: PlenaraViewModel? = null,
    /** v0.13 classroom master switch (settings 学习偏好）. */
    classroomEnabled: Boolean = true,
    onPlanToggle: (index: Int, checked: Boolean) -> Unit = { _, _ -> },
    /**
     * plenara-file actions: action is "share" or "save" (preview is
     * built in). Null = built-in fallbacks (text share sheet / copy into
     * filesDir/plenara-library). Wire this to really save into the
     * source library (SourceEntity) or share via FileProvider.
     */
    onFileAction: ((action: String, name: String, path: String, kind: String) -> Unit)? = null,
    /**
     * plenara-image "存资料库". Null = copy into filesDir/plenara-library.
     */
    onSaveImageToLibrary: ((path: String, prompt: String) -> Unit)? = null,
    /** v0.19 model-TTS config for audio cards; null = system voice. */
    ttsModelConfig: TtsModelConfig? = null,
) {
    val segments = remember(raw) { parseSegmentsCached(raw) }
    // v0.19: questionIndex runs across ALL quiz blocks in the
    // message (and across questions inside one block), so every
    // question gets a distinct composite identity. Parse results
    // are cached, so this walk is cheap on recomposition.
    val quizStartIndices = remember(segments) {
        val starts = HashMap<Int, Int>()
        var next = 0
        segments.forEachIndexed { index, segment ->
            if (segment is Segment.Quiz) {
                starts[index] = next
                next += quizCache.getOrPut(segment.body) {
                    BlockParser.parseQuizzes(segment.body)
                }.size
            }
        }
        starts
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ToolCallChips(toolCallsJson)
        AttachmentIndicator(attachmentPath, attachmentKind)
        segments.forEachIndexed { segmentIndex, segment ->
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
                    val quizzes = remember(segment.body) {
                        quizCache.getOrPut(segment.body) {
                            BlockParser.parseQuizzes(segment.body)
                        }
                    }
                    if (quizzes.isNotEmpty()) {
                        val startIndex = quizStartIndices[segmentIndex] ?: 0
                        quizzes.forEachIndexed { offset, quiz ->
                            val identity = QuizIdentity.of(
                                messageId,
                                startIndex + offset,
                                quiz,
                            )
                            // Composite key: recycled bubbles and
                            // sibling questions never share answer
                            // state (the old key(messageId) collided
                            // for every question in the message).
                            key(identity.key) {
                                QuizCard(
                                    quiz = quiz,
                                    // Legacy attempt row is keyed by
                                    // message only: it can only ever
                                    // describe the first question.
                                    attempt = if (identity.questionIndex == 0) {
                                        quizAttempt
                                    } else {
                                        null
                                    },
                                    identityKey = identity.key,
                                    onAnswer = { selected, correct, _ ->
                                        onQuizAnswer(
                                            identity, quiz, selected, correct,
                                        )
                                    },
                                    onResult = { result ->
                                        onQuizResult?.invoke(identity, result)
                                    },
                                    onShortAnswerGrade = onShortAnswerGrade,
                                    restoredResult = restoredQuizResultFor
                                        ?.invoke(identity, quiz),
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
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
                        DeckCard(
                            deck = deck,
                            modifier = Modifier.padding(vertical = 4.dp),
                            onAskAbout = onAskAboutDeck,
                            viewModel = viewModel,
                            classroomEnabled = classroomEnabled,
                        )
                    } else {
                        CodeBlock(language = "plenara-deck", code = segment.body)
                    }
                }

                is Segment.Audio -> {
                    val audio = remember(segment.body) {
                        audioCache.getOrPut(segment.body) { BlockParser.parseAudio(segment.body) }
                    }
                    if (audio != null) {
                        AudioCard(
                            audio = audio,
                            modifier = Modifier.padding(vertical = 4.dp),
                            modelConfig = ttsModelConfig,
                        )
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

                is Segment.Diagram -> DiagramView(
                    source = segment.body,
                    modifier = Modifier.padding(vertical = 2.dp),
                )

                is Segment.Plot -> {
                    val plot = remember(segment.body) {
                        plotCache.getOrPut(segment.body) {
                            PlotParser.parse(segment.body)
                        }
                    }
                    when {
                        plot != null -> key(messageId, segment.body) {
                            PlotCard(
                                plot = plot,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        // Still-streaming JSON (fence opened, object not
                        // closed yet): placeholder instead of raw text.
                        segment.body.isBlank() ||
                            segment.body.trim().let {
                                it.startsWith("{") && !it.endsWith("}")
                            } -> PlotPlaceholder(
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        else -> CodeBlock(
                            language = "plenara-plot",
                            code = segment.body,
                        )
                    }
                }

                is Segment.Sim -> {
                    val sim = remember(segment.body) {
                        simCache.getOrPut(segment.body) {
                            SimParser.parse(segment.body)
                        }
                    }
                    when {
                        sim != null -> key(messageId, segment.body) {
                            SimCard(
                                spec = sim,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        // Still-streaming JSON: placeholder, not raw text.
                        segment.body.isBlank() ||
                            segment.body.trim().let {
                                it.startsWith("{") && !it.endsWith("}")
                            } -> PlotPlaceholder(
                            modifier = Modifier.padding(vertical = 4.dp),
                            label = "正在生成实验…",
                        )
                        else -> CodeBlock(
                            language = "plenara-sim",
                            code = segment.body,
                        )
                    }
                }

                is Segment.GeneratedFile -> GeneratedFileCard(
                    body = segment.body,
                    onFileAction = onFileAction,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                is Segment.GeneratedImage -> GeneratedImageCard(
                    body = segment.body,
                    onSaveImageToLibrary = onSaveImageToLibrary,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                // plenara-ask is handled by the ask UI, not the bubble.
                is Segment.Ask -> Unit
                // Suggestion chips render below the bubble (SessionScreen).
                is Segment.Followups -> Unit
            }
        }
    }
}

/** Streaming placeholder while a plenara-plot/sim JSON body is incomplete. */
@Composable
private fun PlotPlaceholder(
    modifier: Modifier = Modifier,
    label: String = "正在生成图像…",
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PDim.radiusM))
            .background(scheme.onSurface.copy(alpha = 0.04f))
            .border(
                width = PDim.hairline,
                color = scheme.outlineVariant.copy(alpha = 0.7f),
                shape = RoundedCornerShape(PDim.radiusM),
            )
            .padding(horizontal = 14.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIcon(kind = PIconKind.Chart, color = scheme.primary, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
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
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.48f))
            .border(
                0.8.dp,
                scheme.outline.copy(alpha = 0.32f),
                RoundedCornerShape(14.dp),
            )
            .clickable { expanded = !expanded }
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(
                kind = PIconKind.Wrench,
                color = scheme.primary,
                size = 15.dp,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "工具调用 · ${items.size}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (expanded) "收起" else "详情",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.forEach { item ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (item.ok) {
                                scheme.surfaceContainerLow
                            } else {
                                scheme.errorContainer.copy(alpha = 0.85f)
                            },
                        )
                        .border(
                            0.8.dp,
                            if (item.ok) {
                                scheme.outline.copy(alpha = 0.34f)
                            } else {
                                scheme.error.copy(alpha = 0.38f)
                            },
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PIcon(
                        kind = if (item.ok) {
                            PIconKind.Check
                        } else {
                            PIconKind.WrongMark
                        },
                        color = if (item.ok) {
                            scheme.successColor
                        } else {
                            scheme.error
                        },
                        size = 12.dp,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = item.label + if (item.ok) "" else "（失败）",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (item.ok) {
                            scheme.onSurfaceVariant
                        } else {
                            scheme.onErrorContainer
                        },
                    )
                }
            }
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
            ) {
                // Timeline rail
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(1.dp))
                        .background(scheme.primary.copy(alpha = 0.32f)),
                )
                Spacer(Modifier.width(11.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items.forEach { item ->
                        Column {
                            Text(
                                text = item.label +
                                    if (item.durationMs > 0) {
                                        " · ${item.durationMs}ms"
                                    } else {
                                        ""
                                    } +
                                    if (item.ok) "" else " · 失败",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                            )
                            if (item.args.isNotBlank()) {
                                Text(
                                    text = "参数：${item.args}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            if (item.result.isNotBlank()) {
                                Text(
                                    text = item.result,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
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
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = 0.52f),
                )
                .border(
                    0.8.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.32f),
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIcon(
                kind = PIconKind.Note,
                color = MaterialTheme.colorScheme.primary,
                size = 15.dp,
            )
            Spacer(Modifier.width(6.dp))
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
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(
            0.9.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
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
            .clip(RoundedCornerShape(14.dp))
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh
                    .copy(alpha = 0.5f),
            )
            .border(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f),
                shape = RoundedCornerShape(14.dp),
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
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = 0.9.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.34f),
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

// ---------------------------------------------------------------------------
// v0.10.0 generated file / image cards (plenara-file / plenara-image)
// ---------------------------------------------------------------------------

private data class GeneratedFileInfo(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val kind: String,
)

private fun parseGeneratedFile(
    body: String,
    allowedRoot: File,
): GeneratedFileInfo? = runCatching {
    val obj = JSONObject(body.trim())
    val path = obj.optString("path").trim()
    if (path.isEmpty()) return@runCatching null
    // v0.11.0 bugfix: only files under filesDir/generated may render
    // as shareable cards (model/imported content must not point at
    // private app files).
    val canonical = File(path).canonicalFile
    val root = allowedRoot.canonicalFile
    if (!canonical.path.startsWith(root.path + File.separator)) {
        return@runCatching null
    }
    val name = obj.optString("name").trim().ifBlank { File(path).name }
    val size = obj.optLong("size", 0L).takeIf { it > 0 }
        ?: File(path).takeIf { it.exists() }?.length() ?: 0L
    val kind = obj.optString("kind").trim().lowercase().ifBlank {
        name.substringAfterLast('.', "").lowercase()
    }
    GeneratedFileInfo(name, path, size, kind)
}.getOrNull()

private fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> "大小未知"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}

private fun fileKindIcon(kind: String): PIconKind = when (kind) {
    "image", "png", "jpg", "jpeg", "webp", "gif" -> PIconKind.Spark
    "code", "kt", "java", "py", "js", "ts", "html", "css", "json" -> PIconKind.Code
    "doc", "pdf", "md", "txt", "docx", "pptx", "xlsx" -> PIconKind.Book
    "data", "csv", "db", "sqlite" -> PIconKind.Database
    else -> PIconKind.Data
}

private fun fileKindLabel(kind: String): String = when (kind) {
    "image" -> "图片"
    "doc" -> "文档"
    "code" -> "代码"
    "data" -> "数据"
    "audio" -> "音频"
    "video" -> "视频"
    "" -> "文件"
    else -> kind.uppercase()
}

private val previewTextKinds = setOf(
    "txt", "md", "markdown", "json", "csv", "kt", "java", "py", "js", "ts",
    "html", "css", "xml", "yaml", "yml", "toml", "log", "sh", "c", "cpp",
    "h", "rs", "go", "doc", "code", "data",
)

private val previewImageKinds = setOf(
    "image", "png", "jpg", "jpeg", "webp", "gif", "bmp",
)

/**
 * Fallback "save to library" when no callback is wired: copies the file
 * into filesDir/plenara-library. Returns true on success. The real source
 * library lives in the database, so the parent should pass onFileAction /
 * onSaveImageToLibrary to register it properly.
 */
private fun copyToLocalLibrary(context: Context, path: String, name: String): Boolean =
    runCatching {
        val source = File(path)
        if (!source.exists() || !source.isFile) return@runCatching false
        val dir = File(context.filesDir, "plenara-library").apply { mkdirs() }
        val safeName = name.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fff]"), "_")
            .ifBlank { source.name }
        val target = File(dir, safeName)
        if (source.canonicalPath == target.canonicalPath) return@runCatching true
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        target.exists() && target.length() > 0
    }.getOrDefault(false)

/** Downsampled bitmap decode off the main thread; null while loading/bad. */
@Composable
private fun rememberMessageBitmap(path: String, maxDim: Int): ImageBitmap? {
    val state = produceState<ImageBitmap?>(
        initialValue = null,
        key1 = path,
        key2 = maxDim,
    ) {
        // Reset on key change so the previous bitmap isn't shown while loading.
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@runCatching null
                }
                var sample = 1
                var width = bounds.outWidth
                var height = bounds.outHeight
                while (width > maxDim || height > maxDim) {
                    sample *= 2
                    width /= 2
                    height /= 2
                }
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(path, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return state.value
}

@Composable
private fun GeneratedFileCard(
    body: String,
    onFileAction: ((action: String, name: String, path: String, kind: String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val info = remember(body) {
        parseGeneratedFile(body, File(context.filesDir, "generated"))
    }
    if (info == null) {
        CodeBlock(language = "plenara-file", code = body)
        return
    }
    val scope = rememberCoroutineScope()
    var previewOpen by remember(body) { mutableStateOf(false) }
    var saved by remember(body) { mutableStateOf(false) }
    var saveFailed by remember(body) { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PDim.radiusM),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            PDim.hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(PDim.cardPad),
            verticalArrangement = Arrangement.spacedBy(PDim.gapS),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    PIcon(
                        kind = fileKindIcon(info.kind),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        size = 22.dp,
                    )
                }
                Spacer(Modifier.width(PDim.gapM))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                    )
                    Text(
                        text = "${fileKindLabel(info.kind)} · ${formatFileSize(info.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(PDim.gapS)) {
                TextButton(onClick = { previewOpen = true }) { Text("预览") }
                TextButton(onClick = {
                    if (onFileAction != null) {
                        onFileAction("share", info.name, info.path, info.kind)
                    } else {
                        // No FileProvider wired here: share name + path as
                        // text rather than a file:// uri (which throws).
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, info.name)
                            putExtra(Intent.EXTRA_TEXT, "${info.name}\n${info.path}")
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(intent, "分享文件"),
                            )
                        }
                    }
                }) { Text("分享") }
                TextButton(
                    onClick = {
                        if (saved) return@TextButton
                        if (onFileAction != null) {
                            onFileAction("save", info.name, info.path, info.kind)
                            saved = true
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    copyToLocalLibrary(context, info.path, info.name)
                                }
                                saved = ok
                                saveFailed = !ok
                            }
                        }
                    },
                ) {
                    Text(
                        when {
                            saved -> "已存资料库"
                            saveFailed -> "保存失败，重试"
                            else -> "存资料库"
                        },
                    )
                }
            }
        }
    }

    if (previewOpen) {
        Dialog(
            onDismissRequest = { previewOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(PDim.pageH),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = info.name,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                        TextButton(onClick = { previewOpen = false }) { Text("关闭") }
                    }
                    Spacer(Modifier.height(PDim.gapS))
                    when {
                        info.kind in previewImageKinds -> {
                            val bitmap = rememberMessageBitmap(info.path, maxDim = 1600)
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = info.name,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentScale = ContentScale.Fit,
                                )
                            } else {
                                Text(
                                    "图片加载中或文件不可读。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        info.kind in previewTextKinds -> {
                            val textState = produceState<String?>(
                                initialValue = null,
                                key1 = info.path,
                            ) {
                                // Reset on key change so the previous file's text
                                // isn't shown while loading.
                                value = null
                                value = withContext(Dispatchers.IO) {
                                    runCatching {
                                        File(info.path).bufferedReader().use { reader ->
                                            val buffer = CharArray(12_000)
                                            val read = reader.read(buffer)
                                            if (read <= 0) {
                                                "（空文件）"
                                            } else {
                                                String(buffer, 0, read) +
                                                    if (read == buffer.size) {
                                                        "\n\n…（仅预览前 12000 字）"
                                                    } else {
                                                        ""
                                                    }
                                            }
                                        }
                                    }.getOrElse { "文件不可读：${it.message ?: "未知错误"}" }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(RoundedCornerShape(PDim.radiusS))
                                    .background(
                                        MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = 0.05f),
                                    )
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = textState.value ?: "加载中…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                        else -> Text(
                            text = "这种文件暂不支持应用内预览。\n" +
                                "类型：${fileKindLabel(info.kind)} · " +
                                "${formatFileSize(info.sizeBytes)}\n路径：${info.path}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneratedImageCard(
    body: String,
    onSaveImageToLibrary: ((path: String, prompt: String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val parsed = remember(body) {
        runCatching {
            val obj = JSONObject(body.trim())
            val path = obj.optString("path").trim()
            if (path.isEmpty()) null else path to obj.optString("prompt").trim()
        }.getOrNull()
    }
    if (parsed == null) {
        CodeBlock(language = "plenara-image", code = body)
        return
    }
    val (path, prompt) = parsed
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullscreen by remember(body) { mutableStateOf(false) }
    var saved by remember(body) { mutableStateOf(false) }
    var saveFailed by remember(body) { mutableStateOf(false) }
    val bitmap = rememberMessageBitmap(path, maxDim = 1024)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PDim.radiusM),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            PDim.hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(PDim.cardPad),
            verticalArrangement = Arrangement.spacedBy(PDim.gapS),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = prompt.ifBlank { "生成的图片" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(PDim.radiusS))
                        .clickable { fullscreen = true },
                    contentScale = ContentScale.FillWidth,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(PDim.radiusS))
                        .background(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "图片加载中或文件不可读",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (prompt.isNotBlank()) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(PDim.gapS)) {
                TextButton(
                    onClick = { fullscreen = true },
                    enabled = bitmap != null,
                ) { Text("查看大图") }
                TextButton(
                    onClick = {
                        if (saved) return@TextButton
                        if (onSaveImageToLibrary != null) {
                            onSaveImageToLibrary(path, prompt)
                            saved = true
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    copyToLocalLibrary(
                                        context,
                                        path,
                                        File(path).name,
                                    )
                                }
                                saved = ok
                                saveFailed = !ok
                            }
                        }
                    },
                ) {
                    Text(
                        when {
                            saved -> "已存资料库"
                            saveFailed -> "保存失败，重试"
                            else -> "存资料库"
                        },
                    )
                }
            }
        }
    }

    if (fullscreen && bitmap != null) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(PDim.pageH),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = prompt.ifBlank { "图片" },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                        TextButton(onClick = { fullscreen = false }) { Text("关闭") }
                    }
                    Image(
                        bitmap = bitmap,
                        contentDescription = prompt.ifBlank { "生成的图片" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
    }
}
