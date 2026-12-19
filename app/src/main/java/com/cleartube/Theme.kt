package com.cleartube

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Light warm beige (default) or dark, in Claude's colours (same as the Mac app). */
object Palette {
    val accent = Color(0xFFD97757)
}

private val Light = lightColorScheme(
    primary = Palette.accent,
    onPrimary = Color.White,
    secondary = Palette.accent,
    background = Color(0xFFFAF9F5),
    surface = Color(0xFFFAF9F5),
    surfaceVariant = Color(0xFFF0EEE6),
    surfaceContainer = Color(0xFFF0EEE6),
    surfaceContainerHigh = Color(0xFFE6E3D8),
    secondaryContainer = Color(0xFFE6E3D8),
    onBackground = Color(0xFF1F1E1D),
    onSurface = Color(0xFF1F1E1D),
    onSurfaceVariant = Color(0xFF6B6A65),
)

private val Dark = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Color.White,
    secondary = Palette.accent,
    background = Color(0xFF262624),
    surface = Color(0xFF262624),
    surfaceVariant = Color(0xFF1F1E1D),
    surfaceContainer = Color(0xFF1F1E1D),
    surfaceContainerHigh = Color(0xFF3A3936),
    secondaryContainer = Color(0xFF3A3936),
    onBackground = Color(0xFFF0EEE6),
    onSurface = Color(0xFFF0EEE6),
    onSurfaceVariant = Color(0xFFA8A69E),
)

@Composable
fun ClearTubeTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
