package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.DeckUndoUiState
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.SlideData
import com.plenara.app.agent.VideoExport
import com.plenara.app.agent.VideoExportResult
import com.plenara.app.agent.VideoPlan
import com.plenara.app.data.DeckEntity
import com.plenara.app.data.DeckStatus
import com.plenara.app.net.TtsClient
import com.plenara.app.net.TtsModelConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

/**
 * 讲义库列表（DB v9 decks）：每份讲义一张卡，可展开逐页操作。
 *
 * 纯展示 + 回调，不持有数据层：调用方（ViewModel）负责把 [decks]
 * 接到 dao.observeDecks()，并实现回调的落库语义：
 * - [onOpenDeck] 打开讲义（页面转 DeckData 后走 DeckCard 查看器）；
 * - [onRegeneratePage] 单页重生成（deckId, pageIndex)，结果整表
 *   回写 pagesJson（dao.updateDeckPages）；
 * - [onReorderPages] 重排（deckId, fromIndex, toIndex)：有页面时重排
 *   pagesJson，尚无页面（大纲先行阶段）时重排 outlineJson；
 * - [onDeleteDeck] 删除讲义，应走软删（dao.softDeleteDeck，进回收站）。
 *
 * v0.17 编辑撤销：[undoStates] 按 deckId 给出撤销/重做可用性与
 * 标签，[onUndoDeckEdit]/[onRedoDeckEdit] 执行；逐页编辑
 * （[onEditPage] / [onEditOutlineSection]）、删页
 * （[onDeletePage]，可撤销恢复）与断点续生成
 * （[onResumeDeck]）同为回调，默认空实现，未接线时不影响旧调用。
 *
 * [busyPage] 为正在重生成的 (deckId, pageIndex)，该页按钮禁用并
 * 显示「生成中…」，避免重复触发。
 *
 * v0.19 导出视频：每张卡可把讲义导出为 MP4（agent.VideoExport）。
 * [ttsModelConfig] 配置了模型语音时逐页合成旁白并混入音轨；未配置时
 * 导出无声 MP4，确认框与结果都会明示，不会假装有旁白。
 */
