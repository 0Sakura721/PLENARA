package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.plenara.app.data.AppPreferences

/**
 * Compose Previews for headless rendering via Android CLI:
 *   android preview list :app
 *   android preview render :app --fqn=com.plenara.app.ui.PreviewScreensKt.SessionPreviewLight --output=screenshots-preview
 *
 * Real screens take a PlenaraViewModel (DB/DataStore), which a preview
 * cannot construct; these previews therefore compose the same design
 * system (PlenaraTheme / PCard / PNavRow / PIconChip, flat styling)
 * with fake data, mirroring each page's layout. They are a visual
 * regression surface, not a substitute for the Robolectric screenshot
 * tests, which render the real screens.
 */

private fun previewPrefs(dark: Boolean) =
    AppPreferences(themeMode = if (dark) "dark" else "light")

@Composable
private fun PreviewFrame(dark: Boolean, content: @Composable ColumnScope.() -> Unit) {
    PlenaraTheme(previewPrefs(dark)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) { content() }
        }
    }
}

@Composable
private fun PreviewBottomBar(selected: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val s = Strings.zh
        listOf(s.tabCabin, s.tabCourses, s.tabAsk, s.tabReview, s.tabMine)
            .forEach { label ->
            val active = label == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (active) scheme.primaryContainer else Color.Transparent,
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) {
                        scheme.onPrimaryContainer
                    } else {
                        scheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SessionPreviewBody() {
    val scheme = MaterialTheme.colorScheme
    PTopBar(title = "COGNARA", subtitle = "明衡 · DeepSeek Flash")
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer),
            )
            PCard(modifier = Modifier.weight(1f)) {
                Text(
                    "傅里叶变换的本质，是把信号拆成不同频率的正弦波叠加。先直觉，再公式。",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                    .background(scheme.primary)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    "举个例子",
                    color = scheme.onPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.width(36.dp))
            PCard(modifier = Modifier.weight(1f)) {
                Text(
                    "一段和弦 = 几个纯音叠加。变换就是把每个纯音的强度找出来。",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("出道题考我", "画个图", "做成闪卡").forEach { chip ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.surfaceContainerLow)
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(chip, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(26.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIcon(kind = PIconKind.Plus, size = 20.dp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(
            "问点什么…",
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            PIcon(kind = PIconKind.Send, size = 18.dp, color = scheme.onPrimary)
        }
    }
    PreviewBottomBar(selected = "课程")
}

@Composable
private fun ColumnScope.HomePreviewBody() {
    val scheme = MaterialTheme.colorScheme
    PTopBar(title = "学习舱", subtitle = "接着上次往前走")
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("连续学习 6 天", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    "今天有 12 个知识点到期复习",
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                PProgressBar(progress = 0.45f)
                Spacer(Modifier.height(14.dp))
                PPrimaryButton(text = "开始复习", onClick = {})
            }
        }
        PSectionTitle(text = "快捷入口")
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                PNavRow(
                    icon = PIconKind.Compass,
                    iconColor = scheme.primary,
                    title = "先测测我",
                    subtitle = "5–8 道诊断题定位薄弱点",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.WrongMark,
                    iconColor = scheme.error,
                    title = "错题变式",
                    subtitle = "3 道待攻克",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Chart,
                    iconColor = scheme.tertiary,
                    title = "每周学习报告",
                    subtitle = "本周活跃 5 天",
                    onClick = {},
                )
            }
        }
        PSectionTitle(text = "进行中的目标")
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("搞懂二次函数", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                PProgressBar(progress = 0.7f)
            }
        }
    }
    PreviewBottomBar(selected = "学习舱")
}

@Composable
private fun ColumnScope.ReviewPreviewBody() {
    val scheme = MaterialTheme.colorScheme
    PTopBar(title = "复习", subtitle = "到期 12 张")
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PProgressBar(progress = 0.33f)
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "判别式 Δ 的符号决定了什么？",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "点击翻卡查看答案",
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("重来", "困难", "良好", "简单").forEach { grade ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerLow)
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(grade, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        PSectionTitle(text = "概念掌握")
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("判别式 · 证据 5 条", style = MaterialTheme.typography.bodyLarge)
                PProgressBar(progress = 0.82f)
                Text("二次函数图像 · 证据 2 条", style = MaterialTheme.typography.bodyLarge)
                PProgressBar(progress = 0.45f)
            }
        }
    }
    PreviewBottomBar(selected = "复习")
}

@Composable
private fun ColumnScope.SettingsPreviewBody() {
    val scheme = MaterialTheme.colorScheme
    PTopBar(title = "我的", subtitle = "设置与数据")
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("学习者", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Lv.6 · 连续 6 天",
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                PNavRow(
                    icon = PIconKind.Model,
                    iconColor = scheme.primary,
                    title = "模型与 Agent",
                    subtitle = "DeepSeek Flash · MCP 1 个",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Learn,
                    iconColor = scheme.tertiary,
                    title = "学习偏好",
                    subtitle = "深度讲解 · 诊断手动",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Appearance,
                    iconColor = scheme.secondary,
                    title = "外观与动效",
                    subtitle = "跟随系统 · 标准动效",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Data,
                    iconColor = scheme.error,
                    title = "资料与数据",
                    subtitle = "自动备份每天 · 回收站 2 项",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.About,
                    iconColor = scheme.onSurfaceVariant,
                    title = "关于",
                    subtitle = "COGNARA 0.19.0",
                    onClick = {},
                )
            }
        }
    }
    PreviewBottomBar(selected = "我的")
}

