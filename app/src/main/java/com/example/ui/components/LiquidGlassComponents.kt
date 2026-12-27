package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.WeatherEffectType
import com.example.ui.theme.HudCornerRadius
import com.example.ui.theme.LocalHudGlassTokens

/**
 * Static Deep-Navy Liquid Glass backdrop drawn ONCE via drawWithCache:
 * vertical gradient + 3 soft radial light pools (blue, purple, teal).
 * Zero blur, zero animation, zero per-frame allocation.
 */
@Composable
fun LiquidGlassBackdrop(
    weatherEffect: WeatherEffectType,
    isDay: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val blueAlpha = if (tokens.isDark) 0.40f else 0.48f
    val purpleAlpha = if (tokens.isDark) 0.30f else 0.34f
    val tealAlpha = if (tokens.isDark) 0.28f else 0.38f

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)

                val bgBrush = Brush.verticalGradient(
                    colors = listOf(
                        tokens.backdropBase,
                        tokens.backdropGlowTop,
                        tokens.backdropGlowBottom
                    )
                )
                val topBlueCenter = Offset(w * 0.72f, h * 0.08f)
                val topBlueRadius = w * 0.92f
                val topBlueBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.ambientGlowBlue.copy(alpha = blueAlpha),
                        Color.Transparent
                    ),
                    center = topBlueCenter,
                    radius = topBlueRadius
                )
                val midPurpleCenter = Offset(w * 0.92f, h * 0.46f)
                val midPurpleRadius = w * 0.78f
                val midPurpleBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.ambientGlowPurple.copy(alpha = purpleAlpha),
                        Color.Transparent
                    ),
                    center = midPurpleCenter,
                    radius = midPurpleRadius
                )
                val bottomTealCenter = Offset(w * 0.14f, h * 0.84f)
                val bottomTealRadius = w * 0.86f
                val bottomTealBrush = Brush.radialGradient(
                    colors = listOf(
                        tokens.ambientGlowTeal.copy(alpha = tealAlpha),
                        Color.Transparent
                    ),
                    center = bottomTealCenter,
                    radius = bottomTealRadius
                )

                onDrawBehind {
                    drawRect(brush = bgBrush)
                    drawCircle(brush = topBlueBrush, center = topBlueCenter, radius = topBlueRadius)
                    drawCircle(brush = midPurpleBrush, center = midPurpleCenter, radius = midPurpleRadius)
                    drawCircle(brush = bottomTealBrush, center = bottomTealCenter, radius = bottomTealRadius)
                }
            }
    ) {
        content()
    }
}

/**
 * Lightweight Liquid Glass card built strictly with cached Brush gradients,
 * translucent alpha layering, subtle corner radial glow, and 1dp gradient rim stroke.
 * No Modifier.blur, no RenderEffect, no heavy elevation shadows.
 */
