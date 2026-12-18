package com.plenara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import android.net.Uri
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R
import com.plenara.app.agent.Growth
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, val iconRes: Int) {
    HOME("今日", R.drawable.ic_home),
    SESSION("学习", R.drawable.ic_session),
    REVIEW("复习", R.drawable.ic_review),
    SETTINGS("我的", R.drawable.ic_person),
}

/** Sources sits after the last tab for slide-direction purposes. */
private const val SOURCES_INDEX = 4

/**
 * One external entry into the app (share sheet, process-text toolbar,
 * home-screen widget, reminder notification), parsed by MainActivity.
 * [id] is unique per intent so identical payloads still re-trigger.
 */
data class PlenaraLaunchRequest(
    val id: Long,
    val initialSharedText: String? = null,
    val initialSharedImageUri: String? = null,
    val quickAsk: Boolean = false,
    val openTab: String? = null,
)

@Composable
fun PlenaraApp(
    viewModel: PlenaraViewModel = viewModel(),
    launchRequest: PlenaraLaunchRequest? = null,
    onLaunchRequestConsumed: () -> Unit = {},
) {
    ProvideAdaptive {
        PlenaraAppContent(viewModel, launchRequest, onLaunchRequestConsumed)
    }
}

@Composable
private fun PlenaraAppContent(
    viewModel: PlenaraViewModel,
    launchRequest: PlenaraLaunchRequest?,
    onLaunchRequestConsumed: () -> Unit,
) {
    val adaptive = LocalAdaptive.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    val notice by viewModel.notice.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    // Due-review badge on the 复习 tab (flashcards + concepts due now).
    val nowMs = System.currentTimeMillis()
    val dueReviewCount = flashcards.count { it.nextReviewAt <= nowMs } +
        concepts.count { it.nextReviewAt in 1..nowMs }
    val floatingBar = adaptive.widthClass == WindowWidthClass.Compact &&
        prefs.floatingBottomBar
    // Screens pad their scrollable content / chat input by this much so
    // nothing hides behind the floating pill bar.
    val bottomBarInset = if (floatingBar) 96.dp else 0.dp

    // Keep-alive navigation: a tab (or sources) mounts on first visit
    // and then stays composed, preserving scroll / input state. Only
    // visited pages ever mount.
    var visitedTabs by remember { mutableStateOf(setOf(Tab.HOME)) }
    var sourcesVisited by remember { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab !in visitedTabs) visitedTabs = visitedTabs + tab
    }
    LaunchedEffect(showSources) {
        if (showSources) sourcesVisited = true
    }
    // v0.10.1: idle-prewarm the settings page (heaviest first
    // composition) so the first tap on 我的 never waits for it.
    LaunchedEffect(Unit) {
        delay(1500)
        if (Tab.SETTINGS !in visitedTabs) {
            visitedTabs = visitedTabs + Tab.SETTINGS
        }
    }
    val mountedTabs = visitedTabs + tab
    val mountedSources = sourcesVisited || showSources
    // Slide direction of the latest navigation (+1 = new page from the
    // right) and whether any navigation has happened yet (the very
    // first page appears without an enter animation).
    var slideDirection by remember { mutableIntStateOf(1) }
    var hasNavigated by remember { mutableStateOf(false) }

    // prefs 初始值 onboardingDone=false，稍等 DataStore 首帧加载，避免老用户闪现引导。
    var onboardingReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        onboardingReady = true
    }

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.dismissNotice()
    }

    fun goTo(entry: Tab) {
        if (entry != tab) {
            slideDirection = if (entry.ordinal > tab.ordinal) 1 else -1
            hasNavigated = true
            // A hidden page must not keep focus / the keyboard.
            focusManager.clearFocus()
        } else if (showSources) {
            slideDirection = -1
            hasNavigated = true
            focusManager.clearFocus()
        }
        tab = entry
        showSources = false
    }

    fun openSources() {
        if (!showSources) {
            slideDirection = 1
            hasNavigated = true
            focusManager.clearFocus()
        }
        showSources = true
    }

    fun closeSources() {
        if (showSources) {
            slideDirection = -1
            hasNavigated = true
            focusManager.clearFocus()
        }
        showSources = false
    }

    // Tab-bar taps additionally tick haptically (when enabled).
    fun selectFromBar(entry: Tab) {
        if (prefs.hapticsEnabled && (entry != tab || showSources)) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        goTo(entry)
    }

    // External entries (v0.10.0): share sheet / process-text / widget /
    // notification. SessionScreen owns its input as local state with no
    // prefill channel, so shared content starts a fresh session and is
    // sent directly; a shared image is copied into filesDir/images
    // (the same place the in-app picker puts images) and attached via
    // the existing send(text, imagePath) path. Consumed exactly once:
    // MainActivity clears the request so rotation cannot replay it.
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(launchRequest?.id) {
        val request = launchRequest ?: return@LaunchedEffect
        val sharedText = request.initialSharedText
        val sharedImageUri = request.initialSharedImageUri
        try {
            when {
                sharedImageUri != null -> {
                    goTo(Tab.SESSION)
                    val imagePath = withContext(Dispatchers.IO) {
                        copySharedImage(appContext, sharedImageUri)
                    }
                    viewModel.enqueueShared(
                        text = sharedText
                            ?: if (imagePath != null) {
                                "请帮我讲解这张图片里的内容。"
                            } else {
                                "我分享了一张图片，但读取失败了。请告诉我可以怎样把图片发给你。"
                            },
                        imagePath = imagePath,
                    )
                }
                sharedText != null -> {
                    goTo(Tab.SESSION)
                    viewModel.enqueueShared(sharedText)
                }
                request.quickAsk -> {
                    viewModel.newSession()
                    goTo(Tab.SESSION)
                }
                request.openTab == "review" -> goTo(Tab.REVIEW)
                request.openTab == "session" -> goTo(Tab.SESSION)
                request.openTab == "settings" -> goTo(Tab.SETTINGS)
                request.openTab == "home" -> goTo(Tab.HOME)
            }
        } finally {
            onLaunchRequestConsumed()
        }
    }

    CompositionLocalProvider(LocalMotionLevel provides prefs.motionLevel) {
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        snackbarHost = {
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.padding(bottom = bottomBarInset),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        // With the floating bar, content extends under it (screens add
        // LocalBottomBarInset padding); only the status bar is reserved.
        contentWindowInsets = if (floatingBar) {
            WindowInsets.statusBars
        } else {
            ScaffoldDefaults.contentWindowInsets
        },
        bottomBar = {
            // Compact classic style: Telegram-style flat bottom bar.
            // (Floating pill style renders as an overlay below instead.)
            if (adaptive.widthClass == WindowWidthClass.Compact && !floatingBar) {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    HorizontalDivider(
                        thickness = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        Tab.entries.forEach { entry ->
                            val selected = tab == entry && !showSources
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectFromBar(entry) },
                                icon = {
                                    TabIcon(
                                        entry = entry,
                                        selected = selected,
                                        badgeCount = if (entry == Tab.REVIEW) {
                                            dueReviewCount
                                        } else {
                                            0
                                        },
                                    )
                                },
                                label = { Text(entry.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary
                                        .copy(alpha = 0.12f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (adaptive.widthClass) {
                WindowWidthClass.Medium -> {
                    // Foldable / small tablet / landscape phone: icon rail.
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight(),
                        header = {
                            ChatAvatar(
                                name = "PLENARA",
                                size = 40.dp,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        },
                    ) {
                        Tab.entries.forEach { entry ->
                            val selected = tab == entry && !showSources
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectFromBar(entry) },
                                icon = {
                                    TabIcon(
                                        entry = entry,
                                        selected = selected,
                                        badgeCount = if (entry == Tab.REVIEW) {
                                            dueReviewCount
                                        } else {
                                            0
                                        },
                                    )
                                },
                                label = { Text(entry.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary
                                        .copy(alpha = 0.12f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                    VerticalHairline()
                }
                WindowWidthClass.Expanded -> {
                    // Tablet / desktop width: permanent side panel.
                    SidePanel(
                        viewModel = viewModel,
                        tab = tab,
                        showSources = showSources,
                        onSelect = { selectFromBar(it) },
                        onOpenSources = { openSources() },
                    )
                    VerticalHairline()
                }
                WindowWidthClass.Compact -> Unit
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
              CompositionLocalProvider(
                LocalBottomBarInset provides bottomBarInset,
              ) {
                val currentIndex = if (showSources) SOURCES_INDEX else tab.ordinal
                Tab.entries.forEach { entry ->
                    if (entry in mountedTabs) {
                        key(entry) {
                            KeepAlivePage(
                                selected = !showSources && tab == entry,
                                pageIndex = entry.ordinal,
                                currentIndex = currentIndex,
                                enterDirection = slideDirection,
                                animateEnter = hasNavigated,
                            ) {
                                when (entry) {
                                    Tab.HOME -> HomeScreen(
                                        viewModel = viewModel,
                                        onOpenSession = { sessionId ->
                                            if (sessionId != null) {
                                                viewModel.openSession(sessionId)
                                            } else {
                                                viewModel.newSession()
                                            }
                                            goTo(Tab.SESSION)
                                        },
                                        onStartReview = { goTo(Tab.REVIEW) },
                                        onOpenSettings = { goTo(Tab.SETTINGS) },
                                        onOpenSources = { openSources() },
                                        onOpenSessionTab = { goTo(Tab.SESSION) },
                                    )
                                    Tab.SESSION -> SessionScreen(
                                        viewModel = viewModel,
                                        onOpenSettings = { goTo(Tab.SETTINGS) },
                                    )
                                    Tab.REVIEW -> ReviewScreen(
                                        viewModel = viewModel,
                                        onOpenSession = { goTo(Tab.SESSION) },
                                    )
                                    Tab.SETTINGS -> SettingsScreen(
                                        viewModel = viewModel,
                                        onOpenSources = { openSources() },
                                        onDailyReminderChanged = { enabled, hour, minute ->
                                            viewModel.onDailyReminderChanged(
                                                enabled, hour, minute,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (mountedSources) {
                    key("sources") {
                        KeepAlivePage(
                            selected = showSources,
                            pageIndex = SOURCES_INDEX,
                            currentIndex = currentIndex,
                            enterDirection = slideDirection,
                            animateEnter = hasNavigated,
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                PTopBar(
                                    title = "资料库",
                                    subtitle = "导入的资料，学习时可引用原文",
                                    onBack = { closeSources() },
                                )
                                SourcesScreen(
                                    viewModel = viewModel,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    onImportPdf = { viewModel.importPdfSource(it) },
                                    onImportImage = { viewModel.importImageSource(it) },
                                )
                            }
                        }
                    }
                }
              }
            }
        }
    }

    // Floating pill bottom bar (Compact), hovering above the bottom
    // edge like Telegram's newer bar; content scrolls underneath.
    if (floatingBar) {
        FloatingBottomBar(
            tab = tab,
            showSources = showSources,
            dueReviewCount = dueReviewCount,
            onSelect = { selectFromBar(it) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Onboarding as an in-window overlay (not a Dialog) so its buttons
    // can never clip behind the gesture bar.
    if (onboardingReady && !prefs.onboardingDone) {
        OnboardingOverlay(onFinish = { viewModel.completeOnboarding() })
    }
    }
    }
}

/**
 * One keep-alive page. The selected page sits on top (zIndex) with an
 * opaque background and slides/fades in from the navigation direction
 * (graphicsLayer only, ~200ms); the outgoing page fades fast beneath
 * it so two pages are never readable at once. A settled hidden page
 * is fully transparent, scaled to zero in its layer (no hit testing),
 * cleared from semantics, and told via [LocalPageVisible] so infinite
 * animations inside can stop. Composition (scroll, input, dialogs'
 * state) is retained while hidden.
 */
@Composable
private fun KeepAlivePage(
    selected: Boolean,
    pageIndex: Int,
    currentIndex: Int,
    enterDirection: Int,
    animateEnter: Boolean,
    content: @Composable () -> Unit,
) {
    val level = LocalMotionLevel.current
    val density = LocalDensity.current
    val slidePx = with(density) {
        (if (level == "light") 18.dp else 30.dp).toPx()
    }
    val targetAlpha = if (selected) 1f else 0f
    val hiddenSign = when {
        pageIndex > currentIndex -> 1f
        pageIndex < currentIndex -> -1f
        else -> enterDirection.toFloat()
    }
    val targetTranslationX = if (selected) 0f else hiddenSign * slidePx
    // Pages only mount when first selected; animateEnter is false for
    // the very first page so cold start does not slide.
    val alpha = remember {
        Animatable(if (animateEnter && selected) 0f else targetAlpha)
    }
    val translationX = remember {
        Animatable(
            if (animateEnter && selected) enterDirection * slidePx else targetTranslationX,
        )
    }
    LaunchedEffect(selected, targetTranslationX, level) {
        if (level == "off") {
            alpha.snapTo(targetAlpha)
            translationX.snapTo(targetTranslationX)
        } else {
            val light = level == "light"
            launch {
                alpha.animateTo(
                    targetValue = targetAlpha,
                    animationSpec = tween(
                        durationMillis = when {
                            selected && light -> 90
                            selected -> 120
                            light -> 50
                            else -> 70
                        },
                    ),
                )
            }
            launch {
                translationX.animateTo(
                    targetValue = targetTranslationX,
                    animationSpec = tween(
                        durationMillis = when {
                            selected && light -> 110
                            selected -> 160
                            light -> 90
                            else -> 130
                        },
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (selected) 1f else 0f)
            .graphicsLayer {
                val a = alpha.value
                this.alpha = a
                this.translationX = translationX.value
                // Settled hidden pages must not intercept touches:
                // a zero-scale layer has no hit area. The scale is
                // restored while alpha is still ~0 on the way back in.
                if (!selected && a == 0f) {
                    scaleX = 0f
                    scaleY = 0f
                }
            }
            .then(
                if (selected) Modifier else Modifier.clearAndSetSemantics { },
            )
            .background(MaterialTheme.colorScheme.background),
    ) {
        CompositionLocalProvider(LocalPageVisible provides selected) {
            content()
        }
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(0.7.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    )
}

/** Tab icon with a spring scale pop when selected, plus due badge. */
@Composable
private fun TabIcon(entry: Tab, selected: Boolean, badgeCount: Int) {
    val level = LocalMotionLevel.current
    val scaleState = animateFloatAsState(
        targetValue = if (selected && level != "off") 1.14f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "tabIconPop",
    )
    Box(
        modifier = Modifier.graphicsLayer {
            val scale = scaleState.value
            scaleX = scale
            scaleY = scale
        },
    ) {
        Icon(
            painterResource(entry.iconRes),
            contentDescription = entry.label,
        )
        if (badgeCount > 0) {
            TabBadge(badgeCount, Modifier.align(Alignment.TopEnd))
        }
    }
}

/** Expanded-width permanent navigation panel with a growth summary header. */
@Composable
private fun SidePanel(
    viewModel: PlenaraViewModel,
    tab: Tab,
    showSources: Boolean,
    onSelect: (Tab) -> Unit,
    onOpenSources: () -> Unit,
) {
    val growth by viewModel.growth.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val level = Growth.levelForXp(growth.xp)
    val levelStartXp = Growth.xpForLevel(level)
    val levelSpan = (Growth.xpForLevel(level + 1) - levelStartXp).coerceAtLeast(1)
    val progress = ((growth.xp - levelStartXp).toFloat() / levelSpan).coerceIn(0f, 1f)
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .width(272.dp)
            .fillMaxHeight()
            .background(scheme.surfaceContainerLow)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        // Gradient hero header: tonal depth without blur.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            scheme.primaryContainer.copy(alpha = 0.85f),
                            scheme.secondaryContainer.copy(alpha = 0.55f),
                            scheme.surfaceVariant.copy(alpha = 0.65f),
                        ),
                    ),
                )
                .border(
                    width = 0.6.dp,
                    color = scheme.primary.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChatAvatar(name = "PLENARA", size = 52.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "PLENARA",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Lv.$level ${Growth.levelTitle(level)} · ${growth.xp} XP",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AnimatedXpProgress(progress = progress, height = 5.dp)
            Text(
                "连续学习 ${growth.streakDays} 天 · 共 ${sessions.size} 个会话",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(18.dp))
        Tab.entries.forEach { entry ->
            SidePanelItem(
                label = entry.label,
                iconRes = entry.iconRes,
                selected = tab == entry && !showSources,
                onClick = { onSelect(entry) },
            )
        }
        SidePanelItem(
            label = "资料库",
            iconRes = R.drawable.ic_session,
            selected = showSources,
            onClick = onOpenSources,
        )

        Spacer(Modifier.weight(1f))
        Text(
            "一个人学，模型满血，学到真会。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SidePanelItem(
    label: String,
    iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val level = LocalMotionLevel.current
    val tint = rememberAnimatedColor(
        if (selected) scheme.primary else scheme.onSurfaceVariant,
        durationMillis = 180,
    )
    val textColor = rememberAnimatedColor(
        if (selected) scheme.onSurface else scheme.onSurfaceVariant,
        durationMillis = 180,
    )
    val highlightState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(motionMillisFor(level, 160, 110)),
        label = "sidePanelHighlight",
    )
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        scheme.primary.copy(alpha = 0.18f * highlightState.value),
                        scheme.primary.copy(alpha = 0.05f * highlightState.value),
                    ),
                ),
            )
            .pressScale(interactionSource, pressedScale = 0.985f)
            .clickable(interactionSource = interactionSource, indication = null) {
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Accent bar that grows with the selection highlight.
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .graphicsLayer { scaleY = highlightState.value }
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.primary),
        )
        Spacer(Modifier.width(11.dp))
        Icon(
            painterResource(iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
        )
    }
}

/** Small count badge pinned to a tab icon's top-end corner; pops in. */
@Composable
private fun TabBadge(count: Int, modifier: Modifier = Modifier) {
    val level = LocalMotionLevel.current
    val scale = remember { Animatable(if (level == "off") 1f else 0.4f) }
    LaunchedEffect(count, level) {
        if (level == "off") {
            scale.snapTo(1f)
        } else {
            if (scale.value >= 1f) scale.snapTo(0.7f)
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
    }
    Box(
        modifier = modifier
            .offset(x = 10.dp, y = (-7).dp)
            .graphicsLayer {
                val value = scale.value
                scaleX = value
                scaleY = value
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.secondary,
                    ),
                ),
            )
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
        )
    }
}

/**
 * Telegram-style floating pill bottom bar: a rounded-full translucent
 * bar hovering above the bottom edge with side margins. A shared
 * gradient indicator pill springs between tabs; the selected icon
 * pops, 复习 carries a due-count badge, 我的 shows a round avatar.
 * Hidden while the keyboard is up so it never covers the IME.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FloatingBottomBar(
    tab: Tab,
    showSources: Boolean,
    dueReviewCount: Int,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (WindowInsets.isImeVisible) return
    val scheme = MaterialTheme.colorScheme
    val level = LocalMotionLevel.current
    val shape = RoundedCornerShape(50)
    var barWidthPx by remember { mutableIntStateOf(0) }
    val itemWidthPx = if (barWidthPx > 0) barWidthPx / Tab.entries.size.toFloat() else 0f
    val indicatorOffsetState = animateFloatAsState(
        targetValue = tab.ordinal * itemWidthPx,
        animationSpec = if (level == "off") {
            tween(0)
        } else {
            spring(
                dampingRatio = 0.82f,
                stiffness = if (level == "light") 520f else 380f,
            )
        },
        label = "floatingIndicator",
    )
    val indicatorAlphaState = animateFloatAsState(
        targetValue = if (showSources) 0f else 1f,
        animationSpec = tween(motionMillisFor(level, 160, 110)),
        label = "floatingIndicatorAlpha",
    )
    val density = LocalDensity.current
    val itemWidth = with(density) { itemWidthPx.toDp() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp)
            .shadow(elevation = 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        scheme.surfaceContainer.copy(alpha = 0.84f),
                    ),
                ),
            )
            .border(
                width = 0.7.dp,
                color = scheme.outlineVariant.copy(alpha = 0.85f),
                shape = shape,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        // Shared selected indicator sliding under the items.
        if (barWidthPx > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset {
                        IntOffset(indicatorOffsetState.value.roundToInt(), 0)
                    }
                    .width(itemWidth)
                    .height(56.dp)
                    .graphicsLayer { alpha = indicatorAlphaState.value }
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                scheme.primary.copy(alpha = 0.20f),
                                scheme.secondary.copy(alpha = 0.13f),
                            ),
                        ),
                    )
                    .border(
                        width = 0.6.dp,
                        color = scheme.primary.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(50),
                    ),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { barWidthPx = it.width },
            // No spacing: equal weights keep the sliding indicator
            // exactly aligned with each item.
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { entry ->
                val selected = tab == entry && !showSources
                val tint = rememberAnimatedColor(
                    if (selected) scheme.primary else scheme.onSurfaceVariant,
                    durationMillis = 180,
                )
                val interactionSource = remember(entry) { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(50))
                        .pressScale(interactionSource, pressedScale = 0.94f)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) { onSelect(entry) }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val iconScaleState = animateFloatAsState(
                            targetValue = if (selected && level != "off") 1.14f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "floatingIconPop",
                        )
                        Box(
                            modifier = Modifier.graphicsLayer {
                                val scale = iconScaleState.value
                                scaleX = scale
                                scaleY = scale
                            },
                        ) {
                            if (entry == Tab.SETTINGS) {
                                ChatAvatar(name = "PLENARA", size = 26.dp)
                            } else {
                                Icon(
                                    painterResource(entry.iconRes),
                                    contentDescription = entry.label,
                                    tint = tint,
                                    modifier = Modifier.size(25.dp),
                                )
                            }
                        }
                        if (entry == Tab.REVIEW && dueReviewCount > 0) {
                            TabBadge(
                                dueReviewCount,
                                Modifier.align(Alignment.TopEnd),
                            )
                        }
                    }
                    Text(
                        text = entry.label,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (selected) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Copies a shared image [uriString] into filesDir/images (same home
 * as SessionScreen's picker copies) and returns its absolute path for
 * viewModel.send(imagePath = ...), or null if it cannot be read. The
 * grant behind a share intent is temporary, so the copy must happen
 * promptly; call from an IO dispatcher.
 */
private fun copySharedImage(context: android.content.Context, uriString: String): String? {
    return try {
        val uri = Uri.parse(uriString)
        val mime = context.contentResolver.getType(uri).orEmpty()
        val extension = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            else -> "jpg"
        }
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}_shared.$extension")
        val copied = context.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
            true
        } ?: false
        if (copied && file.length() > 0) file.absolutePath else null
    } catch (e: Exception) {
        null
    }
}
