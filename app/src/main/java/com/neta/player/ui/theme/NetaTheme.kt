package com.neta.player.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkScheme = darkColorScheme(
    primary = NetaColors.DarkAccent,
    onPrimary = NetaColors.DarkBackground,
    background = NetaColors.DarkBackground,
    onBackground = NetaColors.DarkText,
    surface = NetaColors.DarkSurface,
    onSurface = NetaColors.DarkText,
    surfaceVariant = NetaColors.DarkRaised,
    onSurfaceVariant = NetaColors.DarkMuted,
    outline = NetaColors.DarkBorder,
    outlineVariant = NetaColors.DarkBorder
)

private val LightScheme = lightColorScheme(
    primary = NetaColors.LightAccent,
    onPrimary = NetaColors.LightSurface,
    background = NetaColors.LightBackground,
    onBackground = NetaColors.LightText,
    surface = NetaColors.LightSurface,
    onSurface = NetaColors.LightText,
    surfaceVariant = NetaColors.LightRaised,
    onSurfaceVariant = NetaColors.LightMuted,
    outline = NetaColors.LightBorder,
    outlineVariant = NetaColors.LightBorder
)

@Composable
fun NetaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content
    )
}
