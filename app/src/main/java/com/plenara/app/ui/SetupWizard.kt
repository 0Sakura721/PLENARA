package com.plenara.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.DeepSeek
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.ProviderTemplates
import com.plenara.app.data.modelList
import com.plenara.app.data.normalizeBaseUrl
import java.util.UUID
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Local motion helpers (v0.7.0). Deliberately self-contained: screens do not
// depend on ui/Motion.kt's API. [motionLevel] is prefs.motionLevel:
// "off" = no animation, "light" = fade only, "standard" = fade + rise.
// ---------------------------------------------------------------------------

/** Fade (+ rise on "standard") entrance, staggered by [index]. */
@Composable
internal fun PlenaraEntrance(
    index: Int,
    motionLevel: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // v0.10.1 zero-latency: no stagger delay; content starts mostly
    // visible and clickable, settling in <=150ms.
    val animate = motionLevel != "off"
    var shown by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0.55f,
        animationSpec = tween(durationMillis = if (motionLevel == "light") 100 else 150),
        label = "entrance",
    )
    val risePx = with(LocalDensity.current) { 8.dp.toPx() }
    Box(
        modifier = modifier.graphicsLayer {
            alpha = progress
            translationY = if (motionLevel == "standard") {
                (1f - progress) * risePx
            } else {
                0f
            }
        },
    ) { content() }
}

/** Clickable with a subtle press-scale (skipped when motion is off). */
@Composable
internal fun Modifier.plenaraPressScaleClickable(
    motionLevel: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && motionLevel != "off") 0.97f else 1f,
        animationSpec = tween(durationMillis = 70),
        label = "pressScale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = androidx.compose.ui.semantics.Role.Button,
            onClick = onClick,
        )
}

// ---------------------------------------------------------------------------
// First-run setup: a saved default config + a 3-step wizard sheet.
// ---------------------------------------------------------------------------

/**
 * Ensures a saved default DeepSeek Flash config exists (needs a key) so a
 * fresh install never faces an empty model-config page. The transform runs
 * against the stored preferences and only adds when there are truly no
 * profiles, so the brief pre-load empty state cannot create a duplicate.
 */
@Composable
internal fun EnsureDefaultConfig(viewModel: PlenaraViewModel) {
    var attempted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (attempted) return@LaunchedEffect
        attempted = true
        // Let DataStore deliver the real preferences first.
        delay(900)
        if (viewModel.prefs.value.profiles.isNotEmpty()) return@LaunchedEffect
        val template = ProviderTemplates.byId("deepseek")
        val profile = ProviderProfile(
            id = "cfg_" + UUID.randomUUID().toString(),
            name = "深度求索 Flash",
            baseUrl = template.baseUrl,
            model = template.defaultModel,
            providerId = template.id,
        )
        viewModel.updatePrefs { current ->
            if (current.profiles.isNotEmpty()) {
                current
            } else {
                current.copy(
                    profiles = listOf(profile),
                    activeProfileId = profile.id,
                )
            }
        }
    }
}

private data class WizardPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val providerId: String,
    val baseUrl: String,
    val model: String,
    val configName: String,
)

