package com.plenara.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.BadgeDef
import com.plenara.app.agent.Growth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import org.json.JSONObject

/** Level, XP progress, streak and lifetime totals for the home / profile area. */
@Composable
fun GrowthCard(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val growth by viewModel.growth.collectAsState()

    val level = Growth.levelForXp(growth.xp).coerceAtLeast(1)
    val levelStartXp = Growth.xpForLevel(level)
    val nextLevelXp = Growth.xpForLevel(level + 1)
    val levelSpan = (nextLevelXp - levelStartXp).coerceAtLeast(1)
    val progress = ((growth.xp - levelStartXp).toFloat() / levelSpan).coerceIn(0f, 1f)
    val xpRemaining = (nextLevelXp - growth.xp).coerceAtLeast(0)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column {
            // Gradient hero band with a level progress ring.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(rememberHeroBrush())
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LevelRing(
                    level = level,
                    title = Growth.levelTitle(level),
                    progress = progress,
                    sizeDp = if (LocalAdaptive.current.shortHeight) 68 else 80,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = Growth.levelTitle(level),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "总经验 ${growth.xp} XP",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.84f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    AnimatedXpProgress(
                        progress = progress,
                        modifier = Modifier.padding(top = 10.dp),
                        height = 9.dp,
                        color = Color(0xFFFFD98A),
                        trackColor = Color.White.copy(alpha = 0.30f),
                    )
                    Text(
                        text = if (xpRemaining > 0) {
                            "距离 Lv.${level + 1} 还差 $xpRemaining XP"
                        } else {
                            "已达到下一级门槛"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth().entrance(1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val flameScale = rememberFlameScale()
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            val scale = flameScale.value
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFFFF9E57),
                                    Color(0xFFE5484D),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    PIcon(
                        kind = PIconKind.Flame,
                        color = Color.White,
                        size = 20.dp,
                    )
                }
                Text(
                    text = "连续学习 ${growth.streakDays} 天",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.wrongColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = "补签卡 x${growth.freezeCount}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.wrongColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().entrance(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GrowthStat(
                    value = "${growth.totalQuizCorrect}",
                    label = "答对题数",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                GrowthStat(
                    value = "${growth.totalReviews}",
                    label = "复习次数",
                    color = MaterialTheme.colorScheme.reviewColor,
                    modifier = Modifier.weight(1f),
                )
                GrowthStat(
                    value = "${growth.totalTasksDone}",
                    label = "完成任务",
                    color = MaterialTheme.colorScheme.growthColor,
                    modifier = Modifier.weight(1f),
                )
            }
            }
        }
    }
}

/** Avatar wrapped in an animated XP progress ring with a level badge. */
@Composable
private fun LevelRing(level: Int, title: String, progress: Float, sizeDp: Int) {
    val animatedProgress = rememberAnimatedProgress(progress)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val track = Color.White.copy(alpha = 0.32f)
    Box(
        modifier = Modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(sizeDp.dp)) {
            val stroke = 7.dp.toPx()
            val inset = stroke / 2f + 1.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.18f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(width = stroke + 6.dp.toPx()),
            )
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (animatedProgress > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(primary, secondary, primary)),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        ChatAvatar(
            name = title,
            size = (sizeDp - 18).dp,
            colorArgb = primary.toArgb().toLong() and 0xFFFFFFFFL,
            badge = "Lv.$level",
        )
    }
}

/**
 * Streak flame pulse scale. Infinite only on the standard level while
 * the page is visible (keep-alive pages stay composed when hidden);
 * light / off / hidden are static.
 */
@Composable
private fun rememberFlameScale(): State<Float> {
    val level = LocalMotionLevel.current
    val visible = LocalPageVisible.current
    if (level != "standard" || !visible) {
        return remember { mutableFloatStateOf(1f) }
    }
    val transition = rememberInfiniteTransition(label = "flamePulse")
    // Returned as State and read in the graphicsLayer, so the pulse
    // does not recompose the card every frame.
    return transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "flameScale",
    )
}

@Composable
private fun GrowthStat(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    color.copy(alpha = 0.16f),
                    color.shiftHue(-28f).copy(alpha = 0.08f),
                ),
            ),
            shape = RoundedCornerShape(16.dp),
        ),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Achievement badge wall; tapping a tile explains how it is earned. */
