package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.FeedCardTypes
import com.plenara.app.agent.FeedCards
import com.plenara.app.data.FeedCardEntity

/**
 * v0.18 动态页：学习舱入口打开的全屏覆盖页（返回回学习舱）。
 * 卡片由模型按 brief + 本地学习数据现写；无模型时本地拼卡并
 * 明示「本地生成」。打开时做过期检查自动刷新（可关），也可
 * 手动刷新；生成中/失败都有明确状态，失败可重试。
 *
 * 键盘稳定：brief 输入是本地状态，保存才写 prefs；IME inset
 * 只在列表容器消费一处（imePadding）。
 */
@Composable
fun FeedScreen(
    viewModel: PlenaraViewModel,
    onBack: () -> Unit,
    onStartCard: (FeedCardEntity) -> Unit,
    onDiscussCard: (FeedCardEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cards by viewModel.feedCards.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val s = Strings.of(prefs.language)
    val generating by viewModel.feedGenerating.collectAsState()
    val error by viewModel.feedError.collectAsState()
    val bottomBarInset = LocalBottomBarInset.current

    LaunchedEffect(Unit) {
        viewModel.markFeedSeen()
        viewModel.maybeRefreshFeedOnOpen()
    }
    // Cards generated while reading count as seen on leave, so the
    // 学习舱 badge only flags cards that arrived while away.
    DisposableEffect(Unit) {
        onDispose { viewModel.markFeedSeen() }
    }

    Column(modifier = modifier.fillMaxSize()) {
        PTopBar(
            title = s.feedTitle,
            subtitle = s.feedSubtitle,
            onBack = onBack,
            actions = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        )
                        .border(
                            PDim.hairline,
                            MaterialTheme.colorScheme.outlineVariant,
                            CircleShape,
                        )
                        .clickable(enabled = !generating) {
                            viewModel.refreshFeed()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (generating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        PIcon(kind = PIconKind.Refresh, size = 19.dp)
                    }
                }
            },
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = PDim.pageH),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "feed-brief") {
                FeedBriefCard(
                    s = s,
                    brief = prefs.feedBrief,
                    autoGenerate = prefs.feedAutoGenerate,
                    onSaveBrief = { viewModel.saveFeedBrief(it) },
                    onAutoGenerateChange = {
                        viewModel.setFeedAutoGenerate(it)
                    },
                )
            }
            if (generating) {
                item(key = "feed-generating") {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "正在为你写新卡片…",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "结合你的目标、错题与到期复习生成，" +
                                        "切到后台也不会中断。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { viewModel.cancelFeedGeneration() },
                            ) { Text(s.cancel) }
                        }
                    }
                }
            }
            if (error != null) {
                item(key = "feed-error") {
                    PCard(
                        modifier = Modifier.fillMaxWidth(),
                        accent = MaterialTheme.colorScheme.error,
                    ) {
                        Text(
                            error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = { viewModel.refreshFeed() },
                                enabled = !generating,
                            ) { Text("重试生成") }
                            TextButton(
                                onClick = { viewModel.dismissFeedError() },
                            ) { Text("知道了") }
                        }
                    }
                }
            }
            if (cards.isEmpty() && !generating) {
                item(key = "feed-empty") {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        PIconChip(
                            kind = PIconKind.Spark,
                            color = MaterialTheme.colorScheme.primary,
                            size = 44.dp,
                        )
                        Text(
                            "还没有动态卡片",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Text(
                            "写一句你想看什么（上面的方针），点刷新生成，" +
                                "模型会结合你的目标、错题和到期复习现写几张。" +
                                "没配置模型时，会先用本地到期复习与错题拼卡。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        PPrimaryButton(
                            text = "刷新生成",
                            onClick = { viewModel.refreshFeed() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                        )
                    }
                }
            }
            items(cards, key = { it.id }) { card ->
                FeedCardView(
                    s = s,
                    card = card,
                    onStart = { onStartCard(card) },
                    onDiscuss = { onDiscussCard(card) },
                    onToggleLove = { viewModel.toggleFeedLove(card) },
                    onDelete = { viewModel.deleteFeedCard(card) },
                )
            }
            item(key = "feed-bottom") {
                Spacer(
                    Modifier
                        .height(bottomBarInset + 16.dp)
                        .navigationBarsPadding(),
                )
            }
        }
    }
}

/**
 * Brief 编辑卡：默认收起展示当前方针，点编辑展开输入框。
 * 输入是本地状态（rememberSaveable 防旋转丢字），保存才落 prefs，
 * 打字不回流覆盖编辑态，键盘不反复弹收。
 */
