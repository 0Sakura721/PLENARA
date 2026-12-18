package com.plenara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.min

private data class OnboardingPage(
    val title: String,
    val body: String,
    val hint: String,
)

private val onboardingPages = listOf(
    OnboardingPage(
        title = "欢迎来到 PLENARA",
        body = "一个人学，也可以学得很满。没有班级进度催着你走，模型的能力全部用在你的问题、你的节奏和你的目标上。",
        hint = "想到什么，就从什么开始。",
    ),
    OnboardingPage(
        title = "多位导师，一张圆桌",
        body = "讲解、追问、举例、批改，可以请不同导师轮流上场；你的讲义、笔记和资料也能放进资料库，让回答有据可依。",
        hint = "把资料带进来，讨论更贴近你正在学的内容。",
    ),
    OnboardingPage(
        title = "学完，还要留得住",
        body = "讲义理清脉络，测验检验理解，闪卡安排复习，错题本收好薄弱处，知识地图让你看见概念之间怎样相连。",
        hint = "每一次练习，都会变成下一次复习的线索。",
    ),
    OnboardingPage(
        title = "成长看得见，掌控在你手里",
        body = "经验、连续学习与成就徽章记录你的坚持。模型、导师、主题和提示词都能按喜好调整；自备 API Key，学习数据只保存在本地。",
        hint = "准备好了，就从第一个问题开始。",
    ),
)

/**
 * First-launch introduction. Four pages, swipe or use the buttons; both
 * 「跳过」 and the final 「开始学习」 finish through [onFinish].
 *
 * Full-screen dialog, so the content applies status/navigation bar
 * padding itself — otherwise the bottom buttons sit under the gesture
 * navigation bar. Landscape / short windows put the illustration beside
 * the text; the text column scrolls so nothing clips at large font scales.
 */
