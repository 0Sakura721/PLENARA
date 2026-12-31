package com.plenara.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.DEFAULT_SUMMARY_PROMPT
import com.plenara.app.data.HeaderEntry
import com.plenara.app.data.KeyEntry
import com.plenara.app.data.KeystoreCrypto
import com.plenara.app.data.ModelParamSettings
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.ProviderTemplates
import com.plenara.app.data.ThinkingRule
import com.plenara.app.data.matchThinkingRule
import com.plenara.app.data.modelList
import com.plenara.app.data.ModelParamSettings
import com.plenara.app.data.normalizeBaseUrl
import com.plenara.app.data.providerProfileFromStoredJson
import com.plenara.app.data.toStoredJson
import com.plenara.app.data.resolvedChatUrl
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONObject

private const val NEW_CONFIG_TARGET = "__new_config__"

/**
 * v0.19 rotation/process-death saver for the config draft: the
 * stored JSON form (keys stay Keystore-encrypted, never plaintext)
 * round-trips the whole profile. Plaintext key inputs are NOT
 * saved anywhere — they must be retyped after rotation, by design.
 */
private val ProviderProfileSaver =
    Saver<androidx.compose.runtime.MutableState<ProviderProfile>, String>(
        save = { it.value.toStoredJson().toString() },
        restore = { json ->
            mutableStateOf(
                runCatching {
                    providerProfileFromStoredJson(
                        JSONObject(json),
                        ModelParamSettings(),
                    )
                }.getOrNull() ?: defaultNewProfile(),
            )
        },
    )

/** Nullable-baseline variant: "" means no baseline (new draft). */
private val NullableProfileSaver =
    Saver<androidx.compose.runtime.MutableState<ProviderProfile?>, String>(
        save = { it.value?.toStoredJson()?.toString().orEmpty() },
        restore = { json ->
            mutableStateOf(
                if (json.isEmpty()) {
                    null
                } else {
                    runCatching {
                        providerProfileFromStoredJson(
                            JSONObject(json),
                            ModelParamSettings(),
                        )
                    }.getOrNull()
                },
            )
        },
    )

/** A fresh config prefilled from the DeepSeek Flash template. */
private fun defaultNewProfile(): ProviderProfile {
    val template = ProviderTemplates.byId("deepseek")
    return ProviderProfile(
        id = UUID.randomUUID().toString(),
        name = "深度求索 Flash",
        baseUrl = template.baseUrl,
        model = template.defaultModel,
        providerId = template.id,
    )
}

private fun thinkingLevelLabel(level: String): String = when (level) {
    "off" -> "关"
    "low" -> "低"
    "max" -> "最高"
    else -> "高"
}

private fun formatDouble(value: Double): String =
    String.format(Locale.US, "%.2f", value)

/** Last 4 characters of a stored key, for masked display only. */
private fun maskedLast4(encryptedKey: String): String? =
    encryptedKey.takeIf { it.isNotBlank() }
        ?.let { KeystoreCrypto.decrypt(it) }
        ?.takeLast(4)

