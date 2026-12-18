package com.plenara.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.compose.viewModel
import com.plenara.app.ui.PlenaraApp
import com.plenara.app.ui.PlenaraTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: PlenaraViewModel = viewModel()
            val prefs by viewModel.prefs.collectAsState()
            val density = LocalDensity.current
            // v0.7.0 PERF: stable Density instance so LocalDensity readers
            // are not invalidated by a fresh object on every recomposition.
            // Cold-start window background is the dark-safe
            // @color/plenara_window_background (#0E1621) in themes.xml.
            val scaledDensity = remember(density, prefs.fontScale) {
                Density(density.density, density.fontScale * prefs.fontScale)
            }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                PlenaraTheme(prefs) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        PlenaraApp(viewModel)
                    }
                }
            }
        }
    }
}
