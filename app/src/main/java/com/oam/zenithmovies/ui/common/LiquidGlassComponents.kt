package com.oam.zenithmovies.ui.common

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import com.oam.zenithmovies.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.theme.ZenithTheme
import compose.icons.TablerIcons
import compose.icons.tablericons.Search
import compose.icons.tablericons.X
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val DefaultDarkFallbackBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.36f),
        Color.White.copy(alpha = 0.10f),
        Color.White.copy(alpha = 0.22f)
    )
)

private val DefaultLightFallbackBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.Black.copy(alpha = 0.08f),
        Color.Black.copy(alpha = 0.14f)
    )
)

/**
 * Shared iOS 26 Liquid Glass surface modifier backed by [Backdrop].
 *
 * Applies live backdrop blur (`API 31+`), AGSL optical lens refraction + chromatic dispersion
 * + directional specular rim highlight (`API 33+`), and crisp translucent fallbacks down to `API 24`.
 */
@Composable
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop,
    shape: Shape,
    blurRadius: Dp = 12.dp,
    refractionHeight: Dp = 10.dp,
    refractionAmount: Dp = 22.dp,
    surfaceTint: Color = Color(0xFF14151E).copy(alpha = 0.44f),
    fallbackTint: Color = Color(0xFF14151C).copy(alpha = 0.86f),
    highlightAlpha: Float = 0.58f,
    shadowRadius: Dp = 14.dp,
    shadowAlpha: Float = 0.48f,
    innerShadowColor: Color = Color.Transparent,
    innerShadowRadius: Dp = 10.dp,
    borderWidth: Dp = 0.85.dp,
    chromaticAberration: Boolean = true,
    depthEffect: Boolean = true
): Modifier {
    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val useLiquidGlass = zenithColors.liquidGlassEnabled
    val blurScale = lerp(0f, 1.85f, zenithColors.blurAmount.coerceIn(0f, 1f))
    val glassStrength = zenithColors.glassEffectAmount.coerceIn(0f, 1f)
    val lensScale = lerp(0.12f, 1.45f, glassStrength)
    val highlightScale = lerp(0.12f, 1.35f, glassStrength)
    val effectiveBlurRadius = (blurRadius * blurScale).coerceIn(0.dp, 42.dp)
    val effectiveShadowAlpha = if (isDark) shadowAlpha else (shadowAlpha * 0.36f)
    val effectiveHighlightAlpha = (if (isDark) highlightAlpha else (highlightAlpha * 0.85f)) * highlightScale

    if (zenithColors.performanceMode) {
        // Low-end device Performance Mode: flat crisp surface, zero GPU blur or offscreen shader passes
        return this
            .clip(shape)
            .background(fallbackTint, shape)
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(
                        width = borderWidth,
                        color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            )
    }

    if (!useLiquidGlass) {
        // Battery & performance matte blur mode: lightweight frosted blur scaled cleanly by blurAmount
        val matteBlurRadius = (blurRadius * blurScale * 0.80f).coerceIn(0.dp, 28.dp)
        val matteSurfaceTint = androidx.compose.ui.graphics.lerp(
            surfaceTint,
            fallbackTint,
            0.48f
        )
        return this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    if (isApi31Plus && matteBlurRadius > 0.5.dp) {
                        blur(matteBlurRadius.toPx())
                    }
                },
                highlight = { null },
                shadow = {
                    if (shadowRadius > 0.dp && effectiveShadowAlpha > 0f) {
                        Shadow(
                            radius = (shadowRadius * 0.65f),
                            offset = DpOffset(0.dp, 3.dp),
                            color = Color.Black.copy(alpha = effectiveShadowAlpha * 0.7f)
                        )
                    } else {
                        null
                    }
                },
                innerShadow = { null },
                onDrawSurface = {
                    drawRect(if (isApi31Plus) matteSurfaceTint else fallbackTint)
                }
            )
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(
                        width = borderWidth,
                        color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            )
    }

    return this
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (glassStrength >= 0.18f) {
                    vibrancy()
                }
                if (effectiveBlurRadius > 0.5.dp) {
                    blur(effectiveBlurRadius.toPx())
                }
                lens(
                    refractionHeight = (refractionHeight * lensScale).toPx(),
                    refractionAmount = (refractionAmount * lensScale).toPx(),
                    depthEffect = depthEffect && glassStrength >= 0.15f,
                    chromaticAberration = chromaticAberration && glassStrength >= 0.28f
                )
            },
            highlight = {
                if (isApi33Plus && effectiveHighlightAlpha > 0f) {
                    Highlight(
                        width = borderWidth,
                        blurRadius = 1.dp,
                        alpha = effectiveHighlightAlpha,
                        style = HighlightStyle.Default
                    )
                } else {
                    null
                }
            },
            shadow = {
                if (shadowRadius > 0.dp && effectiveShadowAlpha > 0f) {
                    Shadow(
                        radius = shadowRadius,
                        offset = DpOffset(0.dp, 4.dp),
                        color = Color.Black.copy(alpha = effectiveShadowAlpha)
                    )
                } else {
                    null
                }
            },
            innerShadow = {
                if (innerShadowColor.alpha > 0f) {
                    InnerShadow(
                        radius = innerShadowRadius,
                        offset = DpOffset.Zero,
                        color = innerShadowColor
                    )
                } else {
                    null
                }
            },
            onDrawSurface = {
                drawRect(if (isApi31Plus) surfaceTint else fallbackTint)
            }
        )
        .then(
            if (!isApi33Plus && borderWidth > 0.dp) {
                Modifier.border(
                    borderWidth,
                    if (isDark) DefaultDarkFallbackBorderBrush else DefaultLightFallbackBorderBrush,
                    shape
                )
            } else if (!isDark && borderWidth > 0.dp) {
                Modifier.border(0.65.dp, Color.Black.copy(alpha = 0.08f), shape)
            } else {
                Modifier
            }
        )
}

