package com.plenara.app.ui

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.SlideData

/**
 * Slide-deck card: title, page count and a first-page preview, with a
 * full-screen viewer and Markdown export through the system share sheet.
 */
@Composable
fun DeckCard(deck: DeckData, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showViewer by remember { mutableStateOf(false) }
    val firstSlide = deck.slides.firstOrNull()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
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
                    val preview = firstSlide.body.trim()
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

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { showViewer = true },
                    enabled = deck.slides.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("全屏讲义")
                }
                OutlinedButton(
                    onClick = { shareDeckMarkdown(context, deck) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("导出 Markdown")
                }
            }
        }
    }

    if (showViewer && deck.slides.isNotEmpty()) {
        DeckViewerDialog(deck = deck, onDismiss = { showViewer = false })
    }
}

/**
 * Full-screen slide viewer: swipe or buttons to page, optional speaker
 * notes. The slide column is centered and width-capped on wide screens;
 * in landscape with notes on, notes sit beside the slide. As a full-screen
 * dialog it applies its own system-bar insets.
 */
@Composable
private fun DeckViewerDialog(deck: DeckData, onDismiss: () -> Unit) {
    var index by remember(deck) { mutableStateOf(0) }
    var showNote by remember(deck) { mutableStateOf(false) }
    val lastIndex = deck.slides.lastIndex
    val slide = deck.slides[index.coerceIn(0, lastIndex)]
    val adaptive = LocalAdaptive.current
    val sideBySideNotes = showNote && adaptive.isLandscape && adaptive.isWide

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
                    .statusBarsPadding()
                    .navigationBarsPadding(),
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
                                            totalDrag <= -60f && index < lastIndex -> index++
                                            totalDrag >= 60f && index > 0 -> index--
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
                                        SlideBody(slide = slide, index = index)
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
                                    SlideBody(slide = slide, index = index)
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
                                        .clickable { index = dotIndex },
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { if (index > 0) index-- },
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
                                onClick = { index++ },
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

/** Slide title + body. */
@Composable
private fun SlideBody(slide: SlideData, index: Int) {
    Text(
        text = slide.title.takeIf { it.isNotBlank() } ?: "第 ${index + 1} 页",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
    )
    if (slide.body.isNotBlank()) {
        MarkdownText(
            text = slide.body,
            baseStyle = MaterialTheme.typography.bodyLarge,
        )
    }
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
    if (slide.note.isBlank()) {
        Text(
            text = "本页没有备注",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        MarkdownText(
            text = slide.note,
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
        if (slide.note.isNotBlank()) {
            appendLine()
            slide.note.trim().lines().forEachIndexed { lineIndex, line ->
                if (lineIndex == 0) {
                    appendLine("> 备注：$line")
                } else {
                    appendLine("> $line")
                }
            }
        }
    }
}.trimEnd()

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