@Composable
fun BadgesSection(viewModel: PlenaraViewModel, modifier: Modifier = Modifier) {
    val growth by viewModel.growth.collectAsState()
    val unlockedAt = remember(growth.badgesJson) { parseBadgeUnlocks(growth.badgesJson) }
    val unlockedCount = Growth.BADGES.count { unlockedAt.containsKey(it.id) }
    var selected by remember { mutableStateOf<BadgeDef?>(null) }

    // Badge-unlock celebration: diff the unlocked set against the last
    // one seen while this page was visible. An unlock earned on another
    // tab (this page is keep-alive but hidden) celebrates on return;
    // the first composition only sets the baseline.
    val pageVisible = LocalPageVisible.current
    var baselineUnlocked by remember { mutableStateOf<Set<String>?>(null) }
    var celebrationBadge by remember { mutableStateOf<BadgeDef?>(null) }
    LaunchedEffect(unlockedAt.keys, pageVisible) {
        val current = unlockedAt.keys
        val baseline = baselineUnlocked
        if (baseline != null && pageVisible) {
            val newlyUnlocked = current - baseline
            if (newlyUnlocked.isNotEmpty() && celebrationBadge == null) {
                celebrationBadge = Growth.BADGES.firstOrNull { it.id in newlyUnlocked }
            }
        }
        if (pageVisible || baseline == null) {
            baselineUnlocked = current
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "成就徽章",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "已解锁 $unlockedCount / ${Growth.BADGES.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (Growth.BADGES.isEmpty()) {
            Text(
                text = "徽章正在准备中，继续学习，很快就能点亮第一枚。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        } else {
            val badgeColumns = when {
                LocalAdaptive.current.widthDp >= 1100f -> 8
                LocalAdaptive.current.widthDp >= 840f -> 6
                LocalAdaptive.current.widthDp >= 600f -> 5
                else -> 4
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Growth.BADGES.chunked(badgeColumns).forEachIndexed { rowIndex, rowBadges ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowBadges.forEachIndexed { columnIndex, badge ->
                            BadgeTile(
                                badge = badge,
                                unlocked = unlockedAt.containsKey(badge.id),
                                onClick = { selected = badge },
                                modifier = Modifier
                                    .weight(1f)
                                    .entrance(rowIndex * badgeColumns + columnIndex),
                            )
                        }
                        repeat(badgeColumns - rowBadges.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    selected?.let { badge ->
        val unlocked = unlockedAt.containsKey(badge.id)
        val timestamp = unlockedAt[badge.id] ?: 0L
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(badge.name) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BadgeIcon(badge = badge, unlocked = unlocked, sizeDp = 48)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = when {
                                unlocked && timestamp > 0L -> {
                                    val dateText = SimpleDateFormat(
                                        "yyyy年M月d日",
                                        Locale.CHINA,
                                    ).format(Date(timestamp))
                                    "已解锁 · $dateText"
                                }
                                unlocked -> "已解锁"
                                else -> "尚未解锁"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (unlocked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Text(
                        text = badge.description,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    if (!unlocked) {
                        Text(
                            text = "继续学习来点亮它吧。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = null }) { Text("知道了") }
            },
        )
    }

    // Dismissible celebration (confetti on standard, card only on
    // light / off). Hidden again if the user leaves the tab mid-show,
    // and re-shown on return until dismissed.
    ConfettiOverlay(
        visible = celebrationBadge != null && pageVisible,
        onDismiss = { celebrationBadge = null },
        title = "新徽章解锁",
        message = celebrationBadge?.let { "${it.name} · ${it.description}" },
    )
}

@Composable
private fun BadgeTile(
    badge: BadgeDef,
    unlocked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (unlocked) {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.growthColor.copy(alpha = 0.16f),
                                Color.Transparent,
                            ),
                        ),
                    )
                } else {
                    Modifier
                },
            )
            .pressScale(interactionSource, pressedScale = 0.94f)
            .clickable(interactionSource = interactionSource, indication = null) {
                onClick()
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BadgeIcon(badge = badge, unlocked = unlocked, sizeDp = 56)
        Text(
            text = badge.name,
            style = MaterialTheme.typography.bodySmall,
            color = if (unlocked) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            },
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun BadgeIcon(badge: BadgeDef, unlocked: Boolean, sizeDp: Int) {
    Box(modifier = Modifier.size(sizeDp.dp)) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .then(
                    if (unlocked) {
                        Modifier
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.growthColor,
                                        MaterialTheme.colorScheme.primary,
                                    ),
                                ),
                            )
                            .border(
                                width = 1.5.dp,
                                brush = rememberAccentBrush(),
                                shape = CircleShape,
                            )
                    } else {
                        Modifier.background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge.icon.ifBlank { "徽" },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (unlocked) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                },
                maxLines = 1,
            )
        }
        if (!unlocked) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "锁",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Tolerant parse of the badgeId -> unlock-timestamp JSON object. */
private fun parseBadgeUnlocks(badgesJson: String): Map<String, Long> {
    if (badgesJson.isBlank()) return emptyMap()
    return try {
        val json = JSONObject(badgesJson)
        val result = mutableMapOf<String, Long>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = json.optLong(key, 0L)
        }
        result
    } catch (e: Exception) {
        emptyMap()
    }
}

/**
 * Small themed illustration for empty states.
 * [kind] is one of "book", "map", "trophy" or "chat" (the default).
 */
@Composable
fun EmptyIllustration(kind: String, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val secondary = MaterialTheme.colorScheme.secondary
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val outline = MaterialTheme.colorScheme.outline

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier.size(
                if (LocalAdaptive.current.shortHeight) 84.dp else 120.dp,
            ),
        ) {
            val unit = min(size.width, size.height) / 100f
            val cx = size.width / 2f
            val cy = size.height / 2f

            drawCircle(
                color = primaryContainer.copy(alpha = 0.75f),
                radius = 44f * unit,
                center = Offset(cx, cy),
            )
            drawArc(
                color = primary.copy(alpha = 0.55f),
                startAngle = 20f,
                sweepAngle = 290f,
                useCenter = false,
                topLeft = Offset(cx - 48f * unit, cy - 48f * unit),
                size = Size(96f * unit, 96f * unit),
                style = Stroke(width = 1.6f * unit),
            )

            when (kind) {
                "book" -> drawEmptyBook(cx, cy, unit, primary, secondary, secondaryContainer)
                "map" -> drawEmptyMap(cx, cy, unit, primary, secondary, secondaryContainer, outline)
                "trophy" -> drawEmptyTrophy(cx, cy, unit, primary, secondary, secondaryContainer)
                else -> drawEmptyChat(cx, cy, unit, primary, secondary, secondaryContainer)
            }
        }
    }
}

private fun DrawScope.drawEmptyBook(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Cover, pages and spine.
    drawRoundRect(
        color = primary,
        topLeft = Offset(cx - 26f * unit, cy - 32f * unit),
        size = Size(52f * unit, 64f * unit),
        cornerRadius = CornerRadius(5f * unit, 5f * unit),
    )
    drawRoundRect(
        color = secondaryContainer,
        topLeft = Offset(cx - 18f * unit, cy - 24f * unit),
        size = Size(38f * unit, 48f * unit),
        cornerRadius = CornerRadius(3f * unit, 3f * unit),
    )
    drawLine(
        color = primary.copy(alpha = 0.6f),
        start = Offset(cx - 21f * unit, cy - 32f * unit),
        end = Offset(cx - 21f * unit, cy + 32f * unit),
        strokeWidth = 2f * unit,
    )
    // Text lines on the page.
    for (index in 0..2) {
        val y = cy - 12f * unit + index * 11f * unit
        drawLine(
            color = primary.copy(alpha = 0.75f),
            start = Offset(cx - 11f * unit, y),
            end = Offset(cx + (if (index == 2) 4f else 13f) * unit, y),
            strokeWidth = 2.6f * unit,
        )
    }
    // Bookmark ribbon.
    val ribbon = Path().apply {
        moveTo(cx + 8f * unit, cy - 32f * unit)
        lineTo(cx + 18f * unit, cy - 32f * unit)
        lineTo(cx + 18f * unit, cy - 10f * unit)
        lineTo(cx + 13f * unit, cy - 16f * unit)
        lineTo(cx + 8f * unit, cy - 10f * unit)
        close()
    }
    drawPath(ribbon, color = secondary)
}

private fun DrawScope.drawEmptyMap(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
    outline: Color,
) {
    // Three folded panels.
    val top = cy - 28f * unit
    val panelWidth = 21f * unit
    val panelHeight = 54f * unit
    for (index in 0..2) {
        drawRoundRect(
            color = if (index == 1) {
                primary.copy(alpha = 0.85f)
            } else {
                primary.copy(alpha = 0.55f)
            },
            topLeft = Offset(cx - 31.5f * unit + index * panelWidth, top),
            size = Size(panelWidth - 2f * unit, panelHeight),
            cornerRadius = CornerRadius(3f * unit, 3f * unit),
        )
    }
    // Winding route across the panels.
    val route = listOf(
        Offset(cx - 22f * unit, cy + 16f * unit),
        Offset(cx - 10f * unit, cy + 2f * unit),
        Offset(cx + 2f * unit, cy + 10f * unit),
        Offset(cx + 14f * unit, cy - 8f * unit),
        Offset(cx + 23f * unit, cy - 16f * unit),
    )
    for (index in 0 until route.lastIndex) {
        drawLine(
            color = secondaryContainer,
            start = route[index],
            end = route[index + 1],
            strokeWidth = 2.6f * unit,
        )
    }
    drawCircle(color = secondaryContainer, radius = 4f * unit, center = route.first())
    // Destination pin.
    val pin = route.last()
    drawCircle(color = secondary, radius = 8f * unit, center = pin)
    drawCircle(color = secondaryContainer, radius = 3.2f * unit, center = pin)
    val pinTip = Path().apply {
        moveTo(pin.x - 5f * unit, pin.y + 5f * unit)
        lineTo(pin.x + 5f * unit, pin.y + 5f * unit)
        lineTo(pin.x, pin.y + 15f * unit)
        close()
    }
    drawPath(pinTip, color = secondary)
    // Faint contour marks.
    drawArc(
        color = outline.copy(alpha = 0.55f),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - 28f * unit, cy - 22f * unit),
        size = Size(24f * unit, 18f * unit),
        style = Stroke(width = 1.8f * unit),
    )
}

