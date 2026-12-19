@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.McpOAuthStatus
import com.plenara.app.agent.McpServerConfig
import com.plenara.app.agent.McpServers
import com.plenara.app.agent.McpToolInfo
import com.plenara.app.agent.status

/**
 * MCP server management UI (v0.11.0), purely parameter/callback driven:
 * the ViewModel owns the server list, test states and probed tools, and
 * performs all IO/crypto off the main thread. This file only renders and
 * reports taps — every click updates local UI state immediately, and no
 * network or decryption happens here.
 *
 * Icons are line icons from the design system (PIcon); no letter blocks.
 */

/**
 * Editor draft with plaintext headers. The coordinator decrypts stored
 * headers on a background thread before handing an existing server's
 * draft in, and encrypts again on save; a new server's draft has a null
 * [id] and empty fields.
 */
data class McpServerDraft(
    val id: String?,
    val name: String = "",
    val url: String = "",
    val headersText: String = "",
    val enabled: Boolean = true,
    val allowIntranet: Boolean = false,
)

/**
 * One-tap server preset (v0.11.3): pre-fills the editor draft; the user
 * still reviews and saves. [authHint] is shown in the editor for a new
 * server: hosted servers are authorized either by the browser OAuth
 * flow (「浏览器授权登录」on the saved card) or by a manually pasted
 * Authorization token — one of the two, not both.
 */
data class McpServerPreset(
    val name: String,
    val url: String,
    val description: String,
    val authHint: String? = null,
    val icon: PIconKind = PIconKind.Plug,
) {
    fun toDraft(): McpServerDraft = McpServerDraft(id = null, name = name, url = url)
}

val McpServerPresets: List<McpServerPreset> = listOf(
    McpServerPreset(
        name = "Notion",
        url = "https://mcp.notion.com/mcp",
        description = "Notion 官方托管 MCP：搜索、读取与编辑你的页面和数据库",
        authHint = "官方托管服务，需授权后才能访问你的工作区。保存后点" +
            "卡片上的「浏览器授权登录」，在浏览器登录 Notion 并授权即可；" +
            "也可以在下方请求头手动填 Authorization: Bearer <令牌> " +
            "作为备选，二选一。",
        icon = PIconKind.Note,
    ),
    McpServerPreset(
        name = "GitHub",
        url = "https://api.githubcopilot.com/mcp/",
        description = "GitHub 官方远程 MCP：仓库、Issue、PR 与代码搜索",
        authHint = "在请求头里填 Authorization: Bearer <GitHub 个人访问令牌>，" +
            "令牌权限决定模型能触达的仓库范围，请只给必要权限。保存后" +
            "也可以试「浏览器授权登录」，但 GitHub 远程 MCP 未必支持" +
            "动态注册，不支持时请用令牌。",
        icon = PIconKind.Code,
    ),
)

/** Per-server "测试连接" state, owned by the coordinator. */
sealed interface McpTestState {
    data object Idle : McpTestState
    data object Running : McpTestState

    /** [summary] e.g. "已连接 · 服务器名 1.2 · 12 个工具". */
    data class Success(val summary: String) : McpTestState
    data class Failure(val message: String) : McpTestState
}

/**
 * Whole MCP settings block, meant to sit inside the settings page's
 * LazyColumn as one item (server count is small; each server's tool
 * preview is its own bounded LazyColumn). [editingDraft] non-null shows
 * the editor dialog; the coordinator supplies it (decrypting headers
 * off-main for existing servers) and clears it on save/dismiss.
 */
