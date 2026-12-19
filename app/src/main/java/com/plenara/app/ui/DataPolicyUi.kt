package com.plenara.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.BackupRecord
import com.plenara.app.PlenaraViewModel
import com.plenara.app.data.AppPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.11.1 数据制度设置区块：自动备份 / WebDAV / 存储用量 / 回收站 /
 * 数据制度 / 应用锁。每个区块只渲染并转发操作，IO、加解密与网络
 * 全部由 ViewModel 在后台完成（性能红线 5）。
 *
 * 键盘稳定性（红线 8）：输入框一律本地状态为源（rememberSaveable
 * 或对话框内 remember），写 prefs 只发生在点保存时，prefs 回流
 * 绝不覆盖编辑中状态；本文件不消费 ime insets（设置详情容器已
 * 唯一消费，见 SettingsScreen）。图标全部用 PIconKind 线条图标，
 * 无单字色块。
 */

// ---------------------------------------------------------------------
// 自动备份
// ---------------------------------------------------------------------

@Composable
internal fun AutoBackupSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
) {
    val context = LocalContext.current
    val history by viewModel.backupHistory.collectAsState()
    val dataBusy by viewModel.dataBusy.collectAsState()
    val dataStatus by viewModel.dataStatus.collectAsState()
    val passwordSet by viewModel.backupPasswordSet.collectAsState()
    var showPasswordDialog by remember { mutableStateOf(false) }
    // 从加密开关打开密码对话框时，设好密码顺带打开加密。
    var enableEncryptAfterPassword by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<BackupRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<BackupRecord?>(null) }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            // 持久授权：重启后仍能往该文件夹写自动备份。
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.setBackupTreeUri(uri.toString())
        }
    }

    Text("自动备份频率", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    OptionChips(
        options = listOf(
            "off" to "关闭",
            "daily" to "每天",
            "weekly" to "每周",
        ),
        selected = prefs.autoBackupMode,
        onSelect = { value ->
            viewModel.updatePrefs { it.copy(autoBackupMode = value) }
        },
    )
    DataPolicyNote(
        "到点后在应用启动时检查并写入备份文件夹；备份包含会话、" +
            "资料、闪卡、错题与设置，不包含任何密钥与密码。",
    )
    Spacer(Modifier.height(12.dp))
    ValueLabel(
        "备份文件夹",
        backupFolderLabel(prefs.backupTreeUri),
    )
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PGhostButton(
            text = if (prefs.backupTreeUri.isBlank()) {
                "选择备份文件夹"
            } else {
                "更换文件夹"
            },
            onClick = { treeLauncher.launch(null) },
            modifier = Modifier.weight(1f),
        )
        PPrimaryButton(
            text = if (dataBusy) "备份中…" else "立即备份",
            onClick = { viewModel.backupNow() },
            enabled = !dataBusy && prefs.backupTreeUri.isNotBlank(),
            modifier = Modifier.weight(1f),
        )
    }
    if (prefs.backupTreeUri.isBlank()) {
        DataPolicyNote("尚未选择文件夹：先选一个位置，自动备份与立即备份才能写入。")
    }
    Spacer(Modifier.height(8.dp))
    ValueLabel(
        "上次备份",
        if (prefs.lastAutoBackupAt > 0L) {
            formatDataTime(prefs.lastAutoBackupAt)
        } else {
            "从未备份"
        },
    )
    SwitchRow(
        label = "备份加密",
        description = if (passwordSet) {
            "用备份密码加密备份文件；恢复时需要输入同一密码"
        } else {
            "尚未设置备份密码，开启时会先让你设置"
        },
        checked = prefs.backupEncryptEnabled,
        onCheckedChange = { checked ->
            when {
                !checked -> viewModel.updatePrefs {
                    it.copy(backupEncryptEnabled = false)
                }
                passwordSet -> viewModel.updatePrefs {
                    it.copy(backupEncryptEnabled = true)
                }
                else -> {
                    enableEncryptAfterPassword = true
                    showPasswordDialog = true
                }
            }
        },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (passwordSet) "备份密码已设置" else "备份密码未设置",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "密码只保存在本机（加密存储），忘记后已加密的备份" +
                    "将无法恢复，请妥善保管。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = {
                enableEncryptAfterPassword = false
                showPasswordDialog = true
            },
        ) {
            Text(if (passwordSet) "修改密码" else "设置密码")
        }
    }
    if (dataBusy || dataStatus?.isNotBlank() == true) {
        Spacer(Modifier.height(8.dp))
        DataPolicyStatusRow(busy = dataBusy, text = dataStatus.orEmpty())
    }

    Spacer(Modifier.height(16.dp))
    DataPolicySubTitle(icon = PIconKind.Database, title = "备份历史")
    if (history.isEmpty()) {
        DataPolicyNote("暂无备份记录。完成一次备份后会列在这里，可直接恢复或删除。")
    } else {
        history.forEach { record ->
            key(record.uri + "|" + record.createdAt) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PIconChip(
                            kind = if (record.encrypted) {
                                PIconKind.Lock
                            } else {
                                PIconKind.Database
                            },
                            color = MaterialTheme.colorScheme.sourcesColor,
                            size = 32.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                record.name.ifBlank { "备份文件" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                formatDataTime(record.createdAt) + " · " +
                                    formatDataBytes(record.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                if (record.encrypted) {
                                    PBadge(
                                        "已加密",
                                        MaterialTheme.colorScheme
                                            .warningColor,
                                    )
                                }
                                if (record.remote) {
                                    PBadge(
                                        "WebDAV",
                                        MaterialTheme.colorScheme
                                            .sourcesColor,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = { restoreTarget = record },
                            enabled = !dataBusy,
                        ) { Text("恢复") }
                        TextButton(
                            onClick = { deleteTarget = record },
                            enabled = !dataBusy,
                        ) {
                            Text(
                                "删除",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    PHairline()
                }
            }
        }
    }

    if (showPasswordDialog) {
        BackupPasswordDialog(
            isChange = passwordSet,
            onDismiss = { showPasswordDialog = false },
            onConfirm = { password ->
                viewModel.setBackupPassword(password)
                if (enableEncryptAfterPassword) {
                    viewModel.updatePrefs {
                        it.copy(backupEncryptEnabled = true)
                    }
                    enableEncryptAfterPassword = false
                }
                showPasswordDialog = false
            },
        )
    }
    restoreTarget?.let { record ->
        RestoreBackupDialog(
            record = record,
            onDismiss = { restoreTarget = null },
            onConfirm = { password ->
                viewModel.restoreBackup(record, password ?: "")
                restoreTarget = null
            },
        )
    }
    deleteTarget?.let { record ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这份备份？") },
            text = {
                Text(
                    "「${record.name.ifBlank { "备份文件" }}」" +
                        "（${formatDataTime(record.createdAt)}）" +
                        "将被删除，删除后无法用它恢复。此操作不影响" +
                        "当前数据。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBackup(record)
                        deleteTarget = null
                    },
                ) {
                    Text(
                        "删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun BackupPasswordDialog(
    isChange: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    // 对话框内本地状态：关闭即销毁，不写 prefs、不回流覆盖。
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isChange) "修改备份密码" else "设置备份密码") },
        text = {
            Column {
                Text(
                    "加密备份恢复时需要输入此密码。密码不会随备份" +
                        "一起保存，忘记后已加密的备份无法恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                key("backup-password") {
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            error = ""
                        },
                        label = { Text("备份密码") },
                        singleLine = true,
                        visualTransformation =
                            PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                key("backup-password-repeat") {
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = {
                            repeat = it
                            error = ""
                        },
                        label = { Text("再次输入") },
                        singleLine = true,
                        visualTransformation =
                            PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error.isNotBlank()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    error = when {
                        password.length < 6 -> "密码至少 6 位。"
                        password != repeat -> "两次输入不一致，请重新输入。"
                        else -> ""
                    }
                    if (error.isEmpty()) onConfirm(password)
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun RestoreBackupDialog(
    record: BackupRecord,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从备份恢复？") },
        text = {
            Column {
                Text(
                    "将用「${record.name.ifBlank { "备份文件" }}」" +
                        "（${formatDataTime(record.createdAt)}）" +
                        "覆盖当前全部数据，当前数据无法找回。" +
                        "建议先立即备份一份再恢复。",
                )
                if (record.encrypted) {
                    Spacer(Modifier.height(12.dp))
                    key("restore-password") {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                error = ""
                            },
                            label = { Text("备份密码") },
                            singleLine = true,
                            visualTransformation =
                                PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (error.isNotBlank()) {
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (record.encrypted && password.isEmpty()) {
                        error = "请输入备份密码。"
                    } else {
                        onConfirm(password.ifEmpty { null })
                    }
                },
            ) { Text("覆盖并恢复") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// ---------------------------------------------------------------------
// WebDAV
// ---------------------------------------------------------------------

@Composable
internal fun WebDavSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
) {
    val webdavBusy by viewModel.webdavBusy.collectAsState()
    val webdavStatus by viewModel.webdavStatus.collectAsState()
    val conflictAt by viewModel.webdavConflictAt.collectAsState()
    var showDownloadConfirm by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf("") }

    // 输入框本地状态为源（红线 8）：只在点「保存配置」时写 prefs；
    // 未编辑（dirty=false）时才跟随 prefs 回流（首次加载/外部
    // 修改），编辑中绝不被回流覆盖。密码字段留空 = 不修改已保存
    // 密码，保存后立即清空本地明文。
    var enabled by rememberSaveable { mutableStateOf(prefs.webdavEnabled) }
    var url by rememberSaveable { mutableStateOf(prefs.webdavUrl) }
    var user by rememberSaveable { mutableStateOf(prefs.webdavUser) }
    var password by rememberSaveable { mutableStateOf("") }
    var allowHttp by rememberSaveable {
        mutableStateOf(prefs.webdavAllowHttp)
    }
    var dirty by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(
        prefs.webdavEnabled,
        prefs.webdavUrl,
        prefs.webdavUser,
        prefs.webdavAllowHttp,
    ) {
        val savedMatchesLocal = prefs.webdavEnabled == enabled &&
            prefs.webdavUrl == url &&
            prefs.webdavUser == user &&
            prefs.webdavAllowHttp == allowHttp
        when {
            savedMatchesLocal -> dirty = false
            !dirty -> {
                enabled = prefs.webdavEnabled
                url = prefs.webdavUrl
                user = prefs.webdavUser
                allowHttp = prefs.webdavAllowHttp
            }
        }
    }
    val plainHttp = url.trim().startsWith("http://", ignoreCase = true)

    SwitchRow(
        label = "启用 WebDAV 同步",
        description = "把备份上传到你自己的 WebDAV 服务器（如坚果云、" +
            "Nextcloud），也可从服务器下载恢复",
        checked = enabled,
        onCheckedChange = {
            enabled = it
            dirty = true
            localError = ""
        },
    )
    Spacer(Modifier.height(8.dp))
    key("webdav-url") {
        OutlinedTextField(
            value = url,
            onValueChange = {
                url = it
                dirty = true
                localError = ""
            },
            label = { Text("服务器地址") },
            placeholder = { Text("https://example.com/dav/") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Spacer(Modifier.height(8.dp))
    key("webdav-user") {
        OutlinedTextField(
            value = user,
            onValueChange = {
                user = it
                dirty = true
                localError = ""
            },
            label = { Text("账号") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Spacer(Modifier.height(8.dp))
    key("webdav-password") {
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                dirty = true
                localError = ""
            },
            label = { Text("密码") },
            placeholder = { Text("留空则不修改已保存的密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    DataPolicyNote(
        "密码经系统密钥库加密保存在本机，不会写入任何备份文件。",
    )
    SwitchRow(
        label = "允许 http 明文连接",
        description = "默认只允许 https。http 会明文传输账号、密码与" +
            "备份内容，可能被窃听或篡改；仅在你完全信任的局域网" +
            "服务器上才开启",
        checked = allowHttp,
        onCheckedChange = {
            allowHttp = it
            dirty = true
            localError = ""
        },
    )
    if (plainHttp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIcon(
                kind = PIconKind.Shield,
                color = MaterialTheme.colorScheme.warningColor,
                size = 18.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (allowHttp) {
                    "当前地址使用 http 明文传输，请确认这是你信任的" +
                        "局域网服务器。"
                } else {
                    "当前地址是 http 明文连接：需要先打开上方" +
                        "「允许 http 明文连接」并保存，才能连接。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.warningColor,
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (localError.isNotBlank()) {
        Text(
            localError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    Spacer(Modifier.height(12.dp))
    PPrimaryButton(
        text = "保存配置",
        onClick = {
            localError = when {
                enabled && url.isBlank() -> "请先填写服务器地址。"
                plainHttp && !allowHttp ->
                    "http 明文连接需要先明确打开上方开关。"
                else -> ""
            }
            if (localError.isEmpty()) {
                viewModel.saveWebDav(
                    url.trim(),
                    user.trim(),
                    password.ifEmpty { null },
                    allowHttp,
                    enabled,
                )
                password = ""
            }
        },
        enabled = !webdavBusy,
        modifier = Modifier.fillMaxWidth(),
    )
    if (dirty) {
        DataPolicyNote(
            "有未保存的改动：测试连接、上传与下载使用的是已保存的" +
                "配置，请先点「保存配置」。",
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PGhostButton(
            text = "测试连接",
            onClick = { viewModel.testWebDav() },
            enabled = !webdavBusy,
            modifier = Modifier.weight(1f),
        )
        PGhostButton(
            text = "上传最新备份",
            onClick = { viewModel.uploadWebDavBackup() },
            enabled = !webdavBusy,
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(8.dp))
    PGhostButton(
        text = "下载并恢复",
        onClick = { showDownloadConfirm = true },
        enabled = !webdavBusy,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    ValueLabel(
        "上次同步",
        if (prefs.lastWebdavSyncAt > 0L) {
            formatDataTime(prefs.lastWebdavSyncAt)
        } else {
            "从未同步"
        },
    )
    if (webdavBusy || webdavStatus?.isNotBlank() == true) {
        Spacer(Modifier.height(8.dp))
        DataPolicyStatusRow(busy = webdavBusy, text = webdavStatus.orEmpty())
    }

    if (showDownloadConfirm) {
        AlertDialog(
            onDismissRequest = { showDownloadConfirm = false },
            title = { Text("下载并恢复？") },
            text = {
                Text(
                    "将从 WebDAV 服务器下载最新备份并覆盖当前全部" +
                        "数据，当前数据无法找回。建议先立即备份一份" +
                        "再恢复。若服务器上的备份比本机数据旧，会先" +
                        "提示你确认。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDownloadConfirm = false
                        viewModel.downloadWebDavRestore(false)
                    },
                ) { Text("下载并恢复") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDownloadConfirm = false },
                ) { Text("取消") }
            },
        )
    }
    if (conflictAt > 0L) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissWebDavConflict() },
            title = { Text("服务器备份较旧") },
            text = {
                Text(
                    "服务器上的备份生成于 ${formatDataTime(conflictAt)}，" +
                        "比本机数据旧。继续恢复会用旧备份覆盖当前" +
                        "数据，较新的学习记录将丢失。确定要覆盖吗？",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.downloadWebDavRestore(true) },
                ) {
                    Text(
                        "覆盖本地并恢复",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissWebDavConflict() },
                ) { Text("取消") }
            },
        )
    }
}

// ---------------------------------------------------------------------
// 存储用量
// ---------------------------------------------------------------------

@Composable
internal fun StorageUsageSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
    onOpenTrash: () -> Unit = {},
) {
    val storage by viewModel.storageState.collectAsState()
    val dataBusy by viewModel.dataBusy.collectAsState()
    var clearTarget by remember {
        mutableStateOf<Pair<String, String>?>(null)
    }
    // 进入/展开本区时刷新一次（LazyColumn 只组合可见区，
    // 滚到此处才触发扫描；扫描在 ViewModel 后台线程）。
    LaunchedEffect(Unit) { viewModel.refreshStorage() }

    val scheme = MaterialTheme.colorScheme
    // Canvas 颜色 hoist：绘制时不读主题、不分配。
    val trackColor = scheme.surfaceContainerHighest
    val barColors = listOf(
        scheme.sourcesColor,
        scheme.growthColor,
        scheme.reviewColor,
        scheme.primary,
        scheme.wrongColor,
    )
    val totalBytes = storage.categories.sumOf { it.bytes }
        .coerceAtLeast(0L)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "总占用 " + formatDataBytes(totalBytes),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "会话 ${storage.liveSessions} · 消息 ${storage.messages} · " +
                    "资料 ${storage.liveSources} · 闪卡 ${storage.liveCards} · " +
                    "错题 ${storage.liveWrong} · 概念 ${storage.concepts}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        if (storage.loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        TextButton(
            onClick = { viewModel.refreshStorage() },
            enabled = !storage.loading,
        ) { Text("刷新") }
    }
    Spacer(Modifier.height(8.dp))
    if (storage.categories.isEmpty()) {
        DataPolicyNote(
            if (storage.loading) {
                "正在统计存储占用…"
            } else {
                "暂无统计结果，点右上角「刷新」重新统计。"
            },
        )
    } else {
        storage.categories.forEachIndexed { index, category ->
            key(category.key) {
                val fraction = if (totalBytes > 0L) {
                    (category.bytes.toFloat() / totalBytes.toFloat())
                        .coerceIn(0f, 1f)
                } else {
                    0f
                }
                val barColor = barColors[index % barColors.size]
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                category.label,
                                style = MaterialTheme.typography
                                    .bodyMedium,
                            )
                            Text(
                                formatDataBytes(category.bytes) +
                                    " · ${category.count} 个文件",
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        when (category.key) {
                            "cache", "generated", "images" -> {
                                TextButton(
                                    onClick = {
                                        clearTarget =
                                            category.key to category.label
                                    },
                                    enabled = !dataBusy &&
                                        category.bytes > 0L,
                                ) { Text("清理") }
                            }
                            "database" -> {
                                Text(
                                    "不可直接清理",
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            else -> {
                                Text(
                                    "不可直接清理",
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Canvas(
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                    ) {
                        val radius = size.height / 2f
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        if (fraction > 0f) {
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset.Zero,
                                size = Size(
                                    (size.width * fraction)
                                        .coerceAtLeast(size.height),
                                    size.height,
                                ),
                                cornerRadius =
                                    CornerRadius(radius, radius),
                            )
                        }
                    }
                    if (category.key == "database") {
                        DataPolicyNote(
                            "数据库保存会话、闪卡、错题等学习数据，" +
                                "不能直接删除文件；想释放空间可删除" +
                                "旧会话后到回收站彻底删除。",
                        )
                    } else if (category.key == "other") {
                        DataPolicyNote(
                            "包含资料库保存的副本等应用文件，不能直接" +
                                "清理；删除对应资料后会自动减少。",
                        )
                    }
                }
                PHairline()
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Text("缓存自动清理", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    OptionChips(
        options = listOf(
            "0" to "关闭",
            "3" to "3 天",
            "7" to "7 天",
            "30" to "30 天",
        ),
        selected = prefs.cacheAutoCleanDays.toString(),
        onSelect = { value ->
            viewModel.updatePrefs {
                it.copy(cacheAutoCleanDays = value.toInt())
            }
        },
    )
    DataPolicyNote("应用启动时自动删除超过期限的缓存文件，不影响学习数据。")
    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIconChip(
            kind = PIconKind.Database,
            color = scheme.wrongColor,
            size = 32.dp,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "回收站中有 ${storage.trashCount} 项",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "回收站内容仍占用空间，彻底删除后才会释放。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onOpenTrash) { Text("去回收站") }
    }

    clearTarget?.let { (clearKey, label) ->
        AlertDialog(
            onDismissRequest = { clearTarget = null },
            title = { Text("清理$label？") },
            text = {
                Text(
                    when (clearKey) {
                        "cache" ->
                            "将删除全部缓存文件（更新包、临时文件等），" +
                                "不影响会话与学习数据，需要时会自动" +
                                "重新生成。"
                        "generated" ->
                            "将删除模型生成的文件与图片。消息里引用" +
                                "这些文件的地方将无法再打开原文件。"
                        else ->
                            "将删除你添加的图片与附件文件。消息中的" +
                                "图片将无法显示，只保留文件名提示。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearStorageCategory(clearKey)
                        clearTarget = null
                    },
                ) {
                    Text(
                        "清理",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { clearTarget = null }) {
                    Text("取消")
                }
            },
        )
    }
}

// ---------------------------------------------------------------------
// 回收站
// ---------------------------------------------------------------------

/** 单组最多渲染条数（本区是 LazyColumn 的一个条目，防整页重组）。 */
private const val TRASH_GROUP_LIMIT = 50

private data class TrashPurgeTarget(
    val kind: String,
    val id: Long,
    val title: String,
)

@Composable
internal fun TrashSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
) {
    val trashSessions by viewModel.trashSessions.collectAsState()
    val trashSources by viewModel.trashSources.collectAsState()
    val trashWrong by viewModel.trashWrong.collectAsState()
    val trashCards by viewModel.trashCards.collectAsState()
    val trashDecks by viewModel.trashDecks.collectAsState()
    val dataBusy by viewModel.dataBusy.collectAsState()
    val dataStatus by viewModel.dataStatus.collectAsState()
    var purgeTarget by remember { mutableStateOf<TrashPurgeTarget?>(null) }
    var showEmptyConfirm by remember { mutableStateOf(false) }
    val total = trashSessions.size + trashSources.size +
        trashWrong.size + trashCards.size + trashDecks.size

    Text("回收站保留时间", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    OptionChips(
        options = listOf(
            "7" to "7 天",
            "30" to "30 天",
            "90" to "90 天",
            "0" to "永不",
        ),
        selected = prefs.trashRetentionDays.toString(),
        onSelect = { value ->
            viewModel.updatePrefs {
                it.copy(trashRetentionDays = value.toInt())
            }
        },
    )
    DataPolicyNote(
        if (prefs.trashRetentionDays > 0) {
            "删除的会话、资料、错题、闪卡与讲义先进入回收站，" +
                "${prefs.trashRetentionDays} 天后在应用启动时自动" +
                "彻底删除；期间可随时恢复。"
        } else {
            "回收站内容永不自动删除，只能手动彻底删除或清空。"
        },
    )
    if (dataBusy || dataStatus?.isNotBlank() == true) {
        Spacer(Modifier.height(8.dp))
        DataPolicyStatusRow(busy = dataBusy, text = dataStatus.orEmpty())
    }
    Spacer(Modifier.height(12.dp))
    if (total == 0) {
        DataPolicyNote("回收站是空的。删除的会话、资料、错题、闪卡与讲义会先到这里。")
    } else {
        if (trashSessions.isNotEmpty()) {
            TrashGroupHeader(
                icon = PIconKind.Message,
                title = "会话",
                count = trashSessions.size,
            )
            trashSessions.take(TRASH_GROUP_LIMIT).forEach { session ->
                key("trash-session-" + session.id) {
                    TrashItemRow(
                        title = session.title.ifBlank { "无标题会话" },
                        deletedAt = session.deletedAt,
                        busy = dataBusy,
                        onRestore = {
                            viewModel.restoreTrashSession(session.id)
                        },
                        onPurge = {
                            purgeTarget = TrashPurgeTarget(
                                kind = "session",
                                id = session.id,
                                title = session.title
                                    .ifBlank { "无标题会话" },
                            )
                        },
                    )
                }
            }
            TrashOverflowNote(trashSessions.size)
        }
        if (trashSources.isNotEmpty()) {
            TrashGroupHeader(
                icon = PIconKind.Sources,
                title = "资料",
                count = trashSources.size,
            )
            trashSources.take(TRASH_GROUP_LIMIT).forEach { source ->
                key("trash-source-" + source.id) {
                    TrashItemRow(
                        title = source.title.ifBlank { "无标题资料" },
                        deletedAt = source.deletedAt,
                        busy = dataBusy,
                        onRestore = {
                            viewModel.restoreTrashSource(source.id)
                        },
                        onPurge = {
                            purgeTarget = TrashPurgeTarget(
                                kind = "source",
                                id = source.id,
                                title = source.title
                                    .ifBlank { "无标题资料" },
                            )
                        },
                    )
                }
            }
            TrashOverflowNote(trashSources.size)
        }
        if (trashWrong.isNotEmpty()) {
            TrashGroupHeader(
                icon = PIconKind.WrongMark,
                title = "错题",
                count = trashWrong.size,
            )
            trashWrong.take(TRASH_GROUP_LIMIT).forEach { wrong ->
                key("trash-wrong-" + wrong.id) {
                    TrashItemRow(
                        title = wrong.question.ifBlank { "无题干错题" },
                        deletedAt = wrong.deletedAt,
                        busy = dataBusy,
                        onRestore = {
                            viewModel.restoreTrashWrong(wrong.id)
                        },
                        onPurge = {
                            purgeTarget = TrashPurgeTarget(
                                kind = "wrong",
                                id = wrong.id,
                                title = wrong.question
                                    .ifBlank { "无题干错题" },
                            )
                        },
                    )
                }
            }
            TrashOverflowNote(trashWrong.size)
        }
        if (trashCards.isNotEmpty()) {
            TrashGroupHeader(
                icon = PIconKind.Cards,
                title = "闪卡",
                count = trashCards.size,
            )
            trashCards.take(TRASH_GROUP_LIMIT).forEach { card ->
                key("trash-card-" + card.id) {
                    TrashItemRow(
                        title = card.front.ifBlank { "无正面闪卡" },
                        deletedAt = card.deletedAt,
                        busy = dataBusy,
                        onRestore = {
                            viewModel.restoreTrashCard(card.id)
                        },
                        onPurge = {
                            purgeTarget = TrashPurgeTarget(
                                kind = "card",
                                id = card.id,
                                title = card.front
                                    .ifBlank { "无正面闪卡" },
                            )
                        },
                    )
                }
            }
            TrashOverflowNote(trashCards.size)
        }
        if (trashDecks.isNotEmpty()) {
            TrashGroupHeader(
                icon = PIconKind.Book,
                title = "讲义",
                count = trashDecks.size,
            )
            trashDecks.take(TRASH_GROUP_LIMIT).forEach { deck ->
                key("trash-deck-" + deck.id) {
                    TrashItemRow(
                        title = deck.title.ifBlank { "未命名讲义" },
                        deletedAt = deck.deletedAt,
                        busy = dataBusy,
                        onRestore = {
                            viewModel.restoreTrashDeck(deck.id)
                        },
                        onPurge = {
                            purgeTarget = TrashPurgeTarget(
                                kind = "deck",
                                id = deck.id,
                                title = deck.title.ifBlank { "未命名讲义" },
                            )
                        },
                    )
                }
            }
            TrashOverflowNote(trashDecks.size)
        }
        Spacer(Modifier.height(12.dp))
        PGhostButton(
            text = "清空回收站（共 $total 项）",
            onClick = { showEmptyConfirm = true },
            enabled = !dataBusy,
            danger = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    purgeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { purgeTarget = null },
            title = { Text("彻底删除？") },
            text = {
                Text(
                    "「${target.title}」将被彻底删除，无法恢复。" +
                        "如需保留，请取消后点「恢复」。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (target.kind) {
                            "session" ->
                                viewModel.purgeTrashSession(target.id)
                            "source" ->
                                viewModel.purgeTrashSource(target.id)
                            "wrong" ->
                                viewModel.purgeTrashWrong(target.id)
                            "deck" ->
                                viewModel.purgeTrashDeck(target.id)
                            else -> viewModel.purgeTrashCard(target.id)
                        }
                        purgeTarget = null
                    },
                ) {
                    Text(
                        "彻底删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { purgeTarget = null }) {
                    Text("取消")
                }
            },
        )
    }
    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            title = { Text("清空回收站？") },
            text = {
                Text(
                    "回收站中的 $total 项（会话、资料、错题、闪卡、讲义）" +
                        "将被全部彻底删除，无法恢复。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.emptyTrash()
                        showEmptyConfirm = false
                    },
                ) {
                    Text(
                        "全部彻底删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun TrashGroupHeader(
    icon: PIconKind,
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIconChip(
            kind = icon,
            color = MaterialTheme.colorScheme.wrongColor,
            size = 28.dp,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        PBadge("$count 项", MaterialTheme.colorScheme.wrongColor)
    }
}

@Composable
private fun TrashItemRow(
    title: String,
    deletedAt: Long,
    busy: Boolean,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "删除于 " + formatDataTime(deletedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRestore, enabled = !busy) {
                Text("恢复")
            }
            TextButton(onClick = onPurge, enabled = !busy) {
                Text(
                    "彻底删除",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        PHairline()
    }
}

@Composable
private fun TrashOverflowNote(count: Int) {
    if (count > TRASH_GROUP_LIMIT) {
        DataPolicyNote(
            "仅显示最近删除的 $TRASH_GROUP_LIMIT 项，" +
                "还有 ${count - TRASH_GROUP_LIMIT} 项未显示；" +
                "处理完上面的后会继续显示。",
        )
    }
}

// ---------------------------------------------------------------------
// 数据制度（会话自动过期）
// ---------------------------------------------------------------------

@Composable
internal fun DataPolicyRulesSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
) {
    var showHardConfirm by remember { mutableStateOf(false) }

    DataPolicySubTitle(icon = PIconKind.Clock, title = "数据制度")
    Spacer(Modifier.height(8.dp))
    Text(
        "新会话自动过期（默认）",
        style = MaterialTheme.typography.titleSmall,
    )
    Spacer(Modifier.height(8.dp))
    OptionChips(
        options = listOf(
            "0" to "关闭",
            "1" to "1 天",
            "7" to "7 天",
            "30" to "30 天",
        ),
        selected = prefs.autoDeleteDefaultDays.toString(),
        onSelect = { value ->
            viewModel.updatePrefs {
                it.copy(autoDeleteDefaultDays = value.toInt())
            }
        },
    )
    DataPolicyNote(
        "只作为新建会话的默认值：会话在期限内没有新消息" +
            "（按最后更新时间算）就会到期处理。已有会话保持各自" +
            "的设置，不受这里影响。",
    )
    SwitchRow(
        label = "到期直接彻底删除",
        description = if (prefs.autoDeleteHard) {
            "已开启：会话到期将直接彻底删除，不进回收站，无法恢复"
        } else {
            "关闭时会话到期先移入回收站，保留期内可恢复"
        },
        checked = prefs.autoDeleteHard,
        onCheckedChange = { checked ->
            if (checked) {
                showHardConfirm = true
            } else {
                viewModel.updatePrefs { it.copy(autoDeleteHard = false) }
            }
        },
    )
    if (prefs.autoDeleteHard) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIcon(
                kind = PIconKind.Shield,
                color = MaterialTheme.colorScheme.error,
                size = 18.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "警告：到期会话将被直接彻底删除、不进回收站，" +
                    "删除后无法恢复。重要会话请及时备份或关闭其" +
                    "自动过期。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (showHardConfirm) {
        AlertDialog(
            onDismissRequest = { showHardConfirm = false },
            title = { Text("开启到期彻底删除？") },
            text = {
                Text(
                    "开启后，会话一到期就会被直接彻底删除，不进" +
                        "回收站，也无法恢复。确定要开启吗？",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updatePrefs {
                            it.copy(autoDeleteHard = true)
                        }
                        showHardConfirm = false
                    },
                ) {
                    Text(
                        "开启",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showHardConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

// ---------------------------------------------------------------------
// 应用锁与隐私
// ---------------------------------------------------------------------

@Composable
internal fun AppLockSettingsContent(
    viewModel: PlenaraViewModel,
    prefs: AppPreferences,
) {
    // "set" 设置/修改 PIN；"disable" 验 PIN 后关闭。
    var pinDialogMode by remember { mutableStateOf<String?>(null) }

    DataPolicySubTitle(icon = PIconKind.Lock, title = "应用锁与隐私")
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (prefs.appLockEnabled) {
                    "应用锁已启用"
                } else {
                    "应用锁未启用"
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "打开应用或从后台返回时需要解锁，防止他人翻看" +
                    "学习记录。PIN 只保存加密哈希，不保存明文。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        PBadge(
            if (prefs.appLockEnabled) "已启用" else "未启用",
            if (prefs.appLockEnabled) {
                MaterialTheme.colorScheme.successColor
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PPrimaryButton(
            text = if (prefs.appLockEnabled) "修改 PIN" else "设置 PIN 并启用",
            onClick = { pinDialogMode = "set" },
            modifier = Modifier.weight(1f),
        )
        if (prefs.appLockEnabled) {
            PGhostButton(
                text = "关闭应用锁",
                onClick = { pinDialogMode = "disable" },
                danger = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("后台超时重新锁定", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    OptionChips(
        options = listOf(
            "0" to "立即",
            "1" to "1 分钟",
            "5" to "5 分钟",
        ),
        selected = prefs.appLockTimeoutMinutes.toString(),
        onSelect = { value ->
            viewModel.updatePrefs {
                it.copy(appLockTimeoutMinutes = value.toInt())
            }
        },
    )
    DataPolicyNote("切到后台超过该时间后，返回应用需要重新解锁。")
    SwitchRow(
        label = "生物识别解锁",
        description = "解锁时优先调用系统生物识别（指纹 / 面容）；" +
            "不可用或识别失败时降级为系统锁屏凭据，仍可改用" +
            "应用 PIN 解锁",
        checked = prefs.appLockBiometric,
        onCheckedChange = { checked ->
            viewModel.updatePrefs { it.copy(appLockBiometric = checked) }
        },
    )
    SwitchRow(
        label = "禁止截图与录屏",
        description = "开启后应用内无法截图、录屏，最近任务里的" +
            "预览也会变空白；需要截图反馈问题时请先关闭",
        checked = prefs.flagSecureEnabled,
        onCheckedChange = { checked ->
            viewModel.updatePrefs { it.copy(flagSecureEnabled = checked) }
        },
    )

    when (pinDialogMode) {
        "set" -> SetPinDialog(
            isChange = prefs.appLockEnabled,
            onDismiss = { pinDialogMode = null },
            onConfirm = { pin, onResult ->
                viewModel.setAppLockPin(pin) { ok ->
                    if (ok) pinDialogMode = null
                    onResult(ok)
                }
            },
        )
        "disable" -> DisableAppLockDialog(
            onDismiss = { pinDialogMode = null },
            onConfirm = { pin, onResult ->
                viewModel.disableAppLock(pin) { ok ->
                    if (ok) pinDialogMode = null
                    onResult(ok)
                }
            },
        )
    }
}

@Composable
private fun SetPinDialog(
    isChange: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, (Boolean) -> Unit) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text(if (isChange) "修改 PIN" else "设置 PIN") },
        text = {
            Column {
                Text(
                    "PIN 为 4–8 位数字。请牢记：应用不保存明文 PIN，" +
                        "忘记后将无法通过 PIN 解锁。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                key("app-lock-pin") {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { input ->
                            pin = input.filter { it.isDigit() }.take(8)
                            error = ""
                        },
                        label = { Text("PIN（4–8 位数字）") },
                        singleLine = true,
                        visualTransformation =
                            PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                key("app-lock-pin-repeat") {
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = { input ->
                            repeat = input.filter { it.isDigit() }.take(8)
                            error = ""
                        },
                        label = { Text("再次输入 PIN") },
                        singleLine = true,
                        visualTransformation =
                            PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error.isNotBlank()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    error = when {
                        pin.length !in 4..8 -> "PIN 需为 4–8 位数字。"
                        pin != repeat -> "两次输入不一致，请重新输入。"
                        else -> ""
                    }
                    if (error.isEmpty() && !submitting) {
                        submitting = true
                        onConfirm(pin) { ok ->
                            submitting = false
                            if (!ok) error = "设置失败，请重试。"
                        }
                    }
                },
                enabled = !submitting,
            ) { Text(if (submitting) "保存中…" else "保存") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !submitting,
            ) { Text("取消") }
        },
    )
}

@Composable
private fun DisableAppLockDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, (Boolean) -> Unit) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("关闭应用锁") },
        text = {
            Column {
                Text(
                    "输入当前 PIN 确认关闭。关闭后打开应用将不再" +
                        "需要解锁。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                key("app-lock-disable-pin") {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { input ->
                            pin = input.filter { it.isDigit() }.take(8)
                            error = ""
                        },
                        label = { Text("当前 PIN") },
                        singleLine = true,
                        visualTransformation =
                            PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error.isNotBlank()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (pin.isEmpty()) {
                        error = "请输入当前 PIN。"
                    } else if (!submitting) {
                        submitting = true
                        error = ""
                        onConfirm(pin) { ok ->
                            submitting = false
                            if (!ok) error = "PIN 不正确，请重新输入。"
                        }
                    }
                },
                enabled = !submitting,
            ) { Text(if (submitting) "验证中…" else "关闭应用锁") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !submitting,
            ) { Text("取消") }
        },
    )
}

// ---------------------------------------------------------------------
// 共用小组件与格式化
// ---------------------------------------------------------------------

@Composable
private fun DataPolicySubTitle(icon: PIconKind, title: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIconChip(
            kind = icon,
            color = MaterialTheme.colorScheme.sourcesColor,
            size = 28.dp,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun DataPolicyNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun DataPolicyStatusRow(busy: Boolean, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
        } else {
            PIcon(
                kind = PIconKind.Check,
                color = MaterialTheme.colorScheme.primary,
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text.ifBlank { "处理中…" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
    }
}

/** SAF 文件夹 URI 的可读名（取末段并解码），解析失败回退原文。 */
private fun backupFolderLabel(treeUri: String): String {
    if (treeUri.isBlank()) return "未选择"
    val segment = runCatching {
        Uri.parse(treeUri).lastPathSegment
    }.getOrNull()
    val decoded = segment?.let {
        runCatching { Uri.decode(it) }.getOrDefault(it)
    }
    val name = decoded
        ?.substringAfterLast(':')
        ?.substringAfterLast('/')
        ?.takeIf { it.isNotBlank() }
    return name ?: "已选择文件夹"
}

private fun formatDataBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L ->
        String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(
        Locale.US,
        "%.2f GB",
        bytes / (1024.0 * 1024.0 * 1024.0),
    )
}

private fun formatDataTime(millis: Long): String {
    if (millis <= 0L) return "未知时间"
    return SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA)
        .format(Date(millis))
}
