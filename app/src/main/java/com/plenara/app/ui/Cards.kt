package com.plenara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.CardData
import com.plenara.app.agent.PlanData
import com.plenara.app.agent.QuizData
import com.plenara.app.data.QuizAttemptEntity

private val CorrectGreen = Color(0xFF2FA37C)
private val WrongRed = Color(0xFFE05252)

/** Small gradient glyph chip used as a card header icon. */
@Composable
private fun CardIconChip(kind: PIconKind, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(rememberAccentBrush()),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(kind = kind, color = Color.White, size = 18.dp)
    }
}

/**
 * Interactive multiple-choice quiz card. Once answered (locally or restored
 * from a persisted [attempt]) the options lock, the correct answer turns
 * green, a wrong pick turns red, and the explanation is shown. Answering
 * locally animates the colors in, shakes a wrong pick and pulses a
 * correct one; restored attempts render settled, without replaying.
 */
@Composable
fun QuizCard(
    quiz: QuizData,
    attempt: QuizAttemptEntity?,
    onAnswer: (selected: Int, correct: Boolean, concept: String?) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * v0.11.0 证据钩子：首次作答时回调完整题目，供掌握度校准
     * 记录概念证据。恢复的已答状态不触发，避免重复计证据。
     */
    onEvidence: ((quiz: QuizData, selected: Int, correct: Boolean) -> Unit)? =
        null,
) {
    var selected by remember(quiz.question, attempt?.selectedIndex) {
        mutableStateOf(attempt?.selectedIndex)
    }
    var justAnswered by remember(quiz.question) { mutableStateOf(false) }
    val answered = selected != null
    val isCorrect = answered && selected == quiz.answerIndex
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = scheme.surfaceContainer,
        ),
        border = BorderStroke(0.9.dp, scheme.outline.copy(alpha = 0.36f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            // Gradient header band.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                scheme.primaryContainer.copy(alpha = 0.75f),
                                scheme.secondaryContainer.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardIconChip(PIconKind.Quiz)
                Text(
                    text = "小测验",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                quiz.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(scheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = concept,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MarkdownText(text = quiz.question)

                quiz.options.forEachIndexed { index, option ->
                    QuizOption(
                        index = index,
                        option = option,
                        answered = answered,
                        isPicked = selected == index,
                        isAnswer = index == quiz.answerIndex,
                        justAnswered = justAnswered,
                        onPick = {
                            selected = index
                            justAnswered = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAnswer(index, index == quiz.answerIndex, quiz.concept)
                            onEvidence?.invoke(
                                quiz,
                                index,
                                index == quiz.answerIndex,
                            )
                        },
                    )
                }

                if (answered) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .entrance(0)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                (if (isCorrect) CorrectGreen else WrongRed)
                                    .copy(alpha = 0.10f),
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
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
    }
}

@Composable
private fun QuizOption(
    index: Int,
    option: String,
    answered: Boolean,
    isPicked: Boolean,
    isAnswer: Boolean,
    justAnswered: Boolean,
    onPick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val level = LocalMotionLevel.current
    val container = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen.copy(alpha = 0.16f)
            answered && isPicked -> WrongRed.copy(alpha = 0.16f)
            else -> scheme.surfaceContainerLow
        },
        durationMillis = 260,
    )
    val border = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen
            answered && isPicked -> WrongRed
            else -> scheme.outline.copy(alpha = 0.38f)
        },
        durationMillis = 260,
    )
    val badgeColor = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen
            answered && isPicked -> WrongRed
            else -> scheme.primaryContainer
        },
        durationMillis = 260,
    )

    // Wrong pick shakes, correct pick pulses — only for a fresh answer.
    val shakeX = remember { Animatable(0f) }
    val pulseScale = remember { Animatable(1f) }
    LaunchedEffect(answered, justAnswered, isPicked, isAnswer, level) {
        if (!answered || !justAnswered || level == "off") return@LaunchedEffect
        when {
            isPicked && !isAnswer -> shakeX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = if (level == "light") 220 else 340
                    0f at 0
                    -9f at (durationMillis / 5)
                    8f at (durationMillis * 2 / 5)
                    -5f at (durationMillis * 3 / 5)
                    3f at (durationMillis * 4 / 5)
                    0f at durationMillis
                },
            )
            isPicked && isAnswer -> pulseScale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = if (level == "light") 200 else 320
                    1f at 0
                    (if (level == "light") 1.015f else 1.03f) at (durationMillis / 2)
                    1f at durationMillis
                },
            )
            else -> Unit
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = shakeX.value
                scaleX = pulseScale.value
                scaleY = pulseScale.value
            }
            .pressScale(interactionSource, enabled = !answered, pressedScale = 0.98f)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = !answered,
            ) { onPick() },
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = BorderStroke(0.9.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 26.dp, minHeight = 26.dp)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = ('A' + index).toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (answered && (isAnswer || isPicked)) {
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
            if (answered && isAnswer) {
                PIcon(
                    kind = PIconKind.Check,
                    color = CorrectGreen,
                    size = 19.dp,
                    modifier = Modifier.entrance(0),
                )
            } else if (answered && isPicked) {
                PIcon(
                    kind = PIconKind.WrongMark,
                    color = WrongRed,
                    size = 19.dp,
                    modifier = Modifier.entrance(0),
                )
            }
        }
    }
}

