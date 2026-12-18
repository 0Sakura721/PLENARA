package com.plenara.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.Growth
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.modelList
import com.plenara.app.data.TutorProfile

private val accentPresets = listOf(
    "极光蓝" to 0xFF2AABEEL,
    "青绿" to 0xFF0E5A63L,
    "蓝色" to 0xFF1565C0L,
    "紫色" to 0xFF6A1B9AL,
    "粉色" to 0xFFC2185BL,
    "红色" to 0xFFC62828L,
    "橙色" to 0xFFEF6C00L,
    "绿色" to 0xFF2E7D32L,
    "棕色" to 0xFF5D4037L,
)


/** Settings categories (v0.9.0): 「我的」is a category navigator. */
private enum class SettingsCategory(
    val title: String,
    val icon: PIconKind,
) {
    MODEL("模型与 Agent", PIconKind.Model),
    LEARN("学习偏好", PIconKind.Learn),
    APPEARANCE("外观与动效", PIconKind.Appearance),
    DATA("资料与数据", PIconKind.Data),
    ABOUT("关于", PIconKind.About),
}

/** One searchable settings entry: tapping a result opens its category. */
private data class SettingsSearchEntry(
    val title: String,
    val category: SettingsCategory,
    val keywords: String,
)

private val settingsSearchIndex = listOf(
    SettingsSearchEntry("模型配置", SettingsCategory.MODEL, "模型 配置 密钥 api key 服务商 端点 提供商"),
    SettingsSearchEntry("深度求索 DeepSeek", SettingsCategory.MODEL, "deepseek 深度求索 思考 余额 智能路由 用量"),
    SettingsSearchEntry("Agent 工具", SettingsCategory.MODEL, "agent 工具 轮次 抓取 js 执行 复核 toolcall"),
    SettingsSearchEntry("联网搜索", SettingsCategory.MODEL, "联网 搜索 tavily 搜索密钥"),
    SettingsSearchEntry("导师人格", SettingsCategory.LEARN, "导师 人格 提示词 回复 语言 长度 系统提示词"),
    SettingsSearchEntry("多导师圆桌", SettingsCategory.LEARN, "圆桌 多导师 讨论 圈数"),
    SettingsSearchEntry("快捷指令", SettingsCategory.LEARN, "快捷指令 快捷 指令"),
    SettingsSearchEntry("功能开关", SettingsCategory.LEARN, "功能 开关 流式 记忆 朗读 触感 震动 常亮 组件"),
    SettingsSearchEntry("外观", SettingsCategory.APPEARANCE, "外观 主题 颜色 风格 背景 字体 气泡 动效 动画 头像 底栏 动态取色 圆角"),
    SettingsSearchEntry("资料库", SettingsCategory.DATA, "资料 资料库 文档 导入资料"),
    SettingsSearchEntry("数据", SettingsCategory.DATA, "数据 导出 导入 备份 清空 用量统计"),
    SettingsSearchEntry("新手引导", SettingsCategory.ABOUT, "新手 引导 教程"),
    SettingsSearchEntry("关于", SettingsCategory.ABOUT, "关于 版本 plenara 介绍"),
    SettingsSearchEntry("成长与徽章", SettingsCategory.ABOUT, "成长 徽章 等级 经验 xp"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: PlenaraViewModel,
    modifier: Modifier = Modifier,
    onOpenSources: () -> Unit = {},
) {
    val prefs by viewModel.prefs.collectAsState()
    val growth by viewModel.growth.collectAsState()
    val usageRows by viewModel.usageRows.collectAsState()
    val context = LocalContext.current
    val activeProfile = prefs.activeProfile()
    val activeIsDeepSeek = activeProfile != null &&
        DeepSeek.isDeepSeek(activeProfile.baseUrl)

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
    // 快捷指令状态
    var newQuickPrompt by remember { mutableStateOf("") }
    var editQuickIndex by remember { mutableStateOf<Int?>(null) }
    var editQuickText by remember { mutableStateOf("") }

    var showClearConfirm by remember { mutableStateOf(false) }
    var showSetupWizard by remember { mutableStateOf(false) }
    var settingsQuery by remember { mutableStateOf("") }
    EnsureDefaultConfig(viewModel)
    // v0.9.0 category navigation: null = category home; a category opens
    // its detail page (single pane) or fills the detail pane (wide).
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val category = SettingsCategory.entries.firstOrNull { it.name == categoryName }
    val adaptive = LocalAdaptive.current
    val wideSettings = adaptive.widthClass != WindowWidthClass.Compact
    BackHandler(enabled = category != null && !wideSettings) {
        categoryName = null
    }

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

    val bottomBarInset = LocalBottomBarInset.current

    @Composable
    fun categoryAccent(cat: SettingsCategory): Color {
        val accents = rememberSectionAccents(5)
        return accents[cat.ordinal % accents.size]
    }

    @Composable
    fun categorySummary(cat: SettingsCategory): String = when (cat) {
        SettingsCategory.MODEL -> {
            val profile = prefs.activeProfile()
            val model = profile?.modelList()?.firstOrNull() ?: profile?.model.orEmpty()
            when {
                profile == null -> "尚未配置模型"
                model.isBlank() -> profile.name
                else -> "${profile.name} · $model"
            }
        }
        SettingsCategory.LEARN -> {
            val persona = SystemPrompt.PERSONAS
                .firstOrNull { it.id == prefs.personaId }?.name ?: "导师人格"
            val tutors = prefs.tutors.count { it.enabled }
            "$persona · 圆桌 $tutors 位导师 · ${prefs.replyLength}回复"
        }
        SettingsCategory.APPEARANCE -> {
            val mode = when (prefs.themeMode) {
                "light" -> "浅色"
                "dark" -> "深色"
                else -> "跟随系统"
            }
            val preset = when (prefs.stylePreset) {
                "classic" -> "经典"
                "custom" -> "自定义"
                else -> "墨与极光"
            }
            "$mode · $preset · 动效${
                when (prefs.motionLevel) {
                    "off" -> "关"
                    "light" -> "轻"
                    else -> "标准"
                }
            }"
        }
        SettingsCategory.DATA -> "资料库 · 导出 / 导入 / 清空"
        SettingsCategory.ABOUT -> "PLENARA 0.9.0 · 新手引导"
    }

    @Composable
    fun SettingsHome() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp + bottomBarInset),
        ) {
        PTopBar(
            title = "我的",
            subtitle = "模型、外观、人格与数据，改动即时生效",
        )

        // 个人资料头：accent 渐变卡（头像 / 等级 / 连续天数 / XP）
        val level = Growth.levelForXp(growth.xp).coerceAtLeast(1)
        val accent = Color(prefs.accentColor)
        val scheme = MaterialTheme.colorScheme
        val heroBrush = remember(accent, scheme.surfaceContainerHigh, scheme.background) {
            Brush.linearGradient(
                listOf(
                    blendColor(accent, scheme.surfaceContainerHigh, 0.72f),
                    blendColor(accent.shiftHue(-28f), scheme.background, 0.82f),
                ),
            )
        }
        PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(heroBrush)
                    .border(
                        0.7.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        RoundedCornerShape(26.dp),
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp),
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
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Lv.$level · ${Growth.levelTitle(level)} · ${growth.xp} XP",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        "连续学习 ${growth.streakDays} 天" +
                            if (growth.freezeCount > 0) {
                                " · 补签卡 ${growth.freezeCount} 张"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }

        // 模型状态卡：配置名 + 状态点 + 模型；点按滚动到模型配置，
        // 没填密钥时直接打开设置向导。
        val statusProfile = activeProfile
        val statusModel = statusProfile?.modelList()?.firstOrNull()
            ?: statusProfile?.model.orEmpty()
        val statusReady = statusProfile != null &&
            statusProfile.baseUrl.isNotBlank() && statusModel.isNotBlank() &&
            (statusProfile.hasKey ||
                (statusProfile.advanced.keyPoolEnabled &&
                    statusProfile.keyPool.any { it.hasKey }))
        PlenaraEntrance(index = 1, motionLevel = prefs.motionLevel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        0.7.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                        RoundedCornerShape(20.dp),
                    )
                    .plenaraPressScaleClickable(prefs.motionLevel) {
                        if (statusReady) {
                            categoryName = SettingsCategory.MODEL.name
                        } else {
                            showSetupWizard = true
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PStatusDot(
                    color = if (statusReady) {
                        MaterialTheme.colorScheme.successColor
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        statusProfile?.name?.ifBlank { "模型配置" } ?: "尚未配置模型",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            statusReady -> "$statusModel · 已就绪，点按查看配置"
                            statusProfile != null ->
                                "$statusModel · 还没填密钥，点按填入"
                            else -> "点按填入 API 密钥开始"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    if (statusReady) "配置" else "填入密钥",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (!statusReady) {
            Button(
                onClick = { showSetupWizard = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .heightIn(min = 52.dp)
                    .padding(top = 10.dp),
            ) { Text("填入 API 密钥开始") }
        }

        // 设置搜索：按关键词过滤下方分组
        PillSearchField(
            value = settingsQuery,
            onValueChange = { settingsQuery = it },
            placeholder = "搜索设置（例如：密钥 / 主题 / 动效）",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        )


        // 分类导航 / 搜索结果
        val query = settingsQuery.trim()
        if (query.isNotEmpty()) {
            val results = settingsSearchIndex.filter { entry ->
                entry.title.contains(query, ignoreCase = true) ||
                    entry.keywords.contains(query, ignoreCase = true) ||
                    entry.category.title.contains(query, ignoreCase = true)
            }
            PSectionTitle("搜索结果", modifier = Modifier.padding(horizontal = 12.dp))
            if (results.isEmpty()) {
                Text(
                    "没有找到与「$query」相关的设置，换个关键词试试。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else {
                PCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    contentPadding = 4.dp,
                ) {
                    results.forEachIndexed { index, entry ->
                        PNavRow(
                            icon = entry.category.icon,
                            iconColor = categoryAccent(entry.category),
                            title = entry.title,
                            subtitle = entry.category.title,
                            onClick = {
                                categoryName = entry.category.name
                                settingsQuery = ""
                            },
                        )
                        if (index < results.lastIndex) PHairline(indent = 62.dp)
                    }
                }
            }
        } else {
            PSectionTitle("设置", modifier = Modifier.padding(horizontal = 12.dp))
            PCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                contentPadding = 4.dp,
            ) {
                SettingsCategory.entries.forEachIndexed { index, entry ->
                    PNavRow(
                        icon = entry.icon,
                        iconColor = categoryAccent(entry),
                        title = entry.title,
                        subtitle = categorySummary(entry),
                        selected = wideSettings &&
                            (category ?: SettingsCategory.MODEL) == entry,
                        onClick = { categoryName = entry.name },
                    )
                    if (index < SettingsCategory.entries.lastIndex) {
                        PHairline(indent = 62.dp)
                    }
                }
            }
        }
        // 成长
        SettingsSection(title = "成长", glyph = "成", motionLevel = prefs.motionLevel) {
            GrowthCard(viewModel)
            Spacer(Modifier.height(16.dp))
            BadgesSection(viewModel)
        }
        }
    }

    @Composable
    fun SettingsDetail(cat: SettingsCategory, showBack: Boolean) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp + bottomBarInset),
        ) {
            PTopBar(
                title = cat.title,
                subtitle = categorySummary(cat),
                onBack = if (showBack) {
                    { categoryName = null }
                } else {
                    null
                },
            )
        // 1. 模型配置（Operit 式配置预设，见 ModelConfigScreen.kt）
        if (cat == SettingsCategory.MODEL) {
            ModelConfigSection(viewModel = viewModel, prefs = prefs)
        }

        // 1.5 DeepSeek 全局项（当前配置为 DeepSeek 时显示；余额查询在
        // 上方模型配置的 DeepSeek 卡片里）
        if (cat == SettingsCategory.MODEL && activeIsDeepSeek && activeProfile != null) {
            SettingsSection(
                title = "深度求索 DeepSeek",
                glyph = "深",
                collapsible = true,
                initiallyExpanded = true,
                motionLevel = prefs.motionLevel,
            ) {
                Text(
                    "当前模型：${DeepSeek.displayName(activeProfile.modelList().firstOrNull() ?: activeProfile.model)}" +
                        "（${activeProfile.model}）",
                    style = MaterialTheme.typography.bodyMedium,
                )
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
                    "学习页里也能随时切换；模型配置里的思考规则命中时以规则为准。" +
                        "思考过程会以可折叠卡片显示在回答上方。",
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
        if (cat == SettingsCategory.APPEARANCE) {
        SettingsSection(title = "外观", glyph = "观", motionLevel = prefs.motionLevel) {
            Text("动效强度", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "off" to "关",
                    "light" to "轻",
                    "standard" to "标准",
                ),
                selected = prefs.motionLevel,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(motionLevel = value) }
                },
            )
            Text(
                "控制入场、按压与展开动画；关掉后界面更跟手、更省电。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("风格预设", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "telegram" to "墨与极光",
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
                description = "手机竖屏时底部导航变成悬浮胶囊；" +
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

        }
        // 3. 导师人格
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "导师人格",
            glyph = "师",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        // 5. 快捷指令
        }
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "快捷指令",
            glyph = "捷",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        }
        // 6. 功能开关
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(title = "功能开关", glyph = "开", motionLevel = prefs.motionLevel) {
            SwitchRow(
                label = "流式输出",
                description = "逐字显示回复，而不是等全部生成完",
                checked = prefs.streaming,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(streaming = checked) }
                },
            )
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

        }
        // 7. 多导师圆桌
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "多导师圆桌",
            glyph = "桌",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        }
        // 9. 联网搜索
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "联网搜索",
            glyph = "网",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        }
        // 9.5 Agent 工具（模型满血包）
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "Agent 工具",
            glyph = "具",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text(
                "开启原生 ToolCall 后，模型可以查你的学习状态、错题、" +
                    "资料与历史会话，联网搜索、抓取网页，并用 JS 沙箱" +
                    "验证计算。工具调用过程会在回复上方以时间线显示。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text("工具调用轮次上限", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "3" to "3 轮",
                    "5" to "5 轮",
                    "8" to "8 轮（推荐）",
                    "12" to "12 轮",
                ),
                selected = prefs.agentToolRounds.toString(),
                onSelect = { value ->
                    viewModel.updatePrefs {
                        it.copy(agentToolRounds = value.toInt())
                    }
                },
            )
            Text(
                "轮次越多模型查证越充分，但耗时与 token 消耗也越多；" +
                    "最后一轮会收回工具，强制模型给出回答。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "允许模型抓取网页",
                description = "模型可打开链接读取正文（已拦截内网地址）",
                checked = prefs.agentWebFetchEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(agentWebFetchEnabled = checked)
                    }
                },
            )
            SwitchRow(
                label = "允许模型主动搜索",
                description = "模型可在思考中途自行联网搜索（需先配置上方搜索密钥）",
                checked = prefs.agentWebSearchToolEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(agentWebSearchToolEnabled = checked)
                    }
                },
            )
            SwitchRow(
                label = "允许模型执行 JS",
                description = "在设备沙箱中运行 JS 验证计算（无网络、无文件访问）",
                checked = prefs.agentJsEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(agentJsEnabled = checked)
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text("答案复核", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "off" to "关",
                    "hard" to "难题自动",
                    "always" to "总是",
                ),
                selected = prefs.answerReviewMode,
                onSelect = { value ->
                    viewModel.updatePrefs {
                        it.copy(answerReviewMode = value)
                    }
                },
            )
            Text(
                "回答显示后，用第二个模型（DeepSeek 时为 Pro）检查" +
                    "事实与计算错误，发现问题会给出复核修正。" +
                    "会多一次调用、增加耗时与费用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        }
        // 10. 新手引导
        if (cat == SettingsCategory.ABOUT) {
        SettingsSection(
            title = "新手引导",
            glyph = "引",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        }
        if (cat == SettingsCategory.DATA) {
            PSectionTitle("资料库", modifier = Modifier.padding(horizontal = 12.dp))
            PCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                contentPadding = 4.dp,
            ) {
                PNavRow(
                    icon = PIconKind.Sources,
                    iconColor = MaterialTheme.colorScheme.primary,
                    title = "打开资料库",
                    subtitle = "导入文本资料，学习时引用原文",
                    onClick = onOpenSources,
                )
            }
        }
        // 11. 数据
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "数据",
            glyph = "数",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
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

        }
        // 12. 关于
        if (cat == SettingsCategory.ABOUT) {
        SettingsSection(
            title = "关于",
            glyph = "关",
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text("PLENARA", style = MaterialTheme.typography.titleLarge)
            Text(
                "Personalized Learning & Exploration Native Adaptive Reasoning Agent",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                "版本 0.9.0",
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
    }

    if (wideSettings) {
        // Wide: category list + detail side by side.
        Row(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.width(348.dp).fillMaxHeight()) {
                SettingsHome()
            }
            Box(
                modifier = Modifier
                    .width(0.7.dp)
                    .fillMaxHeight()
                    .background(
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
            )
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                AdaptiveCenter(maxWidth = 720.dp) {
                    SettingsDetail(
                        cat = category ?: SettingsCategory.MODEL,
                        showBack = false,
                    )
                }
            }
        }
    } else {
        // Compact: category home pushes the detail page (slide + fade).
        AdaptiveCenter(maxWidth = 680.dp, modifier = modifier) {
            AnimatedContent(
                targetState = category,
                transitionSpec = {
                    if (prefs.motionLevel == "off") {
                        fadeIn() togetherWith fadeOut()
                    } else if (targetState != null) {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 4 } + fadeOut())
                    } else {
                        (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { it / 4 } + fadeOut())
                    }
                },
                label = "settingsCategory",
            ) { cat ->
                if (cat == null) {
                    SettingsHome()
                } else {
                    SettingsDetail(cat = cat, showBack = true)
                }
            }
        }
    }
    if (showSetupWizard) {
        SetupWizardSheet(
            viewModel = viewModel,
            onDismiss = { showSetupWizard = false },
        )
    }

    // AlertDialogs are platform-centered and inset-safe; long content
    // (tutor editor) scrolls internally.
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
 * Grouped settings section: icon-chip header (tap to collapse when
 * [collapsible]) above a layered tonal block (radius 20). Advanced
 * sections start folded; searching force-expands via the caller's
 * visibility filter plus [initiallyExpanded] handling below.
 */
@Composable
internal fun SettingsSection(
    title: String,
    glyph: String = title.firstOrNull()?.toString() ?: "设",
    collapsible: Boolean = false,
    initiallyExpanded: Boolean = true,
    motionLevel: String = "standard",
    content: @Composable () -> Unit,
) {
    var expanded by remember(title, initiallyExpanded) {
        mutableStateOf(initiallyExpanded)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (collapsible) {
                        Modifier.clickable { expanded = !expanded }
                    } else {
                        Modifier
                    },
                )
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconChip(glyph = glyph, color = avatarColorFor(title), size = 28.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (collapsible) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(
            visible = !collapsible || expanded,
            enter = if (motionLevel == "off") {
                fadeIn()
            } else {
                fadeIn() + expandVertically()
            },
            exit = if (motionLevel == "off") {
                fadeOut()
            } else {
                fadeOut() + shrinkVertically()
            },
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

/** Slider/option label: title on the left, grey value on the right. */
@Composable
internal fun ValueLabel(title: String, value: String) {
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
internal fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PSwitchRow(
            label = label,
            description = description,
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
        PHairline()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OptionChips(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    if (options.size in 2..4) {
        PSegmented(options = options, selected = selected, onSelect = onSelect)
    } else {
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