/**
 * Floating circular Liquid Glass icon button (Back, Download, Info badges over posters).
 */
@Composable
fun LiquidGlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    backdrop: Backdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    iconSize: Dp = 22.dp,
    tint: Color = ZenithTheme.colors.textPrimary,
    surfaceTint: Color = ZenithTheme.colors.glassSurfaceTint,
    fallbackTint: Color = ZenithTheme.colors.glassFallbackTint
) {
    val isDark = ZenithTheme.colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "GlassCircleButtonScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = CircleShape,
                blurRadius = 10.dp,
                refractionHeight = 9.dp,
                refractionAmount = 20.dp,
                surfaceTint = surfaceTint,
                fallbackTint = fallbackTint,
                highlightAlpha = 0.65f,
                shadowRadius = 12.dp,
                shadowAlpha = 0.45f,
                innerShadowColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.05f)
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Non-interactive circular Liquid Glass badge (for center Play badges inside clickable poster cards).
 */
@Composable
fun LiquidGlassCircleBadge(
    icon: ImageVector,
    contentDescription: String?,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 18.dp,
    tint: Color = Color.White
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = CircleShape,
                blurRadius = 8.dp,
                refractionHeight = 8.dp,
                refractionAmount = 18.dp,
                surfaceTint = Color(0xFF161822).copy(alpha = 0.40f),
                fallbackTint = Color(0xFF161822).copy(alpha = 0.80f),
                highlightAlpha = 0.68f,
                shadowRadius = 10.dp,
                shadowAlpha = 0.48f,
                innerShadowColor = Color.White.copy(alpha = 0.18f)
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Pill / capsule Liquid Glass action button for primary "Play" / "Resume" and dark glass actions.
 */
@Composable
fun LiquidGlassPillButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    isPrimaryGlass: Boolean = true,
    surfaceTint: Color = when {
        ZenithTheme.colors.isDark && isPrimaryGlass -> Color.White.copy(alpha = 0.24f)
        ZenithTheme.colors.isDark -> Color(0xFF1C1E2B).copy(alpha = 0.56f)
        isPrimaryGlass -> ZenithTheme.colors.accent.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.88f)
    },
    fallbackTint: Color = when {
        ZenithTheme.colors.isDark && isPrimaryGlass -> Color.White.copy(alpha = 0.26f)
        ZenithTheme.colors.isDark -> Color(0xFF1E202C).copy(alpha = 0.90f)
        isPrimaryGlass -> ZenithTheme.colors.accent
        else -> Color(0xFFFAFBFD).copy(alpha = 0.96f)
    },
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 11.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 480f),
        label = "GlassPillScale"
    )

    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = shape,
                blurRadius = 12.dp,
                refractionHeight = 9.dp,
                refractionAmount = 20.dp,
                surfaceTint = surfaceTint,
                fallbackTint = fallbackTint,
                highlightAlpha = if (isPrimaryGlass) 0.78f else 0.55f,
                shadowRadius = 14.dp,
                shadowAlpha = 0.42f,
                innerShadowColor = if (isPrimaryGlass) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f)
            )
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Floating iOS 26 Liquid Glass search capsule used on Movies and TV Shows screens.
 */
