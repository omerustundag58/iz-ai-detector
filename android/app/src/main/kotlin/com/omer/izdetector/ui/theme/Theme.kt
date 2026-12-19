package com.omer.izdetector.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val IzColorScheme = darkColorScheme(
    primary = Lime,
    onPrimary = Ink,
    primaryContainer = Lime.copy(alpha = 0.14f),
    onPrimaryContainer = Lime,
    secondary = Amber,
    onSecondary = Ink,
    tertiary = Coral,
    onTertiary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Panel,
    onSurface = Paper,
    surfaceVariant = PanelRaised,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Coral,
    onError = Ink,
)

@Composable
fun IzTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IzColorScheme,
        typography = IzTypography,
        content = content,
    )
}
