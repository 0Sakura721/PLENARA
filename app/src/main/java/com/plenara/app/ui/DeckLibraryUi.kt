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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.data.DeckEntity
import com.plenara.app.data.DeckStatus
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
 * [busyPage] 为正在重生成的 (deckId, pageIndex)，该页按钮禁用并
 * 显示「生成中…」，避免重复触发。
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
) {
    // 页面优先；尚无页面时展示大纲条目（大纲先行阶段也能重排/逐页生成）。
    val pageTitles = remember(deck.pagesJson) { deckEntryTitles(deck.pagesJson) }
    val outlineTitles = remember(deck.outlineJson) {
        deckEntryTitles(deck.outlineJson)
    }
    val outlineOnly = pageTitles.isEmpty()
    val entryTitles = if (outlineOnly) outlineTitles else pageTitles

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
                        regenerateLabel = if (outlineOnly) {
                            "生成本页"
                        } else {
                            "重生成"
                        },
                        onRegenerate = { onRegeneratePage(index) },
                        onMoveUp = { onReorderPages(index, index - 1) },
                        onMoveDown = { onReorderPages(index, index + 1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckLibraryPageRow(
    index: Int,
    title: String,
    isFirst: Boolean,
    isLast: Boolean,
    busy: Boolean,
    regenerateLabel: String,
    onRegenerate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = title.takeIf { it.isNotBlank() } ?: "第 ${index + 1} 页",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onMoveUp, enabled = !isFirst && !busy) {
            Text("上移")
        }
        TextButton(onClick = onMoveDown, enabled = !isLast && !busy) {
            Text("下移")
        }
        TextButton(onClick = onRegenerate, enabled = !busy) {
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

/**
 * Titles of a pagesJson / outlineJson array ([{"title":...}, ...]).
 * Tolerant like BlockParser: malformed JSON yields an empty list,
 * never an exception, so one corrupt deck cannot break the library.
 */
private fun deckEntryTitles(json: String): List<String> {
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            add(obj.optString("title").trim())
        }
    }
}

private fun deckLibraryDateText(timestamp: Long): String =
    if (timestamp <= 0L) {
        "未知"
    } else {
        SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(timestamp))
    }