@Composable
fun OnboardingDialog(onFinish: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val lastPage = onboardingPages.lastIndex
    val current = onboardingPages[page]
    val adaptive = LocalAdaptive.current
    val sideBySide = adaptive.isLandscape && adaptive.widthDp >= 560f
    // Illustration shrinks with the available height (landscape phones).
    val illustrationHeight = when {
        sideBySide -> null // fills the row height instead
        adaptive.shortHeight -> 150.dp
        else -> (adaptive.heightDp * 0.34f).coerceIn(200f, 280f).dp
    }

    Dialog(
        onDismissRequest = onFinish,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onFinish) { Text("跳过") }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(page) {
                            var dragTotal = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragTotal = 0f },
                                onDragEnd = {
                                    when {
                                        dragTotal <= -80f && page < lastPage -> page++
                                        dragTotal >= 80f && page > 0 -> page--
                                    }
                                    dragTotal = 0f
                                },
                                onDragCancel = { dragTotal = 0f },
                            ) { change, dragAmount ->
                                change.consume()
                                dragTotal += dragAmount
                            }
                        },
                ) {
                    AdaptiveCenter(maxWidth = 520.dp) {
                        if (sideBySide) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OnboardingIllustration(
                                    page = page,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                                Spacer(Modifier.width(24.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .verticalScroll(rememberScrollState()),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    OnboardingTexts(current)
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                OnboardingIllustration(
                                    page = page,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(illustrationHeight ?: 200.dp),
                                )
                                Spacer(Modifier.height(24.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .verticalScroll(rememberScrollState()),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    OnboardingTexts(current)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    onboardingPages.indices.forEach { index ->
                        val selected = index == page
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .width(if (selected) 24.dp else 8.dp)
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    },
                                )
                                .clickable { page = index },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { if (page > 0) page-- },
                        enabled = page > 0,
                        shape = CircleShape,
                        contentPadding = PaddingValues(
                            horizontal = 24.dp,
                            vertical = 12.dp,
                        ),
                        modifier = Modifier.height(52.dp),
                    ) { Text("上一页") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            if (page < lastPage) page++ else onFinish()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(
                            horizontal = 28.dp,
                            vertical = 12.dp,
                        ),
                        modifier = Modifier
                            .height(52.dp)
                            .widthIn(min = 140.dp),
                    ) {
                        Text(if (page < lastPage) "下一页" else "开始学习")
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun OnboardingTexts(current: OnboardingPage) {
    Text(
        text = current.title,
        style = MaterialTheme.typography.headlineMedium,
        textAlign = TextAlign.Center,
    )
    Text(
        text = current.body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp),
    )
    Text(
        text = current.hint,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun OnboardingIllustration(page: Int, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val secondary = MaterialTheme.colorScheme.secondary
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val outline = MaterialTheme.colorScheme.outline

    Canvas(modifier = modifier) {
        val unit = min(size.width, size.height) / 100f
        val cx = size.width / 2f
        val cy = size.height / 2f

        // Shared backdrop: a soft disc with a thin orbit ring.
        drawCircle(
            color = primaryContainer.copy(alpha = 0.55f),
            radius = 42f * unit,
            center = Offset(cx, cy),
        )
        drawArc(
            color = primary.copy(alpha = 0.35f),
            startAngle = -30f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(cx - 46f * unit, cy - 46f * unit),
            size = Size(92f * unit, 92f * unit),
            style = Stroke(width = 1.6f * unit),
        )

        when (page) {
            0 -> drawWelcomeScene(cx, cy, unit, primary, secondary, secondaryContainer)
            1 -> drawRoundTableScene(cx, cy, unit, primary, secondary, secondaryContainer)
            2 -> drawKnowledgeScene(cx, cy, unit, primary, secondary, secondaryContainer, outline)
            else -> drawGrowthScene(cx, cy, unit, primary, secondary, secondaryContainer)
        }
    }
}

/** A rising sun over an open book: one learner, full attention. */
private fun DrawScope.drawWelcomeScene(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Sun and its rays.
    val sunCenter = Offset(cx, cy - 16f * unit)
    drawCircle(color = secondaryContainer, radius = 17f * unit, center = sunCenter)
    drawCircle(color = secondary, radius = 11f * unit, center = sunCenter)
    for (angle in listOf(-150f, -110f, -70f, -30f)) {
        val radians = Math.toRadians(angle.toDouble())
        val inner = 20f * unit
        val outer = 26f * unit
        drawLine(
            color = secondary,
            start = Offset(
                sunCenter.x + (kotlin.math.cos(radians) * inner).toFloat(),
                sunCenter.y + (kotlin.math.sin(radians) * inner).toFloat(),
            ),
            end = Offset(
                sunCenter.x + (kotlin.math.cos(radians) * outer).toFloat(),
                sunCenter.y + (kotlin.math.sin(radians) * outer).toFloat(),
            ),
            strokeWidth = 2.4f * unit,
        )
    }
    // Open book: two page shapes meeting at a spine.
    val bookTop = cy + 8f * unit
    val leftPage = Path().apply {
        moveTo(cx, bookTop + 4f * unit)
        quadraticBezierTo(cx - 16f * unit, bookTop - 4f * unit, cx - 30f * unit, bookTop)
        lineTo(cx - 30f * unit, bookTop + 24f * unit)
        quadraticBezierTo(cx - 16f * unit, bookTop + 18f * unit, cx, bookTop + 26f * unit)
        close()
    }
    val rightPage = Path().apply {
        moveTo(cx, bookTop + 4f * unit)
        quadraticBezierTo(cx + 16f * unit, bookTop - 4f * unit, cx + 30f * unit, bookTop)
        lineTo(cx + 30f * unit, bookTop + 24f * unit)
        quadraticBezierTo(cx + 16f * unit, bookTop + 18f * unit, cx, bookTop + 26f * unit)
        close()
    }
    drawPath(leftPage, color = primary.copy(alpha = 0.85f))
    drawPath(rightPage, color = primary)
    drawLine(
        color = secondaryContainer,
        start = Offset(cx, bookTop + 4f * unit),
        end = Offset(cx, bookTop + 26f * unit),
        strokeWidth = 1.8f * unit,
    )
}

/** Four mentors seated around one table. */
private fun DrawScope.drawRoundTableScene(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Table.
    drawOval(
        color = primary.copy(alpha = 0.9f),
        topLeft = Offset(cx - 26f * unit, cy - 8f * unit),
        size = Size(52f * unit, 30f * unit),
    )
    drawOval(
        color = secondaryContainer,
        topLeft = Offset(cx - 15f * unit, cy - 2f * unit),
        size = Size(30f * unit, 16f * unit),
    )
    // Mentors: head circle plus shoulder arc, one per side.
    val seats = listOf(
        Offset(cx, cy - 30f * unit),
        Offset(cx + 34f * unit, cy + 4f * unit),
        Offset(cx, cy + 34f * unit),
        Offset(cx - 34f * unit, cy + 4f * unit),
    )
    seats.forEachIndexed { index, head ->
        val color = if (index % 2 == 0) secondary else primary
        drawArc(
            color = color.copy(alpha = 0.55f),
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(head.x - 11f * unit, head.y + 4f * unit),
            size = Size(22f * unit, 18f * unit),
        )
        drawCircle(color = color, radius = 8f * unit, center = head)
    }
    // A shared note at the centre of the table.
    drawRoundRect(
        color = secondary,
        topLeft = Offset(cx - 6f * unit, cy + 1f * unit),
        size = Size(12f * unit, 9f * unit),
        cornerRadius = CornerRadius(2f * unit, 2f * unit),
    )
}

/** Connected concept nodes above a stack of study cards. */
private fun DrawScope.drawKnowledgeScene(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
    outline: Color,
) {
    val nodes = listOf(
        Offset(cx - 28f * unit, cy - 6f * unit),
        Offset(cx - 8f * unit, cy - 28f * unit),
        Offset(cx + 16f * unit, cy - 18f * unit),
        Offset(cx + 28f * unit, cy + 6f * unit),
        Offset(cx - 2f * unit, cy + 4f * unit),
    )
    val links = listOf(0 to 1, 1 to 2, 2 to 3, 0 to 4, 4 to 2, 4 to 3)
    links.forEach { (from, to) ->
        drawLine(
            color = outline.copy(alpha = 0.7f),
            start = nodes[from],
            end = nodes[to],
            strokeWidth = 1.8f * unit,
        )
    }
    nodes.forEachIndexed { index, node ->
        val radius = if (index == 4) 9f * unit else 6.5f * unit
        drawCircle(
            color = if (index % 2 == 0) primary else secondary,
            radius = radius,
            center = node,
        )
        drawCircle(color = secondaryContainer, radius = radius * 0.38f, center = node)
    }
    // Flashcard stack beneath the map.
    drawRoundRect(
        color = primary.copy(alpha = 0.45f),
        topLeft = Offset(cx - 24f * unit, cy + 22f * unit),
        size = Size(48f * unit, 14f * unit),
        cornerRadius = CornerRadius(3f * unit, 3f * unit),
    )
    drawRoundRect(
        color = primary,
        topLeft = Offset(cx - 20f * unit, cy + 18f * unit),
        size = Size(48f * unit, 14f * unit),
        cornerRadius = CornerRadius(3f * unit, 3f * unit),
    )
    drawLine(
        color = secondaryContainer,
        start = Offset(cx - 12f * unit, cy + 25f * unit),
        end = Offset(cx + 14f * unit, cy + 25f * unit),
        strokeWidth = 2.2f * unit,
    )
}

/** Ascending steps with a sprout and a medal: growth you can see. */
private fun DrawScope.drawGrowthScene(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Steps rising to the right.
    val stepWidth = 17f * unit
    val baseY = cy + 32f * unit
    for (index in 0..2) {
        val stepHeight = (12f + index * 11f) * unit
        drawRoundRect(
            color = primary.copy(alpha = 0.45f + index * 0.25f),
            topLeft = Offset(cx - 30f * unit + index * stepWidth, baseY - stepHeight),
            size = Size(stepWidth - 3f * unit, stepHeight),
            cornerRadius = CornerRadius(2.5f * unit, 2.5f * unit),
        )
    }
    // Sprout on the top step.
    val stemBase = Offset(cx + 14f * unit, baseY - 34f * unit)
    drawLine(
        color = primary,
        start = stemBase,
        end = Offset(stemBase.x, stemBase.y - 16f * unit),
        strokeWidth = 2.6f * unit,
    )
    val leftLeaf = Path().apply {
        moveTo(stemBase.x, stemBase.y - 10f * unit)
        quadraticBezierTo(
            stemBase.x - 14f * unit, stemBase.y - 18f * unit,
            stemBase.x - 15f * unit, stemBase.y - 6f * unit,
        )
        quadraticBezierTo(
            stemBase.x - 7f * unit, stemBase.y - 3f * unit,
            stemBase.x, stemBase.y - 10f * unit,
        )
        close()
    }
    val rightLeaf = Path().apply {
        moveTo(stemBase.x, stemBase.y - 14f * unit)
        quadraticBezierTo(
            stemBase.x + 13f * unit, stemBase.y - 24f * unit,
            stemBase.x + 15f * unit, stemBase.y - 12f * unit,
        )
        quadraticBezierTo(
            stemBase.x + 7f * unit, stemBase.y - 8f * unit,
            stemBase.x, stemBase.y - 14f * unit,
        )
        close()
    }
    drawPath(leftLeaf, color = primary.copy(alpha = 0.8f))
    drawPath(rightLeaf, color = primary)
    // Medal watching over the climb.
    val medal = Offset(cx - 24f * unit, cy - 26f * unit)
    drawCircle(color = secondaryContainer, radius = 12f * unit, center = medal)
    drawCircle(color = secondary, radius = 8.5f * unit, center = medal)
    drawCircle(color = secondaryContainer, radius = 3.4f * unit, center = medal)
}
