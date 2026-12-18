package com.plenara.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.plenara.app.agent.FileIngest
import com.plenara.app.data.SourceEntity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_CHAR_LIMIT = 200_000
private const val SOURCE_IMPORT_MAX_BYTES = 32 * 1024 * 1024

/** Picker types: PDF / Office / EPUB / CSV / JSON / Markdown / text / images.
 *  octet-stream is included because many file managers label .md/.epub
 *  that way; the extension check after picking rejects anything else. */
private val SOURCE_IMPORT_MIME_TYPES = arrayOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/epub+zip",
    "text/csv",
    "application/json",
    "text/markdown",
    "text/x-markdown",
    "text/*",
    "image/*",
    "application/octet-stream",
)

/**
 * 资料库：用户导入/粘贴的学习资料。勾选的资料会在学习会话中被引用
 * （勾选状态由会话侧管理，这里只负责资料本身的增删与查看）。
 * Medium/Expanded 宽度为双栏（左列表 + 右详情），Compact 为单列列表 + 弹窗详情。
 *
 * 文档类文件（Word/PowerPoint/Excel/EPUB/CSV/JSON/Markdown/文本）在此
 * 经 [FileIngest] 提取文本后调 [PlenaraViewModel.addSource]；PDF 与图片
 * 需要渲染/OCR，交给 [onImportPdf] / [onImportImage] 回调（由调用方接
 * ViewModel 的 importPdfSource(uri) / importImageSource(uri)，进度与
 * 结果经 ViewModel 的 notice/error 提示）。回调为空时给出暂未开启提示。
 */