/**
 * Operit-style model configuration section (v0.6.0): pick a named config,
 * edit a local draft across grouped cards, then save explicitly. Keys are
 * only ever shown masked (last 4) and are never logged.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelConfigSection(viewModel: PlenaraViewModel, prefs: AppPreferences) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val connectionState by viewModel.connectionState.collectAsState()
    val fetchedModels by viewModel.modelList.collectAsState()
    val balanceState by viewModel.balanceState.collectAsState()

    // Draft editing state. The initial draft is the active config, or a
    // prefilled DeepSeek Flash template when nothing is saved yet (which
    // also covers the brief moment before preferences load: an untouched
    // auto-created draft is swapped for the real active config below).
    val initialProfile = remember { prefs.activeProfile() }
    // v0.19: draft/baseline/flags survive rotation and process
    // death via rememberSaveable (stored-JSON saver above). The
    // prefs-sync effect below only merges secret/status fields
    // into a restored draft, never clobbers edits.
    var draft by rememberSaveable(stateSaver = ProviderProfileSaver) {
        mutableStateOf(initialProfile ?: defaultNewProfile())
    }
    var baseline by rememberSaveable(stateSaver = NullableProfileSaver) {
        mutableStateOf(initialProfile)
    }
    var isNewDraft by rememberSaveable {
        mutableStateOf(initialProfile == null)
    }
    var autoNewDraft by rememberSaveable {
        mutableStateOf(initialProfile == null)
    }
    var apiKeyInput by remember { mutableStateOf("") }
    var poolKeyInputs by remember {
        mutableStateOf<Map<String, String>>(emptyMap())
    }
    var localMessage by remember { mutableStateOf<String?>(null) }
    var importExportMessage by remember { mutableStateOf<String?>(null) }

    var pendingSwitch by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var renameInput by rememberSaveable { mutableStateOf("") }
    var showModelPicker by rememberSaveable { mutableStateOf(false) }
    var includeKeys by rememberSaveable { mutableStateOf(false) }
    var pendingExportWarning by remember { mutableStateOf<String?>(null) }
    val pendingFileExport = remember {
        mutableStateOf<Pair<Boolean, String?>?>(null)
    }

    var contextExpanded by rememberSaveable { mutableStateOf(false) }
    var summaryExpanded by rememberSaveable { mutableStateOf(false) }
    var thinkingExpanded by rememberSaveable { mutableStateOf(false) }
    var paramsExpanded by rememberSaveable { mutableStateOf(false) }
    var headersExpanded by rememberSaveable { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    // v0.10.1: below-fold cards compose one frame after entry so the
    // tap that opened this page is never blocked by the whole form.
    var belowFoldReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        belowFoldReady = true
    }

    val dirty = baseline == null || draft != baseline ||
        apiKeyInput.isNotBlank() ||
        poolKeyInputs.values.any { it.isNotBlank() }
    val savedProfile = prefs.profiles.firstOrNull { it.id == draft.id }
    val isActive = savedProfile != null && draft.id == prefs.activeProfileId
    val extraBodyError = remember(draft.advanced.extraBodyJson) {
        val raw = draft.advanced.extraBodyJson.trim()
        when {
            raw.isEmpty() -> null
            runCatching { JSONObject(raw) }.isSuccess -> null
            else -> "Extra Body 必须是合法的 JSON 对象，或留空。"
        }
    }
    val canSave = dirty && draft.name.isNotBlank() &&
        draft.baseUrl.isNotBlank() && draft.model.isNotBlank() &&
        extraBodyError == null

    fun loadDraft(profile: ProviderProfile, isNew: Boolean, auto: Boolean = false) {
        draft = profile
        baseline = if (isNew) null else profile
        isNewDraft = isNew
        autoNewDraft = auto
        apiKeyInput = ""
        poolKeyInputs = emptyMap()
        localMessage = null
    }

    fun doSwitch(target: String) {
        if (target == NEW_CONFIG_TARGET) {
            loadDraft(defaultNewProfile(), isNew = true)
        } else {
            prefs.profiles.firstOrNull { it.id == target }
                ?.let { loadDraft(it, isNew = false) }
        }
    }

    fun requestSwitch(target: String) {
        if (target == draft.id && !isNewDraft) return
        if (dirty) pendingSwitch = target else doSwitch(target)
    }

    fun updateDraft(transform: (ProviderProfile) -> ProviderProfile) {
        draft = transform(draft)
        autoNewDraft = false
    }

    fun saveDraft() {
        val pruned = draft.copy(
            name = draft.name.trim(),
            baseUrl = normalizeBaseUrl(draft.baseUrl),
            model = draft.model.trim(),
            customHeaders = draft.customHeaders.filter { it.name.isNotBlank() },
            keyPool = draft.keyPool.filter { entry ->
                entry.encryptedKey.isNotBlank() ||
                    !poolKeyInputs[entry.id].isNullOrBlank()
            },
        )
        viewModel.saveConfig(
            pruned,
            apiKeyInput.trim(),
            pruned.keyPool.map { poolKeyInputs[it.id] },
        )
        draft = pruned
        baseline = pruned
        isNewDraft = false
        autoNewDraft = false
        apiKeyInput = ""
        poolKeyInputs = emptyMap()
        localMessage = "配置已保存"
    }

    // Keep the draft in step with the stored config without clobbering
    // edits: adopt the real active config over an untouched auto-created
    // draft, sync secret/status fields after saves and background updates
    // (key-pool counts, tool-call fallback), and move on after a delete.
    LaunchedEffect(prefs.profiles, prefs.activeProfileId) {
        val saved = prefs.profiles.firstOrNull { it.id == draft.id }
        val pristineAutoNew = autoNewDraft && isNewDraft &&
            apiKeyInput.isBlank() &&
            poolKeyInputs.values.all { it.isBlank() } &&
            draft.copy(id = "") == defaultNewProfile().copy(id = "")
        when {
            pristineAutoNew && prefs.profiles.isNotEmpty() -> {
                prefs.activeProfile()?.let { loadDraft(it, isNew = false) }
            }
            saved != null -> {
                fun mergePool(
                    entries: List<KeyEntry>,
                ): List<KeyEntry> = entries.map { entry ->
                    saved.keyPool.firstOrNull { it.id == entry.id }
                        ?.let { stored ->
                            entry.copy(
                                encryptedKey = stored.encryptedKey,
                                requestCount = stored.requestCount,
                                lastStatus = stored.lastStatus,
                            )
                        } ?: entry
                }
                val fallbackChanged = baseline != null &&
                    saved.toolCallFallback != baseline!!.toolCallFallback
                val mergedDraftPool = mergePool(draft.keyPool)
                if (mergedDraftPool != draft.keyPool ||
                    saved.encryptedKey != draft.encryptedKey ||
                    fallbackChanged
                ) {
                    draft = draft.copy(
                        encryptedKey = saved.encryptedKey,
                        keyPool = mergedDraftPool,
                        toolCallFallback = if (fallbackChanged) {
                            saved.toolCallFallback
                        } else {
                            draft.toolCallFallback
                        },
                    )
                    baseline = baseline?.copy(
                        encryptedKey = saved.encryptedKey,
                        keyPool = mergePool(baseline!!.keyPool),
                        toolCallFallback = if (fallbackChanged) {
                            saved.toolCallFallback
                        } else {
                            baseline!!.toolCallFallback
                        },
                    )
                }
            }
            !isNewDraft -> {
                val next = prefs.activeProfile()
                if (next != null) {
                    loadDraft(next, isNew = false)
                } else {
                    loadDraft(defaultNewProfile(), isNew = true, auto = true)
                }
            }
        }
    }

    val ioScope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val pending = pendingFileExport.value
        pendingFileExport.value = null
        if (uri != null && pending != null) {
            viewModel.exportConfigs(pending.first, pending.second) { json ->
              ioScope.launch(Dispatchers.IO) {
                importExportMessage = try {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    }
                    "配置已导出到所选文件"
                } catch (e: Exception) {
                    "导出失败：${e.message ?: e.javaClass.simpleName}"
                }
              }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
          ioScope.launch(Dispatchers.IO) {
            val text = try {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
            } catch (e: Exception) {
                null
            }
            if (text.isNullOrBlank()) {
                importExportMessage = "导入失败：读不到文件内容"
            } else {
                viewModel.importConfigs(text) { message ->
                    importExportMessage = message
                }
            }
          }
        }
    }

    fun doExport(action: String) {
        when (action) {
            "share" -> viewModel.exportConfigs(includeKeys, draft.id) { json ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "COGNARA 模型配置：${draft.name}")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                context.startActivity(
                    Intent.createChooser(shareIntent, "分享模型配置"),
                )
                importExportMessage = "已打开分享面板"
            }
            "current" -> {
                pendingFileExport.value = includeKeys to draft.id
                val safeName = draft.name.replace(
                    Regex("[^A-Za-z0-9\\u4e00-\\u9fa5_-]"),
                    "_",
                ).ifBlank { "config" }
                exportLauncher.launch("plenara-config-$safeName.json")
            }
            else -> {
                pendingFileExport.value = includeKeys to null
                exportLauncher.launch("plenara-configs.json")
            }
        }
    }

    fun requestExport(action: String) {
        if (includeKeys) pendingExportWarning = action else doExport(action)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // ---- 1. 选择模型配置 ----
        McCard(title = "选择模型配置",
            icon = PIconKind.Sliders) {
            Text(
                "COGNARA 使用你自己的密钥，连接任意兼容 OpenAI 接口的服务商。" +
                    "每套配置独立保存端点、模型、参数与密钥；密钥经系统密钥库" +
                    "加密，只保存在本机，只发送给你填写的接口地址。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            var configMenuExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { configMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PIconChip(kind = PIconKind.Model,
                        color = providerBrandColor(draft.providerId),
                        size = 38.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                draft.name.ifBlank { "未命名配置" },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val badge = when {
                                isNewDraft -> "未保存"
                                isActive -> "当前"
                                else -> null
                            }
                            if (badge != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (draft.hasKey ||
                                            draft.keyPool.any { it.hasKey }
                                        ) {
                                            Color(0xFF3FA46A)
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                ProviderTemplates.byId(draft.providerId).name +
                                    " · " +
                                    draft.modelList().joinToString("、")
                                        .ifBlank { "尚未填写模型" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Text("▾", style = MaterialTheme.typography.titleMedium)
                }
                DropdownMenu(
                    expanded = configMenuExpanded,
                    onDismissRequest = { configMenuExpanded = false },
                    modifier = Modifier.fillMaxWidth(0.88f),
                ) {
                    if (prefs.profiles.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("暂无已保存配置") },
                            onClick = { configMenuExpanded = false },
                            enabled = false,
                        )
                    }
                    prefs.profiles.forEach { profile ->
                        DropdownMenuItem(
                            leadingIcon = {
                                PIconChip(kind = PIconKind.Model,
                                    color = providerBrandColor(profile.providerId),
                                    size = 32.dp,
                                )
                            },
                            text = {
                                Column {
                                    Text(profile.name)
                                    Text(
                                        profile.modelList().joinToString("、")
                                            .ifBlank { profile.baseUrl },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            },
                            trailingIcon = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (profile.hasKey ||
                                                    profile.keyPool.any { it.hasKey }
                                                ) {
                                                    Color(0xFF3FA46A)
                                                } else {
                                                    MaterialTheme.colorScheme.error
                                                },
                                            ),
                                    )
                                    if (profile.id == prefs.activeProfileId) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "当前",
                                            style = MaterialTheme.typography
                                                .labelSmall,
                                            color = MaterialTheme.colorScheme
                                                .primary,
                                        )
                                    }
                                }
                            },
                            onClick = {
                                configMenuExpanded = false
                                requestSwitch(profile.id)
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = draft.name,
                onValueChange = { value ->
                    updateDraft { it.copy(name = value) }
                },
                label = { Text("配置名称") },
                placeholder = { Text("例如：我的 DeepSeek") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TextButton(onClick = { requestSwitch(NEW_CONFIG_TARGET) }) {
                    Text("+ 新建")
                }
                TextButton(
                    onClick = {
                        renameInput = draft.name
                        showRename = true
                    },
                ) { Text("重命名") }
                TextButton(
                    onClick = {
                        viewModel.duplicateProfile(draft.id)
                        localMessage = "已复制配置，在上方列表中选择副本"
                    },
                    enabled = savedProfile != null,
                ) { Text("复制") }
                TextButton(
                    onClick = {
                        viewModel.setActiveProfile(draft.id)
                        localMessage = "已设为当前配置"
                    },
                    enabled = savedProfile != null && !isActive,
                ) { Text("设为默认") }
                TextButton(
                    onClick = { showDeleteConfirm = true },
                    enabled = savedProfile != null,
                ) {
                    Text(
                        "删除",
                        color = if (savedProfile != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { saveDraft() },
                    enabled = canSave,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (dirty) "保存配置 ●" else "保存配置")
                }
                OutlinedButton(
                    onClick = {
                        viewModel.testConnection(draft, apiKeyInput.trim())
                    },
                    enabled = draft.baseUrl.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("测试连接") }
            }
            Text(
                when {
                    extraBodyError != null -> extraBodyError
                    draft.name.isBlank() -> "先给配置起个名字再保存。"
                    draft.baseUrl.isBlank() -> "先填写 API 端点再保存。"
                    draft.model.isBlank() -> "先填写模型名称再保存。"
                    dirty -> "有未保存的修改，点「保存配置」后生效。"
                    else -> "修改会先留在草稿里，点「保存配置」后生效。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (extraBodyError != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 6.dp),
            )
            connectionState?.let { state ->
                Text(
                    state,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            localMessage?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // ---- 2. API 设置 ----
        McCard(title = "API 设置",
            icon = PIconKind.Key) {
            val template = ProviderTemplates.byId(draft.providerId)
            McDropdown(
                label = "API 提供商",
                selectedText = template.name,
                options = ProviderTemplates.ALL.map { it.id to it.name },
                onSelect = { providerId ->
                    val picked = ProviderTemplates.byId(providerId)
                    updateDraft { current ->
                        current.copy(
                            providerId = picked.id,
                            baseUrl = picked.baseUrl.ifBlank { current.baseUrl },
                            model = if (current.model.isBlank()) {
                                picked.defaultModel
                            } else {
                                current.model
                            },
                            name = current.name.ifBlank { picked.name },
                        )
                    }
                },
            )
            if (template.note.isNotBlank()) {
                Text(
                    template.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = draft.baseUrl,
                onValueChange = { value ->
                    updateDraft { it.copy(baseUrl = value) }
                },
                label = { Text("API 端点") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val endpointOptions = remember(prefs.endpointHistory) {
                (prefs.endpointHistory +
                    ProviderTemplates.ALL.map { it.baseUrl })
                    .filter { it.isNotBlank() }
                    .distinct()
            }
            if (endpointOptions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                McDropdown(
                    label = "历史 / 预设端点",
                    selectedText = "点选填入端点",
                    options = endpointOptions.map { it to it },
                    onSelect = { endpoint ->
                        updateDraft { current ->
                            current.copy(
                                baseUrl = endpoint,
                                providerId = ProviderTemplates
                                    .inferId(endpoint),
                            )
                        }
                    },
                )
            }
            if (draft.baseUrl.isNotBlank()) {
                Text(
                    "实际请求：POST ${resolvedChatUrl(draft.baseUrl)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            val savedKeyLast4 = remember(draft.encryptedKey) {
                maskedLast4(draft.encryptedKey)
            }
            McKeyInput(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = if (draft.hasKey) {
                    "API 密钥（已保存，留空保持不变）"
                } else {
                    "API 密钥"
                },
                placeholder = "sk-…",
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        val pasted = clipboard.getText()?.text?.trim()
                        if (!pasted.isNullOrEmpty()) {
                            apiKeyInput = pasted
                        } else {
                            localMessage = "剪贴板里没有可粘贴的文本"
                        }
                    },
                ) { Text("粘贴") }
                TextButton(
                    onClick = { apiKeyInput = "" },
                    enabled = apiKeyInput.isNotEmpty(),
                ) { Text("清除输入") }
            }
            Text(
                when {
                    apiKeyInput.isNotBlank() ->
                        "新密钥会在保存配置时经系统密钥库加密存入本机。"
                    savedKeyLast4 != null ->
                        "已保存 ••••$savedKeyLast4，留空保存不会改动它。"
                    draft.hasKey -> "已保存密钥，留空保存不会改动它。"
                    else -> "尚未填写密钥；密钥经系统密钥库加密，只保存在本机。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = draft.model,
                onValueChange = { value ->
                    updateDraft { it.copy(model = value) }
                },
                label = { Text("模型名称") },
                placeholder = { Text("model-name") },
                supportingText = {
                    Text("多个模型用逗号分隔，例如 model-a, model-b")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    showModelPicker = true
                    viewModel.fetchModels(draft, apiKeyInput.trim())
                },
                enabled = draft.baseUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("拉取模型") }
            if (draft.providerId == "deepseek") {
                Spacer(Modifier.height(10.dp))
                Text("DeepSeek 模型", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(DeepSeek.MODEL_FLASH, DeepSeek.MODEL_PRO)
                        .forEach { modelId ->
                            FilterChip(
                                selected = draft.modelList() == listOf(modelId),
                                onClick = {
                                    updateDraft { it.copy(model = modelId) }
                                },
                                label = {
                                    Text(
                                        "${DeepSeek.displayName(modelId)}" +
                                            "（$modelId）",
                                    )
                                },
                            )
                        }
                }
                Text(
                    "Flash 日常学习快而便宜；Pro 难题深度推理。点选会替换" +
                        "模型名称，多模型请在上方输入框里用逗号分隔。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            val retiredModels = draft.modelList()
                .filter { DeepSeek.isRetiredModel(it) }
            if (retiredModels.isNotEmpty() &&
                DeepSeek.isDeepSeek(draft.baseUrl)
            ) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "模型 ${retiredModels.joinToString("、")} 已退役，" +
                        "请切换到新模型。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = {
                        val replaced = draft.modelList().map { modelId ->
                            DeepSeek.replacementFor(modelId) ?: modelId
                        }.joinToString(", ")
                        if (savedProfile != null && !dirty) {
                            viewModel.switchRetiredModel(draft.id)
                            draft = draft.copy(model = replaced)
                            baseline = baseline?.copy(model = replaced)
                        } else {
                            updateDraft { it.copy(model = replaced) }
                        }
                    },
                ) {
                    Text(
                        "一键切换到 " + retiredModels.joinToString("、") {
                            DeepSeek.replacementFor(it) ?: it
                        },
                    )
                }
            }
            if (draft.modelList().size > 1) {
                Spacer(Modifier.height(10.dp))
                Text("多模型模式", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OptionChips(
                    options = listOf(
                        "fallback" to "故障切换",
                        "rotate" to "轮询",
                    ),
                    selected = draft.multiModelMode,
                    onSelect = { value ->
                        updateDraft { it.copy(multiModelMode = value) }
                    },
                )
                Text(
                    if (draft.multiModelMode == "rotate") {
                        "轮询：每次请求轮流使用列表中的模型，分摊限流。"
                    } else {
                        "故障切换：优先用第一个模型，失败时自动换下一个。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "模型支持识图",
                description = "启用后图片直接发送给模型；关闭后图片附件会被拦截",
                checked = draft.visionEnabled,
                onCheckedChange = { checked ->
                    updateDraft { it.copy(visionEnabled = checked) }
                },
            )
            SwitchRow(
                label = "模型支持音频解析",
                description = "启用后音频直接发送给模型解析；关闭后音频附件会被拦截",
                checked = draft.audioEnabled,
                onCheckedChange = { checked ->
                    updateDraft { it.copy(audioEnabled = checked) }
                },
            )
            SwitchRow(
                label = "模型支持视频解析",
                description = "启用后视频直接发送给模型解析；关闭后视频附件会被拦截",
                checked = draft.videoEnabled,
                onCheckedChange = { checked ->
                    updateDraft { it.copy(videoEnabled = checked) }
                },
            )
            val isDeepSeekEndpoint = DeepSeek.isDeepSeek(draft.baseUrl)
            SwitchRow(
                label = "启用 DeepSeek 网络搜索",
                description = if (isDeepSeekEndpoint) {
                    "使用 DeepSeek Responses 端点服务端搜索，回答可带联网信息"
                } else {
                    "使用 DeepSeek Responses 端点服务端搜索；" +
                        "当前端点不是 DeepSeek 官方接口，此项不生效"
                },
                checked = draft.deepSeekSearchEnabled && isDeepSeekEndpoint,
                onCheckedChange = { checked ->
                    updateDraft { it.copy(deepSeekSearchEnabled = checked) }
                },
                enabled = isDeepSeekEndpoint,
            )
            SwitchRow(
                label = "模型支持 ToolCall",
                description = "开启走原生工具调用；关闭用内置块解析机制",
                checked = draft.toolCallEnabled,
                onCheckedChange = { checked ->
                    updateDraft { it.copy(toolCallEnabled = checked) }
                },
            )
            if (draft.toolCallFallback) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已自动回退到内置块解析",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                MaterialTheme.colorScheme.errorContainer,
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            updateDraft {
                                it.copy(
                                    toolCallFallback = false,
                                    toolCallEnabled = true,
                                )
                            }
                        },
                    ) { Text("重置并重试原生 ToolCall") }
                }
            }
        }

        if (!belowFoldReady) {
            Spacer(Modifier.height(720.dp))
        } else {
        // ---- DeepSeek 余额（提供商为 DeepSeek 时） ----
        if (draft.providerId == "deepseek") {
            McCard(title = "DeepSeek 账户余额",
            icon = PIconKind.Wallet) {
                val balance = balanceState
                when {
                    balance == null -> Text(
                        "查询 DeepSeek 账户余额（只查询，不产生费用）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    balance.loading -> Text(
                        "正在查询余额…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    balance.error != null -> Text(
                        balance.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    balance.info != null -> {
                        val info = balance.info
                        Text(
                            "总余额 ${info.totalBalance} ${info.currency}" +
                                "（赠送 ${info.grantedBalance} · " +
                                "充值 ${info.toppedUpBalance}）",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (balance.queriedAt > 0) {
                            Text(
                                "查询于 " + SimpleDateFormat(
                                    "HH:mm:ss",
                                    Locale.getDefault(),
                                ).format(Date(balance.queriedAt)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (!info.isAvailable) {
                            Text(
                                "账户当前不可用（可能余额不足），请到 " +
                                    "DeepSeek 开放平台充值后再继续。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        } else if ((info.totalValue ?: 99.0) < 5.0) {
                            Text(
                                "余额偏低，建议提前充值，避免学习中途中断。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                if (!isActive) {
                    Text(
                        "余额查询针对当前默认配置；把这套配置保存并设为" +
                            "默认后即可查询。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { viewModel.refreshBalance() },
                    enabled = isActive && balanceState?.loading != true,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("查询余额") }
            }
        }

        // ---- 3. 上下文设置 ----
        McCard(
            title = "上下文设置",
            icon = PIconKind.Message,
            expanded = contextExpanded,
            onToggle = { contextExpanded = !contextExpanded },
        ) {
            McIntField(
                label = "最大上下文消息数",
                value = draft.context.maxMessages,
                hint = "0 = 跟随全局（当前 ${prefs.contextLimit} 条）",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            context = it.context.copy(
                                maxMessages = value.coerceAtLeast(0),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            McIntField(
                label = "Token 预算",
                value = draft.context.tokenBudget,
                hint = "0 = 关闭；按估算 token 数控制发送的历史长度",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            context = it.context.copy(
                                tokenBudget = value.coerceAtLeast(0),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            Text("截断策略", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "recent" to "最近N条",
                    "token" to "按 Token 预算",
                    "summary" to "总结压缩",
                ),
                selected = draft.context.truncateStrategy,
                onSelect = { value ->
                    updateDraft { current ->
                        current.copy(
                            context = current.context.copy(
                                truncateStrategy = value,
                            ),
                            summary = if (value == "summary") {
                                current.summary.copy(enabled = true)
                            } else {
                                current.summary
                            },
                        )
                    }
                    if (value == "summary") summaryExpanded = true
                },
            )
            Text(
                when (draft.context.truncateStrategy) {
                    "token" -> "从最新消息往前装，直到估算 token 达到预算。"
                    "summary" -> "较早的对话先总结压缩，再与最近消息一起发送" +
                        "（已同时开启下方自动总结）。"
                    else -> "只发送最近的消息条数，简单可控。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            SwitchRow(
                label = "发送系统提示词",
                description = "导师人格与教学规则；关闭后模型只看到对话本身",
                checked = draft.context.sendSystemPrompt,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(
                            context = it.context.copy(
                                sendSystemPrompt = checked,
                            ),
                        )
                    }
                },
            )
            SwitchRow(
                label = "发送学习者记忆",
                description = "已学概念与掌握情况；关闭后不带长期记忆",
                checked = draft.context.sendMemory,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(
                            context = it.context.copy(sendMemory = checked),
                        )
                    }
                },
            )
            SwitchRow(
                label = "发送资料摘录",
                description = "资料库中与问题相关的摘录；关闭后不引用资料",
                checked = draft.context.sendSources,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(
                            context = it.context.copy(sendSources = checked),
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            ValueLabel("全局上下文消息数（即时生效）", "${prefs.contextLimit} 条")
            Slider(
                value = prefs.contextLimit.toFloat(),
                onValueChange = { value ->
                    viewModel.updatePrefs {
                        it.copy(contextLimit = value.toInt())
                    }
                },
                valueRange = 5f..300f,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "上方「最大上下文消息数」填 0 时跟随这个全局值。" +
                    if (DeepSeek.isDeepSeek(draft.baseUrl)) {
                        "DeepSeek 是长上下文模型：实际至少发送最近 120 条，" +
                            "长会话也能保持连贯（缓存命中时费用更低）。"
                    } else {
                        ""
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ---- 4. 总结设置 ----
        McCard(
            title = "总结设置",
            icon = PIconKind.Note,
            expanded = summaryExpanded,
            onToggle = { summaryExpanded = !summaryExpanded },
        ) {
            SwitchRow(
                label = "自动总结",
                description = "长会话达到阈值时，把较早对话压缩成摘要再继续",
                checked = draft.summary.enabled,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(summary = it.summary.copy(enabled = checked))
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            McIntField(
                label = "触发阈值（消息条数）",
                value = draft.summary.thresholdMessages,
                hint = "会话消息达到这个条数时触发总结",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(
                                thresholdMessages = value.coerceAtLeast(1),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            McIntField(
                label = "触发阈值（估算 Token）",
                value = draft.summary.thresholdTokens,
                hint = "0 = 关闭；估算 token 达到这个数时也触发总结",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(
                                thresholdTokens = value.coerceAtLeast(0),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            McIntField(
                label = "保留最近消息数",
                value = draft.summary.keepRecent,
                hint = "总结后仍原文发送的最近消息条数",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(
                                keepRecent = value.coerceAtLeast(0),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            val summaryOptions = listOf("" to "跟随当前配置") +
                prefs.profiles
                    .filter { it.id != draft.id }
                    .map { it.id to it.name }
            McDropdown(
                label = "总结模型配置",
                selectedText = summaryOptions
                    .firstOrNull { it.first == draft.summary.summaryConfigId }
                    ?.second ?: "跟随当前配置",
                options = summaryOptions,
                onSelect = { configId ->
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(
                                summaryConfigId = configId,
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = draft.summary.summaryPrompt,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(summaryPrompt = value),
                        )
                    }
                },
                label = { Text("总结提示词") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = {
                    updateDraft {
                        it.copy(
                            summary = it.summary.copy(
                                summaryPrompt = DEFAULT_SUMMARY_PROMPT,
                            ),
                        )
                    }
                },
            ) { Text("恢复默认总结提示词") }
        }

        // ---- 5. 思考配置 ----
        McCard(
            title = "思考配置",
            icon = PIconKind.Thinking,
            expanded = thinkingExpanded,
            onToggle = { thinkingExpanded = !thinkingExpanded },
        ) {
            Text(
                "按规则顺序匹配思考参数，首条命中生效。不同模型可以有" +
                    "不同的思考档位与输出下限。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val firstModel = draft.modelList().firstOrNull()
                ?: draft.model.trim()
            val hitRule = matchThinkingRule(draft.thinkingRules, firstModel)
            Spacer(Modifier.height(8.dp))
            Text(
                if (hitRule != null) {
                    "当前模型 $firstModel 命中规则：" +
                        (hitRule.pattern.ifBlank { "（匹配全部）" }) +
                        " → 思考${thinkingLevelLabel(hitRule.level)}" +
                        if (hitRule.maxTokensFloor > 0) {
                            "，max_tokens 下限 ${hitRule.maxTokensFloor}"
                        } else {
                            ""
                        }
                } else {
                    "当前模型 $firstModel 未命中任何规则，使用默认规则：" +
                        "DeepSeek 用全局思考档位（当前" +
                        "${thinkingLevelLabel(prefs.deepSeekThinking)}），" +
                        "其他服务商用 reasoning_effort 设置。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (draft.thinkingRules.isEmpty()) {
                Text(
                    "暂无规则，全部模型走默认思考设置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            draft.thinkingRules.forEachIndexed { index, rule ->
                key(index) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "规则 ${index + 1}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                updateDraft { current ->
                                    val rules = current.thinkingRules
                                        .toMutableList()
                                    val item = rules.removeAt(index)
                                    rules.add(index - 1, item)
                                    current.copy(thinkingRules = rules)
                                }
                            },
                            enabled = index > 0,
                        ) { Text("上移") }
                        TextButton(
                            onClick = {
                                updateDraft { current ->
                                    val rules = current.thinkingRules
                                        .toMutableList()
                                    val item = rules.removeAt(index)
                                    rules.add(index + 1, item)
                                    current.copy(thinkingRules = rules)
                                }
                            },
                            enabled = index < draft.thinkingRules.lastIndex,
                        ) { Text("下移") }
                        TextButton(
                            onClick = {
                                updateDraft { current ->
                                    current.copy(
                                        thinkingRules = current.thinkingRules
                                            .filterIndexed { i, _ ->
                                                i != index
                                            },
                                    )
                                }
                            },
                        ) { Text("删除") }
                    }
                    OutlinedTextField(
                        value = rule.pattern,
                        onValueChange = { value ->
                            updateDraft { current ->
                                current.copy(
                                    thinkingRules = current.thinkingRules
                                        .mapIndexed { i, item ->
                                            if (i == index) {
                                                item.copy(pattern = value)
                                            } else {
                                                item
                                            }
                                        },
                                )
                            }
                        },
                        label = { Text("模型匹配") },
                        placeholder = { Text("例如 pro") },
                        supportingText = {
                            Text(
                                "包含匹配（不区分大小写）；regex: 前缀用" +
                                    "正则；留空匹配全部",
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("思考档位", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    OptionChips(
                        options = listOf(
                            "off" to "关",
                            "low" to "低",
                            "high" to "高",
                            "max" to "最高",
                        ),
                        selected = rule.level,
                        onSelect = { value ->
                            updateDraft { current ->
                                current.copy(
                                    thinkingRules = current.thinkingRules
                                        .mapIndexed { i, item ->
                                            if (i == index) {
                                                item.copy(level = value)
                                            } else {
                                                item
                                            }
                                        },
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    McIntField(
                        label = "max_tokens 下限",
                        value = rule.maxTokensFloor,
                        hint = "0 = 无下限；思考 tokens 也计入输出长度",
                        onValueChange = { value ->
                            updateDraft { current ->
                                current.copy(
                                    thinkingRules = current.thinkingRules
                                        .mapIndexed { i, item ->
                                            if (i == index) {
                                                item.copy(
                                                    maxTokensFloor = value
                                                        .coerceAtLeast(0),
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            }
                        },
                    )
                    HairlineDivider(indent = 0.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    updateDraft {
                        it.copy(thinkingRules = it.thinkingRules + ThinkingRule())
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加规则") }
        }

        // ---- 6. 模型参数设置 ----
        McCard(
            title = "模型参数设置",
            icon = PIconKind.Sliders,
            expanded = paramsExpanded,
            onToggle = { paramsExpanded = !paramsExpanded },
        ) {
            val params = draft.params
            val effectiveThinking = matchThinkingRule(
                draft.thinkingRules,
                draft.modelList().firstOrNull() ?: draft.model.trim(),
            )?.level ?: prefs.deepSeekThinking
            val samplingGreyed = DeepSeek.isDeepSeek(draft.baseUrl) &&
                DeepSeek.thinkingEnabled(effectiveThinking)
            if (samplingGreyed) {
                Text(
                    "思考模式下 temperature / top_p / 惩罚参数不生效、" +
                        "不会发送（关掉思考后恢复）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            McParamDoubleRow(
                label = "温度 temperature",
                description = "越高越发散，越低越稳定",
                value = params.temperature,
                enabled = params.temperatureEnabled,
                range = 0f..2f,
                greyed = samplingGreyed,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                temperature = value.coerceIn(0.0, 2.0),
                            ),
                        )
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                temperatureEnabled = checked,
                            ),
                        )
                    }
                },
            )
            McParamDoubleRow(
                label = "Top P",
                description = "核采样范围，通常与温度二选一调整",
                value = params.topP,
                enabled = params.topPEnabled,
                range = 0f..1f,
                greyed = samplingGreyed,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                topP = value.coerceIn(0.0, 1.0),
                            ),
                        )
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(topPEnabled = checked),
                        )
                    }
                },
            )
            McParamIntRow(
                label = "最大输出长度 max_tokens",
                description = "0 = 服务商默认；思考 tokens 也计入",
                value = params.maxTokens,
                enabled = params.maxTokensEnabled,
                hint = "0 – 128000",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                maxTokens = value.coerceIn(0, 128000),
                            ),
                        )
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                maxTokensEnabled = checked,
                            ),
                        )
                    }
                },
            )
            McParamDoubleRow(
                label = "存在惩罚 presence_penalty",
                description = "越高越避免重复已出现的话题",
                value = params.presencePenalty,
                enabled = params.presencePenaltyEnabled,
                range = -2f..2f,
                greyed = samplingGreyed,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                presencePenalty = value.coerceIn(-2.0, 2.0),
                            ),
                        )
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                presencePenaltyEnabled = checked,
                            ),
                        )
                    }
                },
            )
            McParamDoubleRow(
                label = "频率惩罚 frequency_penalty",
                description = "越高越避免重复相同的词句",
                value = params.frequencyPenalty,
                enabled = params.frequencyPenaltyEnabled,
                range = -2f..2f,
                greyed = samplingGreyed,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                frequencyPenalty = value.coerceIn(-2.0, 2.0),
                            ),
                        )
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(
                                frequencyPenaltyEnabled = checked,
                            ),
                        )
                    }
                },
            )
            McParamIntRow(
                label = "随机种子 seed",
                description = "固定种子让相同输入的输出更可复现",
                value = params.seed,
                enabled = params.seedEnabled,
                hint = "整数，可为负数",
                allowNegative = true,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(params = it.params.copy(seed = value))
                    }
                },
                onEnabledChange = { checked ->
                    updateDraft {
                        it.copy(
                            params = it.params.copy(seedEnabled = checked),
                        )
                    }
                },
            )
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "停止序列 stop",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            "模型生成到这些文本时停止；每行一个，或用逗号分隔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = params.stopEnabled,
                        onCheckedChange = { checked ->
                            updateDraft {
                                it.copy(
                                    params = it.params.copy(
                                        stopEnabled = checked,
                                    ),
                                )
                            }
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                McStopField(
                    value = params.stopSequences,
                    enabled = params.stopEnabled,
                    onValueChange = { sequences ->
                        updateDraft {
                            it.copy(
                                params = it.params.copy(
                                    stopSequences = sequences,
                                ),
                            )
                        }
                    },
                )
                HairlineDivider(indent = 0.dp)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    updateDraft { it.copy(params = ModelParamSettings()) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("恢复默认参数") }
            Text(
                "每项参数可单独开关：关闭的参数不会发送给服务商。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        // ---- 7. 自定义请求头 ----
        McCard(
            title = "自定义请求头",
            icon = PIconKind.Code,
            expanded = headersExpanded,
            onToggle = { headersExpanded = !headersExpanded },
        ) {
            Text(
                "随每次请求一起发送的 HTTP 请求头，例如某些网关要求的" +
                    "额外标识。名称留空的行保存时会被丢弃。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (draft.customHeaders.any {
                    it.name.trim().equals("Authorization", ignoreCase = true)
                }
            ) {
                Text(
                    "注意：已添加 Authorization 请求头，它将覆盖默认鉴权头，" +
                        "上方填写的 API 密钥可能不再生效。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            draft.customHeaders.forEachIndexed { index, header ->
                key(index) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = header.name,
                            onValueChange = { value ->
                                updateDraft { current ->
                                    current.copy(
                                        customHeaders = current.customHeaders
                                            .mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(name = value)
                                                } else {
                                                    item
                                                }
                                            },
                                    )
                                }
                            },
                            label = { Text("名称") },
                            placeholder = { Text("X-Custom-Header") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = header.value,
                            onValueChange = { value ->
                                updateDraft { current ->
                                    current.copy(
                                        customHeaders = current.customHeaders
                                            .mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(value = value)
                                                } else {
                                                    item
                                                }
                                            },
                                    )
                                }
                            },
                            label = { Text("值") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                updateDraft { current ->
                                    current.copy(
                                        customHeaders = current.customHeaders
                                            .filterIndexed { i, _ ->
                                                i != index
                                            },
                                    )
                                }
                            },
                        ) { Text("删除") }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    updateDraft {
                        it.copy(
                            customHeaders = it.customHeaders + HeaderEntry(),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加请求头") }
        }

        // ---- 8. 高级设置 ----
        McCard(
            title = "高级设置",
            icon = PIconKind.Shield,
            expanded = advancedExpanded,
            onToggle = { advancedExpanded = !advancedExpanded },
        ) {
            val advanced = draft.advanced
            SwitchRow(
                label = "请求队列控制",
                description = "限制同时发出的请求数，超限的请求排队等待，" +
                    "避免触发服务商限流",
                checked = advanced.queueEnabled,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                queueEnabled = checked,
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text("最大并发请求数", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = (1..5).map { it.toString() to "$it" },
                selected = advanced.maxConcurrency.toString(),
                onSelect = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                maxConcurrency = value.toInt(),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            McIntField(
                label = "最小请求间隔（毫秒）",
                value = advanced.minIntervalMs,
                hint = "0 = 不限制；两次请求之间至少间隔这么久",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                minIntervalMs = value.coerceAtLeast(0),
                            ),
                        )
                    }
                },
            )
            if (!advanced.queueEnabled) {
                Text(
                    "队列已关闭：并发数与最小间隔不生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            SwitchRow(
                label = "API 密钥池",
                description = "多把密钥分摊限流：故障时自动切换，或轮流使用",
                checked = advanced.keyPoolEnabled,
                onCheckedChange = { checked ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                keyPoolEnabled = checked,
                            ),
                        )
                    }
                },
            )
            if (draft.keyPool.isEmpty()) {
                Text(
                    "密钥池为空。添加密钥后保存配置即可启用分摊。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            draft.keyPool.forEachIndexed { index, entry ->
                key(entry.id) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "密钥 ${index + 1}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val last4 = remember(entry.encryptedKey) {
                                maskedLast4(entry.encryptedKey)
                            }
                            Text(
                                buildString {
                                    append(
                                        when {
                                            last4 != null -> "已保存 ••••$last4"
                                            entry.hasKey -> "已保存"
                                            else -> "尚未填写"
                                        },
                                    )
                                    append(" · 请求 ${entry.requestCount} 次")
                                    if (entry.lastStatus.isNotBlank()) {
                                        append(" · ${entry.lastStatus}")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                updateDraft { current ->
                                    current.copy(
                                        keyPool = current.keyPool
                                            .filterNot { it.id == entry.id },
                                    )
                                }
                                poolKeyInputs = poolKeyInputs - entry.id
                            },
                        ) { Text("删除") }
                    }
                    Spacer(Modifier.height(6.dp))
                    McKeyInput(
                        value = poolKeyInputs[entry.id] ?: "",
                        onValueChange = { value ->
                            poolKeyInputs = poolKeyInputs + (entry.id to value)
                            autoNewDraft = false
                        },
                        label = if (entry.hasKey) {
                            "新密钥（留空保持不变）"
                        } else {
                            "密钥"
                        },
                        placeholder = "sk-…",
                    )
                    HairlineDivider(indent = 0.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        updateDraft {
                            it.copy(
                                keyPool = it.keyPool + KeyEntry(
                                    id = UUID.randomUUID().toString(),
                                ),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("添加密钥") }
                OutlinedButton(
                    onClick = {
                        viewModel.testKeyPool(
                            draft,
                            draft.keyPool.map { poolKeyInputs[it.id] },
                        )
                    },
                    enabled = draft.keyPool.any { entry ->
                        entry.hasKey ||
                            !poolKeyInputs[entry.id].isNullOrBlank()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("批量测试") }
            }
            Spacer(Modifier.height(12.dp))
            Text("密钥轮换方式", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "failover" to "故障切换",
                    "roundRobin" to "轮询",
                ),
                selected = advanced.keyRotation,
                onSelect = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(keyRotation = value),
                        )
                    }
                },
            )
            Text(
                if (advanced.keyRotation == "roundRobin") {
                    "轮询：每次请求轮流使用池中的密钥。"
                } else {
                    "故障切换：优先用第一把，失败或限流时换下一把。"
                } + if (!advanced.keyPoolEnabled) {
                    "（密钥池未开启时不生效）"
                } else {
                    ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text("超时与重试", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            McIntField(
                label = "连接超时（秒）",
                value = advanced.connectTimeoutSec,
                hint = "建立连接的最长等待",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                connectTimeoutSec = value.coerceIn(1, 600),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            McIntField(
                label = "读取超时（秒）",
                value = advanced.readTimeoutSec,
                hint = "等待回复的最长等待；思考型模型建议留足",
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                readTimeoutSec = value.coerceIn(1, 3600),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            Text("自动重试次数", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = (0..5).map { it.toString() to "$it" },
                selected = advanced.retryCount.toString(),
                onSelect = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                retryCount = value.toInt(),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = advanced.extraBodyJson,
                onValueChange = { value ->
                    updateDraft {
                        it.copy(
                            advanced = it.advanced.copy(
                                extraBodyJson = value,
                            ),
                        )
                    }
                },
                label = { Text("Extra Body（JSON）") },
                placeholder = { Text("{\"key\": \"value\"}") },
                supportingText = {
                    Text(
                        extraBodyError
                            ?: "合并进请求体的额外 JSON 对象；留空表示不添加",
                    )
                },
                isError = extraBodyError != null,
                minLines = 3,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---- 9. 导入 / 导出 ----
        McCard(title = "导入与导出",
            icon = PIconKind.Download) {
            Text(
                "把模型配置导出为 JSON 文件备份或迁移到其他设备。" +
                    "默认不包含任何密钥。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = includeKeys,
                    onCheckedChange = { includeKeys = it },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "导出时包含 API 密钥",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "包含后导出文件里是明文密钥，任何拿到文件的人" +
                            "都能使用，请妥善保管。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (includeKeys) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { requestExport("current") },
                    enabled = savedProfile != null,
                ) { Text("导出当前配置") }
                OutlinedButton(
                    onClick = { requestExport("all") },
                    enabled = prefs.profiles.isNotEmpty(),
                ) { Text("导出全部配置") }
                OutlinedButton(
                    onClick = { requestExport("share") },
                    enabled = savedProfile != null,
                ) { Text("分享当前配置") }
                OutlinedButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf(
                                "application/json",
                                "text/plain",
                                "*/*",
                            ),
                        )
                    },
                ) { Text("导入配置") }
            }
            if (dirty && savedProfile != null) {
                Text(
                    "当前有未保存修改，导出的是已保存版本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            importExportMessage?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        // Bottom save bar (the same action also sits in the selector card,
        // so saving is reachable from both ends of this long section).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
        ) {
            Button(
                onClick = { saveDraft() },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (dirty) "保存配置 ● 有未保存修改" else "保存配置")
            }
        }
        }
    }

    // ---- Dialogs ----
    pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text("放弃未保存的修改？") },
            text = {
                Text(
                    "当前配置有未保存的修改，切换后这些修改会丢失。" +
                        "先保存再切换可以保留它们。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingSwitch = null
                        doSwitch(target)
                    },
                ) { Text("放弃修改") }
            },
            dismissButton = {
                TextButton(onClick = { pendingSwitch = null }) {
                    Text("继续编辑")
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除配置？") },
            text = {
                Text(
                    "确定要删除模型配置「${draft.name}」吗？" +
                        "保存的密钥也会一并删除，此操作无法撤销。" +
                        if (dirty) "未保存的修改也会丢失。" else "",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteProfile(draft.id)
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("重命名配置") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("配置名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newName = renameInput.trim()
                        val saved = savedProfile
                        if (saved != null && newName != saved.name) {
                            // Rename the stored config immediately, keeping
                            // any other unsaved draft edits untouched.
                            viewModel.saveConfig(
                                saved.copy(name = newName),
                                "",
                                List(saved.keyPool.size) { null },
                            )
                            draft = draft.copy(name = newName)
                            baseline = baseline?.copy(name = newName)
                        } else {
                            updateDraft { it.copy(name = newName) }
                        }
                        showRename = false
                    },
                    enabled = renameInput.isNotBlank(),
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("可用模型") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "点模型名替换当前模型；点「追加」加入多模型列表。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    connectionState?.let { state ->
                        Text(
                            state,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (fetchedModels.isEmpty()) {
                        Text(
                            "尚未拉取到模型列表，稍等片刻或检查端点与密钥。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .padding(top = 6.dp),
                        ) {
                            items(fetchedModels, key = { it }) { modelName ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment
                                        .CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = {
                                            updateDraft {
                                                it.copy(model = modelName)
                                            }
                                            showModelPicker = false
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            modelName,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            val current = draft.modelList()
                                            if (modelName !in current) {
                                                updateDraft {
                                                    it.copy(
                                                        model = (current +
                                                            modelName)
                                                            .joinToString(", "),
                                                    )
                                                }
                                            }
                                        },
                                    ) { Text("追加") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModelPicker = false }) {
                    Text("关闭")
                }
            },
        )
    }

    pendingExportWarning?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingExportWarning = null },
            title = { Text("导出文件将包含明文密钥") },
            text = {
                Text(
                    "你勾选了「导出时包含 API 密钥」：导出内容里会写入" +
                        "明文 API 密钥，任何拿到文件或分享内容的人都能" +
                        "使用你的密钥并产生费用。确定继续吗？",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingExportWarning = null
                        doExport(action)
                    },
                ) { Text("仍要导出") }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportWarning = null }) {
                    Text("取消")
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Local building blocks, matching the Telegram-style grouped cards used by
// SettingsScreen (accent header + flat rounded surfaceVariant block).
// ---------------------------------------------------------------------------

@Composable
private fun McCard(
    title: String,
    icon: PIconKind = PIconKind.Model,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded != null && onToggle != null) {
                        Modifier.clickable { onToggle() }
                    } else {
                        Modifier
                    },
                )
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIconChip(
                kind = icon,
                color = avatarColorFor(title),
                size = 28.dp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (expanded != null && onToggle != null) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded != false,
            enter = fadeIn(tween(120)) + expandVertically(tween(160)),
            exit = fadeOut(tween(90)) + shrinkVertically(tween(130)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        width = 0.7.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                            .copy(alpha = 0.75f),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                content()
            }
        }
    }
}

