package com.projectmemory.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F5E52),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE9E1),
    onPrimaryContainer = Color(0xFF0A2A24),
    secondary = Color(0xFF4A5D58),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE5E1),
    onSecondaryContainer = Color(0xFF13221F),
    background = Color(0xFFF6F5F1),
    onBackground = Color(0xFF1B1E1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1E1D),
    surfaceVariant = Color(0xFFECEAE3),
    onSurfaceVariant = Color(0xFF4D5452),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    outline = Color(0xFFCAC7BE)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7AD0B9),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF134B40),
    onPrimaryContainer = Color(0xFFCDE9E1),
    secondary = Color(0xFFADC9C1),
    onSecondary = Color(0xFF18312B),
    secondaryContainer = Color(0xFF2B423C),
    onSecondaryContainer = Color(0xFFDAE5E1),
    background = Color(0xFF121514),
    onBackground = Color(0xFFE3E5E3),
    surface = Color(0xFF1B1F1E),
    onSurface = Color(0xFFE3E5E3),
    surfaceVariant = Color(0xFF262B29),
    onSurfaceVariant = Color(0xFFB2BBB7),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    outline = Color(0xFF454C49)
)

@Composable
fun ProjectMemoryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
