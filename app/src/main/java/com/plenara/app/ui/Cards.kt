package com.plenara.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.CardData
import com.plenara.app.agent.PlanData
import com.plenara.app.agent.QuizData
import com.plenara.app.data.QuizAttemptEntity

private val CorrectGreen = Color(0xFF2E7D32)
private val WrongRed = Color(0xFFC62828)

/**
 * Interactive multiple-choice quiz card. Once answered (locally or restored
 * from a persisted [attempt]) the options lock, the correct answer turns
 * green, a wrong pick turns red, and the explanation is shown.
 */
@Composable
fun QuizCard(
    quiz: QuizData,
    attempt: QuizAttemptEntity?,
    onAnswer: (selected: Int, correct: Boolean, concept: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by remember(quiz.question, attempt?.selectedIndex) {
        mutableStateOf(attempt?.selectedIndex)
    }
    val answered = selected != null
    val isCorrect = answered && selected == quiz.answerIndex
    val haptics = LocalHapticFeedback.current

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "小测验",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                quiz.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = concept,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            MarkdownText(text = quiz.question)

            quiz.options.forEachIndexed { index, option ->
                val isPicked = selected == index
                val isAnswer = index == quiz.answerIndex
                val container = when {
                    answered && isAnswer -> CorrectGreen.copy(alpha = 0.18f)
                    answered && isPicked -> WrongRed.copy(alpha = 0.18f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
                val border = when {
                    answered && isAnswer -> CorrectGreen
                    answered && isPicked -> WrongRed
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !answered) {
                            selected = index
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAnswer(index, index == quiz.answerIndex, quiz.concept)
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = container,
                    border = BorderStroke(1.dp, border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 26.dp, minHeight = 26.dp)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        answered && isAnswer -> CorrectGreen
                                        answered && isPicked -> WrongRed
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ('A' + index).toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (answered && (isAnswer || isPicked)) {
                                    Color.White
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        MarkdownText(
                            text = option,
                            modifier = Modifier.weight(1f),
                            baseStyle = MaterialTheme.typography.bodyMedium,
                        )
                        if (answered && isAnswer) {
                            Text(
                                text = "✓",
                                style = MaterialTheme.typography.titleMedium,
                                color = CorrectGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        } else if (answered && isPicked) {
                            Text(
                                text = "✗",
                                style = MaterialTheme.typography.titleMedium,
                                color = WrongRed,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            if (answered) {
                Text(
                    text = if (isCorrect) {
                        "答对了"
                    } else {
                        "答错了，正确答案是 ${'A' + quiz.answerIndex}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isCorrect) CorrectGreen else WrongRed,
                    fontWeight = FontWeight.Bold,
                )
                quiz.explanation.takeIf { it.isNotBlank() }?.let { explanation ->
                    MarkdownText(
                        text = explanation,
                        baseStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** Preview of flashcards the model just created for spaced review. */
@Composable
fun CardsPreview(cards: List<CardData>, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
        ),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "已生成 ${cards.size} 张闪卡",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontWeight = FontWeight.Bold,
            )
            cards.forEachIndexed { index, card ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MarkdownText(
                        text = card.front,
                        baseStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    MarkdownText(
                        text = card.back,
                        baseStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
            Text(
                text = "已加入复习队列",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** Checkable study-plan card with completion progress. */
@Composable
fun PlanCard(
    plan: PlanData,
    checked: Set<Int>,
    onToggle: (index: Int, checked: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val doneCount = checked.count { it in plan.steps.indices }
    val total = plan.steps.size
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = plan.title.takeIf { it.isNotBlank() } ?: "学习计划",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else doneCount.toFloat() / total },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
                Text(
                    text = "已完成 $doneCount/$total",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            plan.steps.forEachIndexed { index, item ->
                val isChecked = index in checked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggle(index, !isChecked) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = { onToggle(index, it) },
                    )
                    MarkdownText(
                        text = item,
                        modifier = Modifier.weight(1f),
                        baseStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = if (isChecked) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                Color.Unspecified
                            },
                            textDecoration = if (isChecked) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            },
                        ),
                    )
                }
            }
        }
    }
}
