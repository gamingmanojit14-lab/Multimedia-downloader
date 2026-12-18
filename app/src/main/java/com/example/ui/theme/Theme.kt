package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.local.ThemeMode

data class MediaXExtendedColors(
    val accentCyan: Color,
    val healthy: Color,
    val warning: Color,
    val error: Color,
    val hairlineBorder: Color,
    val elevatedSurface: Color
)

val LocalMediaXColors = staticCompositionLocalOf {
    MediaXExtendedColors(
        accentCyan = TealCyan,
        healthy = EmeraldHealthy,
        warning = AmberWarning,
        error = CoralError,
        hairlineBorder = DarkOutline,
        elevatedSurface = DarkSurfaceElevated
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = ElectricIndigoDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1D2D57),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = TealCyan,
    onSecondary = Color(0xFF04262E),
    secondaryContainer = Color(0xFF113540),
    onSecondaryContainer = Color(0xFFB3F3FD),
    tertiary = EmeraldHealthy,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceElevated,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainer = DarkSurface,
    surfaceContainerLow = DarkBackground,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerHighest = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = CoralError,
    onError = Color.White,
    errorContainer = Color(0xFF3B1519),
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = ElectricIndigoLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E8FF),
    onPrimaryContainer = Color(0xFF0F2466),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFF059669),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainer = LightSurface,
    surfaceContainerLow = LightBackground,
    surfaceContainerHigh = LightSurfaceElevated,
    surfaceContainerHighest = LightSurfaceContainerHigh,
    outline = LightOutline,
    outlineVariant = LightOutline,
    error = CoralError,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

@Composable
fun MediaXTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme
    val extended = if (useDark) {
        MediaXExtendedColors(
            accentCyan = TealCyan,
            healthy = EmeraldHealthy,
            warning = AmberWarning,
            error = CoralError,
            hairlineBorder = DarkOutline,
            elevatedSurface = DarkSurfaceElevated
        )
    } else {
        MediaXExtendedColors(
            accentCyan = Color(0xFF0891B2),
            healthy = Color(0xFF059669),
            warning = Color(0xFFD97706),
            error = Color(0xFFDC2626),
            hairlineBorder = LightOutline,
            elevatedSurface = LightSurfaceElevated
        )
    }

    CompositionLocalProvider(LocalMediaXColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MediaXTypography,
            shapes = MediaXShapes,
            content = content
        )
    }
}
