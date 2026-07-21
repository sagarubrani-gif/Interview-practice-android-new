package com.example.practiceapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Purple = Color(0xFF9333EA)
private val DarkBg = Color(0xFF0D1117)
private val DarkSurface = Color(0xFF161B22)

private val DarkColors = darkColorScheme(
    primary = Purple,
    background = DarkBg,
    surface = DarkSurface,
)

private val LightColors = lightColorScheme(
    primary = Purple,
)

@Composable
fun PracticeAppTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}