@Composable
fun DeckLibraryUi(
    decks: List<DeckEntity>,
    onOpenDeck: (DeckEntity) -> Unit = {},
    onRegeneratePage: (deckId: Long, pageIndex: Int) -> Unit = { _, _ -> },
    onReorderPages: (deckId: Long, fromIndex: Int, toIndex: Int) -> Unit =
        { _, _, _ -> },
    onDeleteDeck: (deckId: Long) -> Unit = {},
    busyPage: Pair<Long, Int>? = null,
    undoStates: Map<Long, DeckUndoUiState> = emptyMap(),
    onUndoDeckEdit: (deckId: Long) -> Unit = {},
    onRedoDeckEdit: (deckId: Long) -> Unit = {},
    onEditPage: (
        deckId: Long, pageIndex: Int,
        title: String, body: String, note: String,
    ) -> Unit = { _, _, _, _, _ -> },
    onDeletePage: (deckId: Long, pageIndex: Int) -> Unit = { _, _ -> },
    onEditOutlineSection: (
        deckId: Long, sectionIndex: Int, title: String, goal: String,
    ) -> Unit = { _, _, _, _ -> },
    onResumeDeck: (deckId: Long) -> Unit = {},
    ttsModelConfig: TtsModelConfig? = null,
    modifier: Modifier = Modifier,
) {
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<DeckEntity?>(null) }

    if (decks.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PIcon(
                    kind = PIconKind.Book,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 40.dp,
                )
                Text(
                    text = "讲义库还是空的",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "生成讲义后会保存在这里，可逐页重生成和重排",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(decks, key = { it.id }) { deck ->
            DeckLibraryCard(
                deck = deck,
                expanded = expandedId == deck.id,
                busyPageIndex = busyPage
                    ?.takeIf { it.first == deck.id }?.second,
                onToggleExpanded = {
                    expandedId = if (expandedId == deck.id) null else deck.id
                },
                onOpen = { onOpenDeck(deck) },
                onRegeneratePage = { pageIndex ->
                    onRegeneratePage(deck.id, pageIndex)
                },
                onReorderPages = { fromIndex, toIndex ->
                    onReorderPages(deck.id, fromIndex, toIndex)
                },
                onDelete = { pendingDelete = deck },
                undoState = undoStates[deck.id] ?: DeckUndoUiState(),
                onUndo = { onUndoDeckEdit(deck.id) },
                onRedo = { onRedoDeckEdit(deck.id) },
                onEditPage = { pageIndex, title, body, note ->
                    onEditPage(deck.id, pageIndex, title, body, note)
                },
                onDeletePage = { pageIndex ->
                    onDeletePage(deck.id, pageIndex)
                },
                onEditOutlineSection = { sectionIndex, title, goal ->
                    onEditOutlineSection(deck.id, sectionIndex, title, goal)
                },
                onResume = { onResumeDeck(deck.id) },
                ttsModelConfig = ttsModelConfig,
            )
        }
    }

    pendingDelete?.let { deck ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除讲义") },
            text = {
                Text(
                    "「${deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义"}」" +
                        "将移入回收站，可在回收站恢复。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        if (expandedId == deck.id) expandedId = null
                        onDeleteDeck(deck.id)
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun DeckLibraryCard(
    deck: DeckEntity,
    expanded: Boolean,
    busyPageIndex: Int?,
    onToggleExpanded: () -> Unit,
    onOpen: () -> Unit,
    onRegeneratePage: (pageIndex: Int) -> Unit,
    onReorderPages: (fromIndex: Int, toIndex: Int) -> Unit,
    onDelete: () -> Unit,
    undoState: DeckUndoUiState = DeckUndoUiState(),
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onEditPage: (
        pageIndex: Int, title: String, body: String, note: String,
    ) -> Unit = { _, _, _, _ -> },
    onDeletePage: (pageIndex: Int) -> Unit = {},
    onEditOutlineSection: (
        sectionIndex: Int, title: String, goal: String,
    ) -> Unit = { _, _, _ -> },
    onResume: () -> Unit = {},
    ttsModelConfig: TtsModelConfig? = null,
) {
    // 页面优先；尚无页面时展示大纲条目（大纲先行阶段也能重排/逐页生成）。
    val pageEntries = remember(deck.pagesJson) {
        deckPageEntries(deck.pagesJson)
    }
    val outlineEntries = remember(deck.outlineJson) {
        deckOutlineEntries(deck.outlineJson)
    }
    val pageTitles = pageEntries.map { it.title }
    val outlineTitles = outlineEntries.map { it.title }
    val outlineOnly = pageTitles.isEmpty()
    val entryTitles = if (outlineOnly) outlineTitles else pageTitles
    // 编辑/删页对话框的本地状态（键盘稳定性：不逐字进 ViewModel）。
    var editingIndex by remember(deck.id) { mutableStateOf<Int?>(null) }
    var pendingDeletePage by remember(deck.id) {
        mutableStateOf<Int?>(null)
    }
    val remainingSections = (outlineTitles.size - pageTitles.size)
        .coerceAtLeast(0)
    var videoExportState by remember(deck.id) {
        mutableStateOf<VideoExportUiState>(VideoExportUiState.Idle)
    }
    var videoExportJob by remember(deck.id) { mutableStateOf<Job?>(null) }
    val exportScope = rememberCoroutineScope()
    val exportContext = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PIcon(
                    kind = PIconKind.Book,
                    color = MaterialTheme.colorScheme.primary,
                    size = 20.dp,
                )
                Text(
                    text = deck.title.takeIf { it.isNotBlank() } ?: "未命名讲义",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                DeckStatusChip(status = deck.status)
            }

            Text(
                text = buildString {
                    if (outlineOnly) {
                        append("大纲 ${outlineTitles.size} 节 · 页面待生成")
                    } else {
                        append("共 ${pageTitles.size} 页")
                    }
                    append(" · 更新于 ")
                    append(deckLibraryDateText(deck.updatedAt))
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpen,
                    enabled = pageTitles.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("打开讲义")
                }
                OutlinedButton(
                    onClick = onToggleExpanded,
                    enabled = entryTitles.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            expanded -> "收起"
                            outlineOnly -> "查看大纲"
                            else -> "逐页管理"
                        },
                    )
                }
                TextButton(onClick = onDelete) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }

            // v0.17: 撤销/重做（有历史时常显，不用先展开）与断点续生成。
            if (undoState.canUndo || undoState.canRedo) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = onUndo, enabled = undoState.canUndo) {
                        PIcon(
                            kind = PIconKind.Back,
                            color = if (undoState.canUndo) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            size = 16.dp,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("撤销")
                    }
                    TextButton(onClick = onRedo, enabled = undoState.canRedo) {
                        Text("重做")
                        Spacer(Modifier.width(4.dp))
                        PIcon(
                            kind = PIconKind.ChevronRight,
                            color = if (undoState.canRedo) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            size = 16.dp,
                        )
                    }
                    Text(
                        text = when {
                            undoState.canUndo && undoState.undoLabel != null ->
                                "可撤销：${undoState.undoLabel}"
                            undoState.canRedo && undoState.redoLabel != null ->
                                "可重做：${undoState.redoLabel}"
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (remainingSections > 0 &&
                deck.status != DeckStatus.GENERATING
            ) {
                OutlinedButton(
                    onClick = onResume,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("继续生成剩余 $remainingSections 节")
                }
            }
            if (pageTitles.isNotEmpty()) {
                OutlinedButton(
                    onClick = { videoExportState = VideoExportUiState.Confirm },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("导出视频（MP4）")
                }
            }

            if (expanded && entryTitles.isNotEmpty()) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.12f),
                )
                if (outlineOnly) {
                    Text(
                        text = "大纲已生成，点「生成本页」逐页填充，或调整顺序后再生成",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                entryTitles.forEachIndexed { index, title ->
                    DeckLibraryPageRow(
                        index = index,
                        title = title,
                        isFirst = index == 0,
                        isLast = index == entryTitles.lastIndex,
                        busy = busyPageIndex == index,
                        editingLocked =
                            deck.status == DeckStatus.GENERATING,
                        regenerateLabel = if (outlineOnly) {
                            "生成本页"
                        } else {
                            "重生成"
                        },
                        onRegenerate = { onRegeneratePage(index) },
                        onMoveUp = { onReorderPages(index, index - 1) },
                        onMoveDown = { onReorderPages(index, index + 1) },
                        onEdit = { editingIndex = index },
                        onDeletePage = { pendingDeletePage = index },
                    )
                }
            }
        }
    }

    // v0.17: 编辑本页 / 本节（本地状态，保存才回调；可撤销）。
    editingIndex?.let { index ->
        if (outlineOnly) {
            val entry = outlineEntries.getOrNull(index)
            if (entry != null) {
                DeckEditDialog(
                    title = "编辑大纲第 ${index + 1} 节",
                    initialTitle = entry.title,
                    initialBody = entry.goal,
                    bodyLabel = "本节目标",
                    initialNote = null,
                    onDismiss = { editingIndex = null },
                    onSave = { newTitle, newGoal, _ ->
                        editingIndex = null
                        onEditOutlineSection(index, newTitle, newGoal)
                    },
                )
            }
        } else {
            val entry = pageEntries.getOrNull(index)
            if (entry != null) {
                DeckEditDialog(
                    title = "编辑第 ${index + 1} 页",
                    initialTitle = entry.title,
                    initialBody = entry.body,
                    bodyLabel = "正文（Markdown）",
                    initialNote = entry.note,
                    onDismiss = { editingIndex = null },
                    onSave = { newTitle, newBody, newNote ->
                        editingIndex = null
                        onEditPage(index, newTitle, newBody, newNote)
                    },
                )
            }
        }
    }

    if (videoExportState != VideoExportUiState.Idle) {
        VideoExportDialog(
            state = videoExportState,
            narrationConfigured = ttsModelConfig?.isModelConfigured == true,
            onDismiss = {
                if (videoExportState !is VideoExportUiState.Running) {
                    videoExportState = VideoExportUiState.Idle
                }
            },
            onConfirm = {
                videoExportJob = exportScope.launch {
                    videoExportState = VideoExportUiState.Running(0f, "准备导出")
                    try {
                        val result = exportDeckVideo(
                            context = exportContext,
                            deckTitle = deck.title,
                            pages = pageEntries,
                            ttsModelConfig = ttsModelConfig,
                        ) { fraction, stage ->
                            videoExportState =
                                VideoExportUiState.Running(fraction, stage)
                        }
                        videoExportState = VideoExportUiState.Done(result)
                    } catch (e: CancellationException) {
                        videoExportState = VideoExportUiState.Idle
                        throw e
                    } catch (e: Exception) {
                        videoExportState = VideoExportUiState.Failed(
                            e.message ?: "视频导出失败",
                        )
                    }
                }
            },
            onCancel = { videoExportJob?.cancel() },
            onShare = { result ->
                val chooser = android.content.Intent.createChooser(
                    VideoExport.shareIntent(exportContext, result.file),
                    "分享讲义视频",
                )
                exportContext.startActivity(chooser)
            },
        )
    }

    pendingDeletePage?.let { index ->
        AlertDialog(
            onDismissRequest = { pendingDeletePage = null },
            title = {
                Text(
                    if (outlineOnly) {
                        "删除大纲第 ${index + 1} 节"
                    } else {
                        "删除第 ${index + 1} 页"
                    },
                )
            },
            text = { Text("删除后可以点「撤销」恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePage = null
                        onDeletePage(index)
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePage = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun DeckLibraryPageRow(
    index: Int,
    title: String,
    isFirst: Boolean,
    isLast: Boolean,
    busy: Boolean,
    editingLocked: Boolean = false,
    regenerateLabel: String,
    onRegenerate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit = {},
    onDeletePage: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = title.takeIf { it.isNotBlank() }
                    ?: "第 ${index + 1} 页",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRegenerate,
                enabled = !busy && !editingLocked,
            ) {
                PIcon(
                    kind = PIconKind.Refresh,
                    color = if (busy) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    size = 16.dp,
                )
                Spacer(Modifier.width(4.dp))
                Text(if (busy) "生成中…" else regenerateLabel)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = onMoveUp,
                enabled = !isFirst && !busy && !editingLocked,
            ) {
                Text("上移")
            }
            TextButton(
                onClick = onMoveDown,
                enabled = !isLast && !busy && !editingLocked,
            ) {
                Text("下移")
            }
            TextButton(onClick = onEdit, enabled = !busy && !editingLocked) {
                Text("编辑")
            }
            TextButton(
                onClick = onDeletePage,
                enabled = !busy && !editingLocked,
            ) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * 编辑一页/一节的对话框。字段为本地状态，点保存才回调；
 * [initialNote] 为 null 时不显示讲授词字段（大纲编辑）。
 */
@Composable
private fun DeckEditDialog(
    title: String,
    initialTitle: String,
    initialBody: String,
    bodyLabel: String,
    initialNote: String?,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String, note: String) -> Unit,
) {
    var titleText by remember(initialTitle) { mutableStateOf(initialTitle) }
    var bodyText by remember(initialBody) { mutableStateOf(initialBody) }
    var noteText by remember(initialNote) {
        mutableStateOf(initialNote.orEmpty())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bodyText,
                    onValueChange = { bodyText = it },
                    label = { Text(bodyLabel) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp, max = 220.dp),
                )
                if (initialNote != null) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("讲授词") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp, max = 140.dp),
                    )
                }
                Text(
                    text = "保存后可以点「撤销」恢复到修改前。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(titleText, bodyText, noteText) },
                enabled = titleText.isNotBlank() || bodyText.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun DeckStatusChip(status: String) {
    val container = when (status) {
        DeckStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        DeckStatus.READY -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (status) {
        DeckStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        DeckStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = DeckStatus.label(status),
            style = MaterialTheme.typography.labelMedium,
            color = content,
        )
    }
}

private data class DeckPageEntry(
    val title: String,
    val body: String,
    val note: String,
)

private data class DeckOutlineEntry(
    val title: String,
    val goal: String,
)

/**
 * Entries of a pagesJson array ([{"title","body","note"}, ...]).
 * Tolerant like BlockParser: malformed JSON yields an empty list,
 * never an exception, so one corrupt deck cannot break the library.
 * Index alignment with the ViewModel parser: entries whose title
 * and body are both blank are dropped there too.
 */
private fun deckPageEntries(json: String): List<DeckPageEntry> {
    val array = runCatching { JSONArray(json) }.getOrNull()
        ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val body = obj.optString("body").trim()
            if (title.isEmpty() && body.isEmpty()) continue
            add(
                DeckPageEntry(
                    title = title,
                    body = body,
                    note = obj.optString("note").trim(),
                ),
            )
        }
    }
}

/** Entries of an outlineJson array ([{"title","goal"}, ...]). */
private fun deckOutlineEntries(json: String): List<DeckOutlineEntry> {
    val array = runCatching { JSONArray(json) }.getOrNull()
        ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isEmpty()) continue
            add(
                DeckOutlineEntry(
                    title = title,
                    goal = obj.optString("goal").trim(),
                ),
            )
        }
    }
}

