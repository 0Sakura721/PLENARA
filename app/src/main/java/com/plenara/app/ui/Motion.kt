package com.plenara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Motion system (v0.7.0). Levels come from `prefs.motionLevel`:
 * "off" = instant, no entrance / infinite animation; "light" = shorter
 * and subtler, no confetti; "standard" = full motion. PlenaraApp
 * provides [LocalMotionLevel] from prefs and [LocalPageVisible] per
 * keep-alive tab page, so hidden pages can gate infinite animations.
 */
val LocalMotionLevel = compositionLocalOf { "standard" }

/** True when the enclosing keep-alive page is the selected, visible one. */
val LocalPageVisible = compositionLocalOf { true }

@Composable
fun rememberMotionEnabled(): Boolean = LocalMotionLevel.current != "off"

/** Duration for the current level: off -> 0 (instant). */
fun motionMillisFor(level: String, standard: Int, light: Int): Int = when (level) {
    "off" -> 0
    "light" -> light
    else -> standard
}

@Composable
fun rememberMotionMillis(standard: Int, light: Int): Int =
    motionMillisFor(LocalMotionLevel.current, standard, light)

/**
 * Animated color without the compose-animation artifact (not on the
 * classpath): an [Animatable] with the color vector converter.
 */
@Composable
fun rememberAnimatedColor(target: Color, durationMillis: Int = 200): Color {
    val level = LocalMotionLevel.current
    val millis = motionMillisFor(level, durationMillis, durationMillis * 2 / 3)
    val previous = remember { androidx.compose.runtime.mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target, level) {
        if (millis <= 0) {
            previous.value = target
            progress.snapTo(1f)
        } else if (previous.value != target) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(millis))
            previous.value = target
        }
    }
    return if (progress.value >= 1f) target
    else androidx.compose.ui.graphics.lerp(previous.value, target, progress.value)
}

/**
 * Press feedback: scales to [pressedScale] (default 0.98) with a spring
 * while [interactionSource] is pressed. Pass the same source to the
 * clickable. No-op when motion is off; subtler on light.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.98f,
): Modifier {
    val level = LocalMotionLevel.current
    val pressed by interactionSource.collectIsPressedAsState()
    val effectiveScale = if (level == "light") maxOf(pressedScale, 0.99f) else pressedScale
    val target = if (enabled && pressed && level != "off") effectiveScale else 1f
    val scaleState = animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh,
        ),
        label = "pressScale",
    )
    return this.graphicsLayer {
        val scale = scaleState.value
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Staggered fade + rise on first composition only. [index] offsets the
 * start (capped, so long lists do not crawl). Waits until the page is
 * visible; instant when motion is off. Keep-alive pages keep their
 * composition, so tab revisits do not replay this.
 */
@Composable
fun Modifier.entrance(index: Int = 0, enabled: Boolean = true): Modifier {
    val level = LocalMotionLevel.current
    val visible = LocalPageVisible.current
    if (!enabled || level == "off") return this
    // v0.10.1 zero-latency: no stagger delay, content is mostly
    // visible (and clickable) from the first frame.
    val progress = remember { Animatable(0.55f) }
    LaunchedEffect(visible, level) {
        if (visible && progress.value < 1f) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (level == "light") 100 else 150,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }
    val risePx = with(LocalDensity.current) {
        (if (level == "light") 4.dp else 7.dp).toPx()
    }
    return this.graphicsLayer {
        val value = progress.value
        alpha = value
        translationY = (1f - value) * risePx
    }
}

/** Animated 0..1 progress value honoring the motion level. */
@Composable
fun rememberAnimatedProgress(target: Float, durationMillis: Int = 600): Float {
    val level = LocalMotionLevel.current
    val animated by animateFloatAsState(
        targetValue = target.coerceIn(0f, 1f),
        animationSpec = tween(motionMillisFor(level, durationMillis, 300)),
        label = "animatedProgress",
    )
    return animated
}

/** XP / level progress bar that sweeps to its value instead of jumping. */
@Composable
fun AnimatedXpProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val animated = rememberAnimatedProgress(progress)
    PProgressBar(
        progress = animated,
        modifier = modifier.fillMaxWidth(),
        height = height,
        color = color,
        trackColor = trackColor,
    )
}

/**
 * Loading placeholder with a moving highlight. The infinite shimmer
 * only runs while the page is visible and motion is not off; light
 * shimmers more slowly, off / hidden renders a static block.
 */
@Composable
fun ShimmerSkeleton(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val level = LocalMotionLevel.current
    val visible = LocalPageVisible.current
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    if (level == "off" || !visible) {
        Box(modifier = modifier.clip(shape).background(base))
        return
    }
    val highlight = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progressState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (level == "light") 1700 else 1150,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerProgress",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(base)
                val centerX = (progressState.value * 2f - 0.5f) * size.width
                val band = size.width * 0.45f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, highlight, Color.Transparent),
                        start = Offset(centerX - band, 0f),
                        end = Offset(centerX + band, size.height),
                    ),
                )
            },
    )
}