@Composable
fun LiquidGlassSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val searchShape = remember { RoundedCornerShape(24.dp) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = searchShape,
                blurRadius = 14.dp,
                refractionHeight = 10.dp,
                refractionAmount = 22.dp,
                surfaceTint = zenithColors.glassSurfaceTint,
                fallbackTint = zenithColors.glassFallbackTint,
                highlightAlpha = if (isDark) 0.62f else 0.45f,
                shadowRadius = 14.dp,
                shadowAlpha = 0.45f,
                innerShadowColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.04f)
            )
            .padding(horizontal = 14.dp)
    ) {
        Icon(
            imageVector = TablerIcons.Search,
            contentDescription = "Search",
            tint = zenithColors.textPrimary.copy(alpha = 0.85f),
            modifier = Modifier.size(19.dp)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    color = zenithColors.textSecondary,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = zenithColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(zenithColors.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (query.isNotEmpty()) {
            IconButton(
                onClick = {
                    ZenithHaptics.tick(context)
                    onQueryChange("")
                },
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = TablerIcons.X,
                    contentDescription = "Clear search",
                    tint = zenithColors.textPrimary.copy(alpha = 0.82f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Horizontal genre chip bar with a sliding, resizing iOS 26 Liquid Glass droplet capsule
 * that glides smoothly between variable-width chips and refracts the content behind it.
 */
@Composable
fun LiquidGlassFilterChipBar(
    labels: List<String>,
    selectedIndex: Int,
    backdrop: LayerBackdrop,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val chipBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val panelBackdrop = rememberLayerBackdrop()
    val chipsRowBackdrop = rememberLayerBackdrop()
    val dropletBackdrop = rememberCombinedBackdrop(panelBackdrop, chipsRowBackdrop)
    val pillShape = remember { RoundedCornerShape(20.dp) }
    val dockShape = remember { RoundedCornerShape(24.dp) }

    val safeSelected = selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    val targetBounds = chipBounds[safeSelected]

    val animatedLeftPx = remember { Animatable(0f) }
    val animatedWidthPx = remember { Animatable(0f) }

    LaunchedEffect(safeSelected, targetBounds) {
        if (targetBounds != null) {
            val (targetLeft, targetWidth) = targetBounds
            if (animatedWidthPx.value <= 0f) {
                animatedLeftPx.snapTo(targetLeft)
                animatedWidthPx.snapTo(targetWidth)
            } else {
                launch {
                    animatedLeftPx.animateTo(
                        targetValue = targetLeft,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = 380f
                        )
                    )
                }
                launch {
                    animatedWidthPx.animateTo(
                        targetValue = targetWidth,
                        animationSpec = spring(
                            dampingRatio = 0.74f,
                            stiffness = 400f
                        )
                    )
                }
            }
        }
    }

    // Smoothly scroll selected chip comfortably into view
    LaunchedEffect(safeSelected, targetBounds) {
        if (targetBounds != null) {
            val targetScroll = (targetBounds.first - with(density) { 48.dp.toPx() })
                .roundToInt()
                .coerceAtLeast(0)
            scrollState.animateScrollTo(targetScroll)
        }
    }

    val zenithColors = ZenithTheme.colors
    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val activeChipAccent = zenithColors.accent
    val fallbackRedBorder = remember(activeChipAccent) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.45f),
                activeChipAccent.copy(alpha = 0.35f)
            )
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(42.dp)
    ) {
        // Outer translucent glass dock behind all filter chips
        Box(
            modifier = Modifier
                .matchParentSize()
                .layerBackdrop(panelBackdrop)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = dockShape,
                    blurRadius = 12.dp,
                    refractionHeight = 8.dp,
                    refractionAmount = 18.dp,
                    surfaceTint = zenithColors.glassSurfaceTint,
                    fallbackTint = zenithColors.glassFallbackTint,
                    highlightAlpha = 0.52f,
                    shadowRadius = 10.dp,
                    shadowAlpha = 0.40f
                )
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(dockShape)
                .horizontalScroll(scrollState)
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            val motionStrength = if (targetBounds != null && animatedWidthPx.value > 0f) {
                (abs(animatedLeftPx.velocity) / 1200f).coerceIn(0f, 1f)
            } else {
                0f
            }

            // Sliding Liquid Glass / Matte Pill indicator drawn BELOW text labels so labels are always crystal clear
            if (animatedWidthPx.value > 0f) {
                if (!zenithColors.liquidGlassEnabled) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(animatedLeftPx.value.roundToInt(), 0) }
                            .width(with(density) { animatedWidthPx.value.toDp() })
                            .height(34.dp)
                            .clip(pillShape)
                            .background(activeChipAccent.copy(alpha = 0.90f))
                            .border(0.85.dp, Color.White.copy(alpha = 0.25f), pillShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(animatedLeftPx.value.roundToInt(), 0) }
                            .width(with(density) { animatedWidthPx.value.toDp() })
                            .height(34.dp)
                            .drawBackdrop(
                                backdrop = panelBackdrop,
                                shape = { pillShape },
                                effects = {
                                    if (motionStrength > 0.03f) {
                                        blur(0.4f.dp.toPx() * motionStrength)
                                    }
                                    lens(
                                        refractionHeight = lerp(7f, 13f, motionStrength).dp.toPx(),
                                        refractionAmount = lerp(15f, 26f, motionStrength).dp.toPx(),
                                        depthEffect = true,
                                        chromaticAberration = true
                                    )
                                },
                                highlight = {
                                    if (isApi33Plus) {
                                        Highlight(
                                            width = 0.85.dp,
                                            blurRadius = 1.dp,
                                            alpha = lerp(0.70f, 0.92f, motionStrength),
                                            style = HighlightStyle.Default
                                        )
                                    } else {
                                        null
                                    }
                                },
                                innerShadow = {
                                    InnerShadow(
                                        radius = 10.dp,
                                        offset = DpOffset.Zero,
                                        color = Color.White.copy(alpha = lerp(0.18f, 0.30f, motionStrength))
                                    )
                                },
                                layerBlock = {
                                    val boost = 1f + 0.07f * motionStrength
                                    scaleX = boost + motionStrength * 0.08f
                                    scaleY = boost
                                },
                                onDrawSurface = {
                                    val alpha = if (isApi31Plus) {
                                        lerp(0.72f, 0.56f, motionStrength)
                                    } else {
                                        lerp(0.86f, 0.68f, motionStrength)
                                    }
                                    drawRect(activeChipAccent.copy(alpha = alpha))
                                }
                            )
                            .then(
                                if (!isApi33Plus) {
                                    Modifier.border(0.85.dp, fallbackRedBorder, pillShape)
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            }

            // Text labels ALWAYS rendered cleanly on TOP of the sliding accent/glass indicator
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.zIndex(1f)
            ) {
                labels.forEachIndexed { index, label ->
                    val isSelected = index == safeSelected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) zenithColors.onAccent else zenithColors.textSecondary,
                        animationSpec = tween(durationMillis = 180),
                        label = "FilterChipTextColor"
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(34.dp)
                            .onGloballyPositioned { coords ->
                                chipBounds[index] =
                                    coords.positionInParent().x to coords.size.width.toFloat()
                            }
                            .clip(pillShape)
                            .clickable {
                                ZenithHaptics.tick(context)
                                onSelected(index)
                            }
                            .padding(horizontal = 14.dp)
                    ) {
                        Text(
                            text = label,
                            color = textColor,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dark background container providing a full-bounds [LayerBackdrop] to sibling glass components
 * inside scrollable feeds or modal bars where self-capturing a parent feed would cycle.
 */
@Composable
fun LiquidGlassDarkCanvas(
    modifier: Modifier = Modifier,
    color: Color = ZenithTheme.colors.background,
    content: @Composable (backdrop: LayerBackdrop) -> Unit
) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .layerBackdrop(backdrop)
                .background(color)
        )
        content(backdrop)
    }
}

/**
 * Full-screen Liquid Glass modal overlay capturing the live scene [backdrop] behind an animated
 * spring-scaled card, providing a separate [LayerBackdrop] of the blurred panel surface to
 * nested child glass controls without self-capture cycles.
 */
@Composable
fun LiquidGlassModalOverlay(
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    scrimAlpha: Float = 0.56f,
    overlayPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    blurRadius: Dp = 24.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 28.dp,
    surfaceTint: Color = ZenithTheme.colors.glassModalTint,
    fallbackTint: Color = ZenithTheme.colors.glassModalFallbackTint,
    highlightAlpha: Float = 0.68f,
    shadowRadius: Dp = 28.dp,
    shadowAlpha: Float = 0.64f,
    innerShadowColor: Color = if (ZenithTheme.colors.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.05f),
    cardModifier: Modifier = Modifier,
    content: @Composable (innerBackdrop: LayerBackdrop) -> Unit
) {
    val zenithColors = ZenithTheme.colors
    if (backdrop != null) {
        BackHandler(enabled = true, onBack = onDismiss)

        val enterAlpha = remember { Animatable(0f) }
        val enterScale = remember { Animatable(0.93f) }
        LaunchedEffect(Unit) {
            launch {
                enterAlpha.animateTo(1f, animationSpec = tween(durationMillis = 220))
            }
            launch {
                enterScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(
                    if (zenithColors.isDark) {
                        Color.Black.copy(alpha = scrimAlpha * enterAlpha.value)
                    } else {
                        zenithColors.dialogScrim.copy(alpha = (scrimAlpha * 0.62f) * enterAlpha.value)
                    }
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .displayCutoutPadding()
                .padding(overlayPadding),
            contentAlignment = Alignment.Center
        ) {
            GlassModalCardBody(
                outerBackdrop = backdrop,
                shape = shape,
                blurRadius = blurRadius,
                refractionHeight = refractionHeight,
                refractionAmount = refractionAmount,
                surfaceTint = surfaceTint,
                fallbackTint = fallbackTint,
                highlightAlpha = highlightAlpha,
                shadowRadius = shadowRadius,
                shadowAlpha = shadowAlpha,
                innerShadowColor = innerShadowColor,
                modifier = cardModifier
                    .graphicsLayer {
                        alpha = enterAlpha.value
                        scaleX = enterScale.value
                        scaleY = enterScale.value
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                content = content
            )
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            LiquidGlassDarkCanvas(
                color = if (zenithColors.isDark) Color(0xFF0E0F16) else zenithColors.surface,
                modifier = cardModifier.clip(shape)
            ) { fallbackBackdrop ->
                GlassModalCardBody(
                    outerBackdrop = fallbackBackdrop,
                    shape = shape,
                    blurRadius = blurRadius,
                    refractionHeight = refractionHeight,
                    refractionAmount = refractionAmount,
                    surfaceTint = surfaceTint,
                    fallbackTint = fallbackTint,
                    highlightAlpha = highlightAlpha,
                    shadowRadius = shadowRadius,
                    shadowAlpha = shadowAlpha,
                    innerShadowColor = innerShadowColor,
                    modifier = Modifier.fillMaxWidth(),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun GlassModalCardBody(
    outerBackdrop: LayerBackdrop,
    shape: Shape,
    blurRadius: Dp,
    refractionHeight: Dp,
    refractionAmount: Dp,
    surfaceTint: Color,
    fallbackTint: Color,
    highlightAlpha: Float,
    shadowRadius: Dp,
    shadowAlpha: Float,
    innerShadowColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable (innerBackdrop: LayerBackdrop) -> Unit
) {
    val cardSurfaceBackdrop = rememberLayerBackdrop()
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .layerBackdrop(cardSurfaceBackdrop)
                .liquidGlassSurface(
                    backdrop = outerBackdrop,
                    shape = shape,
                    blurRadius = blurRadius,
                    refractionHeight = refractionHeight,
                    refractionAmount = refractionAmount,
                    surfaceTint = surfaceTint,
                    fallbackTint = fallbackTint,
                    highlightAlpha = highlightAlpha,
                    shadowRadius = shadowRadius,
                    shadowAlpha = shadowAlpha,
                    innerShadowColor = innerShadowColor
                )
        )
        content(cardSurfaceBackdrop)
    }
}

/**
 * Reusable inner Liquid Glass card / chip / selectable row inside a player modal surface.
 */
@Composable
fun LiquidGlassCardItem(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    isSelected: Boolean = false,
    accentColor: Color = ZenithTheme.colors.accent,
    selectedTint: Color = if (ZenithTheme.colors.isDark) {
        androidx.compose.ui.graphics.lerp(accentColor, Color(0xFF14151E), 0.72f).copy(alpha = 0.56f)
    } else {
        androidx.compose.ui.graphics.lerp(accentColor, Color.White, 0.84f).copy(alpha = 0.90f)
    },
    defaultTint: Color = if (ZenithTheme.colors.isDark) {
        Color(0xFF1A1C28).copy(alpha = 0.44f)
    } else {
        ZenithTheme.colors.glassSurfaceTint
    },
    selectedBorderColor: Color = accentColor.copy(alpha = 0.85f),
    defaultBorderColor: Color = if (ZenithTheme.colors.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFFD5DCEB)
    },
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = ZenithTheme.colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 480f),
        label = "GlassCardItemScale"
    )
    val resolvedFallbackTint = when {
        isDark && isSelected -> selectedTint.copy(alpha = 0.90f)
        isDark -> Color(0xFF1A1C28).copy(alpha = 0.86f)
        isSelected -> androidx.compose.ui.graphics.lerp(accentColor, Color(0xFFF6F8FC), 0.86f).copy(alpha = 0.94f)
        else -> ZenithTheme.colors.glassFallbackTint
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                if (onClick != null) {
                    scaleX = pressScale
                    scaleY = pressScale
                }
            }
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = shape,
                blurRadius = 9.dp,
                refractionHeight = 6.dp,
                refractionAmount = 13.dp,
                surfaceTint = if (isSelected) selectedTint else defaultTint,
                fallbackTint = resolvedFallbackTint,
                highlightAlpha = if (isSelected) 0.76f else if (isDark) 0.40f else 0.55f,
                shadowRadius = 0.dp,
                shadowAlpha = 0f,
                innerShadowColor = when {
                    !isDark -> Color.White.copy(alpha = 0.55f)
                    isSelected -> Color.White.copy(alpha = 0.20f)
                    else -> Color.White.copy(alpha = 0.06f)
                }
            )
            .border(
                BorderStroke(
                    width = if (isSelected) 1.25.dp else 0.85.dp,
                    color = if (isSelected) selectedBorderColor else defaultBorderColor
                ),
                shape = shape
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        content = content
    )
}

@Composable
fun WatchTrailerPillButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
    label: String = "Watch Trailer",
    modifier: Modifier = Modifier
) {
    val contentTint = ZenithTheme.colors.textPrimary
    LiquidGlassPillButton(
        backdrop = backdrop,
        onClick = onClick,
        isPrimaryGlass = false,
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(48.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_youtube_red),
            contentDescription = label,
            modifier = Modifier.size(width = 24.dp, height = 17.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = contentTint,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Rounded floating capsule pill header used across top-level tabs (Movies, TV Shows, Downloads, Settings).
 */
@Composable
fun ScreenHeaderPill(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 22.sp,
    backdrop: Backdrop? = null
) {
    val zenithColors = ZenithTheme.colors
    val pillShape = RoundedCornerShape(50)
    val glassSurfaceModifier = if (backdrop != null) {
        Modifier.liquidGlassSurface(
            backdrop = backdrop,
            shape = pillShape,
            blurRadius = 14.dp,
            refractionHeight = 9.dp,
            refractionAmount = 20.dp,
            surfaceTint = zenithColors.glassSurfaceTint,
            fallbackTint = zenithColors.glassFallbackTint,
            highlightAlpha = if (zenithColors.isDark) 0.62f else 0.52f,
            shadowRadius = if (zenithColors.isDark) 12.dp else 8.dp,
            shadowAlpha = if (zenithColors.isDark) 0.40f else 0.16f,
            innerShadowColor = if (zenithColors.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.45f)
        )
    } else {
        Modifier
            .then(
                if (zenithColors.isDark) {
                    Modifier
                } else {
                    Modifier.shadow(
                        elevation = 4.dp,
                        shape = pillShape,
                        ambientColor = Color(0xFF0F172A).copy(alpha = 0.08f),
                        spotColor = Color(0xFF0F172A).copy(alpha = 0.08f)
                    )
                }
            )
            .clip(pillShape)
            .background(zenithColors.surface.copy(alpha = if (zenithColors.isDark) 0.86f else 0.96f))
            .border(
                width = 0.85.dp,
                color = if (zenithColors.isDark) Color.White.copy(alpha = 0.14f) else zenithColors.cardBorder,
                shape = pillShape
            )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .then(glassSurfaceModifier)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = zenithColors.textPrimary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            color = zenithColors.textPrimary,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

data class DetailsMoreActionItem(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val iconTint: Color? = null,
    val badgeText: String? = null,
    val onClick: () -> Unit
)

data class DetailsMoreAnchorBounds(
    val rightInWindow: Float,
    val topInWindow: Float,
    val bottomInWindow: Float
)

@Stable
class DetailsMoreMenuState {
    var expanded by mutableStateOf(false)
    var isOverlayVisible by mutableStateOf(false)
    var anchorBounds by mutableStateOf<DetailsMoreAnchorBounds?>(null)
    var anchorCircleSizeDp by mutableStateOf(42f)

    fun toggle() {
        expanded = !expanded
    }

    fun open() {
        expanded = true
    }

    fun dismiss() {
        expanded = false
    }
}

@Composable
fun rememberDetailsMoreMenuState(vararg keys: Any?): DetailsMoreMenuState {
    return remember(*keys) { DetailsMoreMenuState() }
}

/**
 * Floating 3-dot Liquid Glass action button placed on the top-right of Details hero cards.
 * Dissolves seamlessly into the morphing [LiquidGlassBounceDropdownOverlay] when opened.
 */
@Composable
fun DetailsMoreMenuButton(
    state: DetailsMoreMenuState,
    backdrop: Backdrop,
    buttonSize: Dp = 42.dp,
    onToggle: () -> Unit = { state.toggle() },
    modifier: Modifier = Modifier
) {
    state.anchorCircleSizeDp = buttonSize.value
    LiquidGlassIconButton(
        icon = Icons.Rounded.MoreVert,
        contentDescription = if (state.expanded) "Close Menu" else "More Options",
        backdrop = backdrop,
        onClick = onToggle,
        size = buttonSize,
        iconSize = 22.dp,
        modifier = modifier
            .onGloballyPositioned { coords ->
                val pos = coords.positionInWindow()
                state.anchorBounds = DetailsMoreAnchorBounds(
                    rightInWindow = pos.x + coords.size.width.toFloat(),
                    topInWindow = pos.y,
                    bottomInWindow = pos.y + coords.size.height.toFloat()
                )
            }
            .alpha(if (state.isOverlayVisible) 0f else 1f)
    )
}

/**
 * Full-screen overlay that morphs the 42dp top-right 3-dot Liquid Glass circle directly into
 * an expanded Liquid Glass dropdown card (with spring overshoot + text blur-in) and morphs
 * straight back into the circle on close.
 */
@Composable
fun LiquidGlassBounceDropdownOverlay(
    state: DetailsMoreMenuState,
    backdrop: LayerBackdrop?,
    items: List<DetailsMoreActionItem>,
    onDismiss: () -> Unit = { state.dismiss() }
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark

    val morphProgress = remember { Animatable(0f) }

    LaunchedEffect(state.expanded) {
        if (state.expanded) {
            state.isOverlayVisible = true
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.66f,
                    stiffness = 380f
                )
            )
        } else if (state.isOverlayVisible) {
            morphProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.80f,
                    stiffness = 440f
                )
            )
            state.isOverlayVisible = false
        }
    }

    if (!state.isOverlayVisible || items.isEmpty()) return

    BackHandler(enabled = state.expanded, onBack = onDismiss)

    val rootOriginXState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val rootOriginYState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val rootWidthPxState = remember { androidx.compose.runtime.mutableIntStateOf(0) }

    val circleSizeDp = state.anchorCircleSizeDp.coerceAtLeast(36f)
    val startCornerDp = circleSizeDp / 2f
    val targetWidthDp = 216f
    val verticalPadDp = 8f
    val rowHeightDp = 46f
    val dividerHeightDp = 1f
    val targetHeightDp = (verticalPadDp * 2f) +
        (rowHeightDp * items.size) +
        (dividerHeightDp * (items.size - 1).coerceAtLeast(0))

    val p = morphProgress.value
    val currentWidth = (circleSizeDp + (targetWidthDp - circleSizeDp) * p).coerceAtLeast(circleSizeDp).dp
    val currentHeight = (circleSizeDp + (targetHeightDp - circleSizeDp) * p).coerceAtLeast(circleSizeDp).dp
    val currentCorner = (startCornerDp + (22f - startCornerDp) * p.coerceIn(0f, 1f)).dp
    val morphShape = RoundedCornerShape(currentCorner)

    val contentReveal = ((p - 0.22f) / 0.56f).coerceIn(0f, 1f)
    val contentBlurRadius = ((1f - contentReveal) * 7f).dp
    val dotsAlpha = (1f - (p / 0.30f)).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInWindow()
                rootOriginXState.floatValue = pos.x
                rootOriginYState.floatValue = pos.y
                rootWidthPxState.intValue = coords.size.width
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        val anchor = state.anchorBounds
        val rootW = rootWidthPxState.intValue
        val positioningModifier = if (anchor != null && rootW > 0) {
            val endMarginPx = (rootW.toFloat() - (anchor.rightInWindow - rootOriginXState.floatValue))
                .roundToInt()
                .coerceAtLeast(with(density) { 10.dp.roundToPx() })
            val topMarginPx = (anchor.topInWindow - rootOriginYState.floatValue)
                .roundToInt()
                .coerceAtLeast(0)
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = -endMarginPx, y = topMarginPx) }
        } else {
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 12.dp)
        }

        val cardSurfaceModifier = if (backdrop != null) {
            Modifier.liquidGlassSurface(
                backdrop = backdrop,
                shape = morphShape,
                blurRadius = 22.dp,
                refractionHeight = 12.dp,
                refractionAmount = 26.dp,
                surfaceTint = zenithColors.glassModalTint,
                fallbackTint = zenithColors.glassModalFallbackTint,
                highlightAlpha = if (isDark) 0.72f else 0.56f,
                shadowRadius = 22.dp,
                shadowAlpha = if (isDark) 0.58f else 0.24f,
                innerShadowColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.65f)
            )
        } else {
            Modifier
                .shadow(
                    elevation = 16.dp,
                    shape = morphShape,
                    ambientColor = Color.Black.copy(alpha = 0.28f),
                    spotColor = Color.Black.copy(alpha = 0.28f)
                )
                .clip(morphShape)
                .background(zenithColors.glassModalFallbackTint)
                .border(0.9.dp, zenithColors.cardBorder, morphShape)
        }

        Box(
            modifier = positioningModifier
                .size(width = currentWidth, height = currentHeight)
                .then(cardSurfaceModifier)
                .clip(morphShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            // Morph-source 3-dot icon fading out on expansion and fading back in on shrink
            if (dotsAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(circleSizeDp.dp)
                        .alpha(dotsAlpha),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = null,
                        tint = if (isDark) Color.White else zenithColors.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Revealed menu items (fixed width prevents text wrapping during morph expansion)
            if (contentReveal > 0.01f) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .requiredWidth(targetWidthDp.dp)
                        .graphicsLayer {
                            alpha = contentReveal
                            val itemScale = 0.90f + 0.10f * contentReveal
                            scaleX = itemScale
                            scaleY = itemScale
                            transformOrigin = TransformOrigin(0.90f, 0.10f)
                        }
                        .then(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && contentBlurRadius > 0.2.dp) {
                                Modifier.blur(contentBlurRadius)
                            } else {
                                Modifier
                            }
                        )
                        .padding(vertical = verticalPadDp.dp)
                ) {
                    items.forEachIndexed { index, item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeightDp.dp)
                                .clickable(enabled = state.expanded) {
                                    ZenithHaptics.click(context)
                                    item.onClick()
                                }
                                .padding(horizontal = 16.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.title,
                                tint = item.iconTint ?: zenithColors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = item.title,
                                color = zenithColors.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!item.badgeText.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(zenithColors.accent.copy(alpha = 0.18f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = item.badgeText,
                                        color = zenithColors.accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        if (index < items.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .height(dividerHeightDp.dp)
                                    .background(
                                        if (isDark) Color.White.copy(alpha = 0.12f)
                                        else Color.Black.copy(alpha = 0.08f)
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}
