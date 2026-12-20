package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel

/**
 * v0.14 课程 tab: course library + learning path from real decks and
 * concept mastery. Chat survives as 问老师, not as the product center.
 */
@Composable
fun CoursesScreen(
    viewModel: PlenaraViewModel,
    onOpenDeck: (Long) -> Unit,
    onAskTeacher: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onCreateCourse: (String) -> Unit,
    onOpenSources: () -> Unit,
    onOpenDeckLibrary: () -> Unit,
    onOpenPbl: () -> Unit,
    onStartReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val decks by viewModel.decks.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var topic by rememberSaveable { mutableStateOf("") }
    val liveDecks = decks.filter { it.deletedAt == 0L }
        .sortedByDescending { it.updatedAt }
    val latest = StudyCabinLogic.latestDeck(liveDecks)
    val path = StudyCabinLogic.learningPath(concepts)
    val mastery = StudyCabinLogic.averageMasteryPercent(concepts)
    val bottomBarInset = LocalBottomBarInset.current
    val scheme = MaterialTheme.colorScheme

    fun create() {
        val trimmed = topic.trim()
        if (trimmed.isNotEmpty()) {
            onCreateCourse(trimmed)
            topic = ""
        }
    }

    AdaptiveCenter(maxWidth = 980.dp, modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "courses-header") {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "课程",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = onAskTeacher) {
                            Text("问老师")
                        }
                    }
                    Text(
                        "课件、课堂和学习路径都在这里，不用靠聊天触发。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            item(key = "courses-hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(rememberHeroBrush())
                        .padding(20.dp),
                ) {
                    Column {
                        Text(
                            if (latest != null) "继续学习" else "开始第一门课",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.88f),
                        )
                        Text(
                            latest?.title ?: "输入主题，生成一整节互动课",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            if (latest != null) {
                                StudyCabinLogic.deckPageLabel(latest) +
                                    " · 整体掌握度 $mastery%"
                            } else {
                                "先出大纲确认，再逐节生成讲义、测验与课堂。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.90f),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        PProgressBar(
                            progress = StudyCabinLogic.deckProgress(latest),
                            height = 8.dp,
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.32f),
                            modifier = Modifier.padding(top = 16.dp),
                        )
                        Row(
                            modifier = Modifier.padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    if (latest != null) {
                                        onOpenDeck(latest.id)
                                    } else {
                                        onAskTeacher()
                                    }
                                },
                                modifier = Modifier.heightIn(min = 50.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF087DB1),
                                ),
                            ) {
                                Text(
                                    if (latest != null) {
                                        "进入课堂"
                                    } else {
                                        "先问老师"
                                    },
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenDeckLibrary,
                                modifier = Modifier.heightIn(min = 50.dp),
                                border = BorderStroke(
                                    1.dp,
                                    Color.White.copy(alpha = 0.55f),
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White,
                                ),
                            ) { Text("讲义库", color = Color.White) }
                        }
                    }
                }
            }

            item(key = "courses-create") {
                PCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = scheme.surfaceContainerLowest,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "想学什么？直接开一门课",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (settings.isConfigured) {
                                "例如：三天搞懂二次函数。会先生成可编辑大纲。"
                            } else {
                                "先在「我的」填入 API 密钥，才能生成课程。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Row(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = topic,
                                onValueChange = { topic = it },
                                placeholder = { Text("输入课程主题") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { create() },
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { create() },
                                enabled = topic.isNotBlank(),
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) { Text("开课") }
                        }
                    }
                }
            }

            item(key = "courses-path-title") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "学习路径",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onStartReview) { Text("去复习") }
                }
            }
            if (path.isEmpty()) {
                item(key = "courses-path-empty") {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "还没有概念掌握数据。完成一节课或一次诊断后，" +
                                "这里会按真实掌握度排成路径。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(path, key = { "path-" + it.title }) { node ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(28.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (node.state) {
                                            StudyCabinLogic.PathState.MASTERED ->
                                                Color(0xFF35B989)
                                            StudyCabinLogic.PathState.CURRENT ->
                                                scheme.primary
                                            StudyCabinLogic.PathState.LOCKED ->
                                                scheme.outlineVariant
                                        },
                                    )
                                    .border(
                                        3.dp,
                                        scheme.primaryContainer,
                                        CircleShape,
                                    ),
                            )
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(42.dp)
                                    .background(scheme.outlineVariant),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PCard(
                            modifier = Modifier.weight(1f),
                            containerColor = scheme.surfaceContainerLowest,
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        node.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        node.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                Text(
                                    when (node.state) {
                                        StudyCabinLogic.PathState.MASTERED -> "已掌握"
                                        StudyCabinLogic.PathState.CURRENT -> "进行中"
                                        StudyCabinLogic.PathState.LOCKED -> "待解锁"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when (node.state) {
                                        StudyCabinLogic.PathState.MASTERED ->
                                            Color(0xFF16834A)
                                        StudyCabinLogic.PathState.CURRENT ->
                                            scheme.primary
                                        StudyCabinLogic.PathState.LOCKED ->
                                            scheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "courses-library-title") {
                Text(
                    "我的课程",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (liveDecks.isEmpty()) {
                item(key = "courses-library-empty") {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "暂无课程。用上方输入框开第一门课，" +
                                "生成的讲义会自动保存在这里。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(liveDecks.take(12), key = { "deck-" + it.id }) { deck ->
                    PCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = scheme.surfaceContainerLowest,
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                deck.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                StudyCabinLogic.deckPageLabel(deck),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            PProgressBar(
                                progress = StudyCabinLogic.deckProgress(deck),
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            Row(
                                modifier = Modifier.padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { onOpenDeck(deck.id) },
                                    modifier = Modifier.weight(1f),
                                ) { Text("进入课堂") }
                                OutlinedButton(
                                    onClick = onAskTeacher,
                                    modifier = Modifier.weight(1f),
                                ) { Text("问老师") }
                            }
                        }
                    }
                }
            }

            item(key = "courses-more") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "更多学习方式",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                    PNavRow(
                        icon = PIconKind.Sources,
                        iconColor = scheme.primary,
                        title = "资料库",
                        subtitle = "导入资料，生成课程时引用原文",
                        onClick = onOpenSources,
                    )
                    PNavRow(
                        icon = PIconKind.Flag,
                        iconColor = Color(0xFF6547D7),
                        title = "项目式学习",
                        subtitle = "把主题做成作品",
                        onClick = onOpenPbl,
                    )
                    PNavRow(
                        icon = PIconKind.Message,
                        iconColor = Color(0xFF16834A),
                        title = "问老师",
                        subtitle = "自由追问、讲题与圆桌讨论",
                        onClick = onAskTeacher,
                    )
                }
            }

            if (sessions.isNotEmpty()) {
                item(key = "courses-sessions-title") {
                    Text(
                        "最近对话",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(
                    sessions.sortedByDescending { it.updatedAt }.take(5),
                    key = { "session-" + it.id },
                ) { session ->
                    PCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSession(session.id) },
                        containerColor = scheme.surfaceContainerLowest,
                    ) {
                        Text(
                            session.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }

            item(key = "courses-bottom-space") {
                Spacer(Modifier.height(bottomBarInset + 24.dp))
            }
        }
    }
}
