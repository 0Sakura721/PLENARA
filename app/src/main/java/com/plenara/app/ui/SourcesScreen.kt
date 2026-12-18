package com.plenara.app.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.data.SourceEntity
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_CHAR_LIMIT = 200_000

/**
 * 资料库：用户导入/粘贴的学习资料。勾选的资料会在学习会话中被引用
 * （勾选状态由会话侧管理，这里只负责资料本身的增删与查看）。
 */
@Composable
fun SourcesScreen(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val sources by viewModel.sources.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var showPasteDialog by remember { mutableStateOf(false) }
    var detailTarget by remember { mutableStateOf<SourceEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<SourceEntity?>(null) }
    var importMessage by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        importMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = queryDisplayName(context, uri)
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("无法打开所选文件")
                    val text = stream.use { readTextLimited(it, SOURCE_CHAR_LIMIT) }
                    displayName to text
                }
            }
            importing = false
            result.onSuccess { (displayName, text) ->
                if (text.isBlank()) {
                    importMessage = "文件内容为空，未导入。"
                } else {
                    val title = displayName
                        ?.substringBeforeLast('.')
                        ?.takeIf { it.isNotBlank() }
                        ?: text.lineSequence().firstOrNull { it.isNotBlank() }
                            ?.trim()?.take(40)
                        ?: "未命名资料"
                    viewModel.addSource(title, text, "文件")
                    importMessage = if (text.length >= SOURCE_CHAR_LIMIT) {
                        "已导入「$title」，内容较长，仅保留前 ${SOURCE_CHAR_LIMIT / 10000} 万字。"
                    } else {
                        "已导入「$title」。"
                    }
                }
            }.onFailure {
                importMessage = "导入失败：${it.message ?: "无法读取该文件"}"
            }
        }
    }

    val filtered = remember(sources, query) {
        val keyword = query.trim()
        val sorted = sources.sortedByDescending { it.updatedAt }
        if (keyword.isEmpty()) {
            sorted
        } else {
            sorted.filter {
                it.title.contains(keyword, ignoreCase = true) ||
                    it.content.contains(keyword, ignoreCase = true)
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(top = 16.dp)) {
                Text("资料库", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "把课本、讲义、笔记放进来。勾选的资料会在学习会话中被引用，" +
                        "PLENARA 会结合资料内容讲解、出题和答疑。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { showPasteDialog = true },
                    modifier = Modifier.weight(1f),
                ) { Text("粘贴文本") }
                OutlinedButton(
                    onClick = { fileLauncher.launch(arrayOf("text/*")) },
                    enabled = !importing,
                    modifier = Modifier.weight(1f),
                ) { Text(if (importing) "导入中…" else "导入文件") }
            }
        }
        importMessage?.let { message ->
            item {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (sources.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索资料") },
                    placeholder = { Text("按标题或内容搜索") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (sources.isEmpty()) {
            item { SourcesEmptyState() }
        } else if (filtered.isEmpty()) {
            item {
                Text(
                    "没有找到与「${query.trim()}」相关的资料，换个关键词试试。",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            item {
                Text(
                    "共 ${filtered.size} 份资料",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(filtered, key = { "source-" + it.id }) { source ->
                SourceCard(
                    source = source,
                    onClick = { detailTarget = source },
                    onDelete = { deleteTarget = source },
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showPasteDialog) {
        PasteSourceDialog(
            onDismiss = { showPasteDialog = false },
            onConfirm = { title, content ->
                viewModel.addSource(title, content, "粘贴")
                showPasteDialog = false
                importMessage = "已添加「$title」。"
            },
        )
    }

    detailTarget?.let { source ->
        AlertDialog(
            onDismissRequest = { detailTarget = null },
            title = { Text(source.title) },
            text = {
                Column {
                    Text(
                        "${source.origin} · ${sourceCharCountText(source.content.length)} · " +
                            sourceDateText(source.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer {
                        Text(
                            source.content,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailTarget = null }) { Text("关闭") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        detailTarget = null
                        deleteTarget = source
                    },
                ) { Text("删除") }
            },
        )
    }

    deleteTarget?.let { source ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除资料？") },
            text = { Text("确定要删除「${source.title}」吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSource(source)
                        deleteTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SourceCard(
    source: SourceEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    source.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OriginChip(source.origin)
            }
            Text(
                source.content.replace(Regex("\\s+"), " ").trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${sourceCharCountText(source.content.length)} · " +
                        sourceDateText(source.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun OriginChip(origin: String) {
    val container = when (origin) {
        "文件" -> MaterialTheme.colorScheme.primaryContainer
        "会话" -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (origin) {
        "文件" -> MaterialTheme.colorScheme.onPrimaryContainer
        "会话" -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(origin, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

@Composable
private fun PasteSourceDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, content: String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴文本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题（可选）") },
                    placeholder = { Text("留空则取正文第一行") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("资料内容") },
                    placeholder = { Text("把要学习的文本粘贴到这里") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (content.isNotEmpty()) {
                    Text(
                        sourceCharCountText(content.length) +
                            if (content.length > SOURCE_CHAR_LIMIT) {
                                "，超过上限的部分会被截断"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = content.trim().take(SOURCE_CHAR_LIMIT)
                    val finalTitle = title.trim().ifBlank {
                        trimmed.lineSequence().firstOrNull { it.isNotBlank() }
                            ?.trim()?.take(40) ?: "未命名资料"
                    }
                    onConfirm(finalTitle, trimmed)
                },
                enabled = content.isNotBlank(),
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun SourcesEmptyState() {
    val bookColor = MaterialTheme.colorScheme.primaryContainer
    val lineColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.55f)
    val accentColor = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(modifier = Modifier.height(120.dp).fillMaxWidth(0.55f)) {
            val bookWidth = size.width * 0.72f
            val bookHeight = size.height * 0.82f
            val left = (size.width - bookWidth) / 2f
            val top = (size.height - bookHeight) / 2f
            // 书本
            drawRoundRect(
                color = bookColor,
                topLeft = Offset(left, top),
                size = Size(bookWidth, bookHeight),
                cornerRadius = CornerRadius(14f, 14f),
            )
            // 书脊
            drawLine(
                color = accentColor,
                start = Offset(left + bookWidth * 0.16f, top + 10f),
                end = Offset(left + bookWidth * 0.16f, top + bookHeight - 10f),
                strokeWidth = 5f,
                cap = StrokeCap.Round,
            )
            // 文字行
            val lineLeft = left + bookWidth * 0.30f
            val lineRight = left + bookWidth * 0.86f
            for (i in 0..3) {
                val y = top + bookHeight * (0.28f + i * 0.17f)
                drawLine(
                    color = lineColor,
                    start = Offset(lineLeft, y),
                    end = Offset(if (i == 3) lineLeft + (lineRight - lineLeft) * 0.55f else lineRight, y),
                    strokeWidth = 6f,
                    cap = StrokeCap.Round,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "资料库还是空的",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "粘贴一段文本，或导入一个文本文件，\n学习时就能让 PLENARA 结合你的资料来讲解。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()
}

private fun readTextLimited(stream: InputStream, limit: Int): String {
    val reader = InputStreamReader(stream, Charsets.UTF_8)
    val builder = StringBuilder()
    val buffer = CharArray(8192)
    while (builder.length < limit) {
        val read = reader.read(buffer)
        if (read <= 0) break
        val take = minOf(read, limit - builder.length)
        builder.append(buffer, 0, take)
    }
    return builder.toString()
}

private fun sourceCharCountText(count: Int): String {
    return if (count >= 10_000) {
        String.format(Locale.CHINA, "%.1f 万字", count / 10_000.0)
    } else {
        "$count 字"
    }
}

private fun sourceDateText(timestamp: Long): String {
    if (timestamp <= 0L) return "日期未知"
    return SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
}