private fun deckLibraryDateText(timestamp: Long): String =
    if (timestamp <= 0L) {
        "未知"
    } else {
        SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(timestamp))
    }

/** Local UI state for one deck card's MP4 export. */
private sealed interface VideoExportUiState {
    data object Idle : VideoExportUiState
    data object Confirm : VideoExportUiState
    data class Running(val fraction: Float, val stage: String) :
        VideoExportUiState

    data class Done(val result: VideoExportResult) : VideoExportUiState
    data class Failed(val message: String) : VideoExportUiState
}

@Composable
private fun VideoExportDialog(
    state: VideoExportUiState,
    narrationConfigured: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onShare: (VideoExportResult) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出视频（MP4）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    VideoExportUiState.Confirm -> Text(
                        text = if (narrationConfigured) {
                            "将逐页合成模型语音旁白，导出 1280×720 MP4。" +
                                "页数越多耗时越长，导出期间请勿关闭应用。"
                        } else {
                            "未配置模型语音，本次导出为无声 MP4（仅画面）。" +
                                "在设置中启用模型语音后，导出可带旁白。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    is VideoExportUiState.Running -> {
                        Text(
                            text = state.stage,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(
                            progress = { state.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${(state.fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is VideoExportUiState.Done -> {
                        Text(
                            text = "已导出 ${state.result.slideCount} 页，" +
                                "时长约 ${state.result.durationMs / 1000} 秒" +
                                if (state.result.hasAudio) {
                                    "，含旁白音轨。"
                                } else {
                                    "，无声版。"
                                },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        state.result.disclosure?.let { disclosure ->
                            Text(
                                text = disclosure,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    is VideoExportUiState.Failed -> Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )

                    VideoExportUiState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                VideoExportUiState.Confirm -> TextButton(onClick = onConfirm) {
                    Text("开始导出")
                }

                is VideoExportUiState.Running ->
                    TextButton(onClick = onCancel) { Text("取消导出") }

                is VideoExportUiState.Done -> TextButton(
                    onClick = { onShare(state.result) },
                ) { Text("分享视频") }

                is VideoExportUiState.Failed ->
                    TextButton(onClick = onConfirm) { Text("重试") }

                VideoExportUiState.Idle -> Unit
            }
        },
        dismissButton = {
            if (state !is VideoExportUiState.Running) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
    )
}

/**
 * Builds the deck, synthesizes per-slide narration when model TTS is
 * configured (failures degrade that slide to silence and are disclosed
 * by [VideoExport]), then encodes the MP4 into the shareable cache dir.
 */
private suspend fun exportDeckVideo(
    context: android.content.Context,
    deckTitle: String,
    pages: List<DeckPageEntry>,
    ttsModelConfig: TtsModelConfig?,
    onProgress: (Float, String) -> Unit,
): VideoExportResult {
    val deck = DeckData(
        title = deckTitle,
        slides = pages.map { page ->
            SlideData(title = page.title, body = page.body, note = page.note)
        },
    )
    val config = ttsModelConfig?.takeIf { it.isModelConfigured }
    val audioFiles: List<File?>
    var truncatedNarration = 0
    if (config == null) {
        audioFiles = List(deck.slides.size) { null }
    } else {
        val client = TtsClient()
        val cacheDir = File(context.cacheDir, "tts-cache")
        audioFiles = deck.slides.mapIndexed { index, slide ->
            val narration = VideoPlan.narrationFor(slide)
            onProgress(
                0.3f * index / deck.slides.size.coerceAtLeast(1),
                "合成旁白 ${index + 1} / ${deck.slides.size}",
            )
            if (narration.isBlank()) {
                null
            } else {
                if (narration.length > 4096) truncatedNarration++
                try {
                    client.synthesizeToFile(
                        config,
                        narration.take(4096),
                        cacheDir,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
    val result = VideoExport.export(
        deck = deck,
        outputDir = VideoExport.exportDir(context),
        audioFiles = audioFiles,
        silentReason = if (config == null) {
            "未配置模型语音，本视频为无声版（仅画面）"
        } else {
            "模型语音旁白合成失败，本视频为无声版（仅画面）"
        },
    ) { fraction, stage ->
        onProgress(
            if (config == null) fraction else 0.3f + 0.7f * fraction,
            stage,
        )
    }
    return if (truncatedNarration > 0) {
        result.copy(
            disclosure = listOfNotNull(
                result.disclosure,
                "$truncatedNarration 页讲授词过长，旁白仅合成前 4096 字",
            ).joinToString("；"),
        )
    } else {
        result
    }
}
