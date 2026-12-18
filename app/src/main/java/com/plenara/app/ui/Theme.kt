package com.plenara.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val PlenaraLight = lightColorScheme(
    primary = Color(0xFF0E5A63),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8EA),
    onPrimaryContainer = Color(0xFF06333A),
    secondary = Color(0xFF9A6A12),
    secondaryContainer = Color(0xFFF6E3B8),
    onSecondaryContainer = Color(0xFF3D2A02),
    background = Color(0xFFF7F5EF),
    surface = Color(0xFFF7F5EF),
    surfaceVariant = Color(0xFFE4E0D2),
    onSurfaceVariant = Color(0xFF3E443F),
)

private val PlenaraDark = darkColorScheme(
    primary = Color(0xFF7FD1C0),
    onPrimary = Color(0xFF06333A),
    primaryContainer = Color(0xFF0E4A52),
    onPrimaryContainer = Color(0xFFCDE8EA),
    secondary = Color(0xFFF2B33D),
    secondaryContainer = Color(0xFF5A4208),
    onSecondaryContainer = Color(0xFFF6E3B8),
    background = Color(0xFF0E1B1E),
    surface = Color(0xFF0E1B1E),
    surfaceVariant = Color(0xFF22363A),
    onSurfaceVariant = Color(0xFFC4D2CE),
)

@Composable
fun PlenaraTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> PlenaraDark
        else -> PlenaraLight
    }
    MaterialTheme(colorScheme = colors, content = content)
}