private val wizardPresets: List<WizardPreset> = listOf(
    WizardPreset(
        id = "deepseek-flash",
        title = "深度求索 Flash",
        subtitle = "DeepSeek 官方接口，快而便宜，日常学习推荐",
        providerId = "deepseek",
        baseUrl = ProviderTemplates.byId("deepseek").baseUrl,
        model = DeepSeek.MODEL_FLASH,
        configName = "深度求索 Flash",
    ),
    WizardPreset(
        id = "deepseek-pro",
        title = "深度求索 Pro",
        subtitle = "DeepSeek 官方接口，推理更强，适合难题与深度讲解",
        providerId = "deepseek",
        baseUrl = ProviderTemplates.byId("deepseek").baseUrl,
        model = DeepSeek.MODEL_PRO,
        configName = "深度求索 Pro",
    ),
    WizardPreset(
        id = "openai",
        title = "OpenAI",
        subtitle = ProviderTemplates.byId("openai").note,
        providerId = "openai",
        baseUrl = ProviderTemplates.byId("openai").baseUrl,
        model = "",
        configName = "OpenAI",
    ),
    WizardPreset(
        id = "openrouter",
        title = "OpenRouter",
        subtitle = ProviderTemplates.byId("openrouter").note,
        providerId = "openrouter",
        baseUrl = ProviderTemplates.byId("openrouter").baseUrl,
        model = "",
        configName = "OpenRouter",
    ),
    WizardPreset(
        id = "custom",
        title = "自定义",
        subtitle = ProviderTemplates.byId("custom").note,
        providerId = "custom",
        baseUrl = "",
        model = "",
        configName = "自定义配置",
    ),
)