/** Alias for [ShimmerSkeleton]. */
@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    ShimmerSkeleton(modifier = modifier, shape = shape)
}

/** Soft diagonal tonal gradient for hero / header areas (no blur). */
@Composable
fun rememberHeroBrush(): Brush {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    return remember(scheme, dark) {
        // v0.10.2: a real focal gradient — saturated accent deepened
        // toward ink, flowing into the tertiary hue. White text sits
        // on this in both themes.
        Brush.linearGradient(
            listOf(
                blendColor(scheme.primary, Color(0xFF0A1220), if (dark) 0.34f else 0.22f),
                blendColor(scheme.primary.shiftHue(-24f), Color(0xFF0A1220), if (dark) 0.42f else 0.30f),
                blendColor(scheme.tertiary, Color(0xFF0A1220), if (dark) 0.46f else 0.34f),
            ),
        )
    }
}

/** Accent gradient (primary -> secondary) for chips, badges, strips. */
@Composable
fun rememberAccentBrush(): Brush {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        Brush.linearGradient(listOf(scheme.primary, scheme.secondary))
    }
}

/**
 * Rounded gradient hero container with a hairline accent border.
 * Content is padded; pass [contentPadding] 0.dp to manage it yourself.
 */
@Composable
fun GradientHero(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    contentPadding: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(rememberHeroBrush())
            .padding(contentPadding),
    ) {
        content()
    }
}

private data class ConfettiParticle(
    val xFraction: Float,
    val delayFraction: Float,
    val sizePx: Float,
    val colorIndex: Int,
    val rotation: Float,
    val rotationSpeed: Float,
    val swayPhase: Float,
    val round: Boolean,
)

private val ConfettiColors = listOf(
    Color(0xFF5EA8FF), Color(0xFFF5B84C), Color(0xFF2FA37C),
    Color(0xFFD94F70), Color(0xFF7C6BD9), Color(0xFFE07B39),
)

/**
 * Celebration overlay: falling Canvas confetti (standard level only;
 * light / off show just the card) over a dismissible scrim, with a
 * centered card. Auto-dismisses after a few seconds; tapping anywhere
 * or the button dismisses sooner. Rendered in a Dialog so callers can
 * place it inside scrollable content.
 */
@Composable
fun ConfettiOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "新徽章解锁",
    message: String? = null,
) {
    if (!visible) return
    val level = LocalMotionLevel.current
    LaunchedEffect(visible) {
        delay(3600)
        onDismiss()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            if (level == "standard") {
                ConfettiCanvas(modifier = Modifier.fillMaxSize())
            }
            Card(
                modifier = Modifier
                    .padding(horizontal = 40.dp)
                    .widthIn(max = 340.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    if (!message.isNullOrBlank()) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        Text("太好了")
                    }
                }
            }
        }
    }
}

/** Alias for [ConfettiOverlay]. */
@Composable
fun ConfettiLiteOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "新徽章解锁",
    message: String? = null,
) {
    ConfettiOverlay(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        title = title,
        message = message,
    )
}

@Composable
private fun ConfettiCanvas(modifier: Modifier = Modifier) {
    val particles = remember {
        val random = Random(20261218)
        List(90) {
            ConfettiParticle(
                xFraction = random.nextFloat(),
                delayFraction = random.nextFloat(),
                sizePx = 7f + random.nextFloat() * 9f,
                colorIndex = random.nextInt(ConfettiColors.size),
                rotation = random.nextFloat() * 360f,
                rotationSpeed = 180f + random.nextFloat() * 360f,
                swayPhase = random.nextFloat() * 6.28f,
                round = random.nextBoolean(),
            )
        }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 2400, easing = LinearEasing))
    }
    Canvas(modifier = modifier) {
        val overall = progress.value
        particles.forEach { particle ->
            val t = ((overall - particle.delayFraction * 0.3f) / 0.7f).coerceIn(0f, 1f)
            if (t <= 0f || t >= 1f) return@forEach
            val sway = sin(particle.swayPhase + t * 9f) * 18f
            val x = particle.xFraction * size.width + sway
            val fall = t * 0.7f + t * t * 0.3f
            val y = -24f + fall * (size.height + 48f)
            val alpha = (1f - t * t).coerceIn(0f, 1f)
            val color = ConfettiColors[particle.colorIndex].copy(alpha = alpha)
            if (particle.round) {
                drawCircle(
                    color = color,
                    radius = particle.sizePx * 0.42f,
                    center = Offset(x, y),
                )
            } else {
                rotate(
                    degrees = particle.rotation + t * particle.rotationSpeed,
                    pivot = Offset(x, y),
                ) {
                    drawRect(
                        color = color,
                        topLeft = Offset(x - particle.sizePx / 2f, y - particle.sizePx / 4f),
                        size = Size(particle.sizePx, particle.sizePx / 2f),
                    )
                }
            }
        }
    }
}
