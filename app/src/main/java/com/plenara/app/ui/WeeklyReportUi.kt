package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.WeeklyReportData
import com.plenara.app.agent.WeeklyReports

/**
 * 今日页周报卡：有报告时展示要点，周一突出提示上周报，
 * 没有报告时提供生成入口（本地聚合，无 key 也能生成）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeeklyReportCard(
    report: WeeklyReportData?,
    onOpen: () -> Unit,
    onGenerate: () -> Unit,
    modifier: Modifier = Modifier,
    mondayHint: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.reviewColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Chart, color = scheme.reviewColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    when {
                        mondayHint && report != null -> "上周学习周报"
                        report != null -> "本周学习周报"
                        else -> "学习周报"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        report != null -> report.headline
                        mondayHint -> WeeklyReports.mondayHintText()
                        else -> "本地统计这一周的答题、复习、攻克与遗忘风险。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (mondayHint) {
                PBadge(text = "周一更新", color = scheme.reviewColor)
            }
        }
        if (report != null) {
            val stats = report.stats
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PBadge(
                    text = "活跃 ${stats.activeDays} 天",
                    color = scheme.reviewColor,
                )
                PBadge(
                    text = "答题 ${stats.quizCorrect}/${stats.quizTotal}",
                    color = scheme.primary,
                )
                PBadge(text = "复习 ${stats.reviewCount} 次", color = scheme.tertiary)
                PBadge(
                    text = "攻克 ${stats.conqueredCount} 道",
                    color = scheme.successColor,
                )
                if (stats.forgettingRisks.isNotEmpty()) {
                    PBadge(
                        text = "遗忘风险 ${stats.forgettingRisks.size} 个",
                        color = scheme.warningColor,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PPrimaryButton(
                    text = "查看周报",
                    onClick = onOpen,
                    modifier = Modifier.weight(1f),
                )
                PGhostButton(text = "重新生成", onClick = onGenerate)
            }
        } else {
            PPrimaryButton(
                text = "生成本周周报",
                onClick = onGenerate,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )
        }
    }
}

/**
 * 周报详情：本地统计全貌 + 遗忘风险 + 下周建议，
 * 可选模型点评（回调为 null 时为纯本地版），存笔记/分享走回调。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeeklyReportDetail(
    report: WeeklyReportData,
    onSaveToNotes: (String) -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRequestModelComment: (() -> Unit)? = null,
    generatingComment: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val stats = report.stats
    PCard(modifier = modifier.fillMaxWidth(), accent = scheme.reviewColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Calendar, color = scheme.reviewColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "学习周报",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${stats.weekStartKey} 至 ${stats.weekEndKey} · ${report.headline}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WeeklyStatCell(
                value = "${stats.activeDays} 天",
                label = "活跃",
                color = scheme.reviewColor,
            )
            WeeklyStatCell(
                value = "约 ${stats.studyMinutesApprox} 分钟",
                label = "学习时长",
                color = scheme.primary,
            )
            WeeklyStatCell(
                value = "${stats.quizCorrect}/${stats.quizTotal}",
                label = stats.quizAccuracy?.let {
                    "答题 · 正确率 ${(it * 100).toInt()}%"
                } ?: "答题",
                color = scheme.tertiary,
            )
            WeeklyStatCell(
                value = "${stats.reviewCount} 次",
                label = "复习",
                color = scheme.growthColor,
            )
            WeeklyStatCell(
                value = "${stats.newConcepts.size} 个",
                label = "新概念",
                color = scheme.sourcesColor,
            )
            WeeklyStatCell(
                value = "${stats.conqueredCount} 道",
                label = "攻克错题",
                color = scheme.successColor,
            )
        }

        if (stats.newConcepts.isNotEmpty()) {
            Text(
                "本周新概念：${stats.newConcepts.joinToString("、")}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
        if (stats.wrongPending > 0) {
            Text(
                "错题本仍有 ${stats.wrongPending} 道待攻克。",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.wrongColor,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        if (stats.forgettingRisks.isNotEmpty()) {
            Text(
                "遗忘风险",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp),
            )
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                stats.forgettingRisks.forEach { risk ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PIcon(
                                kind = PIconKind.Clock,
                                color = scheme.warningColor,
                                size = 16.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                risk.concept,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "预计保留 ${(risk.retention * 100).toInt()}%" +
                                    " · ${risk.daysSinceLearned} 天前学的" +
                                    if (risk.overdue) " · 复习已到期" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        PProgressBar(
                            progress = risk.retention.toFloat(),
                            height = 7.dp,
                            color = scheme.warningColor,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
            }
        }

        if (report.suggestions.isNotEmpty()) {
            Text(
                "下周建议",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp),
            )
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                report.suggestions.forEach { suggestion ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(scheme.reviewColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            suggestion,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        val comment = report.modelComment?.takeIf { it.isNotBlank() }
        Text(
            "导师点评",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp),
        )
        when {
            comment != null -> MarkdownText(
                text = comment,
                modifier = Modifier.padding(top = 6.dp),
                baseStyle = MaterialTheme.typography.bodyMedium,
            )
            generatingComment -> Text(
                "正在生成点评…",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            onRequestModelComment != null -> {
                Text(
                    "本地统计已生成。也可以让模型结合数据写一段点评。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                PGhostButton(
                    text = "生成模型点评",
                    onClick = onRequestModelComment,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            else -> Text(
                "当前为纯本地版周报（未配置模型或未开启点评），数据与建议均已完整。",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PPrimaryButton(
                text = "存入笔记",
                onClick = { onSaveToNotes(report.shareText()) },
                modifier = Modifier.weight(1f),
            )
            PGhostButton(
                text = "分享",
                onClick = { onShare(report.shareText()) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun WeeklyStatCell(value: String, label: String, color: Color) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(PDim.radiusM))
            .background(color.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