/** Brand-ish accent color per provider template, for config chips. */
private fun providerBrandColor(providerId: String): Color = when (providerId) {
    "deepseek" -> Color(0xFF4D6BFE)
    "openai" -> Color(0xFF10A37F)
    "anthropic" -> Color(0xFFD97757)
    "gemini" -> Color(0xFF4285F4)
    "openrouter" -> Color(0xFF6467F2)
    "moonshot" -> Color(0xFF16191E)
    "siliconflow" -> Color(0xFF7C3AED)
    else -> Color(0xFF5D8AA8)
}

/** Label + full-width dropdown button (value to label options). */
@Composable
private fun McDropdown(
    label: String,
    selectedText: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    Text(label, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(6.dp))
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedText,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text("▾")
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.88f),
        ) {
            options.forEach { (value, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

/** Masked key input with show/hide; the value is held only in memory. */
@Composable
private fun McKeyInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
) {
    var show by remember(label) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            visualTransformation = if (show) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { show = !show }) {
            Text(if (show) "隐藏" else "显示")
        }
    }
}

/**
 * Integer field that tolerates intermediate text (empty, lone "-") while
 * focused and resyncs from [value] when unfocused, so switching configs
 * updates it but typing is never fought.
 */
@Composable
private fun McIntField(
    label: String,
    value: Int,
    hint: String? = null,
    enabled: Boolean = true,
    allowNegative: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onValueChange: (Int) -> Unit,
) {
    var text by rememberSaveable(label) { mutableStateOf(value.toString()) }
    var focused by remember(label) { mutableStateOf(false) }
    LaunchedEffect(value, focused) {
        if (!focused && text.toIntOrNull() != value) {
            text = value.toString()
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val sign = if (allowNegative &&
                raw.trimStart().startsWith("-")
            ) {
                "-"
            } else {
                ""
            }
            val filtered = sign + raw.filter { it.isDigit() }.take(10)
            text = filtered
            filtered.toIntOrNull()?.let(onValueChange)
        },
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (allowNegative) {
                KeyboardType.Text
            } else {
                KeyboardType.Number
            },
        ),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    )
}