private fun DrawScope.drawEmptyTrophy(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Handles.
    drawArc(
        color = secondary,
        startAngle = 90f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - 34f * unit, cy - 26f * unit),
        size = Size(22f * unit, 26f * unit),
        style = Stroke(width = 4f * unit),
    )
    drawArc(
        color = secondary,
        startAngle = -90f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx + 12f * unit, cy - 26f * unit),
        size = Size(22f * unit, 26f * unit),
        style = Stroke(width = 4f * unit),
    )
    // Cup body.
    val cup = Path().apply {
        moveTo(cx - 24f * unit, cy - 32f * unit)
        lineTo(cx + 24f * unit, cy - 32f * unit)
        quadraticBezierTo(cx + 22f * unit, cy + 4f * unit, cx, cy + 8f * unit)
        quadraticBezierTo(cx - 22f * unit, cy + 4f * unit, cx - 24f * unit, cy - 32f * unit)
        close()
    }
    drawPath(cup, color = secondary)
    drawRoundRect(
        color = secondaryContainer,
        topLeft = Offset(cx - 24f * unit, cy - 36f * unit),
        size = Size(48f * unit, 8f * unit),
        cornerRadius = CornerRadius(4f * unit, 4f * unit),
    )
    // Star medallion on the cup.
    drawCircle(color = secondaryContainer, radius = 9f * unit, center = Offset(cx, cy - 14f * unit))
    drawCircle(color = primary, radius = 4f * unit, center = Offset(cx, cy - 14f * unit))
    // Stem and base.
    drawRect(
        color = secondary,
        topLeft = Offset(cx - 4f * unit, cy + 8f * unit),
        size = Size(8f * unit, 12f * unit),
    )
    drawRoundRect(
        color = primary,
        topLeft = Offset(cx - 18f * unit, cy + 20f * unit),
        size = Size(36f * unit, 9f * unit),
        cornerRadius = CornerRadius(3f * unit, 3f * unit),
    )
}