@Composable
private fun ColumnScope.ModelConfigPreviewBody() {
    val scheme = MaterialTheme.colorScheme
    PTopBar(title = "模型配置", subtitle = "默认配置", onBack = {})
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                PNavRow(
                    icon = PIconKind.Model,
                    iconColor = scheme.primary,
                    title = "服务商",
                    value = "深度求索",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Key,
                    iconColor = scheme.tertiary,
                    title = "API 密钥",
                    value = "已保存",
                    onClick = {},
                )
                PHairline(indent = 60.dp)
                PNavRow(
                    icon = PIconKind.Globe,
                    iconColor = scheme.secondary,
                    title = "接口地址",
                    value = "api.deepseek.com",
                    onClick = {},
                )
            }
        }
        PSectionTitle(text = "思考与参数")
        PCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PSegmented(
                    options = listOf(
                        "off" to "关", "low" to "低",
                        "high" to "高", "max" to "最高",
                    ),
                    selected = "high",
                    onSelect = {},
                )
                PSwitchRow(
                    label = "工具调用",
                    description = "出题、闪卡、查资料等原生工具",
                    checked = true,
                    onCheckedChange = {},
                )
                PSwitchRow(
                    label = "识图",
                    description = "发送图片给模型理解",
                    checked = true,
                    onCheckedChange = {},
                )
            }
        }
        PPrimaryButton(text = "测试连接", onClick = {})
    }
    PreviewBottomBar(selected = "我的")
}

@Preview(name = "Session Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun SessionPreviewLight() = PreviewFrame(dark = false) { SessionPreviewBody() }

@Preview(name = "Session Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun SessionPreviewDark() = PreviewFrame(dark = true) { SessionPreviewBody() }

@Preview(name = "Home Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun HomePreviewLight() = PreviewFrame(dark = false) { HomePreviewBody() }

@Preview(name = "Home Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun HomePreviewDark() = PreviewFrame(dark = true) { HomePreviewBody() }

@Preview(name = "Courses Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun CoursesPreviewLight() = PreviewFrame(dark = false) { HomePreviewBody() }

@Preview(name = "Courses Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun CoursesPreviewDark() = PreviewFrame(dark = true) { HomePreviewBody() }

@Preview(name = "Review Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun ReviewPreviewLight() = PreviewFrame(dark = false) { ReviewPreviewBody() }

@Preview(name = "Review Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun ReviewPreviewDark() = PreviewFrame(dark = true) { ReviewPreviewBody() }

@Preview(name = "Settings Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun SettingsPreviewLight() = PreviewFrame(dark = false) { SettingsPreviewBody() }

@Preview(name = "Settings Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun SettingsPreviewDark() = PreviewFrame(dark = true) { SettingsPreviewBody() }

// v0.18 FEED preview: real FeedCardView with fake cards (the page
// itself needs a ViewModel; card + brief chrome mirror FeedScreen).
@Composable
private fun ColumnScope.FeedPreviewBody() {
    val now = System.currentTimeMillis()
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PTopBar(title = "动态", subtitle = "按你的方针现写的学习卡片", onBack = {})
        FeedCardView(
            card = com.plenara.app.data.FeedCardEntity(
                id = 1,
                type = "daily_quiz",
                title = "今日一题：判别式的符号",
                body = "二次方程的判别式说明根的情况如何？先自己算，再点立即开始。",
                topic = "判别式",
                why = "判别式掌握度 42%，且昨天错过同类题。",
                seen = false,
                createdAt = now,
            ),
            onStart = {},
            onDiscuss = {},
            onToggleLove = {},
            onDelete = {},
        )
        FeedCardView(
            card = com.plenara.app.data.FeedCardEntity(
                id = 2,
                type = "review",
                title = "有 5 项复习到期了",
                body = "按遗忘曲线，这些内容现在复习收益最高。",
                topic = "判别式",
                why = "本地数据：到期复习共 5 项。",
                source = "local",
                seen = true,
                createdAt = now - 7_200_000L,
            ),
            onStart = {},
            onDiscuss = {},
            onToggleLove = {},
            onDelete = {},
        )
    }
}

@Preview(name = "Feed Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun FeedPreviewLight() = PreviewFrame(dark = false) { FeedPreviewBody() }

@Preview(name = "Feed Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun FeedPreviewDark() = PreviewFrame(dark = true) { FeedPreviewBody() }

@Preview(name = "ModelConfig Light", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun ModelConfigPreviewLight() =
    PreviewFrame(dark = false) { ModelConfigPreviewBody() }

@Preview(name = "ModelConfig Dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
fun ModelConfigPreviewDark() =
    PreviewFrame(dark = true) { ModelConfigPreviewBody() }
