package com.example.practiceapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AccentBlue = Color(0xFF7C93F5)
private val DarkBg = Color(0xFF0B0D12)
private val DarkSurface = Color(0xFF15181F)
private val DarkSurfaceVariant = Color(0xFF1D212B)

private val DarkColors = darkColorScheme(
    primary = AccentBlue,
    background = DarkBg,
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceVariant,
    primaryContainer = Color(0xFF2A3457),
)

private val LightColors = lightColorScheme(
    primary = AccentBlue,
)

@Composable
fun PracticeAppTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}
