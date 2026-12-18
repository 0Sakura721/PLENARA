package com.plenara.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.PlenaraViewModel
import com.plenara.app.R

private enum class Tab(val label: String, val iconRes: Int) {
    SESSION("Session", R.drawable.ic_session),
    REVIEW("Review", R.drawable.ic_review),
    SETTINGS("Settings", R.drawable.ic_settings),
}

@Composable
fun PlenaraApp(viewModel: PlenaraViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.SESSION) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        icon = { Icon(painterResource(entry.iconRes), contentDescription = entry.label) },
                        label = { Text(entry.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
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
