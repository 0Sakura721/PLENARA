package com.plenara.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R
import com.plenara.app.agent.CustomTools
import com.plenara.app.agent.Growth
import com.plenara.app.data.AppLockGate
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// v0.14 学习舱优先（用户 2026-12-20 选定 v1）：冷启动落学习舱，
// 底栏为学习舱 / 课程 / 问老师 / 复习 / 我的（用户 2026-12-20
// 要求问老师回到底栏中间）；冷启动仍落学习舱。
private enum class Tab(
    val label: String,
    val iconRes: Int,
    val inBar: Boolean = true,
) {
    HOME("学习舱", R.drawable.ic_home),
    COURSES("课程", R.drawable.ic_session),
    SESSION("问老师", R.drawable.ic_teacher),
    REVIEW("复习", R.drawable.ic_review),
    SETTINGS("我的", R.drawable.ic_person),
}

private val visibleTabs: List<Tab> = Tab.entries.filter { it.inBar }

/** Bottom-bar / rail / side-panel label in the selected UI language. */
private fun Tab.localizedLabel(strings: AppStrings): String = when (this) {
    Tab.HOME -> strings.tabCabin
    Tab.COURSES -> strings.tabCourses
    Tab.SESSION -> strings.tabAsk
    Tab.REVIEW -> strings.tabReview
    Tab.SETTINGS -> strings.tabMine
}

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
    // MCP OAuth browser callback (plenara://mcp-oauth): exactly one of
    // code/error is normally present; error may be "" for a bare
    // callback with no params, which the ViewModel prompts about.
    val mcpOAuthCode: String? = null,
    val mcpOAuthState: String? = null,
    val mcpOAuthError: String? = null,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlenaraAppContent(
    viewModel: PlenaraViewModel,
    launchRequest: PlenaraLaunchRequest?,
    onLaunchRequestConsumed: () -> Unit,
) {
    val adaptive = LocalAdaptive.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    // v0.12: deck library / PBL full-screen layers.
    var showDeckLibrary by rememberSaveable { mutableStateOf(false) }
    var showPbl by rememberSaveable { mutableStateOf(false) }
    // v0.18 GOALS: full-screen goals layer from the 学习舱 entry card.
    var showGoals by rememberSaveable { mutableStateOf(false) }
    // v0.18 FEED: full-screen 动态 layer from the 学习舱 top entry card.
    var showFeed by rememberSaveable { mutableStateOf(false) }
    var pblOpenId by rememberSaveable { mutableStateOf<String?>(null) }
    var deckOpenId by rememberSaveable { mutableStateOf<Long?>(null) }
    val notice by viewModel.notice.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val strings = Strings.of(prefs.language)
    val ttsModelConfig by viewModel.ttsModelConfig.collectAsState()
    val flashcards by viewModel.flashcards.collectAsState()
    val concepts by viewModel.concepts.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val diagnosisPlan by viewModel.diagnosisPlan.collectAsState()
    val diagnosisAnswers by viewModel.diagnosisAnswers.collectAsState()
    val diagnosisResult by viewModel.diagnosisResult.collectAsState()
    val diagnosisLoadingTopic by viewModel.diagnosisLoadingTopic.collectAsState()
    val diagnosisRecords by viewModel.diagnosisRecords.collectAsState()
    val weeklyReport by viewModel.weeklyReport.collectAsState()
    val weeklyMondayHint by viewModel.weeklyMondayHint.collectAsState()
    val weeklyGenerating by viewModel.weeklyGenerating.collectAsState()
    val evidenceCounts by viewModel.evidenceCounts.collectAsState()
    val decks by viewModel.decks.collectAsState()
    val deckUndoStates by viewModel.deckUndoStates.collectAsState()
    val deckBusyPage by viewModel.deckBusyPage.collectAsState()
    val pblProjects by viewModel.pblProjects.collectAsState()
    val pblRunningMilestoneId by viewModel.pblRunningMilestoneId
        .collectAsState()
    val variantQuizFor by viewModel.variantQuizFor.collectAsState()
    val variantGeneratingId by viewModel.variantGeneratingId.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    var showWeeklyDetail by rememberSaveable { mutableStateOf(false) }
    var updateDialogDismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        viewModel.loadCachedWeeklyReport()
        viewModel.prewarmMcp()
        viewModel.maybeAutoCheckUpdate()
    }
    val focusManager = LocalFocusManager.current
    // prefs 初始值 onboardingDone=false，稍等 DataStore 首帧加载，避免老用户闪现引导。
    // Onboarding waits for the real prefs first frame (appLockReady),
    // not a fixed delay guess that flashes on slow devices.
    var onboardingReady by remember { mutableStateOf(false) }

    // v0.11.1 应用锁外壳：prefs 首帧是默认值，锁是否启用要等
    // DataStore 加载。ViewModel 用 appLockReady 标记首帧判定完成，
    // 完成前只显示启动占位，绝不闪现内容；冷启动已启用锁时即使
    // appLocked 还没翻转，也先盖锁屏，PIN/系统凭据解锁成功或
    // appLocked 正常翻转后才放行。会话中新启用锁不会触发这道
    // 冷启动门（lockGatePending 届时已清）。
    // v0.19.0: computed before every overlay BackHandler so back can
    // never close a layer beneath the lock; pure rules in AppLockGate.
    val appLocked by viewModel.appLocked.collectAsState()
    val appLockReady by viewModel.appLockReady.collectAsState()
    var lockGatePending by remember { mutableStateOf(true) }
    LaunchedEffect(onboardingReady, prefs.appLockEnabled, appLocked) {
        if (appLocked) lockGatePending = false
        if (onboardingReady && !prefs.appLockEnabled) {
            lockGatePending = false
        }
    }
    val showAppLock = AppLockGate.showLock(
        appLocked = appLocked,
        coldStartGatePending = lockGatePending,
        lockEnabled = prefs.appLockEnabled,
    )
    val showLaunchSplash = AppLockGate.showSplash(showAppLock, appLockReady)
    LaunchedEffect(appLockReady) {
        if (appLockReady) onboardingReady = true
    }
    LaunchedEffect(showAppLock) {
        // 锁屏盖上时收掉内容区的焦点，键盘不留在锁屏后面。
        if (showAppLock) focusManager.clearFocus()
    }
    androidx.activity.compose.BackHandler(showAppLock) {
        // 锁屏时返回键不穿透到内容区，也不关掉锁下的任何一层。
    }

    androidx.activity.compose.BackHandler(showSources && !showAppLock) {
        focusManager.clearFocus()
        showSources = false
    }
    androidx.activity.compose.BackHandler(showDeckLibrary && !showAppLock) {
        focusManager.clearFocus()
        if (deckOpenId != null) deckOpenId = null else showDeckLibrary = false
    }
    androidx.activity.compose.BackHandler(showPbl && !showAppLock) {
        focusManager.clearFocus()
        if (pblOpenId != null) pblOpenId = null else showPbl = false
    }
    // v0.18 GOALS: detail/form back is handled inside GoalsScreen
    // first (its BackHandler only enables off-list), this closes it.
    androidx.activity.compose.BackHandler(showGoals && !showAppLock) {
        focusManager.clearFocus()
        showGoals = false
    }
    // v0.18 FEED: back returns to 学习舱 (the pager never moved).
    androidx.activity.compose.BackHandler(showFeed && !showAppLock) {
        focusManager.clearFocus()
        showFeed = false
    }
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
    // Classic-bar live scrubbing (v0.14.6): bar width for mapping
    // finger x to a tab while sliding across the classic bar.
    var classicBarWidthPx by remember { mutableIntStateOf(0) }
    val imeVisibleClassic = WindowInsets.isImeVisible

    // Interconnected pager navigation (v0.15.2, Telegram-style):
    // swiping the page content and scrubbing the bottom bar drive
    // the same HorizontalPager offset, so the adjacent page peeks
    // in under the finger and the bar indicator follows the page
    // continuously. `tab` remains the settled/programmatic target
    // for rail/sidebar/back logic; the pager is the visual truth.
    val pagerState = rememberPagerState(
        initialPage = visibleTabs.indexOf(tab).coerceAtLeast(0),
    ) { visibleTabs.size }
    val pagerScope = rememberCoroutineScope()
    var pagerWidthPx by remember { mutableIntStateOf(0) }
    // Start with one page beyond the viewport (adjacent page ready
    // to peek in), then widen idle-staggered after cold start until
    // all five pages stay composed (keep-alive scroll/input state,
    // like the old stack) without paying five first-mounts on the
    // first frame.
    var beyondViewportCount by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) {
        while (beyondViewportCount < visibleTabs.size - 1) {
            delay(450)
            beyondViewportCount++
        }
    }
    val pageFloat = pagerState.currentPage + pagerState.currentPageOffsetFraction
    val nearestTab = visibleTabs[pageFloatIndex(pageFloat, visibleTabs.size)]
    var sourcesVisited by remember { mutableStateOf(false) }
    LaunchedEffect(showSources) {
        if (showSources) sourcesVisited = true
    }
    // Page swipe settled on a new tab: sync state and drop focus /
    // keyboard from the page left behind (no flicker loop: the bar
    // hides via graphicsLayer only).
    LaunchedEffect(pagerState.settledPage) {
        val entry = visibleTabs[pagerState.settledPage]
        if (entry != tab) {
            tab = entry
            focusManager.clearFocus()
        }
    }
    val mountedSources = sourcesVisited || showSources


    // FLAG_SECURE 随设置动态开关（防截屏 / 最近任务预览）。
    val activity = LocalContext.current as? Activity
    SideEffect {
        val window = activity?.window
        if (window != null) {
            if (prefs.flagSecureEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    // 前后台切换通知 ViewModel（应用锁超时重锁判定在那边）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(notice, showAppLock) {
        // Notices wait behind the lock instead of queueing a snackbar
        // that would surface (or stall dismissal) while locked.
        if (showAppLock) return@LaunchedEffect
        val message = notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.dismissNotice()
    }

    /** Programmatic pager move: fast tween, instant when motion off. */
    fun scrollPagerTo(entry: Tab) {
        val index = visibleTabs.indexOf(entry)
        if (index < 0) return
        pagerScope.launch {
            val millis = motionMillisFor(prefs.motionLevel, 160, 120)
            if (millis <= 0) {
                pagerState.scrollToPage(index)
            } else {
                pagerState.animateScrollToPage(
                    index,
                    animationSpec = tween(millis),
                )
            }
        }
    }

    /**
     * Bottom-bar scrub drives the pager offset live (same offset the
     * page swipe moves): raw delta in page pixels, synchronous, so
     * the page tracks the bar finger with no coroutine queue lag.
     */
    fun scrubPagerTo(targetPageFloat: Float) {
        if (pagerWidthPx <= 0) return
        val current = pagerState.currentPage +
            pagerState.currentPageOffsetFraction
        val delta = (clampPageFloat(targetPageFloat, visibleTabs.size) -
            current) * pagerWidthPx
        if (delta != 0f) pagerState.dispatchRawDelta(delta)
    }

    /** Bar release: snap the pager to the nearest page. */
    fun settlePager() {
        val current = pagerState.currentPage +
            pagerState.currentPageOffsetFraction
        scrollPagerTo(visibleTabs[pageFloatIndex(current, visibleTabs.size)])
    }

    fun goTo(entry: Tab) {
        if (entry != tab) {
            // A hidden page must not keep focus / the keyboard.
            focusManager.clearFocus()
        } else if (showSources) {
            focusManager.clearFocus()
        }
        tab = entry
        showSources = false
        // FEED: any tab jump closes the 动态 overlay.
        showFeed = false
        scrollPagerTo(entry)
    }

    fun openSources() {
        if (!showSources) {
            focusManager.clearFocus()
        }
        showSources = true
    }

    fun closeSources() {
        if (showSources) {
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

    // External entries: share sheet / process-text / widget /
    // notification. v0.11.0 包二：分享文本默认只预填学习页输入框
    // （图片作附件），不自动发送，用户确认后点发送；设置里开启
    // prefs.shareAutoSend 后恢复旧行为（新会话直接发送，生成中排队）。
    // 小部件快捷提问打开学习页并聚焦输入框弹键盘。Consumed exactly
    // once: MainActivity clears the request so rotation cannot replay it.
    val appContext = LocalContext.current.applicationContext
    var sessionPrefill by remember { mutableStateOf<SessionPrefill?>(null) }
    var focusInputRequestId by remember { mutableLongStateOf(0L) }
    LaunchedEffect(launchRequest?.id, showAppLock) {
        // Locked: do not navigate/prefill/handle OAuth beneath the
        // lock; the request stays unconsumed and replays on unlock.
        if (showAppLock) return@LaunchedEffect
        val request = launchRequest ?: return@LaunchedEffect
        val sharedText = request.initialSharedText
        val sharedImageUri = request.initialSharedImageUri
        // External entry must land visibly: close covering layers.
        showDeckLibrary = false
        deckOpenId = null
        showPbl = false
        pblOpenId = null
        showGoals = false
        showFeed = false
        showWeeklyDetail = false
        try {
            when {
                request.mcpOAuthCode != null ||
                    request.mcpOAuthState != null ||
                    request.mcpOAuthError != null -> {
                    // Browser OAuth callback: land on 我的 (the MCP
                    // section state is keep-alive, so a hot start
                    // returns to the card the user left) and hand the
                    // params to the ViewModel exactly once — the
                    // finally below clears the request.
                    goTo(Tab.SETTINGS)
                    viewModel.handleMcpOAuthCallback(
                        code = request.mcpOAuthCode,
                        state = request.mcpOAuthState,
                        error = request.mcpOAuthError,
                    )
                }
                sharedImageUri != null -> {
                    goTo(Tab.SESSION)
                    val imagePath = withContext(Dispatchers.IO) {
                        copySharedImage(appContext, sharedImageUri)
                    }
                    if (prefs.shareAutoSend) {
                        viewModel.enqueueShared(
                            text = sharedText
                                ?: if (imagePath != null) {
                                    "请帮我讲解这张图片里的内容。"
                                } else {
                                    "我分享了一张图片，但读取失败了。请告诉我可以怎样把图片发给你。"
                                },
                            imagePath = imagePath,
                        )
                    } else {
                        sessionPrefill = SessionPrefill(
                            id = request.id,
                            text = sharedText ?: if (imagePath == null) {
                                "我分享了一张图片，但读取失败了。请告诉我可以怎样把图片发给你。"
                            } else {
                                null
                            },
                            imagePath = imagePath,
                        )
                    }
                }
                sharedText != null -> {
                    goTo(Tab.SESSION)
                    if (prefs.shareAutoSend) {
                        viewModel.enqueueShared(sharedText)
                    } else {
                        sessionPrefill = SessionPrefill(
                            id = request.id,
                            text = sharedText,
                        )
                    }
                }
                request.quickAsk -> {
                    viewModel.newSession()
                    goTo(Tab.SESSION)
                    focusInputRequestId = request.id
                }
                request.openTab == "review" -> goTo(Tab.REVIEW)
                request.openTab == "session" -> goTo(Tab.SESSION)
                request.openTab == "settings" -> goTo(Tab.SETTINGS)
                request.openTab == "home" -> goTo(Tab.HOME)
                request.openTab == "courses" -> goTo(Tab.COURSES)
            }
        } finally {
            onLaunchRequestConsumed()
        }
    }

    // v0.11.0 包二：自定义工具请求头旧明文自动迁移加密。stored 值
    // 变化时在 IO 线程检查一次；写回前比对当前值，并发编辑不被覆盖。
    // prefs 首帧可能是默认值，真实值到达后 stored 变化会再触发。
    var customToolsMigrationChecked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(prefs.customToolsJson) {
        val stored = prefs.customToolsJson
        if (stored == customToolsMigrationChecked) return@LaunchedEffect
        customToolsMigrationChecked = stored
        val migrated = CustomTools.migrateStoredJson(stored)
            ?: return@LaunchedEffect
        viewModel.updatePrefs { current ->
            if (current.customToolsJson == stored) {
                current.copy(customToolsJson = migrated)
            } else {
                current
            }
        }
    }

    CompositionLocalProvider(LocalMotionLevel provides prefs.motionLevel) {
    Box(modifier = Modifier.fillMaxSize()) {
    // v0.19.0 app-lock global gating: while locked (or on the launch
    // splash) the content subtree is NOT composed at all. Covering it
    // was not enough: dialogs / modal sheets / popups / the classroom
    // stage inside keep-alive pager pages, the sources page and the
    // deck/PBL/goals/feed layers live in separate windows and rendered
    // above the in-window lock overlay, visible and interactable, with
    // their semantics and BackHandlers still live. Not composing them
    // removes every such window; rememberSaveable state (tab, open
    // layer ids) restores on unlock, plain remember state (scroll,
    // an open dialog/sheet, classroom progress) does not.
    if (AppLockGate.contentVisible(showAppLock, showLaunchSplash)) {
    Scaffold(
        modifier = if (showAppLock || showLaunchSplash) {
            Modifier.clearAndSetSemantics { }
        } else {
            Modifier
        },
        snackbarHost = {
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.padding(bottom = bottomBarInset),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        // 键盘稳定性（v0.11.0）：Scaffold 只消费状态栏 inset。IME
        // inset 只在学习页输入区与设置详情容器各消费一处，避免
        // ScaffoldDefaults 的 ime/navigationBars 与 adjustResize
        // 双重计算导致内容高度反复变化、键盘弹收循环。底栏（悬浮/
        // 经典）各自处理导航栏 inset，内容经 LocalBottomBarInset
        // 避让悬浮栏。
        contentWindowInsets = WindowInsets.statusBars,
        bottomBar = {
            // Compact classic style: Telegram-style flat bottom bar.
            // (Floating pill style renders as an overlay below instead.)
            if (adaptive.widthClass == WindowWidthClass.Compact && !floatingBar) {
                Column(
                    modifier = Modifier.background(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    HorizontalDivider(
                        thickness = PDim.hairline,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    NavigationBar(
                        modifier = Modifier
                            .onSizeChanged { classicBarWidthPx = it.width }
                            .pointerInput(classicBarWidthPx, imeVisibleClassic) {
                                if (classicBarWidthPx <= 0 || imeVisibleClassic) {
                                    return@pointerInput
                                }
                                val itemWidthPx =
                                    classicBarWidthPx / visibleTabs.size.toFloat()
                                // Bar scrub drives the pager offset
                                // live (v0.15.2 interconnected):
                                // finger x maps to a continuous
                                // page position, release snaps.
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        if (showSources) showSources = false
                                    },
                                    onDragEnd = { settlePager() },
                                    onDragCancel = { settlePager() },
                                ) { change, _ ->
                                    change.consume()
                                    scrubPagerTo(
                                        change.position.x / itemWidthPx - 0.5f,
                                    )
                                }
                            },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                        // Freeze height across IME animation so the
                        // content viewport never oscillates (keyboard
                        // flicker root cause in classic-bar mode).
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        visibleTabs.forEach { entry ->
                            val selected = nearestTab == entry && !showSources
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectFromBar(entry) },
                                icon = {
                                    TabIcon(
                                        entry = entry,
                                        label = entry.localizedLabel(strings),
                                        selected = selected,
                                        badgeCount = if (entry == Tab.REVIEW) {
                                            dueReviewCount
                                        } else {
                                            0
                                        },
                                    )
                                },
                                label = {
                                    Text(entry.localizedLabel(strings))
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme
                                        .primaryContainer,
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
                            PAvatarRing(
                                active = true,
                                modifier = Modifier.padding(vertical = 10.dp),
                            ) {
                                ChatAvatar(name = "COGNARA", size = 38.dp)
                            }
                        },
                    ) {
                        visibleTabs.forEach { entry ->
                            val selected = nearestTab == entry && !showSources
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectFromBar(entry) },
                                icon = {
                                    TabIcon(
                                        entry = entry,
                                        label = entry.localizedLabel(strings),
                                        selected = selected,
                                        badgeCount = if (entry == Tab.REVIEW) {
                                            dueReviewCount
                                        } else {
                                            0
                                        },
                                    )
                                },
                                label = {
                                    Text(entry.localizedLabel(strings))
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme
                                        .primaryContainer,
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
                        strings = strings,
                        tab = nearestTab,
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
                // Page swipe (v0.15.2): HorizontalPager follows the
                // finger, adjacent page peeks in, release snaps /
                // flings to nearest. Nested scroll lets vertical
                // lists win vertical gestures and inner horizontal
                // scrollers (chips rows, code/table scroll, sliders)
                // consume their own horizontal drags first; the
                // pager takes the leftover. Overlays (sources /
                // deck library / PBL / lock) disable page swipe so
                // their own gestures (deck card swipe, seek slider,
                // classroom) are never pager-swiped.
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { pagerWidthPx = it.width },
                    beyondViewportPageCount = beyondViewportCount,
                    userScrollEnabled = !showSources && !showDeckLibrary &&
                        !showPbl && !showGoals && !showFeed && !showAppLock &&
                        !showLaunchSplash,
                    key = { page -> visibleTabs[page].name },
                ) { page ->
                    val entry = visibleTabs[page]
                    val settled = page == pagerState.settledPage && !showSources
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (settled) {
                                    Modifier
                                } else {
                                    Modifier.clearAndSetSemantics { }
                                },
                            )
                            .background(MaterialTheme.colorScheme.background)
                            .auroraBackdrop(),
                    ) {
                        CompositionLocalProvider(
                            LocalPageVisible provides settled,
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
                                        onStartDiagnosis = { topic ->
                                            viewModel.startDiagnosis(topic)
                                        },
                                        diagnosisLastSummary =
                                            diagnosisRecords.firstOrNull()?.summary,
                                        weeklyReport = weeklyReport,
                                        weeklyMondayHint = weeklyMondayHint,
                                        onOpenWeeklyReport = {
                                            if (weeklyReport == null) {
                                                viewModel.generateWeeklyReport(false)
                                            }
                                            showWeeklyDetail = true
                                        },
                                        onGenerateWeeklyReport = {
                                            viewModel.generateWeeklyReport(false)
                                            showWeeklyDetail = true
                                        },
                                        onStartVariantQueue = { items ->
                                            goTo(Tab.REVIEW)
                                            viewModel.startVariantQueue(items)
                                        },
                                        onOpenDeckLibrary = {
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onOpenPbl = { focusManager.clearFocus(); showPbl = true },
                                        onOpenCourses = { goTo(Tab.COURSES) },
                                        onOpenDeck = { deckId ->
                                            deckOpenId = deckId
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onCreateCourse = { topic ->
                                            viewModel.newSession()
                                            viewModel.requestLessonOutline(
                                                topic, 20, "系统学习",
                                            )
                                            goTo(Tab.SESSION)
                                        },
                                        // v0.18 GOALS entry.
                                        onOpenGoals = {
                                            focusManager.clearFocus()
                                            showGoals = true
                                        },
                                        // v0.18 FEED entry （学习舱顶部卡）.
                                        onOpenFeed = {
                                            focusManager.clearFocus()
                                            showFeed = true
                                        },
                                    )
                                    Tab.COURSES -> CoursesScreen(
                                        viewModel = viewModel,
                                        onOpenDeck = { deckId ->
                                            deckOpenId = deckId
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onAskTeacher = {
                                            viewModel.newSession()
                                            goTo(Tab.SESSION)
                                        },
                                        onOpenSession = { sessionId ->
                                            viewModel.openSession(sessionId)
                                            goTo(Tab.SESSION)
                                        },
                                        onCreateCourse = { topic ->
                                            viewModel.newSession()
                                            viewModel.requestLessonOutline(
                                                topic, 20, "系统学习",
                                            )
                                            goTo(Tab.SESSION)
                                        },
                                        onOpenSources = { openSources() },
                                        onOpenDeckLibrary = {
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onOpenPbl = { focusManager.clearFocus(); showPbl = true },
                                        onStartReview = { goTo(Tab.REVIEW) },
                                    )
                                    Tab.SESSION -> SessionScreen(
                                        viewModel = viewModel,
                                        onOpenSettings = { goTo(Tab.SETTINGS) },
                                        onOpenDeckLibrary = {
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onOpenPbl = { focusManager.clearFocus(); showPbl = true },
                                        prefillRequest = sessionPrefill,
                                        onPrefillConsumed = {
                                            sessionPrefill = null
                                        },
                                        focusInputRequestId = focusInputRequestId,
                                    )
                                    Tab.REVIEW -> ReviewScreen(
                                        viewModel = viewModel,
                                        onOpenSession = { goTo(Tab.SESSION) },
                                        evidenceCounts = evidenceCounts,
                                        variantQuizFor = variantQuizFor,
                                        variantGeneratingId = variantGeneratingId,
                                        onRequestVariant = { item ->
                                            viewModel.requestVariant(item)
                                        },
                                        onVariantAnswer = { item, quiz, selected ->
                                            viewModel.answerVariant(item, quiz, selected)
                                        },
                                        onStartVariantQueue = { items ->
                                            viewModel.startVariantQueue(items)
                                        },
                                    )
                                    Tab.SETTINGS -> SettingsScreen(
                                        viewModel = viewModel,
                                        onOpenSources = { openSources() },
                                        onOpenDeckLibrary = {
                                            focusManager.clearFocus(); showDeckLibrary = true
                                        },
                                        onOpenPbl = { focusManager.clearFocus(); showPbl = true },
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
                if (mountedSources) {
                    key("sources") {
                        KeepAlivePage(
                            selected = showSources,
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
            strings = strings,
            pageFloat = pageFloat,
            showSources = showSources,
            dueReviewCount = dueReviewCount,
            accentColor = prefs.accentColor,
            onSelect = { selectFromBar(it) },
            onScrubStart = {
                if (showSources) showSources = false
                pagerScope.launch { pagerState.scroll { } }
            },
            onScrub = { scrubPagerTo(it) },
            onScrubEnd = { settlePager() },
            modifier = Modifier.align(Alignment.BottomCenter)
                .then(
                    if (showAppLock || showLaunchSplash) {
                        Modifier.clearAndSetSemantics { }
                    } else {
                        Modifier
                    },
                ),
        )
    }

    // v0.12 deck library layer (list + open deck viewer card).
    if (!showAppLock && showDeckLibrary) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // Consume taps so blank areas never fall through to
                // the bottom bar / page underneath.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                PTopBar(
                    title = "讲义库",
                    subtitle = "共 ${decks.size} 份讲义 · 可逐页重生成与重排",
                    onBack = {
                        if (deckOpenId != null) {
                            deckOpenId = null
                        } else {
                            showDeckLibrary = false
                        }
                    },
                )
                val openDeck = decks.firstOrNull { it.id == deckOpenId }
                if (openDeck != null) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        DeckCard(
                            deck = viewModel.deckDataOf(openDeck),
                            deckId = openDeck.id,
                            viewModel = viewModel,
                            classroomEnabled = prefs.classroomModeEnabled,
                            onAskAbout = { text ->
                                showDeckLibrary = false
                                deckOpenId = null
                                goTo(Tab.SESSION)
                                sessionPrefill = SessionPrefill(
                                    id = System.currentTimeMillis(),
                                    text = "关于讲义这部分：\n> " +
                                        text.take(300) +
                                        "\n\n我的问题：",
                                )
                            },
                        )
                    }
                } else {
                    DeckLibraryUi(
                        decks = decks,
                        onOpenDeck = { deck -> deckOpenId = deck.id },
                        onRegeneratePage = { deckId, pageIndex ->
                            viewModel.regenerateDeckPage(deckId, pageIndex)
                        },
                        onReorderPages = { deckId, from, to ->
                            viewModel.reorderDeckPages(deckId, from, to)
                        },
                        onDeleteDeck = { deckId ->
                            viewModel.deleteDeck(deckId)
                        },
                        busyPage = deckBusyPage,
                        undoStates = deckUndoStates,
                        onUndoDeckEdit = viewModel::undoDeckEdit,
                        onRedoDeckEdit = viewModel::redoDeckEdit,
                        onEditPage = { id, i, t, b, n ->
                            viewModel.editDeckPage(id, i, t, b, n)
                        },
                        onDeletePage = viewModel::deleteDeckPage,
                        onEditOutlineSection = { id, i, t, g ->
                            viewModel.editDeckOutlineSection(id, i, t, g)
                        },
                        onResumeDeck = viewModel::resumeLessonGeneration,
                        ttsModelConfig = ttsModelConfig,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }

    // v0.12 PBL layer (project list + detail, all callbacks wired).
    if (!showAppLock && showPbl) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // Consume taps so blank areas never fall through to
                // the bottom bar / page underneath.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { },
        ) {
            val openProject = pblProjects.firstOrNull { it.id == pblOpenId }
            if (openProject != null) {
                Column(modifier = Modifier.fillMaxSize()) {
                    PblProjectDetail(
                        project = openProject,
                        onBack = { pblOpenId = null },
                        onAdvance = { viewModel.pblAdvance(openProject.id) },
                        onRetreat = { viewModel.pblRetreat(openProject.id) },
                        onAddMilestone = { title, detail ->
                            viewModel.pblAddMilestone(
                                openProject.id, title, detail,
                            )
                        },
                        onRemoveMilestone = { milestoneId ->
                            viewModel.pblRemoveMilestone(
                                openProject.id, milestoneId,
                            )
                        },
                        onMilestoneStatus = { milestoneId, status ->
                            viewModel.pblMilestoneStatus(
                                openProject.id, milestoneId, status,
                            )
                        },
                        onSaveArtifact = { milestoneId, text ->
                            viewModel.pblSaveArtifact(
                                openProject.id, milestoneId, text,
                            )
                        },
                        onSaveCode = { milestoneId, code ->
                            viewModel.pblSaveCode(
                                openProject.id, milestoneId, code,
                            )
                        },
                        onRunCode = { milestoneId, code ->
                            viewModel.pblRunCode(
                                openProject.id, milestoneId, code,
                            )
                        },
                        onSaveReflection = { reflection ->
                            viewModel.pblSaveReflection(
                                openProject.id, reflection,
                            )
                        },
                        onSaveTitleGoal = { title, goal ->
                            viewModel.pblSaveTitleGoal(
                                openProject.id, title, goal,
                            )
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onDiscuss = { project ->
                            showPbl = false
                            pblOpenId = null
                            goTo(Tab.SESSION)
                            viewModel.discussPblProject(project)
                        },
                        runningMilestoneId = pblRunningMilestoneId,
                    )
                    TextButton(
                        onClick = {
                            viewModel.deletePblProject(openProject.id)
                            pblOpenId = null
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        Text(
                            "删除这个项目",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    PTopBar(
                        title = "项目式学习",
                        subtitle = "讨论 → 计划 → 动手 → 复盘",
                        onBack = { showPbl = false },
                    )
                    PblProjectList(
                        projects = pblProjects,
                        onOpen = { project -> pblOpenId = project.id },
                        onCreate = {
                            pblOpenId = viewModel.createPblProject()
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }

    // v0.18 GOALS layer (tracking list / create / detail).
    if (!showAppLock && showGoals) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // Consume taps so blank areas never fall through to
                // the bottom bar / page underneath.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { },
        ) {
            GoalsScreen(
                viewModel = viewModel,
                onBack = { showGoals = false },
                onOpenReview = {
                    showGoals = false
                    goTo(Tab.REVIEW)
                },
                onOpenDeckLibrary = {
                    showGoals = false
                    showDeckLibrary = true
                },
                onGeneratePlan = { goal ->
                    showGoals = false
                    viewModel.generateGoalPlan(goal)
                    goTo(Tab.SESSION)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    // v0.18 FEED layer （动态：brief + 现写卡片，返回回学习舱）.
    if (!showAppLock && showFeed) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // Consume taps so blank areas never fall through to
                // the bottom bar / page underneath.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { },
        ) {
            FeedScreen(
                viewModel = viewModel,
                onBack = { showFeed = false },
                onStartCard = { card ->
                    // 立即开始：new 问老师 session, action auto-sent.
                    if (viewModel.startFeedCard(card)) {
                        goTo(Tab.SESSION)
                    }
                },
                onDiscussCard = { card ->
                    // 讨论：带卡进问老师预填，学习者写自己的问题。
                    val prefill = viewModel.discussFeedCard(card)
                    if (prefill != null) {
                        goTo(Tab.SESSION)
                        sessionPrefill = SessionPrefill(
                            id = System.currentTimeMillis(),
                            text = prefill,
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    // v0.11.0 diagnosis overlay (loading / quiz / result).
    val diagTopic = diagnosisLoadingTopic
    val diagPlan = diagnosisPlan
    val diagResult = diagnosisResult
    if (!showAppLock &&
        (diagTopic != null || diagPlan != null || diagResult != null)
    ) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { viewModel.cancelDiagnosis() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    diagTopic != null -> DiagnosisLoadingCard(topic = diagTopic, onCancel = { viewModel.cancelDiagnosis() })
                    diagPlan != null -> key(diagPlan.topic, diagPlan.questions.size) {
                        DiagnosisQuizCard(
                            plan = diagPlan,
                            answers = diagnosisAnswers,
                            onAnswer = { i, sel ->
                                viewModel.answerDiagnosis(i, sel)
                            },
                            onSubmit = { viewModel.submitDiagnosis() },
                            onCancel = { viewModel.cancelDiagnosis() },
                        )
                    }
                    diagResult != null -> DiagnosisResultCard(
                        result = diagResult,
                        onStartLearning = { result ->
                            viewModel.startLearningFromDiagnosis(result)
                            goTo(Tab.SESSION)
                        },
                        onRetest = {
                            val topic = diagResult.topic
                            viewModel.cancelDiagnosis()
                            viewModel.startDiagnosis(topic)
                        },
                    )
                }
            }
        }
    }

    if (!showAppLock && showWeeklyDetail) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showWeeklyDetail = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                val report = weeklyReport
                if (report == null) {
                    PCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (weeklyGenerating) "正在生成周报…" else "暂无周报",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    WeeklyReportDetail(
                        report = report,
                        onSaveToNotes = { text ->
                            viewModel.saveWeeklyReportToNotes(text)
                        },
                        onShare = { text ->
                            val send = android.content.Intent(
                                android.content.Intent.ACTION_SEND,
                            ).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, text)
                            }
                            appContext.startActivity(
                                android.content.Intent.createChooser(send, "分享周报")
                                    .addFlags(
                                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK,
                                    ),
                            )
                        },
                        onRequestModelComment = {
                            viewModel.generateWeeklyReport(true)
                        },
                        generatingComment = weeklyGenerating,
                    )
                }
            }
        }
    }

    if (!showAppLock && !updateDialogDismissed &&
        (updateState is UpdateUiState.Available ||
            updateState is UpdateUiState.Downloading ||
            updateState is UpdateUiState.Downloaded)
    ) {
        UpdateAvailableDialog(
            state = updateState,
            currentVersion = com.plenara.app.net.UpdateChecker
                .currentVersionName(appContext),
            canInstall = com.plenara.app.net.UpdateChecker
                .canInstallPackages(appContext),
            onDownloadAndInstall = { viewModel.downloadAndInstallUpdate() },
            onInstallDownloaded = { viewModel.installDownloadedUpdate() },
            onOpenFallback = {
                com.plenara.app.net.UpdateChecker.openFallbackInBrowser(appContext)
            },
            onOpenInstallPermission = {
                com.plenara.app.net.UpdateChecker
                    .openInstallPermissionSettings(appContext)
            },
            onDismiss = {
                updateDialogDismissed = true
                viewModel.dismissUpdate()
            },
        )
    }

    // Onboarding as an in-window overlay (not a Dialog) so its buttons
    // can never clip behind the gesture bar.
    if (!showAppLock && onboardingReady && !prefs.onboardingDone) {
        OnboardingOverlay(onFinish = { viewModel.completeOnboarding() })
    }
    } // contentVisible: nothing beneath the lock/splash is composed

    // 冷启动 prefs 未加载完时的占位，避免锁启用时内容闪现。
    if (showLaunchSplash) {
        LaunchSplashOverlay()
    }

    // 应用锁全屏覆盖：内容子树此时未组合（见上），锁屏是窗口内
    // 唯一内容，天然最上层、无下层语义可泄漏。
    if (showAppLock) {
        AppLockOverlay(
            viewModel = viewModel,
            motionLevel = prefs.motionLevel,
            biometricEnabled = prefs.appLockBiometric,
            onLocalUnlock = { lockGatePending = false },
        )
    }
    }
    }
}

/**
 * One keep-alive page. Instant swap (v0.15.1, WeChat-style): no
 * slide, no fade — the entering page is opaque and covers the full
 * frame in the same frame the tab changes, the leaving page hides
 * in that same frame. The previous short slide revealed the page
 * beneath at the edge, and rapid bottom-bar scrubbing restarted it
 * per tab, so two pages overlapped mid-drag (user video
 * 2026-12-20). A hidden page is scaled to zero in its layer (no
 * hit testing), cleared from semantics, and told via
 * [LocalPageVisible] so infinite animations inside can stop.
 * Composition (scroll, input, dialogs' state) is retained hidden.
 */
@Composable
private fun KeepAlivePage(
    selected: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (selected) 1f else 0f)
            .graphicsLayer {
                alpha = if (selected) 1f else 0f
                if (!selected) {
                    scaleX = 0f
                    scaleY = 0f
                }
            }
            .then(
                if (selected) Modifier else Modifier.clearAndSetSemantics { },
            )
            .background(MaterialTheme.colorScheme.background)
            .auroraBackdrop(),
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
            .width(PDim.hairline)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
    )
}

/** Tab icon with a spring scale pop when selected, plus due badge. */
@Composable
private fun TabIcon(
    entry: Tab,
    label: String,
    selected: Boolean,
    badgeCount: Int,
) {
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
            contentDescription = label,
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
    strings: AppStrings,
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
        // Flat hero header: solid accent block.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    rememberHeroBrush(),
                )
                .border(
                    width = PDim.hairline,
                    color = Color.White.copy(alpha = 0.32f),
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PAvatarRing(active = true) {
                    ChatAvatar(name = "COGNARA", size = 50.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "COGNARA",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        "Lv.$level ${Growth.levelTitle(level)} · ${growth.xp} XP",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AnimatedXpProgress(progress = progress, height = 6.dp, color = Color.White, trackColor = Color.White.copy(alpha = 0.30f))
            Text(
                "连续学习 ${growth.streakDays} 天 · 共 ${sessions.size} 个会话",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.82f),
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(18.dp))
        visibleTabs.forEach { entry ->
            SidePanelItem(
                label = entry.localizedLabel(strings),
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
                scheme.primary.copy(alpha = 0.14f * highlightState.value),
            )
            .border(
                PDim.hairline,
                scheme.primary.copy(alpha = 0.32f * highlightState.value),
                RoundedCornerShape(14.dp),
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
            .background(MaterialTheme.colorScheme.primary)
            // Separation rim so the badge lifts off icon and bar alike.
            .border(
                1.5.dp,
                MaterialTheme.colorScheme.surfaceContainerLow,
                CircleShape,
            )
            .widthIn(min = 19.dp)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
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

/** Clamps a continuous pager position to the tab range. */
internal fun clampPageFloat(pageFloat: Float, count: Int): Float {
    if (count <= 0) return 0f
    return pageFloat.coerceIn(0f, (count - 1).toFloat())
}

/** Nearest tab index for a continuous pager position (half up). */
internal fun pageFloatIndex(pageFloat: Float, count: Int): Int {
    if (count <= 0) return 0
    return (clampPageFloat(pageFloat, count) + 0.5f).toInt()
        .coerceIn(0, count - 1)
}

/** Clamps a bottom-bar indicator offset to the pill's travel range. */
internal fun clampBottomBarOffset(offsetPx: Float, itemWidthPx: Float, count: Int): Float {
    if (itemWidthPx <= 0f || count <= 0) return 0f
    return offsetPx.coerceIn(0f, itemWidthPx * (count - 1))
}

/** Nearest tab index for an indicator offset (round half up). */
internal fun bottomBarTabIndexForOffset(offsetPx: Float, itemWidthPx: Float, count: Int): Int {
    if (itemWidthPx <= 0f || count <= 0) return 0
    val clamped = clampBottomBarOffset(offsetPx, itemWidthPx, count)
    return (clamped / itemWidthPx + 0.5f).toInt().coerceIn(0, count - 1)
}

/**
 * Live scrubbing (v0.14.6, WeChat-style): while the finger slides
 * across the bar, returns the tab index to select *now* when the
 * nearest tab changed, or null to avoid re-selecting the same tab.
 * [previousIndex] may be -1 (e.g. sources overlay showing) so the
 * first movement always selects.
 */
internal fun bottomBarScrubIndex(
    previousIndex: Int,
    offsetPx: Float,
    itemWidthPx: Float,
    count: Int,
): Int? {
    if (itemWidthPx <= 0f || count <= 0) return null
    val index = bottomBarTabIndexForOffset(offsetPx, itemWidthPx, count)
    return if (index != previousIndex) index else null
}

/**
 * Telegram-style floating pill bottom bar: a rounded-full translucent
 * bar hovering above the bottom edge with side margins. A shared
 * gradient indicator pill springs between tabs; the selected icon
 * pops, 复习 carries a due-count badge, 我的 shows a round avatar.
 *
 * 键盘稳定性（v0.11.0）：键盘弹出时底栏常驻组合，只用
 * graphicsLayer 位移+透明隐藏并禁用点击，布局尺寸不变。禁止用
 * if (isImeVisible) return 增删组合——那会改变内容高度并与 IME
 * inset 互相触发，造成键盘反复弹收循环。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FloatingBottomBar(
    strings: AppStrings,
    pageFloat: Float,
    showSources: Boolean,
    dueReviewCount: Int,
    accentColor: Long,
    onSelect: (Tab) -> Unit,
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imeVisible = WindowInsets.isImeVisible
    val scheme = MaterialTheme.colorScheme
    val level = LocalMotionLevel.current
    val barVisibilityState = animateFloatAsState(
        targetValue = if (imeVisible) 0f else 1f,
        animationSpec = tween(motionMillisFor(level, 160, 110)),
        label = "floatingBarImeVisibility",
    )
    val shape = RoundedCornerShape(50)
    var barWidthPx by remember { mutableIntStateOf(0) }
    val itemWidthPx = if (barWidthPx > 0) barWidthPx / visibleTabs.size.toFloat() else 0f
    // Interconnected scrub (v0.15.2): the indicator is a pure
    // function of the pager offset (pageFloat), whether the finger
    // is swiping the page or scrubbing this bar. Bar drag maps the
    // finger to a continuous page position and drives the pager
    // through onScrub; release snaps via onScrubEnd. No separate
    // indicator animation to fight the pager.
    var dragging by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    // pointerInput below is keyed only on ime/itemWidth so the drag
    // detector never restarts mid-scrub; read the latest page offset
    // and callbacks through updated-state refs instead of captures.
    val pageFloatState = rememberUpdatedState(pageFloat)
    val onScrubState = rememberUpdatedState(onScrub)
    val onScrubStartState = rememberUpdatedState(onScrubStart)
    val onScrubEndState = rememberUpdatedState(onScrubEnd)
    val indicatorOffsetPx = if (dragging) {
        dragOffsetPx
    } else {
        clampBottomBarOffset(
            pageFloat * itemWidthPx, itemWidthPx, visibleTabs.size,
        )
    }
    val liveIndex = pageFloatIndex(
        if (dragging && itemWidthPx > 0f) {
            dragOffsetPx / itemWidthPx
        } else {
            pageFloat
        },
        visibleTabs.size,
    )
    val indicatorAlphaState = animateFloatAsState(
        targetValue = if (!dragging && showSources) 0f else 1f,
        animationSpec = tween(motionMillisFor(level, 120, 90)),
        label = "floatingIndicatorAlpha",
    )
    val density = LocalDensity.current
    val itemWidth = with(density) { itemWidthPx.toDp() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val visible = barVisibilityState.value
                alpha = visible
                // 下移出屏幕底部；graphicsLayer 不影响布局尺寸。
                translationY = (1f - visible) * size.height
            }
            .then(
                if (imeVisible) {
                    Modifier.clearAndSetSemantics { }
                } else {
                    Modifier
                },
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp)
            // v0.14.3 theme-aware capsule: white in light mode,
            // dark navy in dark mode (dark bar in light mode read
            // as mixed/串色). Hairline border separates it.
            .clip(shape)
            .background(
                if (rememberIsDarkScheme()) {
                    Color(0xFF14212E).copy(alpha = 0.97f)
                } else {
                    Color.White.copy(alpha = 0.97f)
                },
            )
            .border(
                width = PDim.hairline,
                color = if (rememberIsDarkScheme()) {
                    Color.White.copy(alpha = 0.14f)
                } else {
                    scheme.outlineVariant
                },
                shape = shape,
            )
            .padding(horizontal = 5.dp, vertical = 5.dp),
    ) {
        // Shared selected indicator sliding under the items.
        if (barWidthPx > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset {
                        IntOffset(indicatorOffsetPx.roundToInt(), 0)
                    }
                    .width(itemWidth)
                    .heightIn(min = 54.dp)
                    .graphicsLayer { alpha = indicatorAlphaState.value }
                    .clip(RoundedCornerShape(50))
                    // Solid blue selected capsule (Telegram-like).
                    .background(blendColor(scheme.primary, Color.White, 0.16f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { barWidthPx = it.width }
                .pointerInput(imeVisible, itemWidthPx) {
                    if (imeVisible || itemWidthPx <= 0f) return@pointerInput
                    var startIndicator = 0f
                    var accumulated = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            onScrubStartState.value()
                            dragging = true
                            startIndicator = clampBottomBarOffset(
                                pageFloatState.value * itemWidthPx,
                                itemWidthPx,
                                visibleTabs.size,
                            )
                            accumulated = 0f
                            dragOffsetPx = startIndicator
                        },
                        onDragEnd = {
                            dragging = false
                            onScrubEndState.value()
                        },
                        onDragCancel = {
                            dragging = false
                            onScrubEndState.value()
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        accumulated += dragAmount
                        dragOffsetPx = clampBottomBarOffset(
                            startIndicator + accumulated,
                            itemWidthPx,
                            visibleTabs.size,
                        )
                        // Drive the pager to the same continuous
                        // position: page and indicator move as one.
                        onScrubState.value(dragOffsetPx / itemWidthPx)
                    }
                },
            // No spacing: equal weights keep the sliding indicator
            // exactly aligned with each item.
            verticalAlignment = Alignment.CenterVertically,
        ) {
            visibleTabs.forEachIndexed { entryIndex, entry ->
                val selected = entryIndex == liveIndex && !showSources
                val tint = rememberAnimatedColor(
                    if (selected) Color.White
                    else scheme.onSurfaceVariant,
                    durationMillis = 120,
                )
                val interactionSource = remember(entry) { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(50))
                        .pressScale(interactionSource, pressedScale = 0.94f)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = !imeVisible,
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
                                PAvatarRing(active = selected) {
                                    ChatAvatar(name = "我", size = 24.dp, colorArgb = accentColor)
                                }
                            } else {
                                Icon(
                                    painterResource(entry.iconRes),
                                    contentDescription =
                                        entry.localizedLabel(strings),
                                    tint = tint,
                                    modifier = Modifier.size(24.dp),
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
                        text = entry.localizedLabel(strings),
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (selected) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Medium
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

/** 冷启动占位：prefs 加载完成前盖住内容，防止应用锁启用时闪现。 */
@Composable
private fun LaunchSplashOverlay() {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ChatAvatar(name = "COGNARA", size = 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                "COGNARA",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "正在打开…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 应用锁全屏覆盖：PIN 数字键盘解锁，或走系统锁屏凭据
 * （KeyguardManager 确认意图，指纹/面容/设备 PIN 均可）。
 * [onLocalUnlock] 在解锁成功时清掉冷启动锁门（见 PlenaraAppContent）。
 */
@Composable
private fun AppLockOverlay(
    viewModel: PlenaraViewModel,
    motionLevel: String,
    biometricEnabled: Boolean = true,
    onLocalUnlock: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var shakeCount by remember { mutableIntStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val pinFocusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { pinFocusRequester.requestFocus() }
    }
    LaunchedEffect(shakeCount) {
        if (shakeCount > 0 && motionLevel != "off") {
            listOf(-14f, 12f, -8f, 5f, 0f).forEach { target ->
                shakeOffset.animateTo(target, tween(45))
            }
        }
    }

    fun submitPin() {
        if (pin.isEmpty() || verifying) return
        verifying = true
        errorText = null
        viewModel.unlockWithPin(pin) { success ->
            verifying = false
            if (success) {
                pin = ""
                focusManager.clearFocus()
                onLocalUnlock()
            } else {
                errorText = "PIN 不正确，请重试"
                pin = ""
                shakeCount++
            }
        }
    }

    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pin = ""
            errorText = null
            focusManager.clearFocus()
            viewModel.unlockByDeviceCredential()
            onLocalUnlock()
        }
    }

    fun launchDeviceCredential() {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE)
            as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            errorText = "设备未设置锁屏凭据，请使用 PIN 解锁"
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "解锁 COGNARA",
            "使用系统锁屏凭据解锁",
        )
        if (intent == null) {
            errorText = "设备未设置锁屏凭据，请使用 PIN 解锁"
        } else {
            credentialLauncher.launch(intent)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp)
                .imePadding()
                .padding(horizontal = 28.dp, vertical = 24.dp)
                .graphicsLayer { translationX = shakeOffset.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PIconChip(
                kind = PIconKind.Lock,
                color = MaterialTheme.colorScheme.primary,
                size = 64.dp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "已锁定",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "输入 PIN 解锁继续学习",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(22.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = { value ->
                    pin = value.filter { it.isDigit() }.take(12)
                    if (errorText != null) errorText = null
                },
                label = { Text("PIN") },
                singleLine = true,
                isError = errorText != null,
                supportingText = errorText?.let { message ->
                    { Text(message) }
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { submitPin() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(pinFocusRequester),
            )
            Spacer(Modifier.height(14.dp))
            PPrimaryButton(
                text = if (verifying) "正在验证…" else "解锁",
                onClick = { submitPin() },
                enabled = pin.isNotEmpty() && !verifying,
                modifier = Modifier.fillMaxWidth(),
            )
            if (biometricEnabled) {
            Spacer(Modifier.height(10.dp))
            PGhostButton(
                text = "使用系统凭据",
                onClick = { launchDeviceCredential() },
                modifier = Modifier.fillMaxWidth(),
            )
            }
        }
    }
}