@Composable
fun McpSettingsSection(
    servers: List<McpServerConfig>,
    masterEnabled: Boolean,
    onMasterEnabledChange: (Boolean) -> Unit,
    testStates: Map<String, McpTestState>,
    toolsByServer: Map<String, List<McpToolInfo>>,
    editingDraft: McpServerDraft?,
    onAddPreset: (McpServerDraft) -> Unit,
    onEditServer: (String) -> Unit,
    onSaveServer: (McpServerDraft) -> Unit,
    onDismissEditor: () -> Unit,
    onDeleteServer: (String) -> Unit,
    onServerEnabledChange: (String, Boolean) -> Unit,
    onTestServer: (String) -> Unit,
    onToolEnabledChange: (String, String, Boolean) -> Unit,
    onStartOAuth: (String) -> Unit,
    onClearOAuth: (String) -> Unit,
    /** Servers preparing a browser authorization (button busy state). */
    oauthStartingIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleting by remember { mutableStateOf<McpServerConfig?>(null) }
    var showPresets by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    // Editor form state is hoisted here, outside the dialog, and kept in
    // rememberSaveable so config changes / dialog recomposition can never
    // reset a field mid-typing (keyboard flicker root cause). Typing only
    // mutates this local state; nothing is written to prefs/DataStore
    // until save, so no prefs reflow can overwrite the editing state.
    // The coordinator must keep [editingDraft] content-stable while the
    // editor is open; a changed draft reseeds the fields exactly once.
    var editName by rememberSaveable { mutableStateOf("") }
    var editUrl by rememberSaveable { mutableStateOf("") }
    var editHeaders by rememberSaveable { mutableStateOf("") }
    var editEnabled by rememberSaveable { mutableStateOf(true) }
    var editAllowIntranet by rememberSaveable { mutableStateOf(false) }
    var seededDraft by remember { mutableStateOf<McpServerDraft?>(null) }
    if (editingDraft == null) {
        if (seededDraft != null) seededDraft = null
    } else if (seededDraft != editingDraft) {
        seededDraft = editingDraft
        editName = editingDraft.name
        editUrl = editingDraft.url
        editHeaders = editingDraft.headersText
        editEnabled = editingDraft.enabled
        editAllowIntranet = editingDraft.allowIntranet
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = PIconKind.Plug,
                color = scheme.sourcesColor,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "MCP 服务器",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "把远程 MCP 工具接给模型调用",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(PDim.gapM))
        Text(
            "仅支持 Streamable HTTP 远程服务器（http/https 地址，" +
                "JSON 或 SSE 响应）。stdio 本地进程型服务器手机无法运行，" +
                "不在支持范围内。启用后，服务器的工具清单会发给模型，" +
                "模型调用时参数会发送到该服务器，请只添加你信任的服务。",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(PDim.gapS))
        PSwitchRow(
            label = "启用 MCP 工具",
            description = "关闭时模型看不到也调用不了下面这些服务器的工具",
            checked = masterEnabled,
            onCheckedChange = onMasterEnabledChange,
        )
        Spacer(Modifier.height(PDim.gapM))

        if (servers.isEmpty()) {
            Text(
                "还没有 MCP 服务器。点下方「添加服务器」，填一个 " +
                    "Streamable HTTP 端点地址即可。",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(PDim.gapM))
        }

        servers.forEach { server ->
            key(server.id) {
            McpServerCard(
                server = server,
                testState = testStates[server.id] ?: McpTestState.Idle,
                tools = toolsByServer[server.id],
                expanded = server.id in expandedIds,
                onToggleExpanded = {
                    expandedIds = if (server.id in expandedIds) {
                        expandedIds - server.id
                    } else {
                        expandedIds + server.id
                    }
                },
                onEnabledChange = { checked ->
                    onServerEnabledChange(server.id, checked)
                },
                onTest = { onTestServer(server.id) },
                onEdit = { onEditServer(server.id) },
                onDelete = { deleting = server },
                onToolEnabledChange = { toolName, checked ->
                    onToolEnabledChange(server.id, toolName, checked)
                },
                oauthStarting = server.id in oauthStartingIds,
                onStartOAuth = { onStartOAuth(server.id) },
                onClearOAuth = { onClearOAuth(server.id) },
            )
            }
            Spacer(Modifier.height(PDim.gapM))
        }

        PPrimaryButton(
            text = "添加服务器",
            onClick = { showPresets = true },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (showPresets) {
        McpPresetPickerDialog(
            existingUrls = servers.map { it.url.trim().trimEnd('/') }.toSet(),
            onPick = { draft ->
                showPresets = false
                onAddPreset(draft)
            },
            onDismiss = { showPresets = false },
        )
    }

    editingDraft?.let { draft ->
        val editingServer = draft.id?.let { id ->
            servers.firstOrNull { it.id == id }
        }
        McpServerEditorDialogContent(
            isNew = draft.id == null,
            oauthStatus = (editingServer?.oauth).status(),
            oauthStarting = draft.id != null &&
                draft.id in oauthStartingIds,
            oauthUrlChanged = editingServer != null &&
                editUrl.trim().trimEnd('/') !=
                editingServer.url.trim().trimEnd('/'),
            onStartOAuth = draft.id?.let { id -> { onStartOAuth(id) } },
            onClearOAuth = draft.id?.let { id -> { onClearOAuth(id) } },
            name = editName,
            onNameChange = { editName = it },
            url = editUrl,
            onUrlChange = { editUrl = it },
            headersText = editHeaders,
            onHeadersChange = { editHeaders = it },
            enabled = editEnabled,
            onEnabledChange = { editEnabled = it },
            allowIntranet = editAllowIntranet,
            onAllowIntranetChange = { editAllowIntranet = it },
            onSave = {
                onSaveServer(
                    draft.copy(
                        name = editName.trim(),
                        url = editUrl.trim(),
                        headersText = editHeaders,
                        enabled = editEnabled,
                        allowIntranet = editAllowIntranet,
                    ),
                )
            },
            onDismiss = onDismissEditor,
        )
    }

    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除 MCP 服务器") },
            text = {
                Text(
                    "确定要删除「${server.name.ifBlank { "未命名服务器" }}」吗？" +
                        "它的工具将不再提供给模型，保存的请求头也会一并删除。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        onDeleteServer(server.id)
                    },
                ) {
                    Text("删除", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun McpServerCard(
    server: McpServerConfig,
    testState: McpTestState,
    tools: List<McpToolInfo>?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToolEnabledChange: (String, Boolean) -> Unit,
    oauthStarting: Boolean,
    onStartOAuth: () -> Unit,
    onClearOAuth: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val oauthStatus = server.oauth.status()
    PCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PIcon(
                    kind = PIconKind.Database,
                    color = if (server.enabled) {
                        scheme.sourcesColor
                    } else {
                        scheme.onSurfaceVariant
                    },
                    size = 22.dp,
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        server.name.ifBlank { "未命名服务器" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        server.url.ifBlank { "未填写地址" },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = server.enabled,
                    onCheckedChange = onEnabledChange,
                )
            }
            Spacer(Modifier.height(PDim.gapS))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PDim.gapS),
                verticalArrangement = Arrangement.spacedBy(PDim.gapS),
            ) {
                PBadge(
                    text = if (server.enabled) "已启用" else "已停用",
                    color = if (server.enabled) {
                        scheme.successColor
                    } else {
                        scheme.onSurfaceVariant
                    },
                )
                if (server.allowIntranet) {
                    PBadge(text = "允许内网", color = scheme.warningColor)
                }
                if (tools != null) {
                    PBadge(
                        text = "${tools.size} 个工具",
                        color = scheme.infoColor,
                    )
                }
                McpOAuthBadge(oauthStatus)
            }
            Spacer(Modifier.height(PDim.gapS))
            McpOAuthCardButtons(
                status = oauthStatus,
                starting = oauthStarting,
                onStartOAuth = onStartOAuth,
                onClearOAuth = onClearOAuth,
            )

            when (testState) {
                is McpTestState.Running -> {
                    Spacer(Modifier.height(PDim.gapS))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "正在连接并拉取工具清单…",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                is McpTestState.Success -> {
                    Spacer(Modifier.height(PDim.gapS))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PIcon(
                            kind = PIconKind.Check,
                            color = scheme.successColor,
                            size = 16.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            testState.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.successColor,
                        )
                    }
                }
                is McpTestState.Failure -> {
                    Spacer(Modifier.height(PDim.gapS))
                    Text(
                        testState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                }
                is McpTestState.Idle -> Unit
            }

            Spacer(Modifier.height(PDim.gapM))
            Row(
                horizontalArrangement = Arrangement.spacedBy(PDim.gapS),
                modifier = Modifier.fillMaxWidth(),
            ) {
                PGhostButton(
                    text = if (testState is McpTestState.Running) {
                        "测试中…"
                    } else {
                        "测试连接"
                    },
                    onClick = onTest,
                    enabled = testState !is McpTestState.Running,
                    modifier = Modifier.weight(1f),
                )
                PGhostButton(
                    text = "编辑",
                    onClick = onEdit,
                    modifier = Modifier.weight(1f),
                )
                PGhostButton(
                    text = "删除",
                    onClick = onDelete,
                    danger = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(PDim.gapS))
            PGhostButton(
                text = when {
                    tools == null -> "工具预览（先测试连接）"
                    expanded -> "收起工具预览"
                    else -> "查看工具（${tools.size}）"
                },
                onClick = onToggleExpanded,
                enabled = tools != null,
                modifier = Modifier.fillMaxWidth(),
            )

            if (expanded && tools != null) {
                Spacer(Modifier.height(PDim.gapS))
                if (tools.isEmpty()) {
                    Text(
                        "该服务器没有提供任何工具。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(
                            items = tools,
                            key = { it.name },
                            contentType = { "mcp-tool" },
                        ) { tool ->
                            McpToolRow(
                                tool = tool,
                                enabled = tool.name !in server.disabledTools,
                                onEnabledChange = { checked ->
                                    onToolEnabledChange(tool.name, checked)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}


/** Primary browser-authorization button label per status. */
private fun mcpOAuthPrimaryLabel(
    status: McpOAuthStatus,
    starting: Boolean,
): String = when {
    starting -> "正在打开浏览器…"
    status == McpOAuthStatus.AUTHORIZED -> "重新授权"
    status == McpOAuthStatus.PENDING -> "继续授权"
    else -> "浏览器授权登录"
}

/** Authorization status badge shown on the card and in the editor. */
@Composable
private fun McpOAuthBadge(status: McpOAuthStatus) {
    val scheme = MaterialTheme.colorScheme
    val (text, color) = when (status) {
        McpOAuthStatus.AUTHORIZED -> "浏览器已授权" to scheme.successColor
        McpOAuthStatus.EXPIRED -> "授权过期" to scheme.warningColor
        McpOAuthStatus.PENDING -> "等待授权" to scheme.infoColor
        McpOAuthStatus.NONE -> "未授权" to scheme.onSurfaceVariant
    }
    PBadge(text = text, color = color)
}

/**
 * Card authorization actions: 未授权/过期 → 浏览器授权登录，
 * 等待中 → 继续授权，已授权 → 重新授权 + 解除授权. Taps report
 * immediately; the ViewModel does IO and flips [starting] / the
 * persisted status, which recomposes this row.
 */
@Composable
private fun McpOAuthCardButtons(
    status: McpOAuthStatus,
    starting: Boolean,
    onStartOAuth: () -> Unit,
    onClearOAuth: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(PDim.gapS),
        modifier = Modifier.fillMaxWidth(),
    ) {
        PGhostButton(
            text = mcpOAuthPrimaryLabel(status, starting),
            onClick = onStartOAuth,
            enabled = !starting,
            modifier = Modifier.weight(1f),
        )
        if (status == McpOAuthStatus.AUTHORIZED) {
            PGhostButton(
                text = "解除授权",
                onClick = onClearOAuth,
                danger = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Compact editor authorization row for an existing server: status
 * badge plus the same actions as the card. When the URL field was
 * edited, authorization (bound to the saved address) is disabled
 * until the user saves.
 */
@Composable
private fun McpOAuthEditorRow(
    status: McpOAuthStatus,
    starting: Boolean,
    urlChanged: Boolean,
    onStartOAuth: () -> Unit,
    onClearOAuth: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(
                kind = PIconKind.Key,
                color = if (status == McpOAuthStatus.AUTHORIZED) {
                    scheme.successColor
                } else {
                    scheme.onSurfaceVariant
                },
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            McpOAuthBadge(status)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onStartOAuth,
                enabled = !starting && !urlChanged,
            ) {
                Text(mcpOAuthPrimaryLabel(status, starting))
            }
            if (status == McpOAuthStatus.AUTHORIZED &&
                onClearOAuth != null
            ) {
                TextButton(
                    onClick = onClearOAuth,
                    enabled = !urlChanged,
                ) {
                    Text("解除授权", color = scheme.error)
                }
            }
        }
        if (urlChanged) {
            Text(
                "地址已修改，先保存再授权（授权绑定服务器地址）。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.warningColor,
            )
        }
    }
}

@Composable
private fun McpToolRow(
    tool: McpToolInfo,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 6.dp),
        ) {
            PIcon(
                kind = PIconKind.Code,
                color = if (enabled) {
                    scheme.primary
                } else {
                    scheme.onSurfaceVariant
                },
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tool.title.ifBlank { tool.name },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (tool.readOnlyHint == true) {
                        Spacer(Modifier.width(6.dp))
                        PBadge(text = "只读", color = scheme.infoColor)
                    }
                }
                val description = tool.description.ifBlank { tool.name }
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
    }
}

/**
 * Standalone add/edit dialog for coordinators that do not use
 * [McpSettingsSection]. Field state lives in rememberSaveable here
 * (outside the dialog content) and is seeded once per distinct [draft];
 * typing mutates only local state and [onSave] is the single write-back,
 * so no prefs/DataStore reflow can overwrite an in-progress edit or
 * bounce the keyboard. No imePadding is applied: the dialog window
 * handles the IME inset itself.
 */
@Composable
fun McpServerEditorDialog(
    draft: McpServerDraft,
    onSave: (McpServerDraft) -> Unit,
    onDismiss: () -> Unit,
    oauthStatus: McpOAuthStatus = McpOAuthStatus.NONE,
    oauthStarting: Boolean = false,
    onStartOAuth: (() -> Unit)? = null,
    onClearOAuth: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(draft.name) }
    var url by rememberSaveable { mutableStateOf(draft.url) }
    var headersText by rememberSaveable { mutableStateOf(draft.headersText) }
    var enabled by rememberSaveable { mutableStateOf(draft.enabled) }
    var allowIntranet by rememberSaveable {
        mutableStateOf(draft.allowIntranet)
    }
    var seededDraft by remember { mutableStateOf<McpServerDraft?>(null) }
    if (seededDraft != draft) {
        seededDraft = draft
        name = draft.name
        url = draft.url
        headersText = draft.headersText
        enabled = draft.enabled
        allowIntranet = draft.allowIntranet
    }
    McpServerEditorDialogContent(
        isNew = draft.id == null,
        oauthStatus = oauthStatus,
        oauthStarting = oauthStarting,
        oauthUrlChanged = false,
        onStartOAuth = onStartOAuth,
        onClearOAuth = onClearOAuth,
        name = name,
        onNameChange = { name = it },
        url = url,
        onUrlChange = { url = it },
        headersText = headersText,
        onHeadersChange = { headersText = it },
        enabled = enabled,
        onEnabledChange = { enabled = it },
        allowIntranet = allowIntranet,
        onAllowIntranetChange = { allowIntranet = it },
        onSave = {
            onSave(
                draft.copy(
                    name = name.trim(),
                    url = url.trim(),
                    headersText = headersText,
                    enabled = enabled,
                    allowIntranet = allowIntranet,
                ),
            )
        },
        onDismiss = onDismiss,
    )
}

/**
 * Fully controlled editor dialog: every field value and change comes
 * from the caller, validation is pure functions (no IO on the click or
 * typing path).
 */
@Composable
private fun McpServerEditorDialogContent(
    isNew: Boolean,
    oauthStatus: McpOAuthStatus = McpOAuthStatus.NONE,
    oauthStarting: Boolean = false,
    oauthUrlChanged: Boolean = false,
    onStartOAuth: (() -> Unit)? = null,
    onClearOAuth: (() -> Unit)? = null,
    name: String,
    onNameChange: (String) -> Unit,
    url: String,
    onUrlChange: (String) -> Unit,
    headersText: String,
    onHeadersChange: (String) -> Unit,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    allowIntranet: Boolean,
    onAllowIntranetChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val urlProblem = remember(url, allowIntranet) {
        if (url.isBlank()) null else McpServers.validateUrlShape(url, allowIntranet)
    }
    val headersProblem = remember(headersText) {
        McpServers.parseHeaderLines(headersText).exceptionOrNull()?.message
    }
    val plainHttp = url.trim().startsWith("http://", ignoreCase = true)
    val canSave = name.isNotBlank() && url.isNotBlank() &&
        urlProblem == null && headersProblem == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isNew) "添加 MCP 服务器" else "编辑 MCP 服务器")
        },
        text = {
            Column {
                Text(
                    "仅支持 Streamable HTTP 远程端点；stdio 本地进程型" +
                        "服务器手机无法运行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                if (isNew) {
                    // New server (preset or custom): authorize after
                    // saving, in the browser or by manual token.
                    val presetHint = McpServerPresets.firstOrNull {
                        it.url.trimEnd('/') == url.trim().trimEnd('/')
                    }?.authHint
                    Spacer(Modifier.height(PDim.gapS))
                    Text(
                        presetHint
                            ?: "保存后点卡片上的「浏览器授权登录」，在" +
                            "浏览器登录并授权即可；或在下方请求头手动填 " +
                            "Authorization 令牌。二选一，不必都填。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.warningColor,
                    )
                } else if (onStartOAuth != null) {
                    Spacer(Modifier.height(PDim.gapS))
                    McpOAuthEditorRow(
                        status = oauthStatus,
                        starting = oauthStarting,
                        urlChanged = oauthUrlChanged,
                        onStartOAuth = onStartOAuth,
                        onClearOAuth = onClearOAuth,
                    )
                }
                Spacer(Modifier.height(PDim.gapM))
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("名称") },
                    placeholder = { Text("如：我的知识库") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(PDim.gapM))
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://example.com/mcp") },
                    singleLine = true,
                    isError = urlProblem != null,
                    supportingText = {
                        when {
                            urlProblem != null -> Text(urlProblem)
                            plainHttp -> Text(
                                "使用 http 明文传输，请求头中的密钥可能被" +
                                    "窃听；公网服务器请改用 https。",
                                color = scheme.warningColor,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(PDim.gapM))
                OutlinedTextField(
                    value = headersText,
                    onValueChange = onHeadersChange,
                    label = { Text("自定义请求头（可选）") },
                    placeholder = {
                        Text("Authorization: Bearer 你的密钥\n每行一个")
                    },
                    isError = headersProblem != null,
                    supportingText = {
                        Text(
                            headersProblem
                                ?: "每行「名称: 值」；值会加密保存在本机，" +
                                "导出设置时不会包含。",
                        )
                    },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(PDim.gapS))
                PSwitchRow(
                    label = "启用该服务器",
                    description = "停用后它的工具不会提供给模型",
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
                PSwitchRow(
                    label = "允许访问内网地址",
                    description = "默认拦截本机与局域网地址；只有服务器在" +
                        "家里或局域网设备上时才开启。开启后模型可经该" +
                        "服务器触达内网，请确认你信任它。",
                    checked = allowIntranet,
                    onCheckedChange = onAllowIntranetChange,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = canSave) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * Preset picker shown by "添加服务器": official hosted presets first,
 * blank custom last. Picking only seeds the editor draft — nothing is
 * saved until the user confirms in the editor, so existing servers and
 * their encrypted headers are never touched.
 */
@Composable
private fun McpPresetPickerDialog(
    existingUrls: Set<String>,
    onPick: (McpServerDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加 MCP 服务器") },
        text = {
            Column {
                Text(
                    "选一个预设快速填好名称和地址，或从空白自定义。" +
                        "保存前都可以在编辑页改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(PDim.gapM))
                McpServerPresets.forEach { preset ->
                    val alreadyAdded =
                        preset.url.trimEnd('/') in existingUrls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PDim.radiusM))
                            .background(scheme.surfaceContainerLow)
                            .border(
                                PDim.hairline,
                                scheme.outlineVariant,
                                RoundedCornerShape(PDim.radiusM),
                            )
                            .clickable { onPick(preset.toDraft()) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        PIconChip(kind = preset.icon, color = scheme.sourcesColor)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    preset.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (alreadyAdded) {
                                    Spacer(Modifier.width(8.dp))
                                    PBadge(text = "已添加", color = scheme.infoColor)
                                }
                            }
                            Text(
                                preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                preset.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PIcon(
                            kind = PIconKind.ChevronRight,
                            color = scheme.onSurfaceVariant,
                            size = 18.dp,
                        )
                    }
                    Spacer(Modifier.height(PDim.gapS))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PDim.radiusM))
                        .background(scheme.surfaceContainerLow)
                        .border(
                            PDim.hairline,
                            scheme.outlineVariant,
                            RoundedCornerShape(PDim.radiusM),
                        )
                        .clickable { onPick(McpServerDraft(id = null)) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    PIconChip(kind = PIconKind.Plus, color = scheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "自定义服务器",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "空白开始，自己填 Streamable HTTP 地址与请求头",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    PIcon(
                        kind = PIconKind.ChevronRight,
                        color = scheme.onSurfaceVariant,
                        size = 18.dp,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
