package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FilterDrama
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.WeatherEffectType
import com.example.ui.theme.LocalHudGlassTokens

/**
 * Dynamic atmospheric Canvas backdrop supporting pure Black Dark Mode and crisp Light Mode
 * with subtle neutral Liquid Glass light refraction.
 */
@Composable
fun LiquidGlassBackdrop(
    weatherEffect: WeatherEffectType,
    isDay: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val primaryGlow = if (tokens.isDark) {
        Color.White.copy(alpha = 0.045f)
    } else {
        Color.White.copy(alpha = 0.80f)
    }
    val secondaryGlow = if (tokens.isDark) {
        Color(0xFFA1A1AA).copy(alpha = 0.03f)
    } else {
        Color(0xFFE4E4E7).copy(alpha = 0.55f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val bgBrush = Brush.verticalGradient(
                    colors = listOf(
                        tokens.backdropBase,
                        tokens.backdropGlowTop,
                        tokens.backdropGlowBottom
                    )
                )
                val primaryCenter = Offset(size.width * 0.85f, size.height * 0.14f)
                val primaryRadius = (size.width * 0.72f).coerceAtLeast(1f)
                val primaryBrush = Brush.radialGradient(
                    colors = listOf(primaryGlow, Color.Transparent),
                    center = primaryCenter,
                    radius = primaryRadius
                )
                val secondaryCenter = Offset(size.width * 0.12f, size.height * 0.78f)
                val secondaryRadius = (size.width * 0.65f).coerceAtLeast(1f)
                val secondaryBrush = Brush.radialGradient(
                    colors = listOf(secondaryGlow, Color.Transparent),
                    center = secondaryCenter,
                    radius = secondaryRadius
                )
                onDrawBehind {
                    drawRect(brush = bgBrush)
                    drawCircle(brush = primaryBrush, center = primaryCenter, radius = primaryRadius)
                    drawCircle(brush = secondaryBrush, center = secondaryCenter, radius = secondaryRadius)
                }
            }
    ) {
        content()
    }
}

/**
 * Multi-layer procedural Liquid Glass container drawn directly with cached Compose Canvas brushes:
 * refractive translucent gradient body, crisp specular rim, and soft upper catchlight reflection.
 */
