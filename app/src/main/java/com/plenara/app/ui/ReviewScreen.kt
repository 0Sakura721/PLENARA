package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.FlashcardEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ReviewScreen(
    viewModel: PlenaraViewModel,
    onOpenSession: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // 0 闪卡复习 / 1 错题本 / 2 知识地图 / 3 资料库
    var section by rememberSaveable { mutableStateOf(0) }
    val concepts by viewModel.concepts.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val timestamps by viewModel.messageTimestamps.collectAsState()

    val now = remember(concepts, flashcards) { System.currentTimeMillis() }
    val dueCards = flashcards
        .filter { it.nextReviewAt <= now }
        .sortedBy { it.nextReviewAt }
    val dueConcepts = concepts.filter { it.nextReviewAt in 1..now }
    val averageMastery = if (concepts.isEmpty()) {
        0
    } else {
        (concepts.sumOf { it.mastery } / concepts.size * 100).toInt()
    }
    val streak = remember(timestamps) { reviewStreakDays(timestamps) }

    var reviewedThisRound by remember { mutableStateOf(0) }
    var flippedCardId by remember { mutableStateOf<Long?>(null) }
    var showAllCards by remember { mutableStateOf(false) }
    var showAddCard by remember { mutableStateOf(false) }
    var showAddConcept by remember { mutableStateOf(false) }
    var editConceptTarget by remember { mutableStateOf<ConceptEntity?>(null) }
    var deleteCardTarget by remember { mutableStateOf<FlashcardEntity?>(null) }
    var deleteConceptTarget by remember { mutableStateOf<ConceptEntity?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp),
        ) {
            Text("复习", style = MaterialTheme.typography.headlineSmall)
            Text(
                "今日到期：闪卡 ${dueCards.size} 张 · 概念 ${dueConcepts.size} 个。" +
                    "按真实记忆作答，间隔会随你的表现调整。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("闪卡复习", "错题本", "知识地图", "资料库")
                    .forEachIndexed { index, label ->
                        if (section == index) {
                            Button(
                                onClick = { section = index },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { section = index },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            when (section) {
                1 -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { WrongBookSection(viewModel = viewModel) }
                    item { Spacer(Modifier.height(16.dp)) }
                }
                2 -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        KnowledgeMapSection(
                            viewModel = viewModel,
                            onStartConcept = { name ->
                                viewModel.startConceptSession(name)
                                onOpenSession()
                            },
                        )
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
                3 -> SourcesScreen(
                    viewModel = viewModel,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {

        // 闪卡复习
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "闪卡复习",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAddCard = true }) { Text("手动添加") }
            }
        }
        item {
            val current = dueCards.firstOrNull()
            if (current == null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (reviewedThisRound > 0) {
                            Text(
                                "本轮复习完成，共复习 $reviewedThisRound 张。",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            TextButton(onClick = { reviewedThisRound = 0 }) {
                                Text("重置计数")
                            }
                        } else if (flashcards.isEmpty()) {
                            Text(
                                "还没有闪卡。学习过程中 PLENARA 会自动生成，也可以手动添加。",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            Text(
                                "到期闪卡已全部复习完，共 ${flashcards.size} 张闪卡在计划中。",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            } else {
                val total = reviewedThisRound + dueCards.size
                val flipped = flippedCardId == current.id
                Column {
                    Text(
                        "第 ${reviewedThisRound + 1} / $total 张",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = {
                            if (total == 0) 0f else reviewedThisRound.toFloat() / total
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .clickable {
                                flippedCardId = if (flipped) null else current.id
                            },
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            current.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                                Text(
                                    concept,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            Text(
                                if (flipped) current.back else current.front,
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                if (flipped) "点按卡片回到正面" else "先在心里作答，再点按卡片看答案",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                    if (flipped) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("忘了", "模糊", "记得", "熟练").forEachIndexed { grade, label ->
                                OutlinedButton(
                                    onClick = {
                                        viewModel.gradeCard(current, grade)
                                        reviewedThisRound++
                                        flippedCardId = null
                                    },
                                    modifier = Modifier.weight(1f),
                                ) { Text(label) }
                            }
                        }
                    }
                }
            }
        }

        // 全部闪卡（可折叠）
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "全部闪卡（${flashcards.size}）",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAllCards = !showAllCards }) {
                    Text(if (showAllCards) "收起" else "展开")
                }
            }
        }
        if (showAllCards) {
            if (flashcards.isEmpty()) {
                item {
                    Text(
                        "暂无闪卡。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(
                    flashcards.sortedBy { it.nextReviewAt },
                    key = { "card-" + it.id },
                ) { card ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                card.front,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                card.back,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val conceptText = card.concept
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { "$it · " } ?: ""
                                Text(
                                    conceptText + if (card.nextReviewAt <= now) {
                                        "已到期"
                                    } else {
                                        "下次复习 ${reviewDateText(card.nextReviewAt)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { deleteCardTarget = card }) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 概念掌握
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "概念掌握",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAddConcept = true }) { Text("手动添加") }
            }
        }
        if (concepts.isEmpty()) {
            item {
                Text(
                    "还没有追踪中的概念。开始一次学习后，概念会根据你的表现出现在这里。",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        if (dueConcepts.isNotEmpty()) {
            item { Text("到期概念", style = MaterialTheme.typography.titleSmall) }
            items(dueConcepts, key = { "due-" + it.name }) { concept ->
                ConceptRow(
                    concept = concept,
                    now = now,
                    showReviewActions = true,
                    onRemembered = { viewModel.reviewConcept(concept, remembered = true) },
                    onForgot = { viewModel.reviewConcept(concept, remembered = false) },
                    onEdit = { editConceptTarget = concept },
                    onDelete = { deleteConceptTarget = concept },
                )
            }
        }
        if (concepts.isNotEmpty()) {
            item { Text("全部概念", style = MaterialTheme.typography.titleSmall) }
            items(
                concepts.sortedBy { it.mastery },
                key = { "all-" + it.name },
            ) { concept ->
                ConceptRow(
                    concept = concept,
                    now = now,
                    showReviewActions = false,
                    onRemembered = {},
                    onForgot = {},
                    onEdit = { editConceptTarget = concept },
                    onDelete = { deleteConceptTarget = concept },
                )
            }
        }

        // 学习统计
        item {
            Text(
                "学习统计",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "会话 ${sessions.size} · 消息 ${timestamps.size} · " +
                            "概念 ${concepts.size} · 闪卡 ${flashcards.size}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "平均掌握度 $averageMastery% · 连续学习 $streak 天",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    if (concepts.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        Text("掌握度分布", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        val buckets = remember(concepts) {
                            val counts = IntArray(5)
                            concepts.forEach { concept ->
                                val index = (concept.mastery * 5).toInt().coerceIn(0, 4)
                                counts[index]++
                            }
                            counts.toList()
                        }
                        ReviewBars(buckets)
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
                    Spacer(Modifier.height(16.dp))
                    Text("最近 7 天活跃度", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    val last7 = remember(timestamps) { reviewLast7Days(timestamps) }
                    ReviewBars(last7.map { it.second })
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        last7.forEach { (label, _) ->
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }

    if (showAddCard) {
        AddCardDialog(
            onDismiss = { showAddCard = false },
            onConfirm = { front, back, concept ->
                viewModel.addCard(front, back, concept)
                showAddCard = false
            },
        )
    }

    if (showAddConcept) {
        ConceptEditDialog(
            title = "添加概念",
            initialName = "",
            nameEditable = true,
            initialMastery = 0.3f,
            initialMisconception = "",
            onDismiss = { showAddConcept = false },
            onConfirm = { name, mastery, misconception ->
                viewModel.saveConcept(name, mastery.toDouble(), misconception)
                showAddConcept = false
            },
        )
    }

    editConceptTarget?.let { concept ->
        ConceptEditDialog(
            title = "编辑概念",
            initialName = concept.name,
            nameEditable = false,
            initialMastery = concept.mastery.toFloat().coerceIn(0f, 1f),
            initialMisconception = concept.misconception ?: "",
            onDismiss = { editConceptTarget = null },
            onConfirm = { name, mastery, misconception ->
                viewModel.saveConcept(name, mastery.toDouble(), misconception)
                editConceptTarget = null
            },
        )
    }

    deleteCardTarget?.let { card ->
        AlertDialog(
            onDismissRequest = { deleteCardTarget = null },
            title = { Text("删除闪卡？") },
            text = { Text("确定要删除这张闪卡吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCard(card)
                        deleteCardTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCardTarget = null }) { Text("取消") }
            },
        )
    }

    deleteConceptTarget?.let { concept ->
        AlertDialog(
            onDismissRequest = { deleteConceptTarget = null },
            title = { Text("删除概念？") },
            text = { Text("确定要停止追踪「${concept.name}」吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteConcept(concept)
                        deleteConceptTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConceptTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ConceptRow(
    concept: ConceptEntity,
    now: Long,
    showReviewActions: Boolean,
    onRemembered: () -> Unit,
    onForgot: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    concept.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${(concept.mastery * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { concept.mastery.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            concept.misconception?.takeIf { it.isNotBlank() }?.let { misconception ->
                Text(
                    "易错点：$misconception",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Text(
                when {
                    concept.nextReviewAt <= 0L -> "下次复习：未安排"
                    concept.nextReviewAt <= now -> "下次复习：已到期"
                    else -> "下次复习：${reviewDateText(concept.nextReviewAt)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showReviewActions) {
                    OutlinedButton(onClick = onForgot) { Text("忘了") }
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    OutlinedButton(onClick = onRemembered) { Text("记得") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onEdit) { Text("编辑") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun AddCardDialog(
    onDismiss: () -> Unit,
    onConfirm: (front: String, back: String, concept: String?) -> Unit,
) {
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    var concept by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加闪卡") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = front,
                    onValueChange = { front = it },
                    label = { Text("正面（问题）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = back,
                    onValueChange = { back = it },
                    label = { Text("背面（答案）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = concept,
                    onValueChange = { concept = it },
                    label = { Text("所属概念（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        front.trim(),
                        back.trim(),
                        concept.trim().ifBlank { null },
                    )
                },
                enabled = front.isNotBlank() && back.isNotBlank(),
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ConceptEditDialog(
    title: String,
    initialName: String,
    nameEditable: Boolean,
    initialMastery: Float,
    initialMisconception: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, mastery: Float, misconception: String?) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var mastery by remember { mutableStateOf(initialMastery) }
    var misconception by remember { mutableStateOf(initialMisconception) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("概念名称") },
                    singleLine = true,
                    enabled = nameEditable,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "掌握度 ${(mastery * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = mastery,
                    onValueChange = { mastery = it },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = misconception,
                    onValueChange = { misconception = it },
                    label = { Text("易错点（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        name.trim(),
                        mastery,
                        misconception.trim().ifBlank { null },
                    )
                },
                enabled = name.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ReviewBars(values: List<Int>) {
    val barColor = MaterialTheme.colorScheme.primary
    val maxValue = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
        if (values.isEmpty()) return@Canvas
        val slot = size.width / values.size
        val barWidth = slot * 0.55f
        values.forEachIndexed { index, value ->
            val barHeight = size.height * value / maxValue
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

private fun reviewDateText(timestamp: Long): String {
    return SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
}

private fun reviewDayStart(timestamp: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = timestamp
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun reviewStreakDays(timestamps: List<Long>): Int {
    if (timestamps.isEmpty()) return 0
    val days = timestamps.map { reviewDayStart(it) }.toSet()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = reviewDayStart(System.currentTimeMillis())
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

private fun reviewLast7Days(timestamps: List<Long>): List<Pair<String, Int>> {
    val countsByDay = timestamps.groupingBy { reviewDayStart(it) }.eachCount()
    val labelFormat = SimpleDateFormat("E", Locale.CHINA)
    val result = mutableListOf<Pair<String, Int>>()
    val cursor = Calendar.getInstance()
    cursor.timeInMillis = reviewDayStart(System.currentTimeMillis())
    cursor.add(Calendar.DAY_OF_YEAR, -6)
    repeat(7) {
        val dayStart = cursor.timeInMillis
        result += labelFormat.format(Date(dayStart)) to (countsByDay[dayStart] ?: 0)
        cursor.add(Calendar.DAY_OF_YEAR, 1)
    }
    return result
}
