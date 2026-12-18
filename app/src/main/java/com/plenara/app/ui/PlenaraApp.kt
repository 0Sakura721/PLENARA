package com.plenara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R
import com.plenara.app.agent.Growth
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val iconRes: Int) {
    HOME("今日", R.drawable.ic_home),
    SESSION("学习", R.drawable.ic_session),
    REVIEW("复习", R.drawable.ic_review),
    SETTINGS("我的", R.drawable.ic_person),
}

@Composable
fun PlenaraApp(viewModel: PlenaraViewModel = viewModel()) {
    ProvideAdaptive {
        PlenaraAppContent(viewModel)
    }
}

@Composable
private fun PlenaraAppContent(viewModel: PlenaraViewModel) {
    val adaptive = LocalAdaptive.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    val notice by viewModel.notice.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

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

    fun select(entry: Tab) {
        tab = entry
        showSources = false
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            // Compact (phone portrait): Telegram-style flat bottom bar.
            if (adaptive.widthClass == WindowWidthClass.Compact) {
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
                            NavigationBarItem(
                                selected = tab == entry && !showSources,
                                onClick = { select(entry) },
                                icon = {
                                    Icon(
                                        painterResource(entry.iconRes),
                                        contentDescription = entry.label,
                                    )
                                },
                                label = { Text(entry.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = Color.Transparent,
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
                        containerColor = MaterialTheme.colorScheme.surface,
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
                            NavigationRailItem(
                                selected = tab == entry && !showSources,
                                onClick = { select(entry) },
                                icon = {
                                    Icon(
                                        painterResource(entry.iconRes),
                                        contentDescription = entry.label,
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
                        onSelect = { select(it) },
                        onOpenSources = { showSources = true },
                    )
                    VerticalHairline()
                }
                WindowWidthClass.Compact -> Unit
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (showSources) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { showSources = false }) { Text("返回") }
                            Text(
                                "资料库",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                        SourcesScreen(
                            viewModel = viewModel,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                } else {
                    when (tab) {
                        Tab.HOME -> HomeScreen(
                            viewModel = viewModel,
                            onOpenSession = { sessionId ->
                                if (sessionId != null) {
                                    viewModel.openSession(sessionId)
                                } else {
                                    viewModel.newSession()
                                }
                                tab = Tab.SESSION
                            },
                            onStartReview = { tab = Tab.REVIEW },
                            onOpenSettings = { tab = Tab.SETTINGS },
                            onOpenSources = { showSources = true },
                            onOpenSessionTab = { tab = Tab.SESSION },
                        )
                        Tab.SESSION -> SessionScreen(
                            viewModel = viewModel,
                            onOpenSettings = { tab = Tab.SETTINGS },
                        )
                        Tab.REVIEW -> ReviewScreen(
                            viewModel = viewModel,
                            onOpenSession = { tab = Tab.SESSION },
                        )
                        Tab.SETTINGS -> SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }

    if (onboardingReady && !prefs.onboardingDone) {
        OnboardingDialog(onFinish = { viewModel.completeOnboarding() })
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    )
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

    Column(
        modifier = Modifier
            .width(272.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 14.dp),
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Text(
            "连续学习 ${growth.streakDays} 天 · 共 ${sessions.size} 个会话",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )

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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val tint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                },
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
            color = if (selected) MaterialTheme.colorScheme.onSurface else tint,
        )
    }
}