/** Preview of flashcards the model just created for spaced review. */
@Composable
fun CardsPreview(cards: List<CardData>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = scheme.surfaceContainer,
        ),
        border = BorderStroke(0.9.dp, scheme.outline.copy(alpha = 0.36f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                scheme.secondaryContainer.copy(alpha = 0.8f),
                                scheme.primaryContainer.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardIconChip(PIconKind.Cards)
                Column {
                    Text(
                        text = "已生成 ${cards.size} 张闪卡",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "已加入复习队列",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                cards.forEachIndexed { index, card ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .entrance(index)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        scheme.secondaryContainer.copy(alpha = 0.5f),
                                        scheme.surfaceContainerLow,
                                    ),
                                ),
                            )
                            .border(
                                0.8.dp,
                                scheme.outline.copy(alpha = 0.30f),
                                RoundedCornerShape(16.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(scheme.secondary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.secondary,
                                )
                            }
                            MarkdownText(
                                text = card.front,
                                modifier = Modifier.weight(1f),
                                baseStyle = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                        MarkdownText(
                            text = card.back,
                            baseStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = scheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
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
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = scheme.surfaceContainer,
        ),
        border = BorderStroke(0.9.dp, scheme.outline.copy(alpha = 0.36f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                scheme.primaryContainer.copy(alpha = 0.7f),
                                scheme.tertiaryContainer.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardIconChip(PIconKind.PlanList)
                Text(
                    text = plan.title.takeIf { it.isNotBlank() } ?: "学习计划",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(scheme.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "$doneCount/$total",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AnimatedXpProgress(
                        progress = if (total == 0) 0f else doneCount.toFloat() / total,
                        modifier = Modifier.weight(1f),
                        height = 7.dp,
                    )
                    Text(
                        text = "已完成 $doneCount/$total",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                plan.steps.forEachIndexed { index, item ->
                    PlanStepRow(
                        item = item,
                        isChecked = index in checked,
                        onToggle = { onToggle(index, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanStepRow(
    item: String,
    isChecked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val rowBackground = rememberAnimatedColor(
        target = if (isChecked) {
            scheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            scheme.surfaceContainerLow
        },
        durationMillis = 220,
    )
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBackground)
            .pressScale(interactionSource, pressedScale = 0.99f)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
            ) { onToggle(!isChecked) }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = isChecked,
            onCheckedChange = { onToggle(it) },
        )
        MarkdownText(
            text = item,
            modifier = Modifier.weight(1f),
            baseStyle = MaterialTheme.typography.bodyLarge.copy(
                color = if (isChecked) scheme.onSurfaceVariant else Color.Unspecified,
                textDecoration = if (isChecked) {
                    TextDecoration.LineThrough
                } else {
                    TextDecoration.None
                },
            ),
        )
    }
}