/** Decimal counterpart of [McIntField] for the parameter rows. */
@Composable
private fun McDoubleField(
    label: String,
    value: Double,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onValueChange: (Double) -> Unit,
) {
    var text by rememberSaveable(label) {
        mutableStateOf(formatDouble(value))
    }
    var focused by remember(label) { mutableStateOf(false) }
    LaunchedEffect(value, focused) {
        if (!focused && text.toDoubleOrNull() != value) {
            text = formatDouble(value)
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val filtered = raw.filter {
                it.isDigit() || it == '.' || it == '-'
            }.take(8)
            text = filtered
            filtered.toDoubleOrNull()?.let(onValueChange)
        },
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
        ),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    )
}

/** Stop-sequences editor: one per line, or comma separated. */
@Composable
private fun McStopField(
    value: List<String>,
    enabled: Boolean,
    onValueChange: (List<String>) -> Unit,
) {
    fun parse(raw: String): List<String> = raw
        .split(',', '，', '\n', '\r')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    var text by rememberSaveable { mutableStateOf(value.joinToString("\n")) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value, focused) {
        if (!focused && parse(text) != value) {
            text = value.joinToString("\n")
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            onValueChange(parse(raw))
        },
        label = { Text("停止序列") },
        placeholder = { Text("每行一个") },
        enabled = enabled,
        minLines = 2,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused },
    )
}

