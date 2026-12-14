package com.neta.player.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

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

// Neo-brutal: warna datar tajam, garis tebal gelap/terang, tanpa nuansa lembut.
private val BrutalLight = lightColorScheme(
    primary = Color(0xFFFF5C8A),
    onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFFFFD93D),
    onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFFFFD93D),
    onSecondary = Color(0xFF111111),
    secondaryContainer = Color(0xFFBDF0C8),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF4D96FF),
    onTertiary = Color(0xFF111111),
    background = Color(0xFFFFF4DC),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFFFE9A8),
    onSurfaceVariant = Color(0xFF3B3B3B),
    outline = Color(0xFF111111),
    outlineVariant = Color(0xFF111111)
)

private val BrutalDark = darkColorScheme(
    primary = Color(0xFFFFD93D),
    onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFFFFD93D),
    onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFFFF6B9D),
    onSecondary = Color(0xFF111111),
    secondaryContainer = Color(0xFF3A3420),
    onSecondaryContainer = Color(0xFFF7F3E8),
    tertiary = Color(0xFF6BB8FF),
    onTertiary = Color(0xFF111111),
    background = Color(0xFF17150F),
    onBackground = Color(0xFFF7F3E8),
    surface = Color(0xFF231F18),
    onSurface = Color(0xFFF7F3E8),
    surfaceVariant = Color(0xFF302B22),
    onSurfaceVariant = Color(0xFFCFC9B8),
    outline = Color(0xFFD9D2BE),
    outlineVariant = Color(0xFF6E6A5C)
)

private val DefaultShapes = Shapes()
private val BrutalShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(10.dp)
)

private val DefaultTypography = Typography()
private val BrutalTypography = DefaultTypography.let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Black),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Black),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Black),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Bold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Bold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Bold),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Bold),
        labelSmall = t.labelSmall.copy(fontWeight = FontWeight.Bold)
    )
}

// Ganti keluarga font di semua gaya teks tema.
private fun Typography.withFont(f: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = f),
    displayMedium = displayMedium.copy(fontFamily = f),
    displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f),
    headlineMedium = headlineMedium.copy(fontFamily = f),
    headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f),
    titleMedium = titleMedium.copy(fontFamily = f),
    titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f),
    bodyMedium = bodyMedium.copy(fontFamily = f),
    bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f),
    labelMedium = labelMedium.copy(fontFamily = f),
    labelSmall = labelSmall.copy(fontFamily = f)
)

// Benar bila gaya Neo-brutal aktif; dipakai komponen yang perlu garis tebal dan bayangan keras.
val LocalBrutal = staticCompositionLocalOf { false }

@Composable
fun NetaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    brutal: Boolean = false,
    fontFamily: FontFamily? = null,
    content: @Composable () -> Unit
) {
    val scheme = when {
        brutal && darkTheme -> BrutalDark
        brutal -> BrutalLight
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    val baseTypography = if (brutal) BrutalTypography else DefaultTypography
    val typography = remember(baseTypography, fontFamily) {
        if (fontFamily != null) baseTypography.withFont(fontFamily) else baseTypography
    }
    CompositionLocalProvider(LocalBrutal provides brutal) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = if (brutal) BrutalShapes else DefaultShapes,
            typography = typography,
            content = content
        )
    }
}