/**
 * Three-step setup sheet: pick a provider preset, paste the API key, then
 * test and finish. Saving reuses a matching existing config (so the
 * auto-created DeepSeek Flash default is filled in, not duplicated), marks
 * it active, and only then tests. The key is handed straight to the
 * ViewModel (Keystore-encrypted there) and never logged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupWizardSheet(
    viewModel: PlenaraViewModel,
    onDismiss: () -> Unit,
    onDone: () -> Unit = onDismiss,
) {
    val prefs by viewModel.prefs.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var step by rememberSaveable { mutableIntStateOf(0) }
    var presetId by rememberSaveable { mutableStateOf(wizardPresets[0].id) }
    val preset = wizardPresets.firstOrNull { it.id == presetId } ?: wizardPresets[0]
    var modelInput by rememberSaveable(preset.id) { mutableStateOf(preset.model) }
    var baseUrlInput by rememberSaveable(preset.id) { mutableStateOf(preset.baseUrl) }
    var apiKeyInput by remember { mutableStateOf("") }
    // idle / testing / success / failed
    var phase by rememberSaveable { mutableStateOf("idle") }
    var testMessage by rememberSaveable { mutableStateOf<String?>(null) }

    // A saved config for the same provider + endpoint + model is reused.
    val existingMatch = prefs.profiles.firstOrNull { profile ->
        profile.providerId == preset.providerId &&
            normalizeBaseUrl(profile.baseUrl) == normalizeBaseUrl(baseUrlInput) &&
            profile.modelList().firstOrNull() == modelInput.trim()
    }
    val keyAlreadySaved = existingMatch?.hasKey == true
    val canProceed = modelInput.isNotBlank() && baseUrlInput.isNotBlank() &&
        (apiKeyInput.isNotBlank() || keyAlreadySaved)

    fun buildProfile(): ProviderProfile {
        val base = existingMatch ?: ProviderProfile(
            id = "cfg_" + UUID.randomUUID().toString(),
            name = preset.configName,
            baseUrl = baseUrlInput,
            model = modelInput.trim(),
            providerId = preset.providerId,
        )
        return base.copy(
            name = base.name.ifBlank { preset.configName },
            baseUrl = normalizeBaseUrl(baseUrlInput),
            model = modelInput.trim(),
            providerId = preset.providerId,
        )
    }

    fun saveAndActivate(): ProviderProfile {
        val profile = buildProfile()
        viewModel.saveProfile(profile, apiKeyInput.trim())
        // Via updatePrefs (not setActiveProfile) so ordering vs the async
        // save cannot lose the activation: whichever lands first, the
        // saved config ends up the active one.
        viewModel.updatePrefs { it.copy(activeProfileId = profile.id) }
        return profile
    }

    // React only to the test this sheet started.
    LaunchedEffect(connectionState, phase) {
        if (phase != "testing") return@LaunchedEffect
        val state = connectionState ?: return@LaunchedEffect
        if (state.startsWith("正在")) return@LaunchedEffect
        testMessage = state
        phase = if (state.contains("连接成功")) "success" else "failed"
    }
    LaunchedEffect(phase) {
        if (phase == "success") {
            delay(900)
            onDone()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            Text(
                "开始使用 PLENARA",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "第 ${step + 1} / 3 步 · " + when (step) {
                    0 -> "选择模型服务商"
                    1 -> "填入 API 密钥"
                    else -> "测试并完成"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(3) { index ->
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .weight(1f)
                            .clip(CircleShape)
                            .background(
                                if (index <= step) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            when (step) {
                0 -> {
                    wizardPresets.forEach { item ->
                        val selected = item.id == presetId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                            .copy(alpha = 0.5f)
                                    },
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 0.6.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                            .copy(alpha = 0.6f)
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .clickable { presetId = item.id }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(
                                                MaterialTheme.colorScheme.primary,
                                            ),
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { step = 1 },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(top = 12.dp),
                    ) { Text("下一步") }
                }

                1 -> {
                    Text(
                        "把 ${preset.title} 的 API 密钥粘贴到下面。密钥经系统" +
                            "密钥库加密，只保存在本机，只发送给你选择的接口。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = {
                            Text(
                                if (keyAlreadySaved) {
                                    "API 密钥（已保存，留空沿用）"
                                } else {
                                    "API 密钥"
                                },
                            )
                        },
                        placeholder = { Text("粘贴密钥…") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("模型名称") },
                        placeholder = {
                            Text(
                                if (preset.providerId == "openrouter") {
                                    "例如：deepseek/deepseek-chat"
                                } else {
                                    "按账号可用模型填写"
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    if (preset.providerId == "custom") {
                        OutlinedTextField(
                            value = baseUrlInput,
                            onValueChange = { baseUrlInput = it },
                            label = { Text("接口地址（Base URL）") },
                            placeholder = { Text("https://…/v1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            "接口地址：$baseUrlInput",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { step = 0 },
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        ) { Text("上一步") }
                        Button(
                            onClick = { step = 2 },
                            enabled = canProceed,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        ) { Text("下一步") }
                    }
                    TextButton(
                        onClick = {
                            // Save the preset without a key; fill it in later
                            // from the same CTA or 我的 → 模型配置.
                            if (modelInput.isNotBlank() &&
                                baseUrlInput.isNotBlank()
                            ) {
                                saveAndActivate()
                            }
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("稍后填写密钥，先保存这个配置") }
                }

                else -> {
                    Text(
                        "${preset.title} · ${modelInput.trim()}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        normalizeBaseUrl(baseUrlInput),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    when (phase) {
                        "testing" -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text("正在测试连接…")
                        }
                        "success" -> Text(
                            "连接成功，已经可以开始学习了。" +
                                (testMessage?.let { "\n$it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        "failed" -> Text(
                            (testMessage ?: "连接失败") +
                                "\n配置和密钥已经保存，可以检查密钥后重试，" +
                                "或先完成，稍后在「我的 → 模型配置」里调整。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> Text(
                            "点下面按钮会保存配置并测试一次连接，确认密钥可用。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (phase == "success") {
                        Button(
                            onClick = onDone,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) { Text("开始学习") }
                    } else {
                        Button(
                            onClick = {
                                val profile = saveAndActivate()
                                phase = "testing"
                                testMessage = null
                                viewModel.testConnection(
                                    profile,
                                    apiKeyInput.trim(),
                                )
                            },
                            enabled = phase != "testing" && canProceed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(
                                if (phase == "failed") {
                                    "重新测试"
                                } else {
                                    "测试并完成"
                                },
                            )
                        }
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    phase = "idle"
                                    step = 1
                                },
                                enabled = phase != "testing",
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) { Text("返回修改") }
                            if (phase == "failed") {
                                TextButton(
                                    onClick = onDone,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) { Text("仍然完成") }
                            }
                        }
                    }
                }
            }
        }
    }
}
