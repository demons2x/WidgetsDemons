package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.model.AppThemeMode

private val HudDarkColorScheme = darkColorScheme(
    primary = HudCyanPrimary,
    onPrimary = HudSpaceBlack,
    primaryContainer = HudCyanContainer,
    onPrimaryContainer = HudTextPrimary,
    secondary = HudGreenAccent,
    onSecondary = HudSpaceBlack,
    tertiary = HudPurpleAccent,
    onTertiary = HudTextPrimary,
    background = HudSpaceBlack,
    onBackground = HudTextPrimary,
    surface = HudNavySurface,
    onSurface = HudTextPrimary,
    surfaceVariant = HudNavyVariant,
    onSurfaceVariant = HudTextSecondary,
    outline = HudBorderOutline
)

private val HudLightColorScheme = lightColorScheme(
    primary = HudLightPrimary,
    onPrimary = Color.White,
    primaryContainer = HudLightPrimaryContainer,
    onPrimaryContainer = HudLightTextPrimary,
    secondary = Color(0xFF16A34A),
    onSecondary = Color.White,
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    background = HudLightBackground,
    onBackground = HudLightTextPrimary,
    surface = HudLightSurface,
    onSurface = HudLightTextPrimary,
    surfaceVariant = HudLightSurfaceVariant,
    onSurfaceVariant = HudLightTextSecondary,
    outline = HudLightBorderOutline
)

@Immutable
data class HudGlassThemeTokens(
    val isDark: Boolean,
    val backdropBase: Color,
    val backdropGlowTop: Color,
    val backdropGlowBottom: Color,
    val glassSurfaceTop: Color,
    val glassSurfaceBottom: Color,
    val glassBorderHighlight: Color,
    val glassBorderShadow: Color,
    val glassTextPrimary: Color,
    val glassTextSecondary: Color,
    val accentCyan: Color,
    val accentGreen: Color,
    val accentOrange: Color,
    val accentPurple: Color
)

val LocalHudGlassTokens = staticCompositionLocalOf {
    HudGlassThemeTokens(
        isDark = true,
        backdropBase = HudSpaceBlack,
        backdropGlowTop = Color(0xFF0E0E11),
        backdropGlowBottom = Color(0xFF050507),
        glassSurfaceTop = Color(0x1EFFFFFF),
        glassSurfaceBottom = Color(0x0BFFFFFF),
        glassBorderHighlight = Color(0x4AFFFFFF),
        glassBorderShadow = Color(0x18FFFFFF),
        glassTextPrimary = HudTextPrimary,
        glassTextSecondary = HudTextSecondary,
        accentCyan = Color(0xFFF4F4F5),
        accentGreen = HudGreenAccent,
        accentOrange = HudOrangeAccent,
        accentPurple = HudPurpleAccent
    )
}

@Composable
fun HudWidgetTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = themeMode == AppThemeMode.DARK
    val tokens = if (useDark) {
        HudGlassThemeTokens(
            isDark = true,
            backdropBase = Color(0xFF000000),
            backdropGlowTop = Color(0xFF0E0E11),
            backdropGlowBottom = Color(0xFF050507),
            glassSurfaceTop = Color(0x1EFFFFFF),
            glassSurfaceBottom = Color(0x0BFFFFFF),
            glassBorderHighlight = Color(0x4AFFFFFF),
            glassBorderShadow = Color(0x18FFFFFF),
            glassTextPrimary = HudTextPrimary,
            glassTextSecondary = HudTextSecondary,
            accentCyan = Color(0xFFF4F4F5),
            accentGreen = HudGreenAccent,
            accentOrange = HudOrangeAccent,
            accentPurple = HudPurpleAccent
        )
    } else {
        HudGlassThemeTokens(
            isDark = false,
            backdropBase = Color(0xFFF5F5F7),
            backdropGlowTop = Color(0xFFFFFFFF),
            backdropGlowBottom = Color(0xFFECECEF),
            glassSurfaceTop = Color(0xECFFFFFF),
            glassSurfaceBottom = Color(0xC8F4F4F6),
            glassBorderHighlight = Color(0xFFFFFFFF),
            glassBorderShadow = Color(0x2409090B),
            glassTextPrimary = HudLightTextPrimary,
            glassTextSecondary = HudLightTextSecondary,
            accentCyan = Color(0xFF18181B),
            accentGreen = Color(0xFF16A34A),
            accentOrange = Color(0xFFEA580C),
            accentPurple = Color(0xFF7C3AED)
        )
    }

    CompositionLocalProvider(LocalHudGlassTokens provides tokens) {
        MaterialTheme(
            colorScheme = if (useDark) HudDarkColorScheme else HudLightColorScheme,
            typography = Typography,
            content = content
        )
    }
}