private fun DrawScope.drawEmptyChat(
    cx: Float,
    cy: Float,
    unit: Float,
    primary: Color,
    secondary: Color,
    secondaryContainer: Color,
) {
    // Speech bubble with a tail.
    drawRoundRect(
        color = primary,
        topLeft = Offset(cx - 34f * unit, cy - 30f * unit),
        size = Size(62f * unit, 44f * unit),
        cornerRadius = CornerRadius(12f * unit, 12f * unit),
    )
    val tail = Path().apply {
        moveTo(cx - 18f * unit, cy + 12f * unit)
        lineTo(cx - 20f * unit, cy + 30f * unit)
        lineTo(cx - 2f * unit, cy + 13f * unit)
        close()
    }
    drawPath(tail, color = primary)
    // Message lines.
    drawLine(
        color = secondaryContainer,
        start = Offset(cx - 22f * unit, cy - 16f * unit),
        end = Offset(cx + 14f * unit, cy - 16f * unit),
        strokeWidth = 3.4f * unit,
    )
    drawLine(
        color = secondaryContainer.copy(alpha = 0.75f),
        start = Offset(cx - 22f * unit, cy - 3f * unit),
        end = Offset(cx + 4f * unit, cy - 3f * unit),
        strokeWidth = 3.4f * unit,
    )
    // Reply badge overlapping the corner.
    val badge = Offset(cx + 26f * unit, cy + 16f * unit)
    drawCircle(color = secondaryContainer, radius = 15f * unit, center = badge)
    drawCircle(color = secondary, radius = 11f * unit, center = badge)
    drawCircle(color = secondaryContainer, radius = 2.4f * unit, center = Offset(badge.x - 5f * unit, badge.y))
    drawCircle(color = secondaryContainer, radius = 2.4f * unit, center = badge)
    drawCircle(color = secondaryContainer, radius = 2.4f * unit, center = Offset(badge.x + 5f * unit, badge.y))
}
