package com.interviewhammer.app.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Brand palette. Dynamic colour is deliberately not used: the app is meant to look like
// Interview Hammer on every device rather than adopting the user's wallpaper.

private val Indigo200 = Color(0xFFB9C3FF)
private val Indigo300 = Color(0xFF9AA7FF)
private val Indigo500 = Color(0xFF4C5BD4)
private val Indigo700 = Color(0xFF2A3494)
private val Indigo900 = Color(0xFF191F5C)

private val Teal300 = Color(0xFF7BE0C8)
private val Teal700 = Color(0xFF1F6E5C)

private val Ink900 = Color(0xFF0E0F13)
private val Ink800 = Color(0xFF15171D)
private val Ink700 = Color(0xFF1B1D24)
private val Ink600 = Color(0xFF262932)
private val Ink400 = Color(0xFF4A4F5C)
private val Mist100 = Color(0xFFF4F5F9)
private val Mist200 = Color(0xFFE4E6EF)
private val Mist400 = Color(0xFFB4B8C6)

private val Red300 = Color(0xFFFFB4AB)
private val Red700 = Color(0xFF93000A)

private val DarkColors = darkColorScheme(
    primary = Indigo200,
    onPrimary = Indigo900,
    primaryContainer = Indigo700,
    onPrimaryContainer = Indigo200,
    secondary = Teal300,
    onSecondary = Teal700,
    secondaryContainer = Teal700,
    onSecondaryContainer = Teal300,
    background = Ink900,
    onBackground = Mist100,
    surface = Ink800,
    onSurface = Mist100,
    surfaceVariant = Ink600,
    onSurfaceVariant = Mist400,
    surfaceContainer = Ink700,
    surfaceContainerHigh = Ink600,
    outline = Ink400,
    outlineVariant = Ink600,
    error = Red300,
    onError = Red700,
)

private val LightColors = lightColorScheme(
    primary = Indigo500,
    onPrimary = Color.White,
    primaryContainer = Indigo200,
    onPrimaryContainer = Indigo900,
    secondary = Teal700,
    onSecondary = Color.White,
    secondaryContainer = Teal300,
    onSecondaryContainer = Teal700,
    background = Mist100,
    onBackground = Ink900,
    surface = Color.White,
    onSurface = Ink900,
    surfaceVariant = Mist200,
    onSurfaceVariant = Ink400,
    outline = Mist400,
    outlineVariant = Mist200,
    error = Red700,
    onError = Color.White,
)

/** Generous corner radii; the master spec calls for rounded cards throughout. */
val InterviewHammerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Single source of truth for spacing. Referencing these instead of ad-hoc dp values keeps the
 * large, airy rhythm the spec asks for consistent across screens.
 */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
}

@Composable
fun InterviewHammerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = InterviewHammerShapes,
        typography = InterviewHammerTypography,
        content = content,
    )
}
