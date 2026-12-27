package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeMode

/** Single app-wide corner radius token (8dp) for cards, buttons, chips, fields, dialogs, sheets, nav bar, and icon badges. */
val HudCornerRadius = 8.dp
val HudShape = RoundedCornerShape(HudCornerRadius)
val HudShapes = Shapes(
    extraSmall = HudShape,
    small = HudShape,
    medium = HudShape,
    large = HudShape,
    extraLarge = HudShape
)

private val HudDarkColorScheme = darkColorScheme(
    primary = HudCyanPrimary,
    onPrimary = HudPrimaryPillText,
    primaryContainer = HudCyanContainer,
    onPrimaryContainer = HudTextPrimary,
    secondary = HudGreenAccent,
    onSecondary = HudPrimaryPillText,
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
    secondary = Color(0xFF059669),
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
    val ambientGlowBlue: Color,
    val ambientGlowPurple: Color,
    val ambientGlowTeal: Color,
    val glassSurfaceTop: Color,
    val glassSurfaceBottom: Color,
    val glassPanelTint: Color,
    val glassBorderHighlight: Color,
    val glassBorderShadow: Color,
    val glassTextPrimary: Color,
    val glassTextSecondary: Color,
    val navBarContainer: Color,
    val accentCyan: Color,
    val accentBlue: Color,
    val accentTeal: Color,
    val accentGreen: Color,
    val accentOrange: Color,
    val accentAmber: Color,
    val accentPurple: Color,
    val accentIndigo: Color,
    val accentIndigoEnd: Color,
    val primaryButtonTop: Color,
    val primaryButtonBottom: Color,
    val primaryButtonContent: Color
)

private val DarkGlassTokens = HudGlassThemeTokens(
    isDark = true,
    backdropBase = HudBackdropTop,
    backdropGlowTop = HudBackdropMid,
    backdropGlowBottom = HudBackdropBottom,
    ambientGlowBlue = HudGlowBlue,
    ambientGlowPurple = HudGlowPurple,
    ambientGlowTeal = HudGlowTeal,
    glassSurfaceTop = Color(0x28FFFFFF),
    glassSurfaceBottom = Color(0x0D182740),
    glassPanelTint = Color(0x700F1B2E),
    glassBorderHighlight = Color(0x4DFFFFFF),
    glassBorderShadow = Color(0x14FFFFFF),
    glassTextPrimary = HudTextPrimary,
    glassTextSecondary = HudTextSecondary,
    navBarContainer = Color(0xEB071221),
    accentCyan = HudCyanPrimary,
    accentBlue = HudIceBlue,
    accentTeal = HudWindTeal,
    accentGreen = HudGreenAccent,
    accentOrange = HudOrangeAccent,
    accentAmber = HudAmberGold,
    accentPurple = HudPurpleAccent,
    accentIndigo = HudIndigoSelected,
    accentIndigoEnd = HudIndigoSelectedEnd,
    primaryButtonTop = HudPrimaryPillTop,
    primaryButtonBottom = HudPrimaryPillBottom,
    primaryButtonContent = HudPrimaryPillText
)

private val LightGlassTokens = HudGlassThemeTokens(
    isDark = false,
    backdropBase = HudLightBackdropTop,
    backdropGlowTop = HudLightBackdropMid,
    backdropGlowBottom = HudLightBackdropBottom,
    ambientGlowBlue = Color(0xFFB3D9FA),
    ambientGlowPurple = Color(0xFFD9CCFA),
    ambientGlowTeal = Color(0xFFB8EAE6),
    glassSurfaceTop = Color(0xEBFFFFFF),
    glassSurfaceBottom = Color(0xCCEAF2FA),
    glassPanelTint = Color(0x88EBF3FA),
    glassBorderHighlight = Color(0xFFFFFFFF),
    glassBorderShadow = Color(0x240B192C),
    glassTextPrimary = HudLightTextPrimary,
    glassTextSecondary = HudLightTextSecondary,
    navBarContainer = Color(0xF0F1F6FC),
    accentCyan = Color(0xFF0284C7),
    accentBlue = Color(0xFF2563EB),
    accentTeal = Color(0xFF0D9488),
    accentGreen = Color(0xFF059669),
    accentOrange = Color(0xFFEA580C),
    accentAmber = Color(0xFFD97706),
    accentPurple = Color(0xFF7C3AED),
    accentIndigo = Color(0xFF4F46E5),
    accentIndigoEnd = Color(0xFF4338CA),
    primaryButtonTop = Color(0xFF0E3A5E),
    primaryButtonBottom = Color(0xFF08223A),
    primaryButtonContent = Color(0xFFF5F8FC)
)

val LocalHudGlassTokens = staticCompositionLocalOf { DarkGlassTokens }

@Composable
fun HudWidgetTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = themeMode == AppThemeMode.DARK
    val tokens = if (useDark) DarkGlassTokens else LightGlassTokens

    CompositionLocalProvider(LocalHudGlassTokens provides tokens) {
        MaterialTheme(
            colorScheme = if (useDark) HudDarkColorScheme else HudLightColorScheme,
            typography = Typography,
            shapes = HudShapes,
            content = content
        )
    }
}
