package com.plenara.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.plenara.app.agent.CustomToolDef
import com.plenara.app.agent.CustomTools
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.Growth
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.ModelSlot
import com.plenara.app.data.modelList
import com.plenara.app.data.TutorProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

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

/**
 * One searchable settings entry: tapping a result opens its category,
 * scrolls the detail LazyColumn to [anchorSection] (the
 * "detail-section-N" item index, v0.11.0 包二) and briefly highlights
 * it. Null anchor = category only (content lives on the settings home).
 */
private data class SettingsSearchEntry(
    val title: String,
    val category: SettingsCategory,
    val keywords: String,
    val anchorSection: Int? = null,
)

private val settingsSearchIndex = listOf(
    SettingsSearchEntry("模型配置", SettingsCategory.MODEL, "模型 配置 密钥 api key 服务商 端点 提供商", 0),
    SettingsSearchEntry("模型槽位", SettingsCategory.MODEL, "模型槽位 槽位 大纲 内容 出题 语音 tts 分阶段模型", 0),
    SettingsSearchEntry("讲义库", SettingsCategory.LEARN, "讲义库 讲义 课件 pptx html 导出讲义", 23),
    SettingsSearchEntry("项目式学习", SettingsCategory.LEARN, "项目式学习 pbl 项目 里程碑 动手 复盘", 23),
    SettingsSearchEntry("AI 同学", SettingsCategory.LEARN, "ai同学 同学 圆桌 小满", 6),
    SettingsSearchEntry("课堂模式", SettingsCategory.LEARN, "课堂模式 课堂 上课 进入课堂 老师讲解 同学讨论 互动小测 讲授语音", 6),
        SettingsSearchEntry("建议追问", SettingsCategory.LEARN, "建议追问 追问 chips 补充问题 回复后建议", 6),
    SettingsSearchEntry("深度求索 DeepSeek", SettingsCategory.MODEL, "deepseek 深度求索 思考 思考展示 流式渐显 余额 智能路由 用量", 0),
    SettingsSearchEntry("Agent 工具", SettingsCategory.MODEL, "agent 工具 轮次 抓取 js 执行 复核 toolcall 子代理 委派 提问", 8),
    SettingsSearchEntry("联网搜索", SettingsCategory.MODEL, "联网 搜索 tavily 搜索密钥", 7),
    SettingsSearchEntry("向量检索模型", SettingsCategory.MODEL, "向量 embedding 嵌入 资料检索 语义", 9),
    SettingsSearchEntry("生图", SettingsCategory.MODEL, "生图 图片生成 画图 image", 9),
    SettingsSearchEntry("子代理", SettingsCategory.MODEL, "子代理 委派 delegate 分工 并行", 8),
    SettingsSearchEntry("结构化提问", SettingsCategory.MODEL, "提问 结构化 ask 选项 澄清", 8),
    SettingsSearchEntry("自定义 HTTP 工具", SettingsCategory.MODEL, "自定义 工具 http api 接口 请求 内网 导入导出工具", 10),
    SettingsSearchEntry("MCP 服务器", SettingsCategory.MODEL, "mcp 服务器 工具 协议 远程 插头", 16),
    SettingsSearchEntry("学习闭环", SettingsCategory.LEARN, "诊断 先测测我 入门诊断 周报 学习周报 掌握度 校准 变式", 15),
    SettingsSearchEntry("检查更新", SettingsCategory.ABOUT, "更新 检查更新 新版本 下载 安装 apk", 17),
    SettingsSearchEntry("自动长期记忆", SettingsCategory.LEARN, "自动 长期记忆 记忆 提取", 5),
    SettingsSearchEntry("导入 OCR", SettingsCategory.LEARN, "ocr 识别 图片 pdf 导入 文字识别", 5),
    SettingsSearchEntry("每日复习提醒", SettingsCategory.DATA, "提醒 每日 复习 通知 时间 通知权限 精确闹钟", 12),
    SettingsSearchEntry("通知与精确闹钟权限", SettingsCategory.DATA, "通知权限 精确闹钟 权限 申请 系统设置 提醒不弹出", 12),
    SettingsSearchEntry("分享自动发送", SettingsCategory.LEARN, "分享 自动发送 预填 发送到 学习 选中文本", 5),
    SettingsSearchEntry("资料向量化", SettingsCategory.DATA, "资料 向量化 向量 索引 embedding", 12),
    SettingsSearchEntry("导师人格", SettingsCategory.LEARN, "导师 人格 提示词 回复 语言 长度 系统提示词", 3),
    SettingsSearchEntry("多导师圆桌", SettingsCategory.LEARN, "圆桌 多导师 讨论 圈数 ai同学", 6),
    SettingsSearchEntry("快捷指令", SettingsCategory.LEARN, "快捷指令 快捷 指令", 4),
    SettingsSearchEntry("功能开关", SettingsCategory.LEARN, "功能 开关 流式 记忆 朗读 触感 震动 常亮 组件", 5),
    SettingsSearchEntry("外观", SettingsCategory.APPEARANCE, "外观 主题 颜色 风格 背景 字体 气泡 动效 动画 头像 底栏 动态取色 圆角", 2),
    SettingsSearchEntry("资料库", SettingsCategory.DATA, "资料 资料库 文档 导入资料", 11),
    SettingsSearchEntry("数据", SettingsCategory.DATA, "数据 导出 导入 备份 清空 用量统计", 13),
    SettingsSearchEntry("自动备份", SettingsCategory.DATA, "自动备份 备份 文件夹 加密备份 恢复备份 备份历史 备份密码", 18),
    SettingsSearchEntry("WebDAV", SettingsCategory.DATA, "webdav 同步 服务器 上传 下载 坚果云 nextcloud 云备份", 19),
    SettingsSearchEntry("存储用量", SettingsCategory.DATA, "存储 用量 空间 占用 数据库 缓存 生成文件 图片附件", 20),
    SettingsSearchEntry("缓存清理", SettingsCategory.DATA, "缓存清理 清理缓存 自动清理 缓存过期", 20),
    SettingsSearchEntry("回收站", SettingsCategory.DATA, "回收站 恢复删除 彻底删除 清空回收站 保留天数", 21),
    SettingsSearchEntry("应用锁", SettingsCategory.DATA, "应用锁 pin 锁屏 生物识别 指纹 面容 禁止截图 隐私", 22),
    SettingsSearchEntry("自动删除", SettingsCategory.DATA, "自动删除 自动过期 到期删除 硬删 数据制度 会话过期", 22),
    SettingsSearchEntry("新手引导", SettingsCategory.ABOUT, "新手 引导 教程", 11),
    SettingsSearchEntry("关于", SettingsCategory.ABOUT, "关于 版本 cognara plenara 介绍", 14),
    SettingsSearchEntry("界面语言", SettingsCategory.APPEARANCE, "语言 language 中文 english 英文 界面语言", 2),
    SettingsSearchEntry("动态定时生成", SettingsCategory.LEARN, "动态 定时生成 feed 后台生成 卡片", 5),
    SettingsSearchEntry("语音 TTS", SettingsCategory.MODEL, "语音 tts 朗读 音色 克隆 自定义音色 同学语音", 9),
    SettingsSearchEntry("成长与徽章", SettingsCategory.ABOUT, "成长 徽章 等级 经验 xp"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: PlenaraViewModel,
    modifier: Modifier = Modifier,
    onOpenSources: () -> Unit = {},
    onOpenDeckLibrary: () -> Unit = {},
    onOpenPbl: () -> Unit = {},
    /**
     * Called after the daily-reminder prefs change so the caller can
     * (re)schedule or cancel the reminder; prefs are already saved.
     */
    onDailyReminderChanged: (enabled: Boolean, hour: Int, minute: Int) -> Unit =
        { _, _, _ -> },
) {
    val prefs by viewModel.prefs.collectAsState()
    val s = Strings.of(prefs.language)
    val growth by viewModel.growth.collectAsState()
    val usageRows by viewModel.usageRows.collectAsState()
    // v0.11.1：分类摘要显示回收站计数（四类合计）。
    val trashSessionCount = viewModel.trashSessions.collectAsState().value.size
    val trashSourceCount = viewModel.trashSources.collectAsState().value.size
    val trashWrongCount = viewModel.trashWrong.collectAsState().value.size
    val trashCardCount = viewModel.trashCards.collectAsState().value.size
    val trashDeckCount = viewModel.trashDecks.collectAsState().value.size
    val trashTotalCount = trashSessionCount + trashSourceCount +
        trashWrongCount + trashCardCount + trashDeckCount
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
    // v0.11.0 包二：搜索定位锚点。点击结果记下目标分区，详情页
    // LazyColumn 滚动到对应条目并短暂高亮；requestId 保证重复点同一
    // 条目也能再次定位。
    var pendingAnchorSection by remember { mutableStateOf<Int?>(null) }
    var anchorRequestId by remember { mutableIntStateOf(0) }
    var highlightedSection by remember { mutableStateOf<Int?>(null) }
    // 首次开启每日提醒时触发通知权限申请（权限卡在提醒分区内）。
    var reminderPermissionRequestSignal by remember { mutableIntStateOf(0) }
    EnsureDefaultConfig(viewModel)
    // v0.9.0 category navigation: null = category home; a category opens
    // its detail page (single pane) or fills the detail pane (wide).
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val category = SettingsCategory.entries.firstOrNull { it.name == categoryName }
    val adaptive = LocalAdaptive.current
    val wideSettings = adaptive.widthClass != WindowWidthClass.Compact
    BackHandler(enabled = category != null && !wideSettings && LocalPageVisible.current) {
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

    // v0.10.0：向量 / 生图模型名（全局偏好，输入即保存）
    var embeddingModelInput by remember { mutableStateOf(prefs.embeddingModel) }
    var imageModelInput by remember { mutableStateOf(prefs.imageModel) }
    // v0.19.0 TTS: local input state, debounced prefs writes (same
    // keyboard-stability pattern as the model-name fields above).
    var ttsBaseUrlInput by remember { mutableStateOf(prefs.ttsBaseUrl) }
    var ttsModelInput by remember { mutableStateOf(prefs.ttsModel) }
    var ttsVoiceInput by remember { mutableStateOf(prefs.ttsVoice) }
    var ttsCustomVoiceInput by remember {
        mutableStateOf(prefs.ttsCustomVoiceId)
    }
    val settingsScope = rememberCoroutineScope()
    // v0.11.0 keyboard stability: text fields keep local state as the
    // source of truth; prefs writes are debounced so per-keystroke
    // prefs emissions cannot recompose the whole tree / reset IME.
    LaunchedEffect(searchEndpointInput) {
        delay(600)
        if (searchEndpointInput != prefs.searchEndpoint) {
            viewModel.updatePrefs { it.copy(searchEndpoint = searchEndpointInput) }
        }
    }
    LaunchedEffect(embeddingModelInput) {
        delay(600)
        if (embeddingModelInput.trim() != prefs.embeddingModel) {
            viewModel.updatePrefs {
                it.copy(embeddingModel = embeddingModelInput.trim())
            }
        }
    }
    LaunchedEffect(imageModelInput) {
        delay(600)
        if (imageModelInput.trim() != prefs.imageModel) {
            viewModel.updatePrefs { it.copy(imageModel = imageModelInput.trim()) }
        }
    }
    LaunchedEffect(ttsBaseUrlInput) {
        delay(600)
        if (ttsBaseUrlInput.trim() != prefs.ttsBaseUrl) {
            viewModel.updatePrefs {
                it.copy(ttsBaseUrl = ttsBaseUrlInput.trim())
            }
        }
    }
    LaunchedEffect(ttsModelInput) {
        delay(600)
        if (ttsModelInput.trim() != prefs.ttsModel) {
            viewModel.updatePrefs { it.copy(ttsModel = ttsModelInput.trim()) }
        }
    }
    LaunchedEffect(ttsVoiceInput) {
        delay(600)
        if (ttsVoiceInput.trim() != prefs.ttsVoice) {
            viewModel.updatePrefs { it.copy(ttsVoice = ttsVoiceInput.trim()) }
        }
    }
    LaunchedEffect(ttsCustomVoiceInput) {
        delay(600)
        if (ttsCustomVoiceInput.trim() != prefs.ttsCustomVoiceId) {
            viewModel.updatePrefs {
                it.copy(ttsCustomVoiceId = ttsCustomVoiceInput.trim())
            }
        }
    }

    // 自定义 HTTP 工具。v0.11.0 包二：请求头值加密存储，内存里是
    // 解密后的明文形（编辑/导出/测试用）；解密在 IO 线程异步完成，
    // 不在组合/点击路径同步加解密。保存先乐观更新列表，再 IO 加密
    // 写回（Mutex 串行化，避免快速连改时写回乱序）。
    var customTools by remember { mutableStateOf<List<CustomToolDef>>(emptyList()) }
    LaunchedEffect(prefs.customToolsJson) {
        val stored = prefs.customToolsJson
        customTools = withContext(Dispatchers.IO) {
            CustomTools.decrypted(CustomTools.parse(stored))
        }
    }
    val customToolsSaveMutex = remember { Mutex() }
    fun saveCustomTools(list: List<CustomToolDef>) {
        customTools = list
        settingsScope.launch {
            customToolsSaveMutex.withLock {
                val stored = CustomTools.toStoredJson(list)
                viewModel.updatePrefs { it.copy(customToolsJson = stored) }
            }
        }
    }
    var showToolEditor by remember { mutableStateOf(false) }
    var editingToolId by remember { mutableStateOf<String?>(null) }
    var toolNameInput by remember { mutableStateOf("") }
    var toolDescInput by remember { mutableStateOf("") }
    var toolParamsInput by remember { mutableStateOf("") }
    var toolUrlInput by remember { mutableStateOf("") }
    var toolMethodInput by remember { mutableStateOf("GET") }
    var toolHeadersInput by remember { mutableStateOf("{}") }
    var toolBodyInput by remember { mutableStateOf("") }
    var toolEnabledInput by remember { mutableStateOf(true) }
    var toolEditorError by remember { mutableStateOf("") }
    var deleteToolTarget by remember { mutableStateOf<CustomToolDef?>(null) }
    var showIntranetConfirm by remember { mutableStateOf(false) }
    var toolsMessage by remember { mutableStateOf("") }
    // 工具测试对话框
    var testToolTarget by remember { mutableStateOf<CustomToolDef?>(null) }
    var testArgsInput by remember { mutableStateOf("{}") }
    var testRunning by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    var pendingToolsExport by remember { mutableStateOf("") }

    val exportToolsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null && pendingToolsExport.isNotEmpty()) {
          settingsScope.launch(Dispatchers.IO) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(pendingToolsExport.toByteArray(Charsets.UTF_8))
                }
                toolsMessage = "自定义工具已导出。"
            } catch (e: Exception) {
                toolsMessage = "导出失败，请换个位置再试。"
            }
          }
        }
    }

    val importToolsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
          settingsScope.launch(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                val imported = text?.let { CustomTools.parse(it) }.orEmpty()
                if (imported.isEmpty()) {
                    toolsMessage = "没有读到可导入的工具，请确认文件是导出的工具 JSON。"
                } else {
                    val existing = CustomTools.decrypted(
                        CustomTools.parse(prefs.customToolsJson),
                    )
                    val existingIds = existing.map { it.id }.toMutableSet()
                    val merged = existing + imported.map { def ->
                        if (def.id in existingIds) {
                            def.copy(id = CustomTools.newId()).also {
                                existingIds.add(it.id)
                            }
                        } else {
                            existingIds.add(def.id)
                            def
                        }
                    }
                    saveCustomTools(merged)
                    toolsMessage = "已导入 ${imported.size} 个工具。" +
                        if (prefs.customToolsEnabled) {
                            ""
                        } else {
                            "总开关还没开启，开启后模型才能调用。"
                        }
                }
            } catch (e: Exception) {
                toolsMessage = "导入失败，请确认文件可读且是工具 JSON。"
            }
          }
        }
    }

    var pendingImportText by remember { mutableStateOf<String?>(null) }
    pendingImportText?.let { importText ->
        AlertDialog(
            onDismissRequest = { pendingImportText = null },
            title = { Text("导入并覆盖全部数据？") },
            text = {
                Text("导入会用文件内容替换当前全部会话、讲义与复习数据，" +
                    "此操作不可撤销。建议先导出一份备份。")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImportText = null
                    viewModel.importJson(importText)
                }) { Text("覆盖导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportText = null }) {
                    Text(s.cancel)
                }
            },
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportJson { json ->
              settingsScope.launch(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openOutputStream(uri)
                    if (stream == null) {
                        viewModel.notify("导出失败：无法写入所选文件")
                    } else {
                        stream.use { output ->
                            output.write(json.toByteArray(Charsets.UTF_8))
                        }
                        viewModel.notify("已导出全部数据")
                    }
                } catch (e: Exception) {
                    viewModel.notify("导出失败：${e.message ?: "写入出错"}")
                }
              }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
          settingsScope.launch(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                if (text != null) {
                    pendingImportText = text
                } else {
                    viewModel.notify("导入失败：无法读取所选文件")
                }
            } catch (e: Exception) {
                viewModel.notify("导入失败：${e.message ?: "读取出错"}")
            }
          }
        }
    }

    val bottomBarInset = LocalBottomBarInset.current

    @Composable
    fun categoryAccent(cat: SettingsCategory): Color {
        val scheme = MaterialTheme.colorScheme
        return when (cat) {
            SettingsCategory.MODEL -> scheme.primary
            SettingsCategory.LEARN -> scheme.growthColor
            SettingsCategory.APPEARANCE -> scheme.wrongColor
            SettingsCategory.DATA -> scheme.sourcesColor
            SettingsCategory.ABOUT -> scheme.reviewColor
        }
    }

    fun categoryTitle(cat: SettingsCategory): String = when (cat) {
        SettingsCategory.MODEL -> s.catModel
        SettingsCategory.LEARN -> s.catLearn
        SettingsCategory.APPEARANCE -> s.catAppearance
        SettingsCategory.DATA -> s.catData
        SettingsCategory.ABOUT -> s.catAbout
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
        SettingsCategory.DATA -> {
            val backup = when (prefs.autoBackupMode) {
                "daily" -> "自动备份每天"
                "weekly" -> "自动备份每周"
                else -> "自动备份关"
            }
            if (trashTotalCount > 0) {
                "$backup · 回收站 $trashTotalCount 项"
            } else {
                "资料库 · $backup · 存储用量"
            }
        }
        SettingsCategory.ABOUT -> "COGNARA 0.19.0 · 新手引导"
    }

    @Composable
    fun SettingsHome() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp + bottomBarInset),
        ) {
        PTopBar(
            title = s.tabMine,
            subtitle = "模型、外观、人格与数据，改动即时生效",
        )

        // 个人资料头：accent 纯色卡（扁平）（头像 / 等级 / 连续天数 / XP）
        val level = Growth.levelForXp(growth.xp).coerceAtLeast(1)
        val accent = Color(prefs.accentColor)
        val scheme = MaterialTheme.colorScheme
        val heroBrush = rememberHeroBrush()
        PlenaraEntrance(index = 0, motionLevel = prefs.motionLevel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(heroBrush)
                    .border(
                        0.8.dp,
                        Color.White.copy(alpha = 0.24f),
                        RoundedCornerShape(20.dp),
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChatAvatar(
                    name = "COGNARA",
                    size = 64.dp,
                    colorArgb = prefs.accentColor,
                    badge = "Lv.$level",
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        s.appName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        "Lv.$level · ${Growth.levelTitle(level)} · ${growth.xp} XP",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "连续学习 ${growth.streakDays} 天" +
                            if (growth.freezeCount > 0) {
                                " · 补签卡 ${growth.freezeCount} 张"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.padding(top = 4.dp),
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
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        0.8.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                        RoundedCornerShape(20.dp),
                    )
                    .plenaraPressScaleClickable(prefs.motionLevel) {
                        if (statusReady) {
                            categoryName = SettingsCategory.MODEL.name
                        } else {
                            showSetupWizard = true
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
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
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(
                    if (statusReady) "配置" else "填入密钥",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                PIcon(
                    kind = PIconKind.ChevronRight,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 18.dp,
                )
            }
        }
        if (!statusReady) {
            Button(
                onClick = { showSetupWizard = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .heightIn(min = 52.dp)
                    .padding(top = 12.dp),
            ) { Text("填入 API 密钥开始") }
        }

        // 设置搜索：按关键词过滤下方分组
        PillSearchField(
            value = settingsQuery,
            onValueChange = { settingsQuery = it },
            placeholder = s.searchSettings,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    contentPadding = 4.dp,
                ) {
                    results.forEachIndexed { index, entry ->
                        PNavRow(
                            icon = entry.category.icon,
                            iconColor = categoryAccent(entry.category),
                            title = entry.title,
                            subtitle = categoryTitle(entry.category),
                            onClick = {
                                categoryName = entry.category.name
                                settingsQuery = ""
                                pendingAnchorSection = entry.anchorSection
                                if (entry.anchorSection != null) {
                                    anchorRequestId++
                                }
                            },
                        )
                        if (index < results.lastIndex) PHairline(indent = 62.dp)
                    }
                }
            }
        } else {
            PSectionTitle(s.settings, modifier = Modifier.padding(horizontal = 12.dp))
            PCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                contentPadding = 4.dp,
            ) {
                SettingsCategory.entries.forEachIndexed { index, entry ->
                    PNavRow(
                        icon = entry.icon,
                        iconColor = categoryAccent(entry),
                        title = categoryTitle(entry),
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
        SettingsSection(title = "成长", icon = PIconKind.Growth, motionLevel = prefs.motionLevel) {
            GrowthCard(viewModel)
            Spacer(Modifier.height(16.dp))
            BadgesSection(viewModel)
        }
        }
    }

    @Composable
    fun SettingsDetail(cat: SettingsCategory, showBack: Boolean) {
        // v0.10.1: LazyColumn so only on-screen sections compose on
        // entry (the MODEL page alone is thousands of lines of UI).
        val detailListState = rememberLazyListState()
        // v0.11.0 包二：搜索锚点定位 + 短暂高亮。滚动动画克制
        // （animateScrollToItem 自带短动画），高亮 1.2 秒后淡出；
        // 全程不阻塞点击，内容立即可交互。item 0 是顶栏，分区 N
        // 在索引 N+1。
        LaunchedEffect(anchorRequestId, cat) {
            val section = pendingAnchorSection ?: return@LaunchedEffect
            if (anchorRequestId == 0) return@LaunchedEffect
            pendingAnchorSection = null
            highlightedSection = section
            runCatching { detailListState.animateScrollToItem(section + 1) }
            delay(1200)
            if (highlightedSection == section) highlightedSection = null
        }
        LazyColumn(
            state = detailListState,
            // 键盘稳定性（v0.11.0）：设置详情容器是设置页唯一消费
            // IME inset 的地方（Scaffold 只消费状态栏），聚焦输入框
            // 时列表视口收缩、焦点项滚入可见区，不与 adjustResize
            // 双重计算。条目 key/contentType 稳定，结构不随 prefs
            // 发射增删，输入框组合不被重建。
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                bottom = 24.dp + bottomBarInset,
            ),
        ) {
          item(key = "detail-topbar", contentType = "settings-topbar") {
            PTopBar(
                title = categoryTitle(cat),
                subtitle = categorySummary(cat),
                onBack = if (showBack) {
                    { categoryName = null }
                } else {
                    null
                },
            )
          }
          item(key = "detail-section-0", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 0,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 1. 模型配置（Operit 式配置预设，见 ModelConfigScreen.kt）
        if (cat == SettingsCategory.MODEL) {
            ModelConfigSection(viewModel = viewModel, prefs = prefs)
            Spacer(Modifier.height(16.dp))
            SettingsSection(
                title = "模型槽位",
                icon = PIconKind.Sliders,
                collapsible = true,
                initiallyExpanded = true,
                motionLevel = prefs.motionLevel,
            ) {
                Text(
                    "整课生成的不同阶段可以用不同模型配置：大纲用快模型、" +
                        "内容用强模型、出题用便宜模型。未指定时跟随默认配置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ModelSlot.entries.forEach { slot ->
                    Spacer(Modifier.height(14.dp))
                    Text(
                        when (slot) {
                            ModelSlot.OUTLINE -> "大纲槽位"
                            ModelSlot.CONTENT -> "内容槽位"
                            ModelSlot.QUIZ -> "出题槽位"
                            ModelSlot.TTS -> "语音槽位"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        when (slot) {
                            ModelSlot.OUTLINE ->
                                "生成整课大纲时使用"
                            ModelSlot.CONTENT ->
                                "逐节讲义、单页重生成、闪卡与音频脚本时使用"
                            ModelSlot.QUIZ ->
                                "整课测验与简答批改时使用"
                            ModelSlot.TTS ->
                                "预留给语音合成模型；当前朗读仍用系统 TTS，" +
                                    "音频讲解脚本走内容槽位"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                    )
                    OptionChips(
                        options = listOf("" to "跟随默认") +
                            prefs.profiles.map { profile ->
                                profile.id to profile.name
                                    .ifBlank { "未命名配置" }
                            },
                        selected = prefs.modelSlotProfileId(slot),
                        onSelect = { profileId ->
                            viewModel.updatePrefs {
                                it.withModelSlot(slot, profileId)
                            }
                        },
                    )
                }
                if (prefs.profiles.isEmpty()) {
                    Text(
                        "先在上方添加模型配置，才能为槽位指定模型。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }

                    }
}
          item(key = "detail-section-1", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 1,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 1.5 DeepSeek 全局项（当前配置为 DeepSeek 时显示；余额查询在
        // 上方模型配置的 DeepSeek 卡片里）
        if (cat == SettingsCategory.MODEL && activeIsDeepSeek && activeProfile != null) {
            SettingsSection(
                title = "深度求索 DeepSeek",
                icon = PIconKind.Spark,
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
                        "思考展示：流式渐显（DeepSeek 式，完成后折叠）/卡片折叠/隐藏。",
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
                        "stream" to "流式渐显",
                        "collapsed" to "卡片折叠",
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
                            " · 缓存命中 ${rate ?: "—"}"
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

                    }
}
          item(key = "detail-section-2", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 2,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 2. 外观
        if (cat == SettingsCategory.APPEARANCE) {
        SettingsSection(title = s.catAppearance, icon = PIconKind.Appearance, motionLevel = prefs.motionLevel) {
            Text(s.language, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OptionChips(
                options = listOf(
                    "zh" to "中文",
                    "en" to "English",
                ),
                selected = if (prefs.language == "en") "en" else "zh",
                onSelect = { value ->
                    viewModel.updatePrefs {
                        it.copy(
                            language = value,
                            replyLanguage = if (value == "en") {
                                "English"
                            } else {
                                "中文"
                            },
                        )
                    }
                },
            )
            Text(
                s.languageDesc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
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
                    }
}
          item(key = "detail-section-3", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 3,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 3. 导师人格
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "导师人格",
            icon = PIconKind.Tutor,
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

          }
                    }
}
          item(key = "detail-section-4", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 4,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 5. 快捷指令
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "快捷指令",
            icon = PIconKind.Send,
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
                    PIconChip(kind = PIconKind.Send,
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
                    }
}
          item(key = "detail-section-5", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 5,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 6. 功能开关
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(title = "功能开关", icon = PIconKind.Toggle, motionLevel = prefs.motionLevel) {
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
            SwitchRow(
                label = "自动长期记忆",
                description = "对话后自动把你的目标、偏好与易错点沉淀为" +
                    "长期记忆，下次讲解时带上；关闭则只在你明确要求时记录",
                checked = prefs.autoLongMemory,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(autoLongMemory = checked) }
                },
            )
            SwitchRow(
                label = "图片 / PDF 导入 OCR",
                description = "导入图片或扫描版 PDF 资料时，先识别文字" +
                    "再入库，方便检索与引用；识别在本机进行",
                checked = prefs.ocrOnImport,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(ocrOnImport = checked) }
                },
            )
            SwitchRow(
                label = "分享内容自动发送",
                description = "从其他应用分享文本到 COGNARA 时直接发送；" +
                    "关闭则先预填到学习页输入框，确认后再点发送" +
                    "（分享图片始终先作附件）",
                checked = prefs.shareAutoSend,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(shareAutoSend = checked) }
                },
            )
            SwitchRow(
                label = s.feedPeriodic,
                description = s.feedPeriodicDesc,
                checked = prefs.feedPeriodicEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(feedPeriodicEnabled = checked)
                    }
                },
            )
        }

        }
                    }
}
          item(key = "detail-section-6", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 6,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 7. 多导师圆桌
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "多导师圆桌",
            icon = PIconKind.WidgetGrid,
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
            SwitchRow(
                label = "AI 同学加入圆桌",
                description = "开启后「小满」以同学身份参与圆桌：提问、" +
                    "分享理解与困惑，不讲课、不下结论。默认关闭。",
                checked = prefs.roundtableClassmateEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(roundtableClassmateEnabled = checked)
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            Text("课堂模式", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "整课生成后可「进入课堂」：老师聚光讲解、同学讨论、" +
                    "互动答题、小测总结一节课走完。关闭后讲义卡只保留" +
                    "普通讲义播放。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow(
                label = "课堂模式",
                description = "讲义卡显示「进入课堂」入口（与普通讲义并存）。",
                checked = prefs.classroomModeEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(classroomModeEnabled = checked)
                    }
                },
            )
            SwitchRow(
                label = "课堂 AI 同学",
                description = "小满等同学在课堂上适时提问、讨论（独立开关，" +
                    "与圆桌同学互不影响）。",
                checked = prefs.classroomClassmatesEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(classroomClassmatesEnabled = checked)
                    }
                },
            )
            if (prefs.classroomClassmatesEnabled) {
                Spacer(Modifier.height(8.dp))
                Text("同学人数", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OptionChips(
                    options = listOf(
                        "1" to "1 位",
                        "2" to "2 位",
                        "3" to "3 位",
                    ),
                    selected = prefs.classroomClassmateCount.toString(),
                    onSelect = { value ->
                        viewModel.updatePrefs {
                            it.copy(
                                classroomClassmateCount = value.toInt(),
                            )
                        }
                    },
                )
            }
            SwitchRow(
                label = "建议追问",
                description = "回复后显示可点选的追问建议；关闭后不生成、不显示。",
                checked = prefs.followupSuggestionsEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(followupSuggestionsEnabled = checked)
                    }
                },
            )
            SwitchRow(
                label = "老师讲授语音",
                description = "课堂上老师开口讲解；关闭后只看字幕流推进。",
                checked = prefs.classroomVoiceEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(classroomVoiceEnabled = checked)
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
                    }
}
          item(key = "detail-section-7", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 7,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 9. 联网搜索
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "联网搜索",
            icon = PIconKind.Globe,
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
                    }
}
          item(key = "detail-section-8", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 8,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 9.5 Agent 工具（模型满血包）
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "Agent 工具",
            icon = PIconKind.Agent,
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
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "子代理委派",
                description = "复杂任务时，模型可把子问题委派给子代理并行" +
                    "处理再汇总；会增加调用次数与耗时",
                checked = prefs.delegateEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(delegateEnabled = checked) }
                },
            )
            SwitchRow(
                label = "结构化提问",
                description = "信息不足时，模型可弹出带选项的问题请你" +
                    "选择，而不是自己猜测",
                checked = prefs.askUserEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(askUserEnabled = checked) }
                },
            )
        }

        }
                    }
}
          item(key = "detail-section-9", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 9,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 9.6 向量与生图（v0.10.0）
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "向量与生图",
            icon = PIconKind.Orbit,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            OutlinedTextField(
                value = embeddingModelInput,
                onValueChange = { text ->
                    embeddingModelInput = text
                },
                label = { Text("向量（Embedding）模型名") },
                placeholder = { Text("例如：text-embedding-3-small") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "用于资料的向量（语义）检索：填了之后，提问时能按意思" +
                    "找到相关段落，而不只是匹配关键词。未填则只用关键词" +
                    "检索。模型名按你的服务商文档填写。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "允许模型生图",
                description = "讲解需要配图时，模型可调用生图模型生成图片",
                checked = prefs.imageGenEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs { it.copy(imageGenEnabled = checked) }
                },
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = imageModelInput,
                onValueChange = { text ->
                    imageModelInput = text
                },
                label = { Text("生图模型名") },
                placeholder = { Text("按服务商文档填写") },
                singleLine = true,
                enabled = prefs.imageGenEnabled,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "生图会产生额外费用；未填模型名时即使开启开关也不会生图。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // v0.19.0 语音（TTS）：系统语音 / 模型语音 + 同学语音开关。
        // 与上方同属 detail-section-9，搜索锚点不移位。
        SettingsSection(
            title = s.ttsTitle,
            icon = PIconKind.Spark,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text(
                s.ttsDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OptionChips(
                options = listOf(
                    "system" to s.ttsModeSystem,
                    "model" to s.ttsModeModel,
                ),
                selected = if (prefs.ttsMode == "model") "model" else "system",
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(ttsMode = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = ttsBaseUrlInput,
                onValueChange = { ttsBaseUrlInput = it },
                label = { Text(s.ttsBaseUrl) },
                placeholder = { Text("https://…/v1") },
                singleLine = true,
                enabled = prefs.ttsMode == "model",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = ttsModelInput,
                onValueChange = { ttsModelInput = it },
                label = { Text(s.ttsModel) },
                placeholder = { Text("按服务商文档填写") },
                singleLine = true,
                enabled = prefs.ttsMode == "model",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = ttsVoiceInput,
                onValueChange = { ttsVoiceInput = it },
                label = { Text(s.ttsVoice) },
                placeholder = { Text("按服务商文档填写") },
                singleLine = true,
                enabled = prefs.ttsMode == "model",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = ttsCustomVoiceInput,
                onValueChange = { ttsCustomVoiceInput = it },
                label = { Text(s.ttsCustomVoice) },
                placeholder = { Text("留空则用上方音色") },
                singleLine = true,
                enabled = prefs.ttsMode == "model",
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "模型语音未填地址/模型名时，朗读自动降级为系统语音。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            SwitchRow(
                label = s.classmateVoice,
                description = s.classmateVoiceDesc,
                checked = prefs.classmateVoiceEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(classmateVoiceEnabled = checked)
                    }
                },
            )
        }

        }
                    }
}
          item(key = "detail-section-10", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 10,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 9.7 自定义 HTTP 工具（v0.10.0）
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "自定义 HTTP 工具",
            icon = PIconKind.Wrench,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text(
                "把任意 HTTP 接口变成模型可调用的工具：地址、请求头与" +
                    "请求体里可用 {{参数名}} 占位，模型调用时自动填入。" +
                    "只在你开启总开关、且工具本身启用时，模型才能调用。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                label = "启用自定义工具",
                description = "关闭时模型看不到也调用不了下面这些工具",
                checked = prefs.customToolsEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(customToolsEnabled = checked)
                    }
                },
            )
            SwitchRow(
                label = "允许访问内网地址",
                description = "默认拦截本机与内网地址；只有工具接口在家里" +
                    "或局域网设备上时才需要开启",
                checked = prefs.allowIntranetTools,
                onCheckedChange = { checked ->
                    if (checked) {
                        showIntranetConfirm = true
                    } else {
                        viewModel.updatePrefs {
                            it.copy(allowIntranetTools = false)
                        }
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            if (customTools.isEmpty()) {
                Text(
                    "还没有自定义工具。点下方「添加工具」，填一个接口" +
                        "地址就能让模型调用它。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }
            customTools.forEach { tool ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PIconChip(kind = PIconKind.Wrench,
                            color = avatarColorFor(tool.name.ifBlank { tool.id }),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                tool.name.ifBlank { "未命名工具" },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "${tool.method} ${tool.url}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                        Switch(
                            checked = tool.enabled,
                            onCheckedChange = { checked ->
                                saveCustomTools(
                                    customTools.map {
                                        if (it.id == tool.id) {
                                            it.copy(enabled = checked)
                                        } else {
                                            it
                                        }
                                    },
                                )
                            },
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                testToolTarget = tool
                                testArgsInput =
                                    CustomTools.sampleArgs(tool).toString(2)
                                testResult = ""
                                testRunning = false
                            },
                        ) { Text("测试") }
                        TextButton(
                            onClick = {
                                editingToolId = tool.id
                                toolNameInput = tool.name
                                toolDescInput = tool.description
                                toolParamsInput = tool.parametersJson
                                toolUrlInput = tool.url
                                toolMethodInput = tool.method
                                toolHeadersInput = tool.headersJson
                                toolBodyInput = tool.bodyTemplate
                                toolEnabledInput = tool.enabled
                                toolEditorError = ""
                                showToolEditor = true
                            },
                        ) { Text("编辑") }
                        TextButton(
                            onClick = { deleteToolTarget = tool },
                        ) { Text("删除") }
                    }
                    HairlineDivider(indent = 40.dp)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    editingToolId = null
                    toolNameInput = ""
                    toolDescInput = ""
                    toolParamsInput = "{\n  \"type\": \"object\",\n" +
                        "  \"properties\": {\n    \"query\": {\n" +
                        "      \"type\": \"string\",\n" +
                        "      \"description\": \"参数说明\"\n    }\n  },\n" +
                        "  \"required\": [\"query\"]\n}"
                    toolUrlInput = ""
                    toolMethodInput = "GET"
                    toolHeadersInput = "{}"
                    toolBodyInput = ""
                    toolEnabledInput = true
                    toolEditorError = ""
                    showToolEditor = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加工具") }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        pendingToolsExport = CustomTools.toJson(
                            customTools,
                            includeHeaderValues = false,
                        )
                        exportToolsLauncher.launch(
                            "cognara-custom-tools.json",
                        )
                    },
                    enabled = customTools.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("导出（不含请求头值）") }
                OutlinedButton(
                    onClick = {
                        importToolsLauncher.launch(
                            arrayOf("application/json", "text/plain", "*/*"),
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("导入工具") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    pendingToolsExport = CustomTools.toJson(
                        customTools,
                        includeHeaderValues = true,
                    )
                    exportToolsLauncher.launch(
                        "cognara-custom-tools-with-headers.json",
                    )
                },
                enabled = customTools.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("导出（含请求头值，可能含密钥，谨慎分享）") }
            if (toolsMessage.isNotEmpty()) {
                Text(
                    toolsMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        }
                    }
}
          item(key = "detail-section-11", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 11,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 10. 新手引导
        if (cat == SettingsCategory.ABOUT) {
        SettingsSection(
            title = "新手引导",
            icon = PIconKind.Compass,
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
                    }
}
          item(key = "detail-section-12", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 12,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 10.5 每日复习提醒 + 资料向量化状态（v0.10.0）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "每日复习提醒",
            icon = PIconKind.Bell,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            SwitchRow(
                label = "每日复习提醒",
                description = "每天到点提醒你回来复习到期闪卡与错题",
                checked = prefs.dailyReminderEnabled,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(dailyReminderEnabled = checked)
                    }
                    onDailyReminderChanged(
                        checked,
                        prefs.dailyReminderHour,
                        prefs.dailyReminderMinute,
                    )
                    // 首次开启提醒时顺带申请通知权限（已授予则无动作）。
                    if (checked) reminderPermissionRequestSignal++
                },
            )
            Spacer(Modifier.height(8.dp))
            ReminderPermissionCard(
                requestSignal = reminderPermissionRequestSignal,
            )
            Spacer(Modifier.height(12.dp))
            ValueLabel(
                "提醒时间",
                "每天 " + prefs.dailyReminderHour.toString()
                    .padStart(2, '0') + ":" +
                    prefs.dailyReminderMinute.toString().padStart(2, '0'),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("时", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = {
                        val hour = (prefs.dailyReminderHour + 23) % 24
                        viewModel.updatePrefs {
                            it.copy(dailyReminderHour = hour)
                        }
                        onDailyReminderChanged(
                            prefs.dailyReminderEnabled,
                            hour,
                            prefs.dailyReminderMinute,
                        )
                    },
                    enabled = prefs.dailyReminderEnabled,
                ) { Text("−") }
                Text(
                    prefs.dailyReminderHour.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(
                    onClick = {
                        val hour = (prefs.dailyReminderHour + 1) % 24
                        viewModel.updatePrefs {
                            it.copy(dailyReminderHour = hour)
                        }
                        onDailyReminderChanged(
                            prefs.dailyReminderEnabled,
                            hour,
                            prefs.dailyReminderMinute,
                        )
                    },
                    enabled = prefs.dailyReminderEnabled,
                ) { Text("＋") }
                Spacer(Modifier.width(8.dp))
                Text("分", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = {
                        val minute = (prefs.dailyReminderMinute + 55) % 60
                        viewModel.updatePrefs {
                            it.copy(dailyReminderMinute = minute)
                        }
                        onDailyReminderChanged(
                            prefs.dailyReminderEnabled,
                            prefs.dailyReminderHour,
                            minute,
                        )
                    },
                    enabled = prefs.dailyReminderEnabled,
                ) { Text("−") }
                Text(
                    prefs.dailyReminderMinute.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(
                    onClick = {
                        val minute = (prefs.dailyReminderMinute + 5) % 60
                        viewModel.updatePrefs {
                            it.copy(dailyReminderMinute = minute)
                        }
                        onDailyReminderChanged(
                            prefs.dailyReminderEnabled,
                            prefs.dailyReminderHour,
                            minute,
                        )
                    },
                    enabled = prefs.dailyReminderEnabled,
                ) { Text("＋") }
            }
            Text(
                "分钟以 5 分钟为步进。提醒在后台到点发出；" +
                    "通知与精确闹钟权限状态见上方，可直接申请或去系统设置开启。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        SettingsSection(
            title = "资料向量化",
            icon = PIconKind.Chart,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text(
                if (prefs.embeddingModel.isBlank()) {
                    "尚未填写向量（Embedding）模型名，资料检索目前只用" +
                        "关键词匹配。在「模型与 Agent → 向量与生图」里" +
                        "填好模型名后，资料会建立向量索引，提问时可按" +
                        "语义找到相关段落。"
                } else {
                    "向量模型：${prefs.embeddingModel}。资料的向量索引" +
                        "状态（已索引份数 / 待处理份数）将在此显示；" +
                        "新增或修改资料后会自动补建索引。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        }
                    }
}
          item(key = "detail-section-13", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 13,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 11. 数据
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "数据",
            icon = PIconKind.Database,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            OutlinedButton(
                onClick = { exportLauncher.launch("cognara-backup.json") },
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
                    }
}
          item(key = "detail-section-14", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 14,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 12. 关于
        if (cat == SettingsCategory.ABOUT) {
        SettingsSection(
            title = s.catAbout,
            icon = PIconKind.About,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text("COGNARA", style = MaterialTheme.typography.titleLarge)
            Text(
                "Cognitive Orchestrated Guidance, Navigation & " +
                    "Adaptive Reasoning Agent",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                "${s.version} 0.19.0",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                s.aboutTagline,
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
          item(key = "detail-section-15", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 15,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 13. 学习闭环（v0.11.0）
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "学习闭环",
            icon = PIconKind.Repeat,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            Text("入门诊断", style = MaterialTheme.typography.titleSmall)
            Text(
                "开始新主题前先测 5-8 道梯度题，摸清前置概念的掌握与空白，" +
                    "再跳过已会、专补空白。掌握度由真实答题证据驱动校准。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            OptionChips(
                options = listOf(
                    "always" to "总是先测",
                    "manual" to "手动",
                    "off" to "关闭",
                ),
                selected = prefs.diagnosisMode,
                onSelect = { value ->
                    viewModel.updatePrefs { it.copy(diagnosisMode = value) }
                },
            )
            SwitchRow(
                label = "周一学习周报提示",
                description = "周一在今日页突出上周学习周报（本地统计，可选模型点评）。",
                checked = prefs.weeklyReportMondayHint,
                onCheckedChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(weeklyReportMondayHint = checked)
                    }
                },
            )
        }
        }
                    }
}
          item(key = "detail-section-16", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 16,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 14. MCP 服务器（v0.11.0）
        if (cat == SettingsCategory.MODEL) {
        SettingsSection(
            title = "MCP 服务器",
            icon = PIconKind.Plug,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            val mcpTestStates by viewModel.mcpTestStates.collectAsState()
            val mcpTools by viewModel.mcpToolsByServer.collectAsState()
            val mcpDraft by viewModel.mcpEditingDraft.collectAsState()
            val mcpOAuthStarting by viewModel.mcpOAuthStartingIds.collectAsState()
            McpSettingsSection(
                servers = viewModel.mcpServers(),
                masterEnabled = prefs.mcpEnabled,
                onMasterEnabledChange = { viewModel.setMcpMasterEnabled(it) },
                testStates = mcpTestStates,
                toolsByServer = mcpTools,
                editingDraft = mcpDraft,
                onAddPreset = { viewModel.addMcpServer(it) },
                onEditServer = { viewModel.editMcpServer(it) },
                onSaveServer = { viewModel.saveMcpServer(it) },
                onDismissEditor = { viewModel.dismissMcpEditor() },
                onDeleteServer = { viewModel.deleteMcpServer(it) },
                onServerEnabledChange = { id, enabled ->
                    viewModel.setMcpServerEnabled(id, enabled)
                },
                onTestServer = { viewModel.testMcpServer(it) },
                onToolEnabledChange = { serverId, toolName, enabled ->
                    viewModel.setMcpToolEnabled(serverId, toolName, enabled)
                },
                onStartOAuth = { viewModel.startMcpOAuth(it) },
                onClearOAuth = { viewModel.clearMcpOAuth(it) },
                oauthStartingIds = mcpOAuthStarting,
            )
        }
        }
                    }
}
          item(key = "detail-section-17", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 17,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 15. 检查更新（v0.11.0）
        if (cat == SettingsCategory.ABOUT) {
        SettingsSection(
            title = "检查更新",
            icon = PIconKind.Refresh,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            val updateState by viewModel.updateState.collectAsState()
            val settingsContext = androidx.compose.ui.platform.LocalContext.current
            var canInstall by remember {
                mutableStateOf(
                    com.plenara.app.net.UpdateChecker
                        .canInstallPackages(settingsContext),
                )
            }
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        canInstall = com.plenara.app.net.UpdateChecker
                            .canInstallPackages(settingsContext)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            UpdateSettingsSection(
                currentVersion = com.plenara.app.net.UpdateChecker
                    .currentVersionName(settingsContext),
                autoCheckEnabled = prefs.updateCheckEnabled,
                onAutoCheckChange = { checked ->
                    viewModel.updatePrefs {
                        it.copy(updateCheckEnabled = checked)
                    }
                },
                state = updateState,
                lastCheckedText = if (prefs.lastUpdateCheckAt > 0) {
                    "上次检查：" + java.text.SimpleDateFormat(
                        "MM-dd HH:mm", java.util.Locale.CHINA,
                    ).format(java.util.Date(prefs.lastUpdateCheckAt))
                } else {
                    null
                },
                canInstall = canInstall,
                onCheckNow = { viewModel.checkUpdate(manual = true) },
                onDownloadAndInstall = { viewModel.downloadAndInstallUpdate() },
                onInstallDownloaded = { viewModel.installDownloadedUpdate() },
                onOpenFallback = {
                    com.plenara.app.net.UpdateChecker
                        .openFallbackInBrowser(settingsContext)
                },
                onOpenInstallPermission = {
                    com.plenara.app.net.UpdateChecker
                        .openInstallPermissionSettings(settingsContext)
                },
            )
        }
        }
                    }
}
          item(key = "detail-section-18", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 18,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 16. 自动备份（v0.11.1）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "自动备份",
            icon = PIconKind.Refresh,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            AutoBackupSettingsContent(viewModel = viewModel, prefs = prefs)
        }
        }
                    }
}
          item(key = "detail-section-19", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 19,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 17. WebDAV 同步（v0.11.1）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "WebDAV 同步",
            icon = PIconKind.Globe,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            WebDavSettingsContent(viewModel = viewModel, prefs = prefs)
        }
        }
                    }
}
          item(key = "detail-section-20", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 20,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 18. 存储用量（v0.11.1）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "存储用量",
            icon = PIconKind.Chart,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            StorageUsageSettingsContent(
                viewModel = viewModel,
                prefs = prefs,
                onOpenTrash = {
                    pendingAnchorSection = 21
                    anchorRequestId++
                },
            )
        }
        }
                    }
}
          item(key = "detail-section-21", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 21,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 19. 回收站（v0.11.1）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "回收站",
            icon = PIconKind.Database,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            TrashSettingsContent(viewModel = viewModel, prefs = prefs)
        }
        }
                    }
}
          item(key = "detail-section-22", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 22,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 20. 应用锁与数据制度（v0.11.1）
        if (cat == SettingsCategory.DATA) {
        SettingsSection(
            title = "应用锁与数据制度",
            icon = PIconKind.Shield,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            DataPolicyRulesSettingsContent(
                viewModel = viewModel,
                prefs = prefs,
            )
            Spacer(Modifier.height(20.dp))
            AppLockSettingsContent(viewModel = viewModel, prefs = prefs)
        }
        }
                    }
}
          item(key = "detail-section-23", contentType = "settings-section") {
          SettingsAnchorHighlight(
              section = 23,
              highlightedSection = highlightedSection,
              motionLevel = prefs.motionLevel,
          ) {
        // 21. 讲义库与项目式学习（v0.12 入口）
        if (cat == SettingsCategory.LEARN) {
        SettingsSection(
            title = "讲义库与项目式学习",
            icon = PIconKind.Book,
            collapsible = true,
            initiallyExpanded = true,
            motionLevel = prefs.motionLevel,
        ) {
            val deckCount = viewModel.decks.collectAsState().value.size
            val pblCount = viewModel.pblProjects.collectAsState().value.size
            Text(
                "讲义库保存整课与对话生成的讲义，可逐页重生成、重排，" +
                    "并导出 PPTX / HTML；项目式学习把主题做成作品，" +
                    "走讨论、计划、动手、复盘。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onOpenDeckLibrary,
                    modifier = Modifier.weight(1f),
                ) { Text("讲义库（$deckCount 份）") }
                OutlinedButton(
                    onClick = onOpenPbl,
                    modifier = Modifier.weight(1f),
                ) { Text("项目式学习（$pblCount 个）") }
            }
        }
        }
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
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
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
                    val ms = when (prefs.motionLevel) {
                        "off" -> 0
                        "light" -> 110
                        else -> 160
                    }
                    if (targetState != null) {
                        (slideInHorizontally(tween(ms)) { it / 5 } +
                            fadeIn(tween(ms))) togetherWith
                            (slideOutHorizontally(tween(ms)) { -it / 6 } +
                                fadeOut(tween(ms)))
                    } else {
                        (slideInHorizontally(tween(ms)) { -it / 5 } +
                            fadeIn(tween(ms))) togetherWith
                            (slideOutHorizontally(tween(ms)) { it / 6 } +
                                fadeOut(tween(ms)))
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
                ) { Text(s.save) }
            },
            dismissButton = {
                TextButton(onClick = { showTutorEditor = false }) {
                    Text(s.cancel)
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
                ) { Text(s.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTutorTarget = null }) {
                    Text(s.cancel)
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

    if (showToolEditor) {
        AlertDialog(
            onDismissRequest = { showToolEditor = false },
            title = {
                Text(if (editingToolId == null) "添加自定义工具" else "编辑自定义工具")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    OutlinedTextField(
                        value = toolNameInput,
                        onValueChange = { toolNameInput = it },
                        label = { Text("工具名称") },
                        placeholder = { Text("例如：查天气") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = toolDescInput,
                        onValueChange = { toolDescInput = it },
                        label = { Text("工具描述（给模型看）") },
                        placeholder = { Text("说明这个工具能做什么、什么时候用") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = toolParamsInput,
                        onValueChange = { toolParamsInput = it },
                        label = { Text("参数 Schema（JSON）") },
                        placeholder = { Text("{\"type\":\"object\",\"properties\":{}}") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "OpenAI function 的 parameters 形状；留空表示无参数。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("请求方法", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    OptionChips(
                        options = listOf("GET" to "GET", "POST" to "POST"),
                        selected = toolMethodInput,
                        onSelect = { toolMethodInput = it },
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = toolUrlInput,
                        onValueChange = { toolUrlInput = it },
                        label = { Text("请求地址 URL") },
                        placeholder = {
                            Text("https://api.example.com/search?q={{query}}")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = toolHeadersInput,
                        onValueChange = { toolHeadersInput = it },
                        label = { Text("请求头（JSON 对象）") },
                        placeholder = {
                            Text("{\"Authorization\": \"Bearer 你的密钥\"}")
                        },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "请求头值保存在本机时经系统密钥库加密；导出时请选「不含请求头值」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = toolBodyInput,
                        onValueChange = { toolBodyInput = it },
                        label = { Text("请求体模板（POST 时发送）") },
                        placeholder = { Text("{\"query\": \"{{query}}\"}") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "地址、请求头值与请求体里可用 {{参数名}} 占位，" +
                            "调用时替换为模型传入的参数。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    SwitchRow(
                        label = "启用该工具",
                        description = "启用且总开关开启时，模型才能调用",
                        checked = toolEnabledInput,
                        onCheckedChange = { toolEnabledInput = it },
                    )
                    if (toolEditorError.isNotEmpty()) {
                        Text(
                            toolEditorError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = toolNameInput.trim()
                        val url = toolUrlInput.trim()
                        val params = toolParamsInput.trim()
                        val headers = toolHeadersInput.trim()
                        toolEditorError = when {
                            name.isEmpty() -> "请填写工具名称。"
                            url.isEmpty() -> "请填写请求地址。"
                            !url.startsWith("http://", ignoreCase = true) &&
                                !url.startsWith("https://", ignoreCase = true) ->
                                "请求地址需以 http:// 或 https:// 开头。"
                            params.isNotEmpty() &&
                                runCatching { JSONObject(params) }.isFailure ->
                                "参数 Schema 不是合法的 JSON 对象。"
                            headers.isNotEmpty() &&
                                runCatching { JSONObject(headers) }.isFailure ->
                                "请求头不是合法的 JSON 对象。"
                            else -> ""
                        }
                        if (toolEditorError.isEmpty()) {
                            val def = CustomToolDef(
                                id = editingToolId ?: CustomTools.newId(),
                                name = name,
                                description = toolDescInput.trim(),
                                parametersJson = params,
                                url = url,
                                method = toolMethodInput,
                                headersJson = headers.ifEmpty { "{}" },
                                bodyTemplate = toolBodyInput,
                                enabled = toolEnabledInput,
                            )
                            saveCustomTools(
                                if (editingToolId == null) {
                                    customTools + def
                                } else {
                                    customTools.map {
                                        if (it.id == def.id) def else it
                                    }
                                },
                            )
                            showToolEditor = false
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showToolEditor = false }) {
                    Text("取消")
                }
            },
        )
    }

    deleteToolTarget?.let { tool ->
        AlertDialog(
            onDismissRequest = { deleteToolTarget = null },
            title = { Text("删除工具？") },
            text = { Text("确定要删除自定义工具「${tool.name}」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        saveCustomTools(
                            customTools.filter { it.id != tool.id },
                        )
                        deleteToolTarget = null
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteToolTarget = null }) {
                    Text("取消")
                }
            },
        )
    }

    if (showIntranetConfirm) {
        AlertDialog(
            onDismissRequest = { showIntranetConfirm = false },
            title = { Text("允许访问内网地址？") },
            text = {
                Text(
                    "开启后，自定义工具可以访问本机与局域网地址" +
                        "（如 192.168.x.x、localhost）。模型调用工具时" +
                        "传入的参数可能被用来探测内网服务。" +
                        "只有你的工具接口确实在内网设备上时才开启。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updatePrefs {
                            it.copy(allowIntranetTools = true)
                        }
                        showIntranetConfirm = false
                    },
                ) { Text("仍然开启") }
            },
            dismissButton = {
                TextButton(onClick = { showIntranetConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    testToolTarget?.let { tool ->
        AlertDialog(
            onDismissRequest = { testToolTarget = null },
            title = { Text("测试工具：${tool.name}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "${tool.method} ${tool.url}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = testArgsInput,
                        onValueChange = { testArgsInput = it },
                        label = { Text("测试参数（JSON）") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "已按参数 Schema 预填示例值，可改成真实参数再测。" +
                            if (prefs.allowIntranetTools) {
                                "当前允许访问内网地址。"
                            } else {
                                "当前会拦截本机与内网地址。"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (testResult.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("结果", style = MaterialTheme.typography.titleSmall)
                        Text(
                            testResult,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val args = runCatching {
                            JSONObject(testArgsInput.trim().ifEmpty { "{}" })
                        }.getOrNull()
                        if (args == null) {
                            testResult = "测试参数不是合法的 JSON 对象。"
                        } else {
                            testRunning = true
                            testResult = "正在请求…"
                            settingsScope.launch {
                                testResult = CustomTools.execute(
                                    def = tool,
                                    args = args,
                                    allowIntranet = prefs.allowIntranetTools,
                                )
                                testRunning = false
                            }
                        }
                    },
                    enabled = !testRunning,
                ) { Text(if (testRunning) "请求中…" else "发送测试请求") }
            },
            dismissButton = {
                TextButton(onClick = { testToolTarget = null }) {
                    Text("关闭")
                }
            },
        )
    }

    if (showClearConfirm) {
        // v0.11.1 二次确认：第一步说明范围，第二步输入确认词
        // 「清空」才启用按钮。状态在对话框内本地持有，关闭即销毁，
        // 输入不写 prefs（键盘稳定性红线 8）。
        var clearStep by remember { mutableIntStateOf(1) }
        var clearWordInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = {
                Text(
                    if (clearStep == 1) {
                        "清空全部数据？"
                    } else {
                        "最后确认：输入「清空」"
                    },
                )
            },
            text = {
                Column {
                    Text(
                        "所有会话、概念、闪卡、错题、资料与设置都会被" +
                            "删除；连同已保存的密钥、备份、缓存与" +
                            "回收站内容一起清除，应用锁与备份密码也会" +
                            "一并移除。此操作不可恢复。建议先导出或" +
                            "立即备份一份，并把备份文件另行保存。",
                    )
                    if (clearStep == 2) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = clearWordInput,
                            onValueChange = { clearWordInput = it },
                            label = { Text("输入「清空」以确认") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                if (clearStep == 1) {
                    TextButton(onClick = { clearStep = 2 }) {
                        Text(
                            "我了解，继续",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    TextButton(
                        onClick = {
                            viewModel.clearAllData()
                            showClearConfirm = false
                        },
                        enabled = clearWordInput.trim() == "清空",
                    ) {
                        Text(
                            "清空全部数据",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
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
    icon: PIconKind = PIconKind.Sliders,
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
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIconChip(kind = icon, color = avatarColorFor(title), size = 32.dp)
            Spacer(Modifier.width(12.dp))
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
                fadeIn(tween(0))
            } else {
                fadeIn(tween(120)) +
                    expandVertically(tween(if (motionLevel == "light") 110 else 160))
            },
            exit = if (motionLevel == "off") {
                fadeOut(tween(0))
            } else {
                fadeOut(tween(90)) +
                    shrinkVertically(tween(if (motionLevel == "light") 90 else 130))
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.outline
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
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

/**
 * 搜索定位高亮（v0.11.0 包二）：被搜索命中的设置分区短暂铺一层
 * 主色底，160ms 淡入淡出（动效关 = 0ms），不拦截点击。
 */
@Composable
private fun SettingsAnchorHighlight(
    section: Int,
    highlightedSection: Int?,
    motionLevel: String,
    content: @Composable () -> Unit,
) {
    val highlighted = section == highlightedSection
    val background by animateColorAsState(
        targetValue = if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(
            when (motionLevel) {
                "off" -> 0
                "light" -> 110
                else -> 160
            },
        ),
        label = "settingsAnchorHighlight",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(background),
    ) {
        content()
    }
}