@Composable
fun LiquidGlassSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = HudCornerRadius,
    accentColor: Color? = null,
    contentPadding: Dp = 10.dp,
    contentPaddingValues: PaddingValues? = null,
    strongTint: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val hasAccent = accentColor != null
    val effectiveAccent = accentColor ?: tokens.accentCyan
    val shape = RoundedCornerShape(cornerRadius)
    val paddingVals = contentPaddingValues ?: PaddingValues(contentPadding)

    val clickMod = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = if (hasAccent) effectiveAccent else Color.White),
            onClick = onClick
        )
    } else {
        Modifier
    }

    val cardModifier = modifier
        .clip(shape)
        .then(clickMod)
        .drawWithCache {
            val cr = cornerRadius.toPx()
            val corner = CornerRadius(cr, cr)
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val strokePx = 1.dp.toPx()
            val inset = strokePx * 0.5f
            val borderOffset = Offset(inset, inset)
            val borderSize = Size((w - strokePx).coerceAtLeast(1f), (h - strokePx).coerceAtLeast(1f))
            val innerCorner = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f))

            val baseFillBrush = Brush.verticalGradient(
                colors = listOf(
                    if (tokens.isDark) Color(0xCC17263A) else Color(0xEAFFFFFF),
                    if (tokens.isDark) Color(0xB80E1A2B) else Color(0xD6EFF5FC)
                ),
                startY = 0f,
                endY = h
            )
            val sheenBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (tokens.isDark) 0.13f else 0.55f),
                    Color.White.copy(alpha = if (tokens.isDark) 0.04f else 0.14f),
                    Color.Transparent
                ),
                start = Offset.Zero,
                end = Offset(w * 0.78f, h * 0.85f)
            )
            val glowAlpha = when {
                !hasAccent -> 0f
                strongTint -> if (tokens.isDark) 0.30f else 0.20f
                else -> if (tokens.isDark) 0.20f else 0.13f
            }
            val glowBrush = if (hasAccent) {
                Brush.radialGradient(
                    colors = listOf(
                        effectiveAccent.copy(alpha = glowAlpha),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.14f, h * 0.08f),
                    radius = maxOf(w, h) * 0.85f
                )
            } else {
                null
            }
            val tailGlowBrush = if (hasAccent && strongTint) {
                Brush.radialGradient(
                    colors = listOf(
                        effectiveAccent.copy(alpha = if (tokens.isDark) 0.16f else 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.92f, h * 0.95f),
                    radius = maxOf(w, h) * 0.65f
                )
            } else {
                null
            }

            val topBorderColor = if (hasAccent && strongTint) {
                effectiveAccent.copy(alpha = if (tokens.isDark) 0.68f else 0.55f)
            } else {
                Color.White.copy(alpha = if (tokens.isDark) 0.30f else 0.92f)
            }
            val midBorderColor = if (hasAccent && strongTint) {
                effectiveAccent.copy(alpha = if (tokens.isDark) 0.18f else 0.18f)
            } else {
                Color.White.copy(alpha = if (tokens.isDark) 0.06f else 0.30f)
            }
            val bottomBorderColor = if (hasAccent && strongTint) {
                effectiveAccent.copy(alpha = if (tokens.isDark) 0.42f else 0.35f)
            } else {
                Color.White.copy(alpha = if (tokens.isDark) 0.16f else 0.45f)
            }

            val rimBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0f to topBorderColor,
                    0.48f to midBorderColor,
                    1f to bottomBorderColor
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val rimStroke = Stroke(width = strokePx)

            onDrawBehind {
                drawRoundRect(brush = baseFillBrush, cornerRadius = corner)
                drawRoundRect(brush = sheenBrush, cornerRadius = corner)
                if (glowBrush != null) {
                    drawRoundRect(brush = glowBrush, cornerRadius = corner)
                }
                if (tailGlowBrush != null) {
                    drawRoundRect(brush = tailGlowBrush, cornerRadius = corner)
                }
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = borderOffset,
                    size = borderSize,
                    cornerRadius = innerCorner,
                    style = rimStroke
                )
            }
        }

    Column(
        modifier = cardModifier.padding(paddingVals),
        content = content
    )
}

/**
 * Luminous icy-white/sky-cyan primary pill button matching the mockups
 * ("Ghim ra màn hình (5x2)", "Làm mới"). One-shot press scale (<=150ms).
 */
@Composable
fun GlassPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = HudCornerRadius,
    startColor: Color? = null,
    endColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
    minHeight: Dp = 28.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "primary_btn_scale"
    )
    val cTop = startColor ?: tokens.primaryButtonTop
    val cBot = endColor ?: tokens.primaryButtonBottom
    val fg = contentColor ?: tokens.primaryButtonContent
    val rim = borderColor ?: Color.White.copy(alpha = if (tokens.isDark) 0.45f else 0.35f)
    val shape = RoundedCornerShape(cornerRadius)

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.55f
            }
            .heightIn(min = minHeight)
            .clip(shape)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val strokePx = 1.dp.toPx()
                val inset = strokePx * 0.5f
                val fillBrush = Brush.verticalGradient(colors = listOf(cTop, cBot))
                val rimStroke = Stroke(width = strokePx)
                val borderSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
                val innerCr = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f))
                onDrawBehind {
                    drawRoundRect(brush = fillBrush, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        color = rim,
                        topLeft = Offset(inset, inset),
                        size = borderSize,
                        cornerRadius = innerCr,
                        style = rimStroke
                    )
                }
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = fg.copy(alpha = 0.25f)),
                onClick = onClick
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(
                MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = fg
                )
            ) {
                content()
            }
        }
    }
}

/**
 * Translucent bordered glass secondary pill button matching the mockups
 * ("Đồng bộ", "Ngày", "7 ngày tới", "Chi tiết >").
 */
