package com.plenara.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.Growth
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.TutorProfile
import java.util.UUID

private data class ProviderPreset(
    val label: String,
    val baseUrl: String,
    val model: String,
    val description: String = "",
)

private val providerPresets = listOf(
    ProviderPreset(
        "深度求索 Flash", DeepSeek.BASE_URL, DeepSeek.MODEL_FLASH,
        "日常学习 · 快 · 便宜，支持思考模式",
    ),
    ProviderPreset(
        "深度求索 Pro", DeepSeek.BASE_URL, DeepSeek.MODEL_PRO,
        "难题 · 深度推理，家族最强",
    ),
    ProviderPreset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    ProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    ProviderPreset("Moonshot", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
    ProviderPreset("自定义", "", ""),
)

private val accentPresets = listOf(
    "电报蓝" to 0xFF2AABEEL,
    "青绿" to 0xFF0E5A63L,
    "蓝色" to 0xFF1565C0L,
    "紫色" to 0xFF6A1B9AL,
    "粉色" to 0xFFC2185BL,
    "红色" to 0xFFC62828L,
    "橙色" to 0xFFEF6C00L,
    "绿色" to 0xFF2E7D32L,
    "棕色" to 0xFF5D4037L,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val prefs by viewModel.prefs.collectAsState()
    val modelList by viewModel.modelList.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val growth by viewModel.growth.collectAsState()
    val balanceState by viewModel.balanceState.collectAsState()
    val usageRows by viewModel.usageRows.collectAsState()
    val context = LocalContext.current
    val activeProfile = prefs.activeProfile()
    val activeIsDeepSeek = activeProfile != null &&
        DeepSeek.isDeepSeek(activeProfile.baseUrl)
    val deepSeekThinkingOn = activeIsDeepSeek &&
        DeepSeek.thinkingEnabled(prefs.deepSeekThinking)

    // 档案编辑状态
    var showProfileEditor by remember { mutableStateOf(false) }
    var editingProfileId by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf("") }
    var profileBaseUrl by remember { mutableStateOf("") }
    var profileModel by remember { mutableStateOf("") }
    var profileApiKey by remember { mutableStateOf("") }
    var deleteProfileTarget by remember { mutableStateOf<ProviderProfile?>(null) }

    // 自定义颜色状态
    var redValue by remember {
        mutableStateOf(((prefs.accentColor shr 16) and 0xFF).toFloat())
    }
    var greenValue by remember {
        mutableStateOf(((prefs.accentColor shr 8) and 0xFF).toFloat())
    }
    var blueValue by remember {
        mutableStateOf((prefs.accentColor and 0xFF).toFloat())
    }

    // 自定义提示词与参数输入状态
    var customPromptInput by remember(prefs.customPrompt) {
        mutableStateOf(prefs.customPrompt)
    }
    var maxTokensInput by remember { mutableStateOf(prefs.maxTokens.toString()) }
    LaunchedEffect(prefs.maxTokens) {
        if (maxTokensInput.toIntOrNull() != prefs.maxTokens) {
            maxTokensInput = prefs.maxTokens.toString()
        }
    }

    // 快捷指令状态
    var newQuickPrompt by remember { mutableStateOf("") }
    var editQuickIndex by remember { mutableStateOf<Int?>(null) }
    var editQuickText by remember { mutableStateOf("") }

    var showClearConfirm by remember { mutableStateOf(false) }

    // 多导师圆桌编辑状态
    var showTutorEditor by remember { mutableStateOf(false) }
    var tutorId by remember { mutableStateOf("") }
    var tutorName by remember { mutableStateOf("") }
    var tutorRole by remember { mutableStateOf("") }
    var tutorPrompt by remember { mutableStateOf("") }
    var tutorColor by remember { mutableStateOf(accentPresets[0].second) }
    var tutorEnabled by remember { mutableStateOf(true) }
    var deleteTutorTarget by remember { mutableStateOf<TutorProfile?>(null) }

    // 联网搜索状态
    var searchEndpointInput by remember {
        mutableStateOf(
            prefs.searchEndpoint.ifBlank { "https://api.tavily.com/search" },
        )
    }
    var searchKeyInput by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportJson { json ->
                try {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    }
                } catch (e: Exception) {
                    // 写入失败则忽略
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                if (text != null) viewModel.importJson(text)
            } catch (e: Exception) {
                // 读取失败则忽略
            }
        }
    }

    fun buildEditingProfile(): ProviderProfile {
        val existing = prefs.profiles.firstOrNull { it.id == editingProfileId }
        return ProviderProfile(
            id = editingProfileId,
            name = profileName.trim(),
            baseUrl = profileBaseUrl.trim(),
            model = profileModel.trim(),
            encryptedKey = existing?.encryptedKey ?: "",
        )
    }

    // Centered single column (max 680dp) on wide screens; Scaffold insets
    // are handled by PlenaraApp, so no status-bar padding here.
    val bottomBarInset = LocalBottomBarInset.current
    AdaptiveCenter(maxWidth = 680.dp, modifier = modifier) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp + bottomBarInset),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            Text("我的", style = MaterialTheme.typography.headlineSmall)
            Text(
                "模型、外观、人格与数据都在这里，改动即时生效。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        // 个人资料头（电报风）
        val level = Growth.levelForXp(growth.xp).coerceAtLeast(1)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatAvatar(
                name = "PLENARA",
                size = 64.dp,
                colorArgb = prefs.accentColor,
                badge = "Lv.$level",
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "PLENARA",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Lv.$level · ${Growth.levelTitle(level)} · ${growth.xp} XP",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    prefs.activeProfile()?.let { "当前模型：${it.model}" }
                        ?: "尚未配置模型服务商",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        // 成长
        SettingsSection(title = "成长") {
            GrowthCard(viewModel)
            Spacer(Modifier.height(16.dp))
            BadgesSection(viewModel)
        }

        // 1. 模型服务商
        SettingsSection(title = "模型服务商") {
            Text(
                "PLENARA 使用你自己的密钥，连接任意兼容 OpenAI 接口的服务商。" +
                    "密钥经系统密钥库加密，只保存在本机，只发送给你填写的接口地址。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            if (prefs.profiles.isEmpty()) {
                Text(
                    "还没有服务商档案，先添加一个吧。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }
            prefs.profiles.forEach { profile ->
                val isActive = profile.id == prefs.activeProfileId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setActiveProfile(profile.id) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isActive,
                        onClick = { viewModel.setActiveProfile(profile.id) },
                    )
                    ChatAvatar(name = profile.name, size = 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(profile.name, style = MaterialTheme.typography.titleSmall)
                            if (isActive) {
                                Text(
                                    "  使用中",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Text(
                            "${profile.model} · ${profile.baseUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            if (profile.hasKey) "已配置密钥" else "未填密钥",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (profile.hasKey) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        if (DeepSeek.isDeepSeek(profile.baseUrl) &&
                            DeepSeek.isRetiredModel(profile.model)
                        ) {
                            Text(
                                "模型 ${profile.model} 已退役，请切换到新模型。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(
                                onClick = {
                                    viewModel.switchRetiredModel(profile.id)
                                },
                            ) {
                                Text(
                                    "一键切换到 " +
                                        (DeepSeek.replacementFor(profile.model)
                                            ?: DeepSeek.MODEL_FLASH),
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            editingProfileId = profile.id
                            profileName = profile.name
                            profileBaseUrl = profile.baseUrl
                            profileModel = profile.model
                            profileApiKey = ""
                            showProfileEditor = true
                        },
                    ) { Text("编辑") }
                    TextButton(onClick = { deleteProfileTarget = profile }) {
                        Text("删除")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    editingProfileId = UUID.randomUUID().toString()
                    profileName = ""
                    profileBaseUrl = ""
                    profileModel = ""
                    profileApiKey = ""
                    showProfileEditor = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加档案") }

            if (showProfileEditor) {
                Spacer(Modifier.height(16.dp))
                Text("编辑档案", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    providerPresets.forEach { preset ->
                        FilterChip(
                            selected = preset.baseUrl.isNotEmpty() &&
                                profileBaseUrl == preset.baseUrl,
                            onClick = {
                                if (preset.baseUrl.isNotEmpty()) {
                                    profileBaseUrl = preset.baseUrl
                                    profileModel = preset.model
                                    if (profileName.isBlank()) {
                                        profileName = preset.label
                                    }
                                }
                            },
                            label = { Text(preset.label) },
                        )
                    }
                }
                providerPresets.firstOrNull {
                    it.baseUrl.isNotEmpty() && profileBaseUrl == it.baseUrl &&
                        profileModel == it.model
                }?.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text("档案名称") },
                    placeholder = { Text("例如：我的 DeepSeek") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = profileBaseUrl,
                    onValueChange = { profileBaseUrl = it },
                    label = { Text("接口地址（Base URL）") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = profileModel,
                    onValueChange = { profileModel = it },
                    label = { Text("模型名称") },
                    placeholder = { Text("model-name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                val editingHasKey = prefs.profiles
                    .firstOrNull { it.id == editingProfileId }?.hasKey == true
                OutlinedTextField(
                    value = profileApiKey,
                    onValueChange = { profileApiKey = it },
                    label = {
                        Text(
                            if (editingHasKey) {
                                "API 密钥（已保存，留空保持不变）"
                            } else {
                                "API 密钥"
                            },
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.saveProfile(buildEditingProfile(), profileApiKey)
                            profileApiKey = ""
                            showProfileEditor = false
                        },
                        enabled = profileName.isNotBlank() &&
                            profileBaseUrl.isNotBlank() &&
                            profileModel.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("保存") }
                    OutlinedButton(
                        onClick = {
                            viewModel.testConnection(buildEditingProfile(), profileApiKey)
                        },
                        enabled = profileBaseUrl.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("测试连接") }
                    OutlinedButton(
                        onClick = {
                            viewModel.fetchModels(buildEditingProfile(), profileApiKey)
                        },
                        enabled = profileBaseUrl.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("拉取模型") }
                }
                TextButton(onClick = { showProfileEditor = false }) {
                    Text("收起编辑")
                }
                connectionState?.let { state ->
                    Text(
                        state,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (modelList.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "可用模型（点按填入）",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .padding(top = 4.dp),
                    ) {
                        items(modelList, key = { it }) { modelName ->
                            TextButton(
                                onClick = { profileModel = modelName },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(modelName, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }


        // 1.5 DeepSeek 全家桶（当前档案为 DeepSeek 时显示）
        if (activeIsDeepSeek && activeProfile != null) {
            SettingsSection(title = "深度求索 DeepSeek") {
                Text(
                    "当前模型：${DeepSeek.displayName(activeProfile.model)}" +
                        "（${activeProfile.model}）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                DeepSeek.FAMILY.forEach { family ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.saveProfile(
                                    activeProfile.copy(model = family.id), "",
                                )
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = activeProfile.model == family.id,
                            onClick = {
                                viewModel.saveProfile(
                                    activeProfile.copy(model = family.id), "",
                                )
                            },
                        )
                        ChatAvatar(name = family.name, size = 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${family.name} · ${family.tagline}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                family.strengths,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("默认思考档位", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OptionChips(
                    options = DeepSeek.THINKING_LEVELS,
                    selected = prefs.deepSeekThinking,
                    onSelect = { value ->
                        viewModel.updatePrefs { it.copy(deepSeekThinking = value) }
                    },
                )
                Text(
                    "学习页里也能随时切换。思考过程会以可折叠卡片显示在回答上方。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                SwitchRow(
                    label = "智能路由",
                    description = "日常用 Flash（快而便宜）；深度讲解、刷题训练、" +
                        "考试冲刺自动升级 Pro + 最高思考。每条回复会标注实际模型。",
                    checked = prefs.smartRouting,
                    onCheckedChange = { checked ->
                        viewModel.updatePrefs { it.copy(smartRouting = checked) }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text("思考过程显示", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OptionChips(
                    options = listOf(
                        "collapsed" to "折叠",
                        "expanded" to "展开",
                        "hidden" to "隐藏",
                    ),
                    selected = prefs.reasoningDisplay,
                    onSelect = { value ->
                        viewModel.updatePrefs { it.copy(reasoningDisplay = value) }
                    },
                )
                Spacer(Modifier.height(16.dp))
                Text("账户余额", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                val balance = balanceState
                when {
                    balance == null -> Text(
                        "点下方按钮查询 DeepSeek 账户余额（只查询，不产生费用）。",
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
                        val info: com.plenara.app.net.BalanceInfo =
                            balance.info
                        Text(
                            "总余额 ${info.totalBalance} ${info.currency}" +
                                "（赠送 ${info.grantedBalance} · " +
                                "充值 ${info.toppedUpBalance}）",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!info.isAvailable) {
                            Text(
                                "账户当前不可用（可能余额不足），请到 DeepSeek " +
                                    "开放平台充值后再继续。",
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
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { viewModel.refreshBalance() },
                    enabled = balanceState?.loading != true,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("查询余额") }
                Spacer(Modifier.height(16.dp))
                Text("用量统计", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                if (usageRows.isEmpty()) {
                    Text(
                        "还没有用量记录。聊几轮后，这里会显示输入/输出/思考 " +
                            "tokens 与缓存命中率。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val dayStart = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, 0)
                        set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    val todayRows = usageRows.filter { it.createdAt >= dayStart }
                    fun usageLine(label: String, rows: List<com.plenara.app.data.UsageRow>): String {
                        val hit = rows.sumOf { it.cacheHitTokens }
                        val miss = rows.sumOf { it.cacheMissTokens }
                        val rate = DeepSeek.cacheHitRate(hit, miss)
                        return label + "：输入 " +
                            DeepSeek.formatTokens(rows.sumOf { it.promptTokens }) +
                            " · 输出 " +
                            DeepSeek.formatTokens(rows.sumOf { it.completionTokens }) +
                            "（思考 " +
                            DeepSeek.formatTokens(rows.sumOf { it.reasoningTokens }) +
                            "）tokens" +
                            (rate?.let { " · 缓存命中 $it" } ?: "")
                    }
                    Text(
                        usageLine("今日", todayRows),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        usageLine("累计", usageRows),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "系统提示词与学习者记忆保持稳定前缀，DeepSeek 上下文缓存" +
                            "命中时更便宜；实际费用以 DeepSeek 账单为准" +
                            "（高峰/低谷时段价格不同）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        // 2. 外观
        SettingsSection(title = "外观") {
            Text("风格预设", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "telegram" to "电报风",
                    "classic" to "经典",
                    "custom" to "自定义",
                ),
                selected = prefs.stylePreset,
                onSelect = { value ->
                    when (value) {
                        "telegram" -> {
                            viewModel.updatePrefs {
                                it.copy(
                                    stylePreset = "telegram",
                                    accentColor = 0xFF2AABEEL,
                                    cornerRadius = 18f,
                                )
                            }
                            redValue = ((0xFF2AABEEL shr 16) and 0xFF).toFloat()
                            greenValue = ((0xFF2AABEEL shr 8) and 0xFF).toFloat()
                            blueValue = (0xFF2AABEEL and 0xFF).toFloat()
                        }
                        "classic" -> {
                            viewModel.updatePrefs {
                                it.copy(
                                    stylePreset = "classic",
                                    accentColor = 0xFF0E5A63L,
                                )
                            }
                            redValue = ((0xFF0E5A63L shr 16) and 0xFF).toFloat()
                            greenValue = ((0xFF0E5A63L shr 8) and 0xFF).toFloat()
                            blueValue = (0xFF0E5A63L and 0xFF).toFloat()
                        }
                        else -> viewModel.updatePrefs {
                            it.copy(stylePreset = "custom")
                        }
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            Text("聊天背景", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "doodle" to "涂鸦",
                    "gradient" to "渐变",
                    "plain" to "纯色",
                ),
                selected = prefs.chatBackground,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(chatBackground = value) }
                },
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(14.dp),
                    ),
            ) {
                ChatBackground(
                    style = prefs.chatBackground,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 14.dp)
                        .clip(RoundedCornerShape(prefs.cornerRadius.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        "你好，今天想学什么？",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            SwitchRow(
                label = "悬浮底栏",
                description = "手机竖屏时底部导航变成悬浮胶囊（电报新版样式）；" +
                    "关闭则用经典扁平底栏",
                checked = prefs.floatingBottomBar,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(floatingBottomBar = checked) }
                },
            )
            Spacer(Modifier.height(16.dp))
            Text("主题模式", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "system" to "跟随系统",
                    "light" to "浅色",
                    "dark" to "深色",
                ),
                selected = prefs.themeMode,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(themeMode = value) }
                },
            )
            SwitchRow(
                label = "动态取色",
                description = "跟随壁纸颜色生成配色",
                checked = prefs.useDynamicColor,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(useDynamicColor = checked) }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text("主题色", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                accentPresets.forEach { (name, value) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color(value))
                                .then(
                                    if (prefs.accentColor == value) {
                                        Modifier.border(
                                            3.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable {
                                    viewModel.updatePrefs {
                                        it.copy(accentColor = value, stylePreset = "custom")
                                    }
                                    redValue = ((value shr 16) and 0xFF).toFloat()
                                    greenValue = ((value shr 8) and 0xFF).toFloat()
                                    blueValue = (value and 0xFF).toFloat()
                                },
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("自定义颜色", style = MaterialTheme.typography.titleSmall)
            ColorSliderRow("红", redValue) { redValue = it }
            ColorSliderRow("绿", greenValue) { greenValue = it }
            ColorSliderRow("蓝", blueValue) { blueValue = it }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Color(redValue.toInt(), greenValue.toInt(), blueValue.toInt()),
                    ),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val argb = 0xFF000000L or
                        (redValue.toInt().toLong() shl 16) or
                        (greenValue.toInt().toLong() shl 8) or
                        blueValue.toInt().toLong()
                    viewModel.updatePrefs {
                        it.copy(accentColor = argb, stylePreset = "custom")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("应用自定义颜色") }

            Spacer(Modifier.height(16.dp))
            ValueLabel(
                "字体大小",
                "${String.format("%.2f", prefs.fontScale)} 倍",
            )
            Slider(
                value = prefs.fontScale,
                onValueChange = { value ->
                    viewModel.updatePrefs { it.copy(fontScale = value) }
                },
                valueRange = 0.85f..1.3f,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))
            Text("消息样式", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "bubble" to "气泡",
                    "card" to "卡片",
                    "minimal" to "极简",
                ),
                selected = prefs.bubbleStyle,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(bubbleStyle = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            ValueLabel("气泡圆角", "${prefs.cornerRadius.toInt()}")
            Slider(
                value = prefs.cornerRadius,
                onValueChange = { value ->
                    viewModel.updatePrefs {
                        it.copy(cornerRadius = value, stylePreset = "custom")
                    }
                },
                valueRange = 0f..28f,
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                label = "显示头像",
                description = "在消息旁显示「我」与导师头像",
                checked = prefs.showAvatar,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(showAvatar = checked) }
                },
            )
            SwitchRow(
                label = "显示时间",
                description = "在每条消息下显示发送时间",
                checked = prefs.showTimestamp,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(showTimestamp = checked) }
                },
            )
        }

        // 3. 导师人格
        SettingsSection(title = "导师人格") {
            SystemPrompt.PERSONAS.forEach { persona ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.updatePrefs { it.copy(personaId = persona.id) }
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = prefs.personaId == persona.id,
                        onClick = {
                            viewModel.updatePrefs { it.copy(personaId = persona.id) }
                        },
                    )
                    ChatAvatar(name = persona.name, size = 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(persona.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            persona.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = customPromptInput,
                onValueChange = { customPromptInput = it },
                label = { Text("自定义提示词") },
                placeholder = { Text("写下你希望导师遵循的额外要求…") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "append" to "追加到人格之后",
                    "replace" to "完全替换",
                ),
                selected = prefs.customPromptMode,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(customPromptMode = value) }
                },
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    viewModel.updatePrefs { it.copy(customPrompt = customPromptInput) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存提示词") }

            Spacer(Modifier.height(16.dp))
            Text("回复语言", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "中文" to "中文",
                    "English" to "English",
                    "中英双语" to "中英双语",
                ),
                selected = prefs.replyLanguage,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(replyLanguage = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            Text("回复长度", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "简洁" to "简洁",
                    "适中" to "适中",
                    "详尽" to "详尽",
                ),
                selected = prefs.replyLength,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(replyLength = value) }
                },
            )
        }

        // 4. 模型参数
        SettingsSection(title = "模型参数") {
            if (deepSeekThinkingOn) {
                Text(
                    "DeepSeek 思考模式下温度与 Top P 不生效，PLENARA 不会发送" +
                        "这两个参数（关掉思考后恢复）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            ValueLabel(
                "温度（越高越发散）",
                String.format("%.2f", prefs.temperature),
            )
            Slider(
                value = prefs.temperature,
                onValueChange = { value ->
                    viewModel.updatePrefs { it.copy(temperature = value) }
                },
                valueRange = 0f..2f,
                enabled = !deepSeekThinkingOn,
                modifier = Modifier.fillMaxWidth(),
            )
            ValueLabel("Top P", String.format("%.2f", prefs.topP))
            Slider(
                value = prefs.topP,
                onValueChange = { value ->
                    viewModel.updatePrefs { it.copy(topP = value) }
                },
                valueRange = 0f..1f,
                enabled = !deepSeekThinkingOn,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = maxTokensInput,
                onValueChange = { text ->
                    val filtered = text.filter { it.isDigit() }.take(7)
                    maxTokensInput = filtered
                    filtered.toIntOrNull()?.let { value ->
                        viewModel.updatePrefs { it.copy(maxTokens = value) }
                    }
                },
                label = { Text("最大输出长度（0 表示不限）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            if (activeIsDeepSeek) {
                Text(
                    "思考 tokens 也计入最大输出长度；思考开启时 PLENARA 会把" +
                        "过小的上限自动抬高，避免正文被截断。0 表示用服务商默认。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            ValueLabel("上下文消息数", "${prefs.contextLimit} 条")
            Slider(
                value = prefs.contextLimit.toFloat(),
                onValueChange = { value ->
                    viewModel.updatePrefs { it.copy(contextLimit = value.toInt()) }
                },
                valueRange = 5f..300f,
                modifier = Modifier.fillMaxWidth(),
            )
            if (activeIsDeepSeek) {
                Text(
                    "DeepSeek 是长上下文模型：实际至少发送最近 120 条，" +
                        "长会话也能保持连贯（缓存命中时费用更低）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SwitchRow(
                label = "流式输出",
                description = "逐字显示回复，而不是等全部生成完",
                checked = prefs.streaming,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(streaming = checked) }
                },
            )
        }

        // 5. 快捷指令
        SettingsSection(title = "快捷指令") {
            Text(
                "显示在学习页输入框上方，点按即可发送。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (prefs.quickPrompts.isEmpty()) {
                Text(
                    "暂无快捷指令。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            prefs.quickPrompts.forEachIndexed { index, prompt ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconChip(
                        glyph = prompt.trim().firstOrNull()?.toString() ?: "令",
                        color = avatarColorFor(prompt),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        prompt,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = {
                            viewModel.updatePrefs { current ->
                                val list = current.quickPrompts.toMutableList()
                                val item = list.removeAt(index)
                                list.add(index - 1, item)
                                current.copy(quickPrompts = list)
                            }
                        },
                        enabled = index > 0,
                    ) { Text("上移") }
                    TextButton(
                        onClick = {
                            viewModel.updatePrefs { current ->
                                val list = current.quickPrompts.toMutableList()
                                val item = list.removeAt(index)
                                list.add(index + 1, item)
                                current.copy(quickPrompts = list)
                            }
                        },
                        enabled = index < prefs.quickPrompts.lastIndex,
                    ) { Text("下移") }
                    TextButton(
                        onClick = {
                            editQuickIndex = index
                            editQuickText = prompt
                        },
                    ) { Text("编辑") }
                    TextButton(
                        onClick = {
                            viewModel.updatePrefs { current ->
                                current.copy(
                                    quickPrompts = current.quickPrompts
                                        .filterIndexed { i, _ -> i != index },
                                )
                            }
                        },
                    ) { Text("删除") }
                }
                HairlineDivider(indent = 40.dp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newQuickPrompt,
                    onValueChange = { newQuickPrompt = it },
                    placeholder = { Text("新的快捷指令") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val text = newQuickPrompt.trim()
                        if (text.isNotEmpty()) {
                            viewModel.updatePrefs { current ->
                                current.copy(
                                    quickPrompts = current.quickPrompts + text,
                                )
                            }
                            newQuickPrompt = ""
                        }
                    },
                    enabled = newQuickPrompt.isNotBlank(),
                ) { Text("添加") }
            }
        }

        // 6. 功能开关
        SettingsSection(title = "功能开关") {
            SwitchRow(
                label = "交互组件",
                description = "允许回复中渲染可交互的小组件",
                checked = prefs.widgetsEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(widgetsEnabled = checked) }
                },
            )
            SwitchRow(
                label = "长期记忆",
                description = "从对话中提取概念与掌握度，用于复习安排",
                checked = prefs.memoryEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(memoryEnabled = checked) }
                },
            )
            SwitchRow(
                label = "自动朗读",
                description = "新回复到达时自动语音朗读",
                checked = prefs.autoTts,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(autoTts = checked) }
                },
            )
            SwitchRow(
                label = "触感反馈",
                description = "发送消息时轻微震动",
                checked = prefs.hapticsEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(hapticsEnabled = checked) }
                },
            )
            SwitchRow(
                label = "保持屏幕常亮",
                description = "学习时屏幕不自动熄灭",
                checked = prefs.keepScreenOn,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(keepScreenOn = checked) }
                },
            )
        }

        // 7. 多导师圆桌
        SettingsSection(title = "多导师圆桌") {
            Text(
                "多位导师轮流发言、互相补充，一起陪你把问题聊透。" +
                    "启用 2–4 位导师效果最佳。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text("讨论圈数", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "1" to "每轮 1 圈",
                    "2" to "每轮 2 圈",
                    "3" to "每轮 3 圈",
                ),
                selected = prefs.roundtableRounds.toString(),
                onSelect = { value ->
                    viewModel.updatePrefs {
                        it.copy(roundtableRounds = value.toInt())
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            if (prefs.tutors.isEmpty()) {
                Text(
                    "还没有导师，先添加一位吧。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }
            prefs.tutors.forEach { tutor ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatAvatar(
                        name = tutor.name,
                        size = 40.dp,
                        colorArgb = tutor.colorArgb,
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    ) {
                        Text(tutor.name, style = MaterialTheme.typography.titleSmall)
                        if (tutor.role.isNotBlank()) {
                            Text(
                                tutor.role,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = tutor.enabled,
                        onCheckedChange = { checked ->
                            viewModel.saveTutor(tutor.copy(enabled = checked))
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = {
                            tutorId = tutor.id
                            tutorName = tutor.name
                            tutorRole = tutor.role
                            tutorPrompt = tutor.prompt
                            tutorColor = tutor.colorArgb
                            tutorEnabled = tutor.enabled
                            showTutorEditor = true
                        },
                    ) { Text("编辑") }
                    TextButton(
                        onClick = { deleteTutorTarget = tutor },
                        enabled = prefs.tutors.size > 1,
                    ) { Text("删除") }
                }
                HairlineDivider(indent = 52.dp)
                }
            }
            val enabledTutorCount = prefs.tutors.count { it.enabled }
            if (enabledTutorCount < 2) {
                Text(
                    "当前启用的导师不足 2 位，圆桌需要至少启用 2 位导师。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else if (enabledTutorCount > 4) {
                Text(
                    "当前启用的导师超过 4 位，讨论会变长，建议只启用 2–4 位。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    tutorId = ""
                    tutorName = ""
                    tutorRole = ""
                    tutorPrompt = ""
                    tutorColor =
                        accentPresets[prefs.tutors.size % accentPresets.size].second
                    tutorEnabled = true
                    showTutorEditor = true
                },
                enabled = prefs.tutors.size < 6,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (prefs.tutors.size < 6) {
                        "添加导师"
                    } else {
                        "导师已达上限（6 位）"
                    },
                )
            }
        }

        // 8. 深度思考
        SettingsSection(title = "深度思考") {
            if (activeIsDeepSeek) {
                Text(
                    "当前是 DeepSeek：思考档位在上方「深度求索 DeepSeek」里调" +
                        "（关/低/高/最高），学习页也能切换。下面这组是给其他" +
                        "服务商的 reasoning_effort 开关。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            SwitchRow(
                label = "深度思考",
                description = "发送 reasoning_effort 参数让模型先想后答；" +
                    "部分服务商不支持，开启后可能报错，默认关闭。",
                checked = prefs.reasoningEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(reasoningEnabled = checked) }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text("思考强度", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "low" to "低",
                    "medium" to "中",
                    "high" to "高",
                ),
                selected = prefs.reasoningEffort,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(reasoningEffort = value) }
                },
            )
        }

        // 9. 联网搜索
        SettingsSection(title = "联网搜索") {
            SwitchRow(
                label = "联网搜索",
                description = "开启后，在学习页点「联网」时才会搜索，不会自动联网。",
                checked = prefs.searchEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(searchEnabled = checked) }
                },
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchEndpointInput,
                onValueChange = { text ->
                    searchEndpointInput = text
                    viewModel.updatePrefs { it.copy(searchEndpoint = text) }
                },
                label = { Text("搜索接口地址") },
                placeholder = { Text("https://api.tavily.com/search") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "兼容 Tavily 的搜索接口，默认 https://api.tavily.com/search。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            val searchKeySaved = prefs.searchEncryptedKey.isNotBlank()
            OutlinedTextField(
                value = searchKeyInput,
                onValueChange = { searchKeyInput = it },
                label = {
                    Text(
                        if (searchKeySaved) {
                            "搜索 API 密钥（已保存）"
                        } else {
                            "搜索 API 密钥"
                        },
                    )
                },
                placeholder = { Text("tvly-…") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (searchKeySaved) {
                    "密钥已保存，经系统密钥库加密，只保存在本机。"
                } else {
                    "尚未保存搜索密钥；密钥会经系统密钥库加密，只保存在本机。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (searchKeySaved) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        viewModel.saveSearchKey(searchKeyInput.trim())
                        searchKeyInput = ""
                    },
                    enabled = searchKeyInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("保存密钥") }
                OutlinedButton(
                    onClick = { viewModel.clearSearchKey() },
                    enabled = searchKeySaved,
                    modifier = Modifier.weight(1f),
                ) { Text("清除密钥") }
            }
        }

        // 10. 新手引导
        SettingsSection(title = "新手引导") {
            Text(
                "重新查看首次打开应用时的新手引导。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    viewModel.updatePrefs { it.copy(onboardingDone = false) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("重新查看新手引导") }
        }

        // 11. 数据
        SettingsSection(title = "数据") {
            OutlinedButton(
                onClick = { exportLauncher.launch("plenara-backup.json") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("导出全部数据") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    importLauncher.launch(
                        arrayOf("application/json", "text/plain", "*/*"),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("导入数据") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showClearConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "清空全部数据",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // 12. 关于
        SettingsSection(title = "关于") {
            Text("PLENARA", style = MaterialTheme.typography.titleLarge)
            Text(
                "Personalized Learning & Exploration Native Adaptive Reasoning Agent",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                "版本 0.5.0",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "一个学习者，完整的模型，真正的掌握。",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "会话、概念与闪卡都保存在本机；密钥经系统密钥库加密，" +
                    "只发送给你配置的接口地址。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

    }
    }

    // AlertDialogs are platform-centered and inset-safe; long content
    // (tutor editor) scrolls internally.
    deleteProfileTarget?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteProfileTarget = null },
            title = { Text("删除档案？") },
            text = { Text("确定要删除服务商档案「${profile.name}」吗？保存的密钥也会一并删除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteProfile(profile.id)
                        deleteProfileTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteProfileTarget = null }) { Text("取消") }
            },
        )
    }

    if (showTutorEditor) {
        AlertDialog(
            onDismissRequest = { showTutorEditor = false },
            title = { Text(if (tutorId.isBlank()) "添加导师" else "编辑导师") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    OutlinedTextField(
                        value = tutorName,
                        onValueChange = { tutorName = it },
                        label = { Text("导师名字") },
                        placeholder = { Text("例如：苏格拉底") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tutorRole,
                        onValueChange = { tutorRole = it },
                        label = { Text("角色定位") },
                        placeholder = { Text("例如：追问者，负责反问与质疑") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tutorPrompt,
                        onValueChange = { tutorPrompt = it },
                        label = { Text("导师提示词") },
                        placeholder = { Text("写下这位导师的性格与说话方式…") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("头像颜色", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        accentPresets.forEach { (name, value) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color(value))
                                        .then(
                                            if (tutorColor == value) {
                                                Modifier.border(
                                                    3.dp,
                                                    MaterialTheme.colorScheme
                                                        .onSurface,
                                                    CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable { tutorColor = value },
                                )
                                Text(
                                    name,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    SwitchRow(
                        label = "启用该导师",
                        description = "启用后参与多导师圆桌讨论",
                        checked = tutorEnabled,
                        onCheckedChange = { tutorEnabled = it },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveTutor(
                            TutorProfile(
                                id = tutorId.ifBlank {
                                    "tutor_" + System.currentTimeMillis()
                                },
                                name = tutorName.trim(),
                                role = tutorRole.trim(),
                                prompt = tutorPrompt.trim(),
                                colorArgb = tutorColor,
                                enabled = tutorEnabled,
                            ),
                        )
                        showTutorEditor = false
                    },
                    enabled = tutorName.isNotBlank(),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showTutorEditor = false }) {
                    Text("取消")
                }
            },
        )
    }

    deleteTutorTarget?.let { tutor ->
        AlertDialog(
            onDismissRequest = { deleteTutorTarget = null },
            title = { Text("删除导师？") },
            text = { Text("确定要删除导师「${tutor.name}」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteTutor(tutor.id)
                        deleteTutorTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTutorTarget = null }) {
                    Text("取消")
                }
            },
        )
    }

    editQuickIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { editQuickIndex = null },
            title = { Text("编辑快捷指令") },
            text = {
                OutlinedTextField(
                    value = editQuickText,
                    onValueChange = { editQuickText = it },
                    label = { Text("快捷指令") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = editQuickText.trim()
                        if (text.isNotEmpty()) {
                            viewModel.updatePrefs { current ->
                                val list = current.quickPrompts.toMutableList()
                                if (index in list.indices) list[index] = text
                                current.copy(quickPrompts = list)
                            }
                        }
                        editQuickIndex = null
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editQuickIndex = null }) { Text("取消") }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空全部数据？") },
            text = {
                Text("所有会话、概念与闪卡都会被删除，此操作无法撤销。建议先导出备份。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllData()
                        showClearConfirm = false
                    },
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }
}

/**
 * Telegram-style grouped section: accent header above a flat rounded
 * block (radius 18) holding the rows. Content keeps its own controls.
 */
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TelegramSectionHeader(title)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            content()
        }
    }
}

/** Slider/option label: title on the left, grey value on the right. */
@Composable
private fun ValueLabel(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconChip(
                glyph = label.trim().firstOrNull()?.toString() ?: "开",
                color = avatarColorFor(label),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        HairlineDivider(indent = 42.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionChips(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..255f,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(
            "${value.toInt()}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
