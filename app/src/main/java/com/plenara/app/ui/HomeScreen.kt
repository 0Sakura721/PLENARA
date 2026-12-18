package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.SystemPrompt
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: PlenaraViewModel,
    onOpenSession: (Long?) -> Unit,
    onStartReview: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sessions by viewModel.sessions.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val timestamps by viewModel.messageTimestamps.collectAsState()
    val settings by viewModel.settings.collectAsState()

    val now = remember(sessions, concepts, flashcards) { System.currentTimeMillis() }
    val dueCards = flashcards.count { it.nextReviewAt <= now }
    val dueConcepts = concepts.count { it.nextReviewAt in 1..now }
    val dueTotal = dueCards + dueConcepts
    val streak = remember(timestamps) { homeStreakDays(timestamps) }
    val averageMastery = if (concepts.isEmpty()) {
        0
    } else {
        (concepts.sumOf { it.mastery } / concepts.size * 100).toInt()
    }
    val buckets = remember(concepts) {
        val counts = IntArray(5)
        concepts.forEach { concept ->
            val index = (concept.mastery * 5).toInt().coerceIn(0, 4)
            counts[index]++
        }
        counts.toList()
    }
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "早上好"
            in 12..17 -> "下午好"
            else -> "晚上好"
        }
    }
    val dateLine = remember {
        SimpleDateFormat("yyyy年M月d日 EEEE", Locale.CHINA).format(Date())
    }
    val recent = sessions.sortedByDescending { it.updatedAt }.take(5)
    val lastSession = sessions.maxByOrNull { it.updatedAt }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(top = 16.dp)) {
                Text(greeting, style = MaterialTheme.typography.headlineMedium)
                Text(
                    dateLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (!settings.isConfigured) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("还没有配置模型", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "PLENARA 使用你自己的模型接口。先到「我的」里填好服务商、模型和密钥，就可以开始学习了。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Button(
                            onClick = onOpenSettings,
                            modifier = Modifier.padding(top = 12.dp),
                        ) { Text("去配置") }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatCard(
                    value = "$dueTotal",
                    label = "今日到期复习",
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = "$streak 天",
                    label = "连续学习",
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = "${concepts.size}",
                    label = "概念 · 平均掌握 $averageMastery%",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lastSession != null) {
                    Button(
                        onClick = { onOpenSession(lastSession.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "继续上次学习：${lastSession.title}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { onOpenSession(null) },
                        modifier = Modifier.weight(1f),
                    ) { Text("新建学习") }
                    OutlinedButton(
                        onClick = onStartReview,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (dueTotal > 0) "开始复习（$dueTotal 到期）" else "开始复习")
                    }
                }
            }
        }

        if (recent.isNotEmpty()) {
            item {
                Text(
                    "最近会话",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(recent, key = { it.id }) { session ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSession(session.id) },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                session.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (session.pinned) {
                                Text(
                                    "置顶",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        val modeName = SystemPrompt.MODES
                            .firstOrNull { it.id == session.mode }?.name ?: session.mode
                        val dateText = remember(session.updatedAt) {
                            SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                                .format(Date(session.updatedAt))
                        }
                        Text(
                            "$dateText · $modeName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("掌握度概览", style = MaterialTheme.typography.titleMedium)
                    if (concepts.isEmpty()) {
                        Text(
                            "还没有追踪中的概念。开始一次学习后，PLENARA 会根据你的表现记录掌握度。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    } else {
                        Text(
                            "共 ${concepts.size} 个概念，平均掌握 $averageMastery%",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        MasteryBars(buckets)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            listOf("0–20%", "20–40%", "40–60%", "60–80%", "80–100%").forEach {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun MasteryBars(buckets: List<Int>) {
    val barColor = MaterialTheme.colorScheme.primary
    val maxCount = (buckets.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
        val slot = size.width / buckets.size
        val barWidth = slot * 0.55f
        buckets.forEachIndexed { index, count ->
            val barHeight = size.height * count / maxCount
            drawRect(
                color = barColor,
                topLeft = Offset(
                    x = slot * index + (slot - barWidth) / 2f,
                    y = size.height - barHeight,
                ),
                size = Size(barWidth, barHeight),
            )
        }
    }
}

private fun homeDayStart(timestamp: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = timestamp
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun homeStreakDays(timestamps: List<Long>): Int {
    if (timestamps.isEmpty()) return 0
    val days = timestamps.map { homeDayStart(it) }.toSet()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = homeDayStart(System.currentTimeMillis())
    if (cursor.timeInMillis !in days) {
        cursor.add(Calendar.DAY_OF_YEAR, -1)
        if (cursor.timeInMillis !in days) return 0
    }
    var streak = 0
    while (cursor.timeInMillis in days) {
        streak++
        cursor.add(Calendar.DAY_OF_YEAR, -1)
    }
    return streak
}
