package com.plenara.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R

private enum class Tab(val label: String, val iconRes: Int) {
    HOME("今日", R.drawable.ic_home),
    SESSION("学习", R.drawable.ic_session),
    REVIEW("复习", R.drawable.ic_review),
    SETTINGS("我的", R.drawable.ic_person),
}

@Composable
fun PlenaraApp(viewModel: PlenaraViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val notice by viewModel.notice.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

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
                        selected = tab == entry,
                        onClick = { tab = entry },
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
                modifier = modifier,
            )
            Tab.SESSION -> SessionScreen(
                viewModel = viewModel,
                onOpenSettings = { tab = Tab.SETTINGS },
                modifier = modifier,
            )
            Tab.REVIEW -> ReviewScreen(viewModel = viewModel, modifier = modifier)
            Tab.SETTINGS -> SettingsScreen(viewModel = viewModel, modifier = modifier)
        }
    }
}