@Composable
fun SourcesScreen(
    viewModel: PlenaraViewModel,
    modifier: Modifier = Modifier,
    onImportPdf: ((Uri) -> Unit)? = null,
    onImportImage: ((Uri) -> Unit)? = null,
) {
    val sources by viewModel.sources.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val adaptive = LocalAdaptive.current

    var query by remember { mutableStateOf("") }
    var showPasteDialog by remember { mutableStateOf(false) }
    var detailTarget by remember { mutableStateOf<SourceEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<SourceEntity?>(null) }
    var importMessage by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<Long?>(null) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        importMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    importPickedFile(context, uri, onImportPdf, onImportImage)
                }
            }
            importing = false
            result.onSuccess { outcome ->
                outcome.delegate?.invoke()
                if (outcome.title != null && outcome.text != null) {
                    viewModel.addSource(outcome.title, outcome.text, "文件")
                }
                importMessage = outcome.message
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
    val selected = filtered.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()

    if (adaptive.widthDp >= 760f) {
        // 双栏（宽度足够时；否则单列，避免详情区过窄）：左列表（搜索 + 聊天列表式行），右详情
        Row(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.width(if (adaptive.isExpanded) 320.dp else 288.dp).fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SourcesHeader(compact = adaptive.shortHeight)
                    SourcesActions(
                        importing = importing,
                        onPaste = { showPasteDialog = true },
                        onImport = { fileLauncher.launch(SOURCE_IMPORT_MIME_TYPES) },
                    )
                    importMessage?.let { message ->
                        Text(
                            message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (sources.isNotEmpty()) {
                        PillSearchField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = "搜索资料",
                        )
                    }
                }
                if (sources.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    ) { SourcesEmptyState() }
                } else if (filtered.isEmpty()) {
                    Text(
                        "没有找到与「${query.trim()}」相关的资料，换个关键词试试。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                    ) {
                        item {
                            Text(
                                "共 ${filtered.size} 份资料",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    bottom = 4.dp,
                                ),
                            )
                        }
                        items(filtered, key = { "source-" + it.id }) { source ->
                            TelegramListRow(
                                title = source.title,
                                subtitle = sourceSnippet(source.content),
                                time = sourceShortDateText(source.createdAt),
                                badge = source.origin,
                                selected = selected?.id == source.id,
                                onClick = { selectedId = source.id },
                            )
                            HairlineDivider()
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .width(0.6.dp)
                    .fillMaxHeight()
                    .background(
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
            )
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (selected != null) {
                    SourceDetailPane(
                        source = selected,
                        onDelete = { deleteTarget = selected },
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ChatAvatar(name = "资料", size = 56.dp)
                        Text(
                            "从左侧选择一份资料查看全文",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(
                bottom = 16.dp + LocalBottomBarInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SourcesHeader(compact = adaptive.shortHeight) }
            item {
                SourcesActions(
                    importing = importing,
                    onPaste = { showPasteDialog = true },
                    onImport = { fileLauncher.launch(SOURCE_IMPORT_MIME_TYPES) },
                )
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
                    PillSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索资料（标题或内容）",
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
            text = {
                Text(
                    "确定要删除「${source.title}」吗？" +
                        trashRetentionText(prefs.trashRetentionDays),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSource(source)
                        if (selectedId == source.id) selectedId = null
                        deleteTarget = null
                    },
                ) { Text("移入回收站") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SourcesHeader(compact: Boolean) {
    Column(modifier = Modifier.padding(top = if (compact) 8.dp else 16.dp)) {
        Text(
            "资料库",
            style = if (compact) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.headlineSmall
            },
            fontWeight = FontWeight.SemiBold,
        )
        if (!compact) {
            Text(
                "把课本、讲义、笔记放进来，支持 PDF、Word、PowerPoint、Excel、" +
                    "EPUB、CSV、JSON、Markdown、文本和图片。勾选的资料会在学习会话中" +
                    "被引用，PLENARA 会结合资料内容讲解、出题和答疑。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun SourcesActions(
    importing: Boolean,
    onPaste: () -> Unit,
    onImport: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onPaste,
                modifier = Modifier.weight(1f),
            ) { Text("粘贴文本") }
            OutlinedButton(
                onClick = onImport,
                enabled = !importing,
                modifier = Modifier.weight(1f),
            ) { Text(if (importing) "导入中…" else "导入文件") }
        }
        if (importing) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                "正在读取并提取文本…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Wide-screen detail pane: full text with actions. */
@Composable
private fun SourceDetailPane(source: SourceEntity, onDelete: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChatAvatar(name = source.title, size = 48.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    source.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${source.origin} · ${sourceCharCountText(source.content.length)} · " +
                        sourceDateText(source.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            OriginChip(source.origin)
            TextButton(onClick = onDelete) { Text("删除") }
        }
        Spacer(Modifier.height(14.dp))
        HairlineDivider(indent = 0.dp)
        key(source.id) {
            SelectionContainer {
                Text(
                    source.content,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 14.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}

@Composable
private fun SourceCard(
    source: SourceEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChatAvatar(name = source.title, size = 42.dp)
                Text(
                    source.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OriginChip(source.origin)
            }
            Text(
                sourceSnippet(source.content),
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
    val adaptive = LocalAdaptive.current
    val bookColor = MaterialTheme.colorScheme.primaryContainer
    val lineColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.55f)
    val accentColor = MaterialTheme.colorScheme.sourcesColor
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            modifier = Modifier
                .height(if (adaptive.shortHeight) 84.dp else 120.dp)
                .fillMaxWidth(0.55f),
        ) {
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
            "粘贴一段文本，或导入 PDF、Word、Excel、EPUB、图片等文件，\n" +
                "学习时就能让 PLENARA 结合你的资料来讲解。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

private fun sourceSnippet(content: String): String {
    return content.replace(Regex("\\s+"), " ").trim().take(120)
}

private fun querySourceDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()
}

/** Outcome of picking one file: a message to show, plus either extracted
 *  text to save via addSource or a [delegate] (PDF/image) to invoke. */
private class ImportOutcome(
    val message: String,
    val title: String? = null,
    val text: String? = null,
    val delegate: (() -> Unit)? = null,
)

private const val UNSUPPORTED_IMPORT_MESSAGE =
    "暂不支持这种文件。支持 PDF、Word、PowerPoint、Excel、EPUB、CSV、JSON、Markdown、文本和图片。"

/** Reads and classifies a picked file. Blocking; call on the IO dispatcher. */
private fun importPickedFile(
    context: Context,
    uri: Uri,
    onImportPdf: ((Uri) -> Unit)?,
    onImportImage: ((Uri) -> Unit)?,
): ImportOutcome {
    val displayName = querySourceDisplayName(context, uri)?.takeIf { it.isNotBlank() }
        ?: "未命名文件"
    val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
    if (!FileIngest.isSupported(displayName)) {
        if (FileIngest.isPdf(displayName) || mimeType == "application/pdf") {
            return if (onImportPdf != null) {
                ImportOutcome(
                    message = "正在导入 PDF，完成后会出现在资料库中。",
                    delegate = { onImportPdf(uri) },
                )
            } else {
                ImportOutcome("PDF 导入暂未开启，请先把内容粘贴进来。")
            }
        }
        if (isImageFile(displayName, mimeType)) {
            return if (onImportImage != null) {
                ImportOutcome(
                    message = "正在识别图片，完成后会出现在资料库中。",
                    delegate = { onImportImage(uri) },
                )
            } else {
                ImportOutcome("图片导入暂未开启，请先把内容粘贴进来。")
            }
        }
        if (!mimeType.startsWith("text/") && mimeType != "application/json") {
            return ImportOutcome(UNSUPPORTED_IMPORT_MESSAGE)
        }
    }
    val stream = context.contentResolver.openInputStream(uri)
        ?: error("无法打开所选文件")
    val bytes = stream.use { readBytesLimited(it, SOURCE_IMPORT_MAX_BYTES) }
        ?: return ImportOutcome("文件过大（超过 32 MB），未导入。")
    // Unknown extension but a text type: extract as plain text.
    val ingestName = if (FileIngest.isSupported(displayName)) {
        displayName
    } else {
        "$displayName.txt"
    }
    val result = FileIngest.extractText(ingestName, bytes)
    result.error?.let { return ImportOutcome(it) }
    val title = result.title.takeIf { it.isNotBlank() && it != "未命名资料" }
        ?: result.text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.trim()?.take(40)
        ?: "未命名资料"
    val truncated = result.text.length > SOURCE_CHAR_LIMIT
    return ImportOutcome(
        message = if (truncated) {
            "已导入「$title」，内容较长，仅保留前 ${SOURCE_CHAR_LIMIT / 10000} 万字。"
        } else {
            "已导入「$title」。"
        },
        title = title,
        text = result.text.take(SOURCE_CHAR_LIMIT),
    )
}

private fun isImageFile(fileName: String, mimeType: String): Boolean {
    if (mimeType.startsWith("image/")) return true
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
}

/** Reads at most [limit] bytes; null when the stream is larger. */
private fun readBytesLimited(stream: InputStream, limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val read = stream.read(buffer)
        if (read <= 0) break
        if (out.size() + read > limit) return null
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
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

private fun sourceShortDateText(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return SimpleDateFormat("M月d日", Locale.CHINA).format(Date(timestamp))
}