/** Parameter row: enable switch + slider + numeric input. */
@Composable
private fun McParamDoubleRow(
    label: String,
    description: String,
    value: Double,
    enabled: Boolean,
    range: ClosedFloatingPointRange<Float>,
    greyed: Boolean,
    onValueChange: (Double) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .alpha(if (greyed) 0.45f else 1f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Slider(
                value = value.toFloat().coerceIn(range.start, range.endInclusive),
                onValueChange = { sliderValue ->
                    onValueChange(
                        (sliderValue * 100).roundToInt() / 100.0,
                    )
                },
                valueRange = range,
                enabled = enabled && !greyed,
                modifier = Modifier.weight(1f),
            )
            McDoubleField(
                label = "值",
                value = value,
                enabled = enabled && !greyed,
                modifier = Modifier.width(104.dp),
                onValueChange = onValueChange,
            )
        }
        HairlineDivider(indent = 0.dp)
    }
}

/** Parameter row with a numeric input only (max_tokens, seed). */
@Composable
private fun McParamIntRow(
    label: String,
    description: String,
    value: Int,
    enabled: Boolean,
    hint: String,
    allowNegative: Boolean = false,
    onValueChange: (Int) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        Spacer(Modifier.height(6.dp))
        McIntField(
            label = label.substringBefore(' '),
            value = value,
            hint = hint,
            enabled = enabled,
            allowNegative = allowNegative,
            onValueChange = onValueChange,
        )
        HairlineDivider(indent = 0.dp)
    }
}
