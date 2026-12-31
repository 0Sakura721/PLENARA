package com.plenara.app.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.Classroom
import com.plenara.app.agent.CoursePlayer
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.DeckExport
import com.plenara.app.agent.SimParser
import com.plenara.app.agent.SimSpec
import com.plenara.app.agent.SlideData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Slide-deck card: title, page count and a first-page preview, with a
 * full-screen viewer (synchronized narration), Markdown share, .md file
 * save, and PDF export through the system print dialog.
 *
 * [onAskAbout] (optional, v0.12): in the viewer's spotlight mode the
 * learner can tap one slide element (title / paragraph) and ask about
 * it; the tapped element's raw text is handed to this callback and the
 * viewer closes. Null keeps the previous behaviour (no ask button),
 * so existing call sites are unaffected until they wire it up.
 */
@Composable
fun DeckCard(
    deck: DeckData,
    modifier: Modifier = Modifier,
    /** Stored deck id when known (deck library); 0 for inline decks. */
    deckId: Long = 0L,
    onAskAbout: ((String) -> Unit)? = null,
    /** v0.13: non-null enables the 进入课堂 (classroom mode) entry. */
    viewModel: PlenaraViewModel? = null,
    /** v0.13 classroom master switch; off = plain deck only. */
    classroomEnabled: Boolean = true,
) {
    val context = LocalContext.current
    var showViewer by remember { mutableStateOf(false) }
    var showClassroom by remember { mutableStateOf(false) }
    // Course-player resume point (page step), kept across ask-and-return.
    var savedStep by remember(deck) { mutableStateOf(0) }
    val firstSlide = deck.slides.firstOrNull()
    val ioScope = rememberCoroutineScope()
    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            val markdown = deckToMarkdown(deck)
            ioScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(markdown.toByteArray(Charsets.UTF_8)) } }
                }
            }
        }
    }
    // v0.12: PPTX / HTML export (agent.DeckExport); generation and the
    // document write both run on IO, never in the click path.
    val savePptxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DeckExport.PPTX_MIME),
    ) { uri ->
        if (uri != null) {
            ioScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = DeckExport.toPptx(deck)
                        context.contentResolver.openOutputStream(uri)
                            ?.use { it.write(bytes) }
                    }
                }
            }
        }
    }
    val saveHtmlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DeckExport.HTML_MIME),
    ) { uri ->
        if (uri != null) {
            ioScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val html = DeckExport.toHtml(deck)
                        context.contentResolver.openOutputStream(uri)
                            ?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                    }
                }
            }
        }
    }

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
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "讲义",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "共 ${deck.slides.size} 页",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Text(
                text = deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            if (firstSlide == null) {
                Text(
                    text = "暂无页面",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (firstSlide.title.isNotBlank()) {
                    Text(
                        text = firstSlide.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (firstSlide.body.isNotBlank()) {
                    val preview = deckSimBlockRegex
                        .replace(firstSlide.body.trim(), "【互动实验】")
                    MarkdownText(
                        text = if (preview.length > 180) {
                            preview.take(180) + "…"
                        } else {
                            preview
                        },
                        baseStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }

            if (viewModel != null && classroomEnabled) {
                Button(
                    onClick = { showClassroom = true },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("进入课堂 · 老师讲解 + 同学讨论 + 互动小测")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { showViewer = true },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (savedStep > 0) "继续播放课程" else "播放课程")
                }
                OutlinedButton(
                    onClick = { shareDeckMarkdown(context, deck) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("分享 Markdown")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { printDeckPdf(context, deck) },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("导出 PDF")
                }
                OutlinedButton(
                    onClick = {
                        saveMarkdownLauncher.launch(deckFileName(deck, "md"))
                    },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存 .md 文件")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        savePptxLauncher.launch(
                            DeckExport.fileName(deck, "pptx"),
                        )
                    },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("导出 PPTX")
                }
                OutlinedButton(
                    onClick = {
                        saveHtmlLauncher.launch(
                            DeckExport.fileName(deck, "html"),
                        )
                    },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("导出 HTML")
                }
                OutlinedButton(
                    onClick = { shareDeckHtml(context, deck) },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("分享 HTML")
                }
            }
        }
    }

    if (showClassroom && viewModel != null && deck.slides.isNotEmpty()) {
        ClassroomDialog(
            deck = deck,
            viewModel = viewModel,
            onDismiss = { showClassroom = false },
            deckId = deckId,
        )
    }

    if (showViewer && deck.slides.isNotEmpty()) {
        DeckViewerDialog(
            deck = deck,
            initialStep = savedStep,
            onPositionSaved = { savedStep = it },
            onDismiss = { showViewer = false },
            onAskAbout = onAskAbout?.let { ask ->
                { text: String ->
                    showViewer = false
                    ask(text)
                }
            },
        )
    }
}

private enum class DeckNarration { Idle, Playing, Paused, Finished, Failed }

/**
 * Full-screen course player (v0.12.2): walks the deck as a timeline of
 * focus steps — spotlight one element (rest dim, laser dot + underline),
 * speak its narration segment, auto-advance through the whole lesson.
 * Play/pause, prev/next step and page, seek bar, speed chips, tap an
 * element to jump to its segment, ask-about pauses and saves the
 * position so playback resumes after the answer. Completion page at
 * the end. Leaving stops narration cleanly.
 */
@Composable
private fun DeckViewerDialog(
    deck: DeckData,
    onDismiss: () -> Unit,
    onAskAbout: ((String) -> Unit)? = null,
    initialStep: Int = 0,
    onPositionSaved: (Int) -> Unit = {},
) {
    val steps = remember(deck) { CoursePlayer.timeline(deck) }
    var stepIndex by remember(deck) {
        mutableStateOf(initialStep.coerceIn(0, (steps.size - 1).coerceAtLeast(0)))
    }
    var showNote by remember(deck) { mutableStateOf(false) }
    var narration by remember(deck) { mutableStateOf(DeckNarration.Idle) }
    var spotlight by remember(deck) { mutableStateOf(true) }
    var speed by remember(deck) { mutableStateOf(1f) }
    val lastIndex = deck.slides.lastIndex
    val currentStep = steps.getOrNull(stepIndex)
    val index = currentStep?.page ?: 0
    val slide = deck.slides[index.coerceIn(0, lastIndex)]
    val elements = remember(slide) { deckSlideElements(slide) }
    val selectedElement = currentStep?.focus ?: 0
    val adaptive = LocalAdaptive.current
    val sideBySideNotes = showNote && adaptive.isLandscape && adaptive.isWide

    val speaker = rememberTtsSpeaker()
    DisposableEffect(speaker) {
        onDispose {
            onPositionSaved(stepIndex)
            speaker.stop()
        }
    }
    LaunchedEffect(speed) { speaker.setSpeechRate(speed) }

    lateinit var speakStep: (Int) -> Unit
    speakStep = { target ->
        val step = steps.getOrNull(target)
        if (step == null) {
            narration = DeckNarration.Finished
            onPositionSaved(0)
        } else {
            stepIndex = target
            narration = DeckNarration.Playing
            speaker.speakTracked(step.say) { success ->
                if (narration != DeckNarration.Playing) return@speakTracked
                when {
                    !success && speaker.engineFailed ->
                        narration = DeckNarration.Failed
                    target >= steps.lastIndex -> {
                        narration = DeckNarration.Finished
                        onPositionSaved(0)
                    }
                    else -> speakStep(target + 1)
                }
            }
        }
    }

    fun playNarration() {
        spotlight = true
        speakStep(
            if (narration == DeckNarration.Finished) 0 else stepIndex,
        )
    }

    fun pauseNarration() {
        narration = DeckNarration.Paused
        onPositionSaved(stepIndex)
        speaker.stop()
    }

    fun stopNarration() {
        narration = DeckNarration.Idle
        speaker.stop()
    }

    fun goToStep(target: Int) {
        val clamped = target.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        stepIndex = clamped
        onPositionSaved(clamped)
        when (narration) {
            DeckNarration.Playing -> speakStep(clamped)
            DeckNarration.Finished, DeckNarration.Failed ->
                narration = DeckNarration.Idle
            DeckNarration.Idle, DeckNarration.Paused -> Unit
        }
    }

    fun goToPage(target: Int) {
        val page = target.coerceIn(0, lastIndex)
        val step = CoursePlayer.firstStepOfPage(steps, page)
        if (step >= 0) goToStep(step)
    }

    fun selectElement(element: Int) {
        val step = CoursePlayer.stepForElement(steps, index, element)
        if (step >= 0) goToStep(step)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(bottom = 36.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = if (sideBySideNotes) 1080.dp else 760.dp)
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) { Text("关闭") }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(index, deck.slides.size) {
                                var totalDrag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onDragEnd = {
                                        when {
                                            totalDrag <= -60f && index < lastIndex ->
                                                goToPage(index + 1)
                                            totalDrag >= 60f && index > 0 ->
                                                goToPage(index - 1)
                                        }
                                        totalDrag = 0f
                                    },
                                    onDragCancel = { totalDrag = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        totalDrag += dragAmount
                                        change.consume()
                                    },
                                )
                            },
                    ) {
                        key(index) {
                            if (sideBySideNotes) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1.6f)
                                            .fillMaxHeight()
                                            .verticalScroll(rememberScrollState())
                                            .padding(vertical = 12.dp, horizontal = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        SlideBody(
                                            slide = slide,
                                            index = index,
                                            spotlight = spotlight,
                                            selectedElement = selectedElement,
                                            onSelectElement = { selectElement(it) },
                                        )
                                    }
                                    Spacer(Modifier.width(16.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .verticalScroll(rememberScrollState())
                                            .padding(vertical = 12.dp, horizontal = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SlideNotes(slide = slide)
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    SlideBody(
                                        slide = slide,
                                        index = index,
                                        spotlight = spotlight,
                                        selectedElement = selectedElement,
                                        onSelectElement = { selectElement(it) },
                                    )
                                    if (showNote) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.onSurface
                                                .copy(alpha = 0.15f),
                                        )
                                        SlideNotes(slide = slide)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }
                    }

                    if (narration == DeckNarration.Finished) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme
                                    .primaryContainer,
                            ),
                            elevation = CardDefaults.cardElevation(
                                defaultElevation = 0.dp,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "课程完成",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "接下来做测验检验、或用闪卡复习；" +
                                        "也可以重播整课、就本课提问。",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(onClick = { playNarration() }) {
                                        Text("重播整课")
                                    }
                                    if (onAskAbout != null) {
                                        OutlinedButton(
                                            onClick = {
                                                onAskAbout?.invoke(
                                                    deck.title.ifBlank { "本课" },
                                                )
                                            },
                                        ) {
                                            Text("就本课提问")
                                        }
                                    }
                                    TextButton(onClick = onDismiss) {
                                        Text("完成")
                                    }
                                }
                            }
                        }
                    }

                    if (steps.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${stepIndex + 1}/${steps.size} 段",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            var seekPreview by remember(stepIndex) {
                                mutableFloatStateOf(stepIndex.toFloat())
                            }
                            Slider(
                                value = seekPreview,
                                // Drag only previews; seek+TTS restart
                                // once on release, not per segment.
                                onValueChange = { seekPreview = it },
                                onValueChangeFinished = {
                                    goToStep(seekPreview.toInt())
                                },
                                valueRange = 0f..steps.lastIndex.toFloat()
                                    .coerceAtLeast(1f),
                                steps = (steps.size - 2).coerceAtLeast(0),
                                modifier = Modifier.weight(1f),
                            )
                            listOf(0.75f, 1f, 1.25f, 1.5f).forEach { rate ->
                                TextButton(
                                    onClick = { speed = rate },
                                    contentPadding =
                                        androidx.compose.foundation.layout
                                            .PaddingValues(horizontal = 4.dp),
                                ) {
                                    Text(
                                        text = "${rate}x",
                                        style = MaterialTheme.typography
                                            .labelMedium,
                                        fontWeight = if (speed == rate) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = if (speed == rate) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme
                                                .onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                        LinearProgressIndicator(
                            progress = {
                                CoursePlayer.progress(stepIndex, steps.size)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "课程播放",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when (narration) {
                                    DeckNarration.Idle ->
                                        "逐个聚光讲解，自动连播整课"
                                    DeckNarration.Playing ->
                                        "讲解第 ${index + 1} 页 · 第 ${stepIndex + 1}/${steps.size} 段"
                                    DeckNarration.Paused -> "已暂停，继续将重读本段"
                                    DeckNarration.Finished -> "课程播放完成"
                                    DeckNarration.Failed -> "语音引擎不可用"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (narration == DeckNarration.Playing) {
                            OutlinedButton(onClick = { pauseNarration() }) {
                                Text("暂停")
                            }
                        } else {
                            Button(onClick = { playNarration() }) {
                                Text(
                                    when (narration) {
                                        DeckNarration.Paused -> "继续"
                                        DeckNarration.Finished -> "重新播放"
                                        else -> "播放"
                                    },
                                )
                            }
                        }
                        TextButton(
                            onClick = { stopNarration() },
                            enabled = narration == DeckNarration.Playing ||
                                narration == DeckNarration.Paused,
                        ) {
                            Text("停止")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "讲者备注",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = showNote,
                            onCheckedChange = { showNote = it },
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "左右滑动翻页",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "聚光指引",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = spotlight,
                            onCheckedChange = { spotlight = it },
                        )
                        if (spotlight) {
                            TextButton(
                                onClick = { goToStep(stepIndex - 1) },
                                enabled = stepIndex > 0,
                            ) {
                                Text("上一段")
                            }
                            TextButton(
                                onClick = { goToStep(stepIndex + 1) },
                                enabled = stepIndex < steps.lastIndex,
                            ) {
                                Text("下一段")
                            }
                            Spacer(Modifier.weight(1f))
                            if (onAskAbout != null) {
                                Button(
                                    onClick = {
                                        elements.getOrNull(selectedElement)
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { text ->
                                                pauseNarration()
                                                onAskAbout?.invoke(text)
                                            }
                                    },
                                    enabled = elements.isNotEmpty(),
                                ) {
                                    Text("就这段提问")
                                }
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "点选段落，激光指到哪讲到哪",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }

                    if (deck.slides.size in 2..15) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(
                                6.dp,
                                Alignment.CenterHorizontally,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            deck.slides.forEachIndexed { dotIndex, _ ->
                                Box(
                                    modifier = Modifier
                                        .size(if (dotIndex == index) 10.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (dotIndex == index) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                                    .copy(alpha = 0.3f)
                                            },
                                        )
                                        .clickable { goToPage(dotIndex) },
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { goToPage(index - 1) },
                            enabled = index > 0,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("上一页")
                        }
                        Text(
                            text = "${index + 1}/${deck.slides.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (index >= lastIndex) {
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("完成")
                            }
                        } else {
                            Button(
                                onClick = { goToPage(index + 1) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("下一页")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Slide title + body. In spotlight mode the slide is split into
 * elements (title, then body paragraphs): the selected element is lit
 * with a laser pointer dot, the rest dim, and tapping an element
 * moves the pointer to it ([onSelectElement]).
 */
@Composable
internal fun SlideBody(
    slide: SlideData,
    index: Int,
    spotlight: Boolean = false,
    selectedElement: Int = 0,
    onSelectElement: (Int) -> Unit = {},
) {
    // A page carrying a plenara-sim block renders the live experiment
    // scene inline (text before/after as Markdown). Spotlight dimming
    // is skipped on such pages so sliders stay fully usable.
    val simParts = remember(slide) { splitDeckSimParts(slide.body) }
    if (simParts.any { it.sim != null }) {
        Text(
            text = slide.title.takeIf { it.isNotBlank() }
                ?: "第 ${index + 1} 页",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        simParts.forEach { part ->
            when {
                part.sim != null -> SimCard(
                    spec = part.sim,
                    modifier = Modifier.fillMaxWidth(),
                )
                !part.text.isNullOrBlank() -> MarkdownText(
                    text = part.text,
                    baseStyle = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        return
    }
    if (!spotlight) {
        Text(
            text = slide.title.takeIf { it.isNotBlank() }
                ?: "第 ${index + 1} 页",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        if (slide.body.isNotBlank()) {
            MarkdownText(
                text = slide.body,
                baseStyle = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }

    val elements = remember(slide) { deckSlideElements(slide) }
    if (elements.isEmpty()) {
        Text(
            text = "第 ${index + 1} 页",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        elements.forEachIndexed { elementIndex, element ->
            val selected = elementIndex == selectedElement
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                                .copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                                .copy(alpha = 0.35f)
                        },
                    )
                    .clickable { onSelectElement(elementIndex) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .alpha(if (selected) 1f else 0.38f),
            ) {
                LaserPointerDot(active = selected)
                Column(modifier = Modifier.weight(1f)) {
                    if (elementIndex == 0 && slide.title.isNotBlank()) {
                        Text(
                            text = element,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        MarkdownText(
                            text = element,
                            baseStyle = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    FocusUnderline(active = selected)
                }
            }
        }
    }
}

/** Animated underline sweeping under the focused element. */
@Composable
private fun FocusUnderline(active: Boolean) {
    val motionEnabled = rememberMotionEnabled()
    val fraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (motionEnabled) 320 else 0,
        ),
        label = "focusUnderline",
    )
    if (fraction > 0f) {
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/**
 * Pulsing laser-pointer dot marking the spotlighted element. The
 * infinite pulse only runs while the page is visible and motion is
 * not off (same gating as ShimmerSkeleton); otherwise a static dot.
 */
@Composable
private fun LaserPointerDot(active: Boolean) {
    val color = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    }
    val motionEnabled = rememberMotionEnabled()
    val pageVisible = LocalPageVisible.current
    if (!active || !motionEnabled || !pageVisible) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "laserPointer")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "laserPulse",
    )
    Box(
        modifier = Modifier
            .padding(top = 6.dp)
            .size(10.dp)
            .graphicsLayer {
                alpha = pulse
                scaleX = 0.8f + 0.35f * pulse
                scaleY = 0.8f + 0.35f * pulse
            }
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * Spotlight elements of one slide: the title (when present) followed
 * by body paragraphs split on blank lines. Raw Markdown is kept, so
 * the text handed to onAskAbout is exactly what the learner tapped.
 */
private fun deckSlideElements(slide: SlideData): List<String> = buildList {
    if (slide.title.isNotBlank()) add(slide.title.trim())
    slide.body.split(Regex("\\n\\s*\\n")).forEach { paragraph ->
        val trimmed = paragraph.trim()
        if (trimmed.isNotEmpty()) add(trimmed)
    }
}

/** Fenced plenara-sim block inside a slide body (closed or trailing). */
private val deckSimBlockRegex = Regex(
    "```plenara-sim[^\\n]*\\n(.*?)(?:```|\\z)",
    RegexOption.DOT_MATCHES_ALL,
)

private data class DeckSimPart(val text: String?, val sim: SimSpec?)

/**
 * Splits a slide body into Markdown text and parsed plenara-sim scenes.
 * A block that fails to parse stays as raw text (visible, not lost).
 */
private fun splitDeckSimParts(body: String): List<DeckSimPart> {
    if (!body.contains("plenara-sim")) {
        return listOf(DeckSimPart(body, null))
    }
    val parts = mutableListOf<DeckSimPart>()
    var cursor = 0
    for (match in deckSimBlockRegex.findAll(body)) {
        if (match.range.first > cursor) {
            parts += DeckSimPart(body.substring(cursor, match.range.first), null)
        }
        val sim = SimParser.parse(match.groupValues[1])
        parts += if (sim != null) {
            DeckSimPart(null, sim)
        } else {
            DeckSimPart(match.value, null)
        }
        cursor = match.range.last + 1
    }
    if (cursor < body.length) {
        parts += DeckSimPart(body.substring(cursor), null)
    }
    return parts.ifEmpty { listOf(DeckSimPart(body, null)) }
}

/** Speaker-notes block for one slide. */
@Composable
private fun SlideNotes(slide: SlideData) {
    Text(
        text = "讲者备注",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )
    val cleanNote = Classroom.cleanSlideText(slide.note)
    if (cleanNote.isBlank()) {
        Text(
            text = "本页没有备注",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        MarkdownText(
            text = cleanNote,
            baseStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}

/** Renders the deck as Markdown: `# 标题`, `## 页标题`, body, `> 备注：…`. */
private fun deckToMarkdown(deck: DeckData): String = buildString {
    appendLine("# ${deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义"}")
    deck.slides.forEach { slide ->
        appendLine()
        appendLine("## ${slide.title.takeIf { it.isNotBlank() } ?: "未命名页面"}")
        if (slide.body.isNotBlank()) {
            appendLine()
            appendLine(slide.body.trim())
        }
        val cleanNote = Classroom.cleanSlideText(slide.note)
        if (cleanNote.isNotBlank()) {
            appendLine()
            cleanNote.trim().lines().forEachIndexed { lineIndex, line ->
                if (lineIndex == 0) {
                    appendLine("> 备注：$line")
                } else {
                    appendLine("> $line")
                }
            }
        }
    }
}.trimEnd()

/** Shares the self-contained HTML deck as text (v0.12). */
private fun shareDeckHtml(context: Context, deck: DeckData) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/html"
        putExtra(
            Intent.EXTRA_SUBJECT,
            deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义",
        )
        putExtra(Intent.EXTRA_TEXT, DeckExport.toHtml(deck))
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "分享 HTML 讲义"))
    }
}

private fun shareDeckMarkdown(context: Context, deck: DeckData) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_SUBJECT,
            deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义",
        )
        putExtra(Intent.EXTRA_TEXT, deckToMarkdown(deck))
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "导出 Markdown"))
    }
}

private fun deckFileName(deck: DeckData, extension: String): String {
    val base = deck.title.trim()
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
        .trim('-')
        .ifBlank { "讲义" }
    return "$base.$extension"
}

/**
 * Keeps the print WebView alive while the system print dialog is open.
 * It is destroyed once the print job reaches a terminal state (polled
 * every few seconds, capped), or replaced by the next print job, so the
 * activity context it holds cannot leak indefinitely.
 */
private object DeckPrintHolder {
    var webView: WebView? = null
}

/**
 * Exports the deck as PDF through the system print dialog (the user picks
 * "Save as PDF" or a printer): deck -> self-contained HTML -> off-screen
 * WebView -> PrintManager. JavaScript stays off; the HTML is generated
 * locally with all slide text escaped.
 */
private fun printDeckPdf(context: Context, deck: DeckData) {
    val title = deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义"
    runCatching {
        DeckPrintHolder.webView?.destroy()
        val webView = WebView(context)
        DeckPrintHolder.webView = webView
        webView.settings.javaScriptEnabled = false
        var printStarted = false
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (printStarted || view == null) return
                printStarted = true
                runCatching {
                    val printManager = context.getSystemService(
                        Context.PRINT_SERVICE,
                    ) as? PrintManager
                    val job = printManager?.print(
                        title,
                        view.createPrintDocumentAdapter(title),
                        null,
                    )
                    if (job != null) {
                        val handler = Handler(Looper.getMainLooper())
                        var checks = 0
                        lateinit var cleanup: Runnable
                        cleanup = Runnable {
                            checks++
                            val done = job.isCompleted || job.isCancelled ||
                                job.isFailed
                            if (done || checks >= 200) {
                                if (DeckPrintHolder.webView === view) {
                                    DeckPrintHolder.webView = null
                                    view.destroy()
                                }
                            } else {
                                handler.postDelayed(cleanup, 3000)
                            }
                        }
                        handler.postDelayed(cleanup, 3000)
                    }
                }
            }
        }
        webView.loadDataWithBaseURL(
            null,
            deckToHtml(deck),
            "text/html",
            "UTF-8",
            null,
        )
    }
}

/** Self-contained printable HTML: one slide per printed page. */
private fun deckToHtml(deck: DeckData): String {
    val title = deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义"
    return buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
        appendLine("<title>${escapeHtml(title)}</title>")
        appendLine(
            "<style>" +
                "@page { margin: 18mm 16mm; }" +
                "body { font-family: sans-serif; color: #111; " +
                "font-size: 15px; line-height: 1.7; margin: 0; }" +
                "h1 { font-size: 26px; margin: 0 0 8px; }" +
                ".meta { color: #666; font-size: 13px; margin-bottom: 24px; }" +
                "section.slide { page-break-after: always; }" +
                "section.slide:last-of-type { page-break-after: auto; }" +
                "h2 { font-size: 21px; margin: 0 0 12px; }" +
                "h3 { font-size: 17px; } h4, h5, h6 { font-size: 15px; }" +
                "p { margin: 8px 0; } ul, ol { margin: 8px 0; padding-left: 24px; }" +
                "blockquote { margin: 8px 0; padding: 4px 12px; color: #444; " +
                "border-left: 3px solid #bbb; }" +
                "code { font-family: monospace; background: #f2f2f2; " +
                "padding: 1px 4px; border-radius: 3px; }" +
                "pre { background: #f2f2f2; padding: 10px 12px; " +
                "white-space: pre-wrap; word-break: break-word; }" +
                "pre code { background: none; padding: 0; }" +
                "table { border-collapse: collapse; margin: 10px 0; " +
                "width: 100%; }" +
                "th, td { border: 1px solid #bbb; padding: 6px 8px; " +
                "text-align: left; vertical-align: top; }" +
                "th { background: #f2f2f2; }" +
                ".formula { font-family: serif; font-style: italic; " +
                "background: #f7f7f7; padding: 1px 4px; }" +
                "div.formula { display: block; text-align: center; " +
                "padding: 10px 12px; margin: 10px 0; }" +
                ".note { margin-top: 18px; padding: 10px 12px; " +
                "background: #f5f5f5; border-left: 3px solid #999; }" +
                ".note-title { font-weight: bold; font-size: 13px; " +
                "color: #555; margin-bottom: 4px; }" +
                "hr { border: none; border-top: 1px solid #ccc; }" +
                "</style>",
        )
        appendLine("</head><body>")
        appendLine("<h1>${escapeHtml(title)}</h1>")
        appendLine("<div class=\"meta\">共 ${deck.slides.size} 页 · COGNARA 讲义</div>")
        deck.slides.forEachIndexed { slideIndex, slide ->
            appendLine("<section class=\"slide\">")
            appendLine(
                "<h2>${slideIndex + 1}. " +
                    escapeHtml(
                        slide.title.takeIf { it.isNotBlank() } ?: "未命名页面",
                    ) +
                    "</h2>",
            )
            if (slide.body.isNotBlank()) {
                appendLine(markdownToHtml(slide.body))
            }
            val cleanNote = Classroom.cleanSlideText(slide.note)
            if (cleanNote.isNotBlank()) {
                appendLine("<div class=\"note\">")
                appendLine("<div class=\"note-title\">讲者备注</div>")
                appendLine(markdownToHtml(cleanNote))
                appendLine("</div>")
            }
            appendLine("</section>")
        }
        appendLine("</body></html>")
    }
}

private fun escapeHtml(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

/**
 * Inline Markdown to HTML. Text is escaped first, so slide content can
 * never inject markup; formulas keep their LaTeX source as readable text.
 */
private fun inlineHtml(text: String): String {
    var html = escapeHtml(text)
    html = Regex("`([^`]+)`").replace(html) { "<code>${it.groupValues[1]}</code>" }
    html = Regex("\\$\\$([^$]+)\\$\\$").replace(html) {
        "<span class=\"formula\">$$${it.groupValues[1]}$$</span>"
    }
    html = Regex("\\$([^$\\n]+)\\$").replace(html) {
        "<span class=\"formula\">$${it.groupValues[1]}$</span>"
    }
    html = Regex("\\*\\*([^*]+)\\*\\*").replace(html) {
        "<strong>${it.groupValues[1]}</strong>"
    }
    html = Regex("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)").replace(html) {
        "<em>${it.groupValues[1]}</em>"
    }
    html = Regex("!\\[([^]]*)]\\(([^)]+)\\)").replace(html) {
        it.groupValues[1].ifBlank { "图片" }
    }
    html = Regex("\\[([^]]+)]\\((https?://[^)\\s]+)\\)").replace(html) {
        "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>"
    }
    html = Regex("\\[([^]]+)]\\([^)]+\\)").replace(html) { it.groupValues[1] }
    return html
}

/**
 * Small block-level Markdown to HTML for print: headings, paragraphs,
 * flat lists, blockquotes, code fences, tables and display formulas.
 * Anything unrecognised stays readable paragraph text.
 */
private fun markdownToHtml(markdown: String): String {
    val lines = markdown.replace("\r\n", "\n").split('\n')
    val out = StringBuilder()
    var i = 0

    fun isTableRow(line: String): Boolean = line.contains('|')

    fun isTableSeparator(line: String): Boolean =
        line.contains('|') && line.contains('-') &&
            line.all { it in "|-: " }

    fun tableCells(line: String): List<String> =
        line.trim().removePrefix("|").removeSuffix("|")
            .split('|').map { it.trim() }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> i++

            trimmed.startsWith("```") -> {
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.appendLine(lines[i])
                    i++
                }
                if (i < lines.size) i++
                out.appendLine(
                    "<pre><code>${escapeHtml(code.toString().trimEnd())}</code></pre>",
                )
            }

            trimmed.startsWith("$$") -> {
                val formula = StringBuilder(trimmed)
                i++
                if (!trimmed.endsWith("$$") || trimmed.length < 4) {
                    while (i < lines.size) {
                        formula.append('\n').append(lines[i].trim())
                        val closed = lines[i].trim().endsWith("$$")
                        i++
                        if (closed) break
                    }
                }
                out.appendLine(
                    "<div class=\"formula\">${escapeHtml(formula.toString())}</div>",
                )
            }

            isTableRow(line) && i + 1 < lines.size &&
                isTableSeparator(lines[i + 1]) -> {
                val header = tableCells(line)
                i += 2
                out.appendLine("<table><thead><tr>")
                header.forEach { out.appendLine("<th>${inlineHtml(it)}</th>") }
                out.appendLine("</tr></thead><tbody>")
                while (i < lines.size && isTableRow(lines[i])) {
                    out.appendLine("<tr>")
                    tableCells(lines[i]).forEach { cell ->
                        out.appendLine("<td>${inlineHtml(cell)}</td>")
                    }
                    out.appendLine("</tr>")
                    i++
                }
                out.appendLine("</tbody></table>")
            }

            Regex("#{1,6}\\s+.*").matches(trimmed) -> {
                val level = trimmed.takeWhile { it == '#' }.length
                val headingLevel = (level + 1).coerceIn(3, 6)
                val text = trimmed.drop(level).trim()
                out.appendLine(
                    "<h$headingLevel>${inlineHtml(text)}</h$headingLevel>",
                )
                i++
            }

            trimmed.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) -> {
                out.appendLine("<hr>")
                i++
            }

            trimmed.startsWith(">") -> {
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quote += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                out.appendLine(
                    "<blockquote>${inlineHtml(quote.joinToString(" "))}</blockquote>",
                )
            }

            trimmed.matches(Regex("[-*+]\\s+.*")) -> {
                out.appendLine("<ul>")
                while (i < lines.size &&
                    lines[i].trim().matches(Regex("[-*+]\\s+.*"))
                ) {
                    val item = lines[i].trim().replace(Regex("^[-*+]\\s+"), "")
                    out.appendLine("<li>${inlineHtml(item)}</li>")
                    i++
                }
                out.appendLine("</ul>")
            }

            trimmed.matches(Regex("\\d{1,3}[.)]\\s+.*")) -> {
                out.appendLine("<ol>")
                while (i < lines.size &&
                    lines[i].trim().matches(Regex("\\d{1,3}[.)]\\s+.*"))
                ) {
                    val item = lines[i].trim()
                        .replace(Regex("^\\d{1,3}[.)]\\s+"), "")
                    out.appendLine("<li>${inlineHtml(item)}</li>")
                    i++
                }
                out.appendLine("</ol>")
            }

            else -> {
                val paragraph = mutableListOf<String>()
                while (i < lines.size) {
                    val current = lines[i].trim()
                    if (current.isEmpty() ||
                        current.startsWith("```") ||
                        current.startsWith("$$") ||
                        current.startsWith(">") ||
                        current.matches(Regex("#{1,6}\\s+.*")) ||
                        current.matches(Regex("[-*+]\\s+.*")) ||
                        current.matches(Regex("\\d{1,3}[.)]\\s+.*")) ||
                        current.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) ||
                        (isTableRow(lines[i]) && i + 1 < lines.size &&
                            isTableSeparator(lines[i + 1]))
                    ) {
                        break
                    }
                    paragraph += current
                    i++
                }
                if (paragraph.isNotEmpty()) {
                    out.appendLine(
                        "<p>${paragraph.joinToString("<br>") { inlineHtml(it) }}</p>",
                    )
                }
            }
        }
    }
    return out.toString().trimEnd()
}