@Composable
private fun FeedBriefCard(
    brief: String,
    s: AppStrings = Strings.zh,
    autoGenerate: Boolean,
    onSaveBrief: (String) -> Unit,
    onAutoGenerateChange: (Boolean) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    PCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = PIconKind.Note,
                color = MaterialTheme.colorScheme.primary,
                size = 38.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("动态方针", fontWeight = FontWeight.SemiBold)
                Text(
                    "告诉模型你想看什么，生成时照此写卡",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!editing) {
                TextButton(
                    onClick = {
                        draft = brief
                        editing = true
                    },
                ) { Text(s.edit) }
            }
        }
        if (editing) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = { Text(FeedCards.DEFAULT_BRIEF) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PPrimaryButton(
                    text = "保存方针",
                    onClick = {
                        onSaveBrief(draft)
                        editing = false
                    },
                    modifier = Modifier.weight(1f),
                )
                PGhostButton(
                    text = s.cancel,
                    onClick = { editing = false },
                )
            }
            Text(
                "留空保存则恢复默认方针。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            Text(
                brief.ifBlank { FeedCards.DEFAULT_BRIEF },
                style = MaterialTheme.typography.bodyMedium,
                color = if (brief.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(top = 10.dp),
            )
            if (brief.isBlank()) {
                Text(
                    "（默认方针，点编辑改成你的）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        PSwitchRow(
            label = "打开时自动更新",
            description = "距上次生成超过 6 小时，打开动态时自动现写新卡",
            checked = autoGenerate,
            onCheckedChange = onAutoGenerateChange,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** One feed card: type chip, title/body, start/discuss/love/why/delete. */
@Composable
fun FeedCardView(
    card: FeedCardEntity,
    s: AppStrings = Strings.zh,
    onStart: () -> Unit,
    onDiscuss: () -> Unit,
    onToggleLove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showWhy by rememberSaveable(card.id) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val accent = feedTypeColor(card.type)
    PCard(modifier = modifier.fillMaxWidth(), accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = feedTypeIcon(card.type),
                color = accent,
                size = 36.dp,
            )
            Spacer(Modifier.width(10.dp))
            PBadge(FeedCardTypes.label(card.type), accent)
            if (card.source == FeedCards.SOURCE_LOCAL) {
                Spacer(Modifier.width(6.dp))
                PBadge("本地生成", scheme.onSurfaceVariant)
            }
            if (!card.seen) {
                Spacer(Modifier.width(6.dp))
                PBadge("新", scheme.primary)
            }
            Spacer(Modifier.weight(1f))
            Text(
                feedRelativeTime(card.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Text(
            card.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (card.body.isNotBlank()) {
            MarkdownText(
                text = card.body,
                baseStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (showWhy) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(PDim.radiusM))
                    .background(scheme.surfaceContainerHighest)
                    .padding(12.dp),
            ) {
                Text(
                    if (card.why.isNotBlank()) {
                        "为什么推这张：${card.why}"
                    } else {
                        "为什么推这张：按你的动态方针与最近学习内容生成。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PPrimaryButton(
                text = "立即开始",
                onClick = onStart,
                modifier = Modifier.weight(1f),
            )
            PGhostButton(text = "讨论", onClick = onDiscuss)
        }
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedActionButton(
                icon = PIconKind.Heart,
                label = if (card.loved) "已喜欢" else "喜欢",
                active = card.loved,
                onClick = onToggleLove,
            )
            FeedActionButton(
                icon = PIconKind.Eye,
                label = "为什么",
                active = showWhy,
                onClick = { showWhy = !showWhy },
            )
            Spacer(Modifier.weight(1f))
            FeedActionButton(
                icon = PIconKind.Trash,
                label = s.delete,
                active = false,
                danger = true,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun FeedActionButton(
    icon: PIconKind,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        danger -> scheme.error
        active -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (active) {
                    scheme.primary.copy(alpha = 0.14f)
                } else {
                    Color.Transparent
                },
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIcon(kind = icon, color = color, size = 18.dp)
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = color,
        )
    }
}

private fun feedTypeIcon(type: String): PIconKind = when (type) {
    FeedCardTypes.DAILY_QUIZ -> PIconKind.Quiz
    FeedCardTypes.WRONG_VARIANT -> PIconKind.WrongMark
    FeedCardTypes.EXPERIMENT -> PIconKind.Orbit
    FeedCardTypes.COURSE -> PIconKind.Compass
    FeedCardTypes.REVIEW -> PIconKind.Repeat
    FeedCardTypes.TRIVIA -> PIconKind.Spark
    else -> PIconKind.Book
}

@Composable
private fun feedTypeColor(type: String): Color {
    val scheme = MaterialTheme.colorScheme
    val dark = rememberIsDarkScheme()
    return when (type) {
        FeedCardTypes.DAILY_QUIZ -> scheme.primary
        FeedCardTypes.WRONG_VARIANT -> scheme.wrongColor
        FeedCardTypes.EXPERIMENT -> scheme.sourcesColor
        FeedCardTypes.COURSE -> if (dark) Color(0xFFB79CFF) else Color(0xFF6547D7)
        FeedCardTypes.REVIEW -> scheme.reviewColor
        FeedCardTypes.TRIVIA -> if (dark) Color(0xFFF5B84C) else Color(0xFFC66A00)
        else -> scheme.growthColor
    }
}

private fun feedRelativeTime(createdAt: Long): String {
    if (createdAt <= 0L) return ""
    val diff = System.currentTimeMillis() - createdAt
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 7L * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> "${diff / (7L * 86_400_000L)} 周前"
    }
}