@Composable
fun GlassSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = HudCornerRadius,
    accentColor: Color? = null,
    active: Boolean = false,
    showActiveUnderline: Boolean = false,
    minHeight: Dp = 28.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "secondary_btn_scale"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val effectiveAccent = accentColor ?: tokens.accentCyan
    val fg = if (active && accentColor != null) accentColor else tokens.glassTextPrimary

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.50f
            }
            .heightIn(min = minHeight)
            .clip(shape)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val strokePx = 1.dp.toPx()
                val inset = strokePx * 0.5f
                val borderSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
                val innerCr = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f))
                val fillBrush = Brush.verticalGradient(
                    colors = if (active) {
                        listOf(
                            effectiveAccent.copy(alpha = if (tokens.isDark) 0.24f else 0.16f),
                            if (tokens.isDark) Color(0xCC122842) else Color(0xE8E2F2FD)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = if (tokens.isDark) 0.13f else 0.85f),
                            if (tokens.isDark) Color(0x88142235) else Color(0xCCE8F0F8)
                        )
                    }
                )
                val rimBrush = Brush.linearGradient(
                    colors = if (active) {
                        listOf(
                            effectiveAccent.copy(alpha = 0.82f),
                            effectiveAccent.copy(alpha = 0.28f),
                            effectiveAccent.copy(alpha = 0.65f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = if (tokens.isDark) 0.38f else 0.95f),
                            Color.White.copy(alpha = if (tokens.isDark) 0.10f else 0.32f),
                            Color.White.copy(alpha = if (tokens.isDark) 0.22f else 0.55f)
                        )
                    },
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                val underlineWidth = size.width * 0.28f
                val underlineStartX = (size.width - underlineWidth) * 0.5f
                val underlineY = size.height - 2.dp.toPx()

                onDrawBehind {
                    drawRoundRect(brush = fillBrush, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(inset, inset),
                        size = borderSize,
                        cornerRadius = innerCr,
                        style = Stroke(width = strokePx)
                    )
                    if (active && showActiveUnderline) {
                        drawRoundRect(
                            color = effectiveAccent,
                            topLeft = Offset(underlineStartX, underlineY),
                            size = Size(underlineWidth, 2.5.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = effectiveAccent.copy(alpha = 0.30f)),
                onClick = onClick
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides fg) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = fg
                    )
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * Compact square glass icon button (30dp default, 8dp corner radius token).
 */
@Composable
fun GlassCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentTint: Color? = null,
    visualSize: Dp = 30.dp,
    cornerRadius: Dp = HudCornerRadius,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val effectiveAccent = accentTint ?: Color.White
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(visualSize)
            .clip(shape)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val strokePx = 1.dp.toPx()
                val inset = strokePx * 0.5f
                val borderSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
                val innerCr = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f))
                val fill = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (tokens.isDark) 0.12f else 0.90f),
                        if (tokens.isDark) Color(0x88101E30) else Color(0xCCE2ECF6)
                    )
                )
                val rim = Brush.linearGradient(
                    colors = listOf(
                        effectiveAccent.copy(alpha = if (tokens.isDark) 0.36f else 0.45f),
                        Color.White.copy(alpha = if (tokens.isDark) 0.08f else 0.25f),
                        effectiveAccent.copy(alpha = if (tokens.isDark) 0.20f else 0.30f)
                    )
                )
                onDrawBehind {
                    drawRoundRect(brush = fill, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        brush = rim,
                        topLeft = Offset(inset, inset),
                        size = borderSize,
                        cornerRadius = innerCr,
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                indication = ripple(bounded = true, color = effectiveAccent.copy(alpha = 0.30f)),
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Sleek glass chip supporting neutral, accent-outlined,
 * and solid gradient active state. Default 8dp corner radius, compact 26dp height.
 */
@Composable
fun GlassPillChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = HudCornerRadius,
    selectedAccent: Color? = null,
    useSolidSelectedFill: Boolean = false,
    minHeight: Dp = 26.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val accent = selectedAccent ?: tokens.accentCyan
    val fg = when {
        selected && useSolidSelectedFill -> Color.White
        selected -> accent
        else -> tokens.glassTextPrimary.copy(alpha = if (tokens.isDark) 0.88f else 0.85f)
    }
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val strokePx = if (selected) 1.4.dp.toPx() else 1.dp.toPx()
                val inset = strokePx * 0.5f
                val borderSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
                val innerCr = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f))

                val fillBrush = when {
                    selected && useSolidSelectedFill -> Brush.linearGradient(
                        colors = listOf(accent, tokens.accentIndigoEnd),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                    selected -> Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = if (tokens.isDark) 0.24f else 0.16f),
                            accent.copy(alpha = if (tokens.isDark) 0.12f else 0.08f)
                        )
                    )
                    else -> Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (tokens.isDark) 0.10f else 0.78f),
                            if (tokens.isDark) Color(0x70162438) else Color(0xB8E5EFF8)
                        )
                    )
                }
                val borderBrush = when {
                    selected && useSolidSelectedFill -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.45f), accent.copy(alpha = 0.4f))
                    )
                    selected -> Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.65f))
                    )
                    else -> Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (tokens.isDark) 0.26f else 0.85f),
                            Color.White.copy(alpha = if (tokens.isDark) 0.08f else 0.25f)
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                }

                onDrawBehind {
                    drawRoundRect(brush = fillBrush, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        brush = borderBrush,
                        topLeft = Offset(inset, inset),
                        size = borderSize,
                        cornerRadius = innerCr,
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = accent.copy(alpha = 0.30f)),
                onClick = onClick
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides fg) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = fg
                    )
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * Gradient progress bar with translucent track and one-shot <=260ms value animation.
 */
