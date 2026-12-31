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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.CardData
import com.plenara.app.agent.PlanData
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.QuizGradeSource
import com.plenara.app.agent.QuizGrader
import com.plenara.app.agent.QuizResult
import com.plenara.app.agent.QuizType
import com.plenara.app.agent.ShortAnswerGrade
import com.plenara.app.data.QuizAttemptEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val CorrectGreen = Color(0xFF2FA37C)
private val WrongRed = Color(0xFFE05252)
private val PartialAmber = Color(0xFFD9930D)

/** 简答题的作答阶段：编辑 -> AI 批改中 -> 自评降级 / 已出结果。 */
private enum class ShortPhase { EDITING, GRADING, SELF_GRADE, DONE }

/** GRADING 落盘降为 EDITING：批改协程不随旋转/进程回收存活。 */
private val ShortPhaseSaver =
    Saver<androidx.compose.runtime.MutableState<ShortPhase>, String>(
        save = { state ->
            if (state.value == ShortPhase.GRADING) {
                ShortPhase.EDITING.name
            } else {
                state.value.name
            }
        },
        restore = { name ->
            mutableStateOf(
                ShortPhase.entries.firstOrNull { it.name == name }
                    ?: ShortPhase.EDITING,
            )
        },
    )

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
 * Interactive quiz card for all four question types （单选/多选/填空/简答）.
 * Once graded (locally, by AI, by self-grade, or restored) the inputs
 * lock and a result banner shows score + explanation. A fresh answer
 * animates in (shake / pulse on options); restored results render
 * settled, without replaying and without re-firing callbacks.
 *
 * Callback contract:
 * - [onResult] fires exactly once per fresh answer, for every type,
 *   carrying score / correct / picks / text answer for evidence
 *   calibration and the wrong-answer book. This is the v0.12 path.
 * - [onAnswer] / [onEvidence] are the legacy single-choice hooks and
 *   fire only for [QuizType.SINGLE], with unchanged semantics, so the
 *   existing persistence path never mis-records new types (its
 *   selectedIndex model cannot represent them).
 * - [onShortAnswerGrade] grades a short answer with AI: given the full
 *   [QuizData] (question + referenceAnswer + rubric + concept) and the
 *   learner's answer, return a [ShortAnswerGrade], or null / throw to
 *   signal unavailable — the card then falls back to self-grading
 *   against the reference answer. Null callback = self-grade directly.
 * - [restoredResult] restores a previously graded new-type answer;
 *   legacy [attempt] restore still applies to single-choice only.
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
     * v0.12 起仅单选触发；新题型证据走 [onResult]。
     */
    onEvidence: ((quiz: QuizData, selected: Int, correct: Boolean) -> Unit)? =
        null,
    /** v0.12 统一结果回调：所有题型首次判定后回调一次。 */
    onResult: ((result: QuizResult) -> Unit)? = null,
    /** v0.12 简答 AI 批改：返回 null 或抛异常时降级自评。 */
    onShortAnswerGrade: (suspend (
        quiz: QuizData,
        answer: String,
    ) -> ShortAnswerGrade?)? = null,
    /** v0.12 恢复已判定的新题型结果（统筹层持久化后回填）。 */
    restoredResult: QuizResult? = null,
    /**
     * v0.19 多题复合身份 key（messageId:questionIndex:hash）。
     * 同一消息多道题（含题面完全相同的题）靠它隔离作答状态；
     * 缺省退回题面+题型（课堂等单题场景）。
     */
    identityKey: String = quiz.question + "|" + quiz.type.id,
) {
    val attemptKey = if (quiz.type == QuizType.SINGLE) {
        attempt?.selectedIndex
    } else {
        null
    }
    var result by remember(
        identityKey,
        attemptKey,
        restoredResult?.score,
        restoredResult?.textAnswer,
        restoredResult?.selectedIndices,
    ) {
        mutableStateOf(
            restoredResult ?: attemptKey
                ?.takeIf { it in quiz.options.indices }
                ?.let { QuizGrader.gradeSingle(quiz, it) },
        )
    }
    var justAnswered by remember(identityKey) {
        mutableStateOf(false)
    }
    // v0.19 旋转保活：未提交的多选勾选 / 填空简答输入 / 自评阶段
    // 走 rememberSaveable 并以 identityKey 为输入，旋转或进程回收
    // 后按题恢复、绝不串题。已判定结果由快照/attempt 恢复。
    // 多选存 List（Set 不可直接存 bundle）。
    var multiSelectedList by rememberSaveable(
        identityKey,
        restoredResult?.selectedIndices,
    ) {
        mutableStateOf(restoredResult?.selectedIndices.orEmpty())
    }
    val multiSelected = multiSelectedList.toSet()
    var textInput by rememberSaveable(
        identityKey,
        restoredResult?.textAnswer,
    ) {
        mutableStateOf(restoredResult?.textAnswer.orEmpty())
    }
    // GRADING 不可恢复（批改协程随组合销毁）：saver 把它降为
    // EDITING 落盘，恢复后输入文本还在、重新提交即可，
    // 不会卡在“批改中”；组合存活期间 GRADING 正常显示。
    var shortPhase by rememberSaveable(
        identityKey,
        restoredResult?.score,
        stateSaver = ShortPhaseSaver,
    ) {
        mutableStateOf(
            if (restoredResult != null) ShortPhase.DONE else ShortPhase.EDITING,
        )
    }
    var gradeFailed by rememberSaveable(identityKey) {
        mutableStateOf(false)
    }
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val answered = result != null

    fun emit(graded: QuizResult) {
        if (result != null) return
        result = graded
        justAnswered = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onResult?.invoke(graded)
        if (quiz.type == QuizType.SINGLE) {
            val selected = graded.selectedIndices.firstOrNull() ?: return
            onAnswer(selected, graded.correct, quiz.concept)
            onEvidence?.invoke(quiz, selected, graded.correct)
        }
    }

    fun submitShort() {
        val answer = textInput.trim()
        if (answer.isEmpty() || result != null) return
        val grader = onShortAnswerGrade
        if (grader == null) {
            gradeFailed = false
            shortPhase = ShortPhase.SELF_GRADE
            return
        }
        shortPhase = ShortPhase.GRADING
        scope.launch {
            val grade = try {
                grader(quiz, answer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (grade == null) {
                gradeFailed = true
                shortPhase = ShortPhase.SELF_GRADE
            } else {
                shortPhase = ShortPhase.DONE
                emit(QuizGrader.shortResult(quiz, answer, grade))
            }
        }
    }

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
                        scheme.primaryContainer.copy(alpha = 0.55f),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardIconChip(PIconKind.Quiz)
                Text(
                    text = "小测验 · ${quiz.type.label}",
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

                when (quiz.type) {
                    QuizType.SINGLE -> {
                        val selected = result?.selectedIndices?.firstOrNull()
                        quiz.options.forEachIndexed { index, option ->
                            QuizOption(
                                index = index,
                                option = option,
                                answered = answered,
                                isPicked = selected == index,
                                isAnswer = index == quiz.answerIndex,
                                justAnswered = justAnswered,
                                onPick = {
                                    emit(QuizGrader.gradeSingle(quiz, index))
                                },
                            )
                        }
                    }

                    QuizType.MULTIPLE -> {
                        Text(
                            text = "可多选，选完点提交；漏选给部分分，错选扣分",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        val answers = quiz.effectiveAnswerIndices.toSet()
                        quiz.options.forEachIndexed { index, option ->
                            QuizOption(
                                index = index,
                                option = option,
                                answered = answered,
                                isPicked = index in multiSelected,
                                isAnswer = index in answers,
                                justAnswered = justAnswered,
                                multiSelect = true,
                                onPick = {
                                    multiSelectedList =
                                        if (index in multiSelected) {
                                            multiSelectedList - index
                                        } else {
                                            multiSelectedList + index
                                        }
                                },
                            )
                        }
                        if (!answered) {
                            PPrimaryButton(
                                text = "提交答案",
                                onClick = {
                                    emit(
                                        QuizGrader.gradeMultiple(
                                            quiz,
                                            multiSelected,
                                        ),
                                    )
                                },
                                enabled = multiSelected.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    QuizType.FILL -> {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = { Text("填入你的答案") },
                            singleLine = true,
                            enabled = !answered,
                            shape = RoundedCornerShape(PDim.radiusM),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (textInput.isNotBlank()) {
                                        emit(
                                            QuizGrader.gradeFill(
                                                quiz,
                                                textInput,
                                            ),
                                        )
                                    }
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!answered) {
                            PPrimaryButton(
                                text = "提交答案",
                                onClick = {
                                    emit(QuizGrader.gradeFill(quiz, textInput))
                                },
                                enabled = textInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    QuizType.SHORT -> {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = { Text("用自己的话答，写清要点") },
                            minLines = 3,
                            maxLines = 6,
                            enabled = shortPhase == ShortPhase.EDITING,
                            shape = RoundedCornerShape(PDim.radiusM),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        when (shortPhase) {
                            ShortPhase.EDITING -> PPrimaryButton(
                                text = if (onShortAnswerGrade != null) {
                                    "提交批改"
                                } else {
                                    "提交并看参考答案"
                                },
                                onClick = { submitShort() },
                                enabled = textInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            ShortPhase.GRADING -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "AI 批改中…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                            }

                            ShortPhase.SELF_GRADE -> Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (gradeFailed) {
                                        "AI 批改没成功，对照参考答案自评一下"
                                    } else {
                                        "对照参考答案，给自己评一下"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                                if (quiz.referenceAnswer.isNotBlank() ||
                                    quiz.rubric.isNotBlank()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                scheme.surfaceContainerLow,
                                            )
                                            .padding(
                                                horizontal = 14.dp,
                                                vertical = 12.dp,
                                            ),
                                        verticalArrangement =
                                            Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = if (
                                                quiz.referenceAnswer.isNotBlank()
                                            ) {
                                                "参考答案"
                                            } else {
                                                "评分要点"
                                            },
                                            style = MaterialTheme.typography
                                                .labelMedium,
                                            color = scheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        MarkdownText(
                                            text = quiz.referenceAnswer
                                                .ifBlank { quiz.rubric },
                                            baseStyle = MaterialTheme
                                                .typography.bodyMedium,
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    PGhostButton(
                                        text = "完全掌握",
                                        onClick = {
                                            shortPhase = ShortPhase.DONE
                                            emit(
                                                QuizGrader.shortSelfResult(
                                                    quiz,
                                                    textInput,
                                                    1.0,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PGhostButton(
                                        text = "部分答对",
                                        onClick = {
                                            shortPhase = ShortPhase.DONE
                                            emit(
                                                QuizGrader.shortSelfResult(
                                                    quiz,
                                                    textInput,
                                                    0.5,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PGhostButton(
                                        text = "还没掌握",
                                        onClick = {
                                            shortPhase = ShortPhase.DONE
                                            emit(
                                                QuizGrader.shortSelfResult(
                                                    quiz,
                                                    textInput,
                                                    0.0,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            ShortPhase.DONE -> Unit
                        }
                    }
                }

                result?.let { graded ->
                    QuizResultBanner(quiz = quiz, result = graded)
                }
            }
        }
    }
}

/** 得分展示：整数不带小数点，其余保留一位。 */
private fun formatQuizScore(value: Double): String =
    if (value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        "%.1f".format(value)
    }

/** 统一结果横幅：对错/部分分 + 标准答案 + 评语/缺失要点 + 解析。 */
@Composable
private fun QuizResultBanner(quiz: QuizData, result: QuizResult) {
    val partial = !result.correct && result.scoreRatio > 0.0
    val accent = when {
        result.correct -> CorrectGreen
        partial -> PartialAmber
        else -> WrongRed
    }
    val scoreText = "${formatQuizScore(result.score)}/" +
        formatQuizScore(result.maxScore)
    val title = when (quiz.type) {
        QuizType.SINGLE -> if (result.correct) {
            "答对了"
        } else {
            "答错了，正确答案是 ${'A' + quiz.answerIndex}"
        }

        QuizType.MULTIPLE -> when {
            result.correct -> "答对了"
            partial -> "部分答对，得分 $scoreText，正确答案是 " +
                quiz.canonicalAnswer
            else -> "答错了，正确答案是 ${quiz.canonicalAnswer}"
        }

        QuizType.FILL -> if (result.correct) {
            "答对了"
        } else {
            "答错了，正确答案是「${quiz.canonicalAnswer}」"
        }

        QuizType.SHORT -> {
            val by = when (result.source) {
                QuizGradeSource.AI -> "AI 批改"
                QuizGradeSource.SELF -> "自评"
                QuizGradeSource.LOCAL -> "判定"
            }
            when {
                result.correct -> "答对了（$by $scoreText）"
                partial -> "部分答对（$by $scoreText）"
                else -> "还没掌握（$by $scoreText）"
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .entrance(0)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.10f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
        )
        result.feedback?.takeIf { it.isNotBlank() }?.let { feedback ->
            MarkdownText(
                text = feedback,
                baseStyle = MaterialTheme.typography.bodyMedium,
            )
        }
        if (result.missingPoints.isNotEmpty()) {
            Text(
                text = "还缺：" + result.missingPoints.joinToString("；"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (quiz.type == QuizType.SHORT &&
            quiz.referenceAnswer.isNotBlank()
        ) {
            MarkdownText(
                text = "**参考答案**\n\n${quiz.referenceAnswer}",
                baseStyle = MaterialTheme.typography.bodyMedium,
            )
        }
        quiz.explanation.takeIf { it.isNotBlank() }?.let { explanation ->
            MarkdownText(
                text = explanation,
                baseStyle = MaterialTheme.typography.bodyMedium,
            )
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
    /** 多选：方形徽章 + 提交前选中高亮（可反复勾选）。 */
    multiSelect: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val level = LocalMotionLevel.current
    val pickedPending = multiSelect && !answered && isPicked
    val container = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen.copy(alpha = 0.16f)
            answered && isPicked -> WrongRed.copy(alpha = 0.16f)
            pickedPending -> scheme.primaryContainer.copy(alpha = 0.55f)
            else -> scheme.surfaceContainerLow
        },
        durationMillis = 260,
    )
    val border = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen
            answered && isPicked -> WrongRed
            pickedPending -> scheme.primary
            else -> scheme.outline.copy(alpha = 0.38f)
        },
        durationMillis = 260,
    )
    val badgeColor = rememberAnimatedColor(
        target = when {
            answered && isAnswer -> CorrectGreen
            answered && isPicked -> WrongRed
            pickedPending -> scheme.primary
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
                    .clip(
                        if (multiSelect) {
                            RoundedCornerShape(8.dp)
                        } else {
                            CircleShape
                        },
                    )
                    .background(badgeColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = ('A' + index).toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (
                        pickedPending || (answered && (isAnswer || isPicked))
                    ) {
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
            if (pickedPending) {
                PIcon(
                    kind = PIconKind.Check,
                    color = scheme.primary,
                    size = 19.dp,
                )
            } else if (answered && isAnswer) {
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
                        scheme.secondaryContainer.copy(alpha = 0.55f),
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
                                scheme.secondaryContainer.copy(alpha = 0.35f),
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
                        scheme.primaryContainer.copy(alpha = 0.55f),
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

