package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.ConceptVerdict
import com.plenara.app.agent.DiagnosisPlan
import com.plenara.app.agent.DiagnosisResult

/**
 * 入门诊断入口卡（今日页）：输入主题 → 先测测我。
 * 输入状态由调用方 hoist（键盘稳定性：状态在 Lazy item 外、
 * onValueChange 只改本地状态不写偏好、此处不消费 imePadding）。
 */
@Composable
fun DiagnosisEntryCard(
    topic: String,
    onTopicChange: (String) -> Unit,
    onStart: (String) -> Unit,
    modifier: Modifier = Modifier,
    modeLabel: String? = null,
    lastResultSummary: String? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.growthColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Compass, color = scheme.growthColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "先测测我",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "学新主题前用 5-8 道梯度题摸清前置概念，" +
                        "跳过已会的，专补空白的。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            modeLabel?.let { PBadge(text = it, color = scheme.growthColor) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = topic,
                onValueChange = onTopicChange,
                placeholder = { Text("想学什么？如：傅里叶变换") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(PDim.radiusM),
            )
            PPrimaryButton(
                text = "开始诊断",
                onClick = { onStart(topic.trim()) },
                enabled = enabled && topic.isNotBlank(),
            )
        }
        lastResultSummary?.takeIf { it.isNotBlank() }?.let { summary ->
            Text(
                "上次诊断：$summary",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/** 诊断题生成中的占位卡（生成走回调，此处只展示状态）。 */
@Composable
fun DiagnosisLoadingCard(
    topic: String,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.growthColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Quiz, color = scheme.growthColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "正在为「$topic」出诊断题",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "按前置概念的梯度出题，通常需要几秒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            TextButton(onClick = onCancel) { Text("取消") }
        }
    }
}

/**
 * 诊断答题卡：一题一屏、梯度推进。作答状态由调用方 hoist
 * （answers 与 onAnswer），本组件只记当前题号。
 * 不提前 reveal 对错，避免后面的题被提示污染。
 */
@Composable
fun DiagnosisQuizCard(
    plan: DiagnosisPlan,
    answers: List<Int?>,
    onAnswer: (questionIndex: Int, selected: Int) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val total = plan.questions.size
    var current by remember(plan.topic, total) { mutableIntStateOf(0) }
    val index = current.coerceIn(0, (total - 1).coerceAtLeast(0))
    val question = plan.questions.getOrNull(index)
    val answeredCount = answers.count { it != null }
    val allAnswered = total > 0 && answeredCount >= total

    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.growthColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Quiz, color = scheme.growthColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "「${plan.topic}」入门诊断",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "第 ${index + 1} / $total 题 · 已答 $answeredCount 题",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            TextButton(onClick = onCancel) { Text("放弃") }
        }
        PProgressBar(
            progress = if (total == 0) 0f else answeredCount.toFloat() / total,
            color = scheme.growthColor,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (question != null) {
            Row(
                modifier = Modifier.padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PBadge(text = question.concept, color = scheme.primary)
                PBadge(text = question.difficultyLabel, color = scheme.tertiary)
            }
            MarkdownText(
                text = question.quiz.question,
                modifier = Modifier.padding(top = 10.dp),
            )
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                question.quiz.options.forEachIndexed { optionIndex, option ->
                    val selected = answers.getOrNull(index) == optionIndex
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAnswer(index, optionIndex) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            scheme.growthColor.copy(alpha = 0.14f)
                        } else {
                            scheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) {
                                scheme.growthColor
                            } else {
                                scheme.onSurface.copy(alpha = 0.18f)
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) {
                                            scheme.growthColor
                                        } else {
                                            scheme.primaryContainer
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = ('A' + optionIndex).toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        Color.White
                                    } else {
                                        scheme.onPrimaryContainer
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            MarkdownText(
                                text = option,
                                modifier = Modifier.weight(1f),
                                baseStyle = MaterialTheme.typography.bodyMedium,
                            )
                            if (selected) {
                                PIcon(
                                    kind = PIconKind.Check,
                                    color = scheme.growthColor,
                                    size = 18.dp,
                                )
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PGhostButton(
                    text = "上一题",
                    onClick = { current = (index - 1).coerceAtLeast(0) },
                    enabled = index > 0,
                )
                Spacer(Modifier.weight(1f))
                if (index < total - 1) {
                    PPrimaryButton(
                        text = "下一题",
                        onClick = { current = index + 1 },
                        enabled = answers.getOrNull(index) != null,
                    )
                } else {
                    PPrimaryButton(
                        text = if (allAnswered) "查看诊断结果" else "答完才能看结果",
                        onClick = onSubmit,
                        enabled = allAnswered,
                    )
                }
            }
        }
    }
}

/** 诊断结果卡：各概念判定可视化 + 针对性学习路径。 */
@Composable
fun DiagnosisResultCard(
    result: DiagnosisResult,
    onStartLearning: (DiagnosisResult) -> Unit,
    modifier: Modifier = Modifier,
    onRetest: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.growthColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Target, color = scheme.growthColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "「${result.topic}」诊断结果",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "答对 ${result.correctCount} / ${result.totalCount} 题",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Column(
            modifier = Modifier.padding(top = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            result.concepts.forEach { concept ->
                val verdictColor = when (concept.verdict) {
                    ConceptVerdict.MASTERED -> scheme.successColor
                    ConceptVerdict.SHAKY -> scheme.warningColor
                    ConceptVerdict.GAP -> scheme.error
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(verdictColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            concept.concept,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        PBadge(text = concept.verdict.label, color = verdictColor)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${concept.correct}/${concept.total}",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    PProgressBar(
                        progress = concept.masteryEstimate.toFloat(),
                        height = 7.dp,
                        color = verdictColor,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        if (result.path.isNotEmpty()) {
            Text(
                "学习路径",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp),
            )
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                result.path.forEachIndexed { stepIndex, step ->
                    Row(verticalAlignment = Alignment.Top) {
                        PIcon(
                            kind = if (step.action == "跳过") {
                                PIconKind.Check
                            } else {
                                PIconKind.PlanList
                            },
                            color = if (step.action == "跳过") {
                                scheme.successColor
                            } else {
                                scheme.growthColor
                            },
                            size = 18.dp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${stepIndex + 1}. ${step.action}「${step.concept}」",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                step.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PPrimaryButton(
                text = "按路径开始学",
                onClick = { onStartLearning(result) },
                modifier = Modifier.weight(1f),
            )
            if (onRetest != null) {
                PGhostButton(text = "重新测", onClick = onRetest)
            }
        }
    }
}