@Composable
fun GlassProgressBar(
    progress: Float,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    val tokens = LocalHudGlassTokens.current
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "glass_progress"
    )
    val trackColor = if (tokens.isDark) Color.White.copy(alpha = 0.12f) else Color(0x1F0B192C)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .drawWithCache {
                val trackBrush = Brush.horizontalGradient(listOf(trackColor, trackColor))
                val fillBrush = Brush.horizontalGradient(listOf(startColor, endColor))
                val radius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                onDrawBehind {
                    drawRoundRect(brush = trackBrush, cornerRadius = radius)
                    val fillW = size.width * animatedProgress
                    if (fillW > 1f) {
                        drawRoundRect(
                            brush = fillBrush,
                            size = Size(fillW.coerceAtLeast(size.height).coerceAtMost(size.width), size.height),
                            cornerRadius = radius
                        )
                    }
                }
            }
    )
}

/**
 * Tinted rounded icon box used inside the 2x2 Home telemetry tiles.
 */
@Composable
fun GlassTintedIconBadge(
    accent: Color,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    cornerRadius: Dp = HudCornerRadius,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalHudGlassTokens.current
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val strokePx = 1.dp.toPx()
                val inset = strokePx * 0.5f
                val bg = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (tokens.isDark) 0.28f else 0.18f),
                        accent.copy(alpha = if (tokens.isDark) 0.12f else 0.08f)
                    )
                )
                val rim = accent.copy(alpha = if (tokens.isDark) 0.45f else 0.35f)
                onDrawBehind {
                    drawRoundRect(brush = bg, cornerRadius = CornerRadius(cr, cr))
                    drawRoundRect(
                        color = rim,
                        topLeft = Offset(inset, inset),
                        size = Size((this.size.width - strokePx).coerceAtLeast(1f), (this.size.height - strokePx).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius((cr - inset).coerceAtLeast(0f), (cr - inset).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

fun wmoCodeToVectorAndTint(code: Int, isDay: Boolean): Pair<ImageVector, Color> {
    val effect = WeatherEffectType.fromWmoCode(code, isDay)
    return when (effect) {
        WeatherEffectType.CLEAR_SKY -> Icons.Default.WbSunny to Color(0xFFF6B73C)
        WeatherEffectType.NIGHT_SKY -> Icons.Default.Brightness2 to Color(0xFFA5B4FC)
        WeatherEffectType.PARTLY_CLOUDY -> Icons.Default.FilterDrama to Color(0xFF7DD3FC)
        WeatherEffectType.CLOUDY -> Icons.Default.Cloud to Color(0xFFCBD5E1)
        WeatherEffectType.FOG -> Icons.Default.Grain to Color(0xFF94A3B8)
        WeatherEffectType.DRIZZLE, WeatherEffectType.RAIN, WeatherEffectType.HEAVY_RAIN ->
            Icons.Default.WaterDrop to Color(0xFF4DA3FF)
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
    val context = LocalContext.current
    val effect = WeatherEffectType.fromWmoCode(wmoCode, isDay)
    val resId = remember(context, wmoCode, isDay) {
        com.example.weather.WeatherIcons.drawableId(context, wmoCode, isDay)
    }
    if (resId != 0) {
        Image(
            painter = painterResource(id = resId),
            contentDescription = effect.displayName,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        val (vector, tint) = wmoCodeToVectorAndTint(wmoCode, isDay)
        androidx.compose.material3.Icon(
            imageVector = vector,
            contentDescription = effect.displayName,
            tint = tint,
            modifier = modifier
        )
    }
}