@Composable
fun LiquidGlassSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    accentColor: Color? = null,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val effectiveAccent = accentColor ?: tokens.accentCyan
    val isNeutralAccent = effectiveAccent == tokens.accentCyan
    val shape = RoundedCornerShape(cornerRadius)

    val baseMod = modifier
        .clip(shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .drawWithCache {
            val cr = cornerRadius.toPx()
            val corner = CornerRadius(cr, cr)
            val w = size.width
            val h = size.height

            val bodyBrush = Brush.linearGradient(
                colors = listOf(
                    tokens.glassSurfaceTop,
                    tokens.glassSurfaceBottom
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val accentBrush = if (!isNeutralAccent) {
                Brush.radialGradient(
                    colors = listOf(
                        effectiveAccent.copy(alpha = if (tokens.isDark) 0.10f else 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.15f, 0f),
                    radius = (w * 0.85f).coerceAtLeast(1f)
                )
            } else {
                null
            }
            val bevelStroke = Stroke(width = 6.dp.toPx())
            val bevelBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = if (tokens.isDark) 0.16f else 0.36f),
                    0.18f to Color.Black.copy(alpha = if (tokens.isDark) 0.22f else 0.07f),
                    0.50f to Color.Black.copy(alpha = if (tokens.isDark) 0.28f else 0.09f),
                    0.82f to Color.Black.copy(alpha = if (tokens.isDark) 0.22f else 0.07f),
                    1f to Color.White.copy(alpha = if (tokens.isDark) 0.14f else 0.32f)
                ),
                startY = 0f,
                endY = h
            )
            val diagMainStroke = Stroke(width = 2.dp.toPx())
            val diagMainBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = if (tokens.isDark) 0.52f else 0.82f),
                    0.22f to Color.Transparent,
                    0.78f to Color.Transparent,
                    1f to Color.White.copy(alpha = if (tokens.isDark) 0.44f else 0.72f)
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val diagCrossStroke = Stroke(width = 1.6.dp.toPx())
            val diagCrossBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = if (tokens.isDark) 0.36f else 0.62f),
                    0.20f to Color.Transparent,
                    0.80f to Color.Transparent,
                    1f to Color.White.copy(alpha = if (tokens.isDark) 0.32f else 0.56f)
                ),
                start = Offset(w, 0f),
                end = Offset(0f, h)
            )
            val midRimColor = if (isNeutralAccent) {
                Color.White.copy(alpha = if (tokens.isDark) 0.14f else 0.28f)
            } else {
                effectiveAccent.copy(alpha = 0.40f)
            }
            val rimStroke = Stroke(width = 1.25.dp.toPx())
            val rimBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = if (tokens.isDark) 0.56f else 0.88f),
                    0.18f to tokens.glassBorderHighlight,
                    0.50f to midRimColor,
                    0.82f to tokens.glassBorderShadow,
                    1f to Color.White.copy(alpha = if (tokens.isDark) 0.50f else 0.80f)
                ),
                startY = 0f,
                endY = h
            )

            onDrawBehind {
                // 1. Crystal-clear translucent glass body
                drawRoundRect(brush = bodyBrush, cornerRadius = corner)
                // 2. Subtle directional tint for semantic metric cards only
                if (accentBrush != null) {
                    drawRoundRect(brush = accentBrush, cornerRadius = corner)
                }
                // 3. Soft inner refractive glass-thickness bevel wrapping smoothly around all corners
                drawRoundRect(brush = bevelBrush, cornerRadius = corner, style = bevelStroke)
                // 4. Tight diagonal corner catchlight arcs hugging rounded curves
                drawRoundRect(brush = diagMainBrush, cornerRadius = corner, style = diagMainStroke)
                drawRoundRect(brush = diagCrossBrush, cornerRadius = corner, style = diagCrossStroke)
                // 5. Crisp top/bottom bright specular hairline rim (soft translucent vertical sides)
                drawRoundRect(brush = rimBrush, cornerRadius = corner, style = rimStroke)
            }
        }

    Column(
        modifier = baseMod.padding(contentPadding),
        content = content
    )
}

fun wmoCodeToVectorAndTint(code: Int, isDay: Boolean): Pair<ImageVector, Color> {
    val effect = WeatherEffectType.fromWmoCode(code, isDay)
    return when (effect) {
        WeatherEffectType.CLEAR_SKY -> Icons.Default.WbSunny to Color(0xFFFBBF24)
        WeatherEffectType.NIGHT_SKY -> Icons.Default.Brightness2 to Color(0xFFA5B4FC)
        WeatherEffectType.PARTLY_CLOUDY -> Icons.Default.FilterDrama to Color(0xFF7DD3FC)
        WeatherEffectType.CLOUDY -> Icons.Default.Cloud to Color(0xFFCBD5E1)
        WeatherEffectType.FOG -> Icons.Default.Grain to Color(0xFF94A3B8)
        WeatherEffectType.DRIZZLE, WeatherEffectType.RAIN, WeatherEffectType.HEAVY_RAIN ->
            Icons.Default.WaterDrop to Color(0xFF38BDF8)
        WeatherEffectType.THUNDERSTORM -> Icons.Default.FlashOn to Color(0xFFFACC15)
        WeatherEffectType.SNOW -> Icons.Default.AcUnit to Color(0xFFE0F2FE)
    }
}

fun weatherEffectToDrawableRes(effect: WeatherEffectType, isDay: Boolean): Int {
    val effectiveDay = if (effect == WeatherEffectType.NIGHT_SKY) false else isDay
    return com.example.weather.HtcWeatherAssets.iconResIdFor(effect, effectiveDay)
}

@Composable
fun WmoWeatherIcon(
    wmoCode: Int,
    isDay: Boolean,
    modifier: Modifier = Modifier
) {
    val effect = WeatherEffectType.fromWmoCode(wmoCode, isDay)
    val resId = weatherEffectToDrawableRes(effect, isDay)
    Image(
        painter = painterResource(id = resId),
        contentDescription = effect.displayName,
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}
