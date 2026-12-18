package com.plenara.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val iconRes: Int) {
    HOME("今日", R.drawable.ic_home),
    SESSION("学习", R.drawable.ic_session),
    REVIEW("复习", R.drawable.ic_review),
    SETTINGS("我的", R.drawable.ic_person),
}

@Composable
fun PlenaraApp(viewModel: PlenaraViewModel = viewModel()) {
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry && !showSources,
                        onClick = {
                            tab = entry
                            showSources = false
                        },
                        icon = {
                            Icon(
                                painterResource(entry.iconRes),
                                contentDescription = entry.label,
                            )
                        },
                        label = { Text(entry.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        if (showSources) {
            Column(modifier = modifier.fillMaxSize()) {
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
                    modifier = modifier,
                )
                Tab.SESSION -> SessionScreen(
                    viewModel = viewModel,
                    onOpenSettings = { tab = Tab.SETTINGS },
                    modifier = modifier,
                )
                Tab.REVIEW -> ReviewScreen(
                    viewModel = viewModel,
                    onOpenSession = { tab = Tab.SESSION },
                    modifier = modifier,
                )
                Tab.SETTINGS -> SettingsScreen(viewModel = viewModel, modifier = modifier)
            }
        }
    }

    if (onboardingReady && !prefs.onboardingDone) {
        OnboardingDialog(onFinish = { viewModel.completeOnboarding() })
    }
}
