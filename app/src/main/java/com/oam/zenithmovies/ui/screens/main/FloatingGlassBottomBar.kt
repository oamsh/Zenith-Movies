package com.oam.zenithmovies.ui.screens.main

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.repository.BottomNavStyle
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val FloatingBarOuterShape = RoundedCornerShape(34.dp)
private val FloatingBarInnerPillShape = RoundedCornerShape(29.dp)

private val GlassDockDarkSurfaceTint = Color(0xFF14151E).copy(alpha = 0.44f)
private val GlassDockDarkFallbackTint = Color(0xFF14151C).copy(alpha = 0.88f)
private val GlassDockLightSurfaceTint = Color(0xFFFAFBFD).copy(alpha = 0.62f)
private val GlassDockLightFallbackTint = Color(0xFFFDFEFE).copy(alpha = 0.96f)

/**
 * Bottom content clearance so scrollable lists clear the floating glass pill bar cleanly.
 */
@Composable
fun floatingBottomBarClearance(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp

/**
 * Floating adaptive bottom navigation dock supporting multiple distinct animated styles,
 * defaulting to [BottomNavStyle.LIQUID_GLASS_DOCK] (the original iOS 26-style Liquid Glass dock).
 */
@Composable
fun FloatingGlassBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    style: BottomNavStyle = BottomNavStyle.LIQUID_GLASS_DOCK,
    applySystemBarInsets: Boolean = true
) {
    AnimatedContent(
        targetState = style,
        transitionSpec = {
            (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.94f, animationSpec = tween(240)))
                .togetherWith(fadeOut(tween(160)))
        },
        label = "BottomNavStyleTransition",
        modifier = modifier
    ) { activeStyle ->
        when (activeStyle) {
            BottomNavStyle.LIQUID_GLASS_DOCK -> LiquidGlassDockBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
            BottomNavStyle.AURORA_CAPSULE -> AuroraCapsuleBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
            BottomNavStyle.SPATIAL_TILES -> SpatialGlassTilesBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
            BottomNavStyle.CYBER_BEAM -> SpotlightBeamBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
            BottomNavStyle.ORBIT_BAR -> OrbitalHaloBottomBar(
                selectedTab = selectedTab,
                backdrop = backdrop,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
            BottomNavStyle.MATERIAL_CLASSIC -> ClassicMaterialBottomBar(
                selectedTab = selectedTab,
                onTabSelected = onTabSelected,
                tabs = tabs,
                applySystemBarInsets = applySystemBarInsets
            )
        }
    }
}

/**
 * Floating iOS 26-style Liquid Glass bottom navigation dock backed by [Backdrop].
 *
 * Uses Android 13+ AGSL optical lens refraction, chromatic edge dispersion, vibrancy, and a
 * draggable magnifying glass droplet pill, while degrading cleanly to blur/tint on older Android
 * versions (`minSdk = 24`).
 */
@Composable
private fun LiquidGlassDockBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val tabCount = tabs.size.coerceAtLeast(1)
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)

    val currentSelectedTab by rememberUpdatedState(selectedTab)
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)

    val animatedFraction = remember { Animatable(selectedIndex.toFloat()) }
    val pressProgress = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingReleaseVelocity by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedIndex, isDragging) {
        if (!isDragging) {
            val releaseVelocity = pendingReleaseVelocity
            pendingReleaseVelocity = 0f
            animatedFraction.animateTo(
                targetValue = selectedIndex.toFloat(),
                initialVelocity = releaseVelocity,
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = 340f
                )
            )
        }
    }

    val panelBackdrop = rememberLayerBackdrop()
    val tabsBackdrop = rememberLayerBackdrop()
    val dropletBackdrop = rememberCombinedBackdrop(panelBackdrop, tabsBackdrop)

    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val useLiquidGlass = zenithColors.liquidGlassEnabled

    val fallbackOuterBorderBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.34f),
                    Color.White.copy(alpha = 0.09f),
                    Color.White.copy(alpha = 0.20f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.08f),
                    Color.Black.copy(alpha = 0.14f)
                )
            )
        }
    }
    val fallbackDropletBorderBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.44f),
                    Color.White.copy(alpha = 0.10f),
                    Color.White.copy(alpha = 0.24f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.10f),
                    Color.Black.copy(alpha = 0.16f)
                )
            )
        }
    }

    val outerModifier = if (applySystemBarInsets) {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Box(
        modifier = outerModifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(64.dp)
        ) {
            // Layer 1: Outer Liquid Glass / Matte Blur dock panel
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(panelBackdrop)
                    .then(
                        if (useLiquidGlass) {
                            val blurScale = lerp(0f, 1.85f, zenithColors.blurAmount.coerceIn(0f, 1f))
                            val glassStrength = zenithColors.glassEffectAmount.coerceIn(0f, 1f)
                            val lensScale = lerp(0.12f, 1.45f, glassStrength)
                            val highlightScale = lerp(0.12f, 1.35f, glassStrength)
                            val dockBlurRadius = (9f.dp * blurScale).coerceIn(0.dp, 36.dp)
                            val lightDockAlpha = lerp(0.84f, 0.44f, glassStrength)
                            val darkDockAlpha = lerp(0.76f, 0.34f, glassStrength)
                            Modifier
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { FloatingBarOuterShape },
                                    effects = {
                                        if (glassStrength >= 0.18f) {
                                            vibrancy()
                                        }
                                        if (dockBlurRadius > 0.5.dp) {
                                            blur(dockBlurRadius.toPx())
                                        }
                                        lens(
                                            refractionHeight = (12f.dp * lensScale).toPx(),
                                            refractionAmount = (24f.dp * lensScale).toPx(),
                                            depthEffect = glassStrength >= 0.15f,
                                            chromaticAberration = glassStrength >= 0.28f
                                        )
                                    },
                                    highlight = {
                                        val hAlpha = 0.58f * highlightScale
                                        if (isApi33Plus && hAlpha > 0.02f) {
                                            Highlight(
                                                width = 0.85.dp,
                                                blurRadius = 1.dp,
                                                alpha = hAlpha,
                                                style = HighlightStyle.Default
                                            )
                                        } else {
                                            null
                                        }
                                    },
                                    shadow = {
                                        Shadow(
                                            radius = 20.dp,
                                            offset = DpOffset(0.dp, 6.dp),
                                            color = if (isDark) Color.Black.copy(alpha = 0.58f) else Color(0xFF101320).copy(alpha = 0.16f)
                                        )
                                    },
                                    onDrawSurface = {
                                        drawRect(
                                            color = when {
                                                isDark && isApi31Plus -> Color(0xFF14151E).copy(alpha = darkDockAlpha)
                                                isDark -> GlassDockDarkFallbackTint
                                                isApi31Plus -> Color(0xFFFAFBFD).copy(alpha = lightDockAlpha)
                                                else -> GlassDockLightFallbackTint
                                            }
                                        )
                                    }
                                )
                                .then(
                                    if (!isApi33Plus) {
                                        Modifier.border(
                                            width = 0.85.dp,
                                            brush = fallbackOuterBorderBrush,
                                            shape = FloatingBarOuterShape
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        } else if (zenithColors.performanceMode) {
                            Modifier
                                .clip(FloatingBarOuterShape)
                                .background(
                                    color = if (isDark) {
                                        GlassDockDarkFallbackTint.copy(alpha = 0.94f)
                                    } else {
                                        GlassDockLightFallbackTint
                                    },
                                    shape = FloatingBarOuterShape
                                )
                                .border(
                                    width = 0.85.dp,
                                    color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                                    shape = FloatingBarOuterShape
                                )
                        } else {
                            val blurScale = lerp(0f, 1.85f, zenithColors.blurAmount.coerceIn(0f, 1f))
                            val matteDockBlur = (8.dp * blurScale * 0.80f).coerceIn(0.dp, 28.dp)
                            Modifier
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { FloatingBarOuterShape },
                                    effects = {
                                        if (isApi31Plus && matteDockBlur > 0.5.dp) {
                                            blur(matteDockBlur.toPx())
                                        }
                                    },
                                    highlight = { null },
                                    shadow = {
                                        Shadow(
                                            radius = 14.dp,
                                            offset = DpOffset(0.dp, 4.dp),
                                            color = if (isDark) Color.Black.copy(alpha = 0.42f) else Color(0xFF101320).copy(alpha = 0.14f)
                                        )
                                    },
                                    onDrawSurface = {
                                        drawRect(
                                            color = if (isDark) {
                                                GlassDockDarkFallbackTint.copy(alpha = 0.82f)
                                            } else {
                                                Color(0xFFFAFBFD).copy(alpha = 0.78f)
                                            }
                                        )
                                    }
                                )
                                .border(
                                    width = 0.85.dp,
                                    color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                                    shape = FloatingBarOuterShape
                                )
                        }
                    )
            )

            // Layer 2: Interactive gesture field, captured tab items, and optical droplet lens
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            ) {
                val density = LocalDensity.current
                val totalWidthPx = with(density) { maxWidth.toPx() }
                val slotWidthPx = (totalWidthPx / tabCount).coerceAtLeast(1f)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabCount, slotWidthPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downTabIndex = (down.position.x / slotWidthPx)
                                    .toInt()
                                    .coerceIn(0, tabCount - 1)
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, down.position)

                                var didDrag = false
                                var lastTickedTab = animatedFraction.value
                                    .roundToInt()
                                    .coerceIn(0, tabCount - 1)
                                var pointerId = down.id

                                val pressJob = coroutineScope.launch {
                                    pressProgress.animateTo(
                                        targetValue = 0.35f,
                                        animationSpec = spring(
                                            dampingRatio = 0.65f,
                                            stiffness = 500f
                                        )
                                    )
                                }

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    pointerId = change.id

                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }

                                    val totalDx = change.position.x - down.position.x
                                    if (!didDrag && abs(totalDx) > viewConfiguration.touchSlop) {
                                        didDrag = true
                                        isDragging = true
                                        pressJob.cancel()
                                        coroutineScope.launch {
                                            pressProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = spring(
                                                    dampingRatio = 0.60f,
                                                    stiffness = 420f
                                                )
                                            )
                                        }
                                        val fingerFraction = ((change.position.x / slotWidthPx) - 0.5f)
                                            .coerceIn(0f, (tabCount - 1).toFloat())
                                        coroutineScope.launch {
                                            animatedFraction.snapTo(fingerFraction)
                                        }
                                    }

                                    if (didDrag) {
                                        val dx = change.positionChange().x
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val nextFraction = (animatedFraction.value + dx / slotWidthPx)
                                            .coerceIn(0f, (tabCount - 1).toFloat())
                                        coroutineScope.launch {
                                            animatedFraction.snapTo(nextFraction)
                                        }
                                        val hoveredTab = nextFraction
                                            .roundToInt()
                                            .coerceIn(0, tabCount - 1)
                                        if (hoveredTab != lastTickedTab) {
                                            lastTickedTab = hoveredTab
                                            ZenithHaptics.tick(context, isNav = true)
                                        }
                                    }
                                }

                                pressJob.cancel()
                                if (didDrag) {
                                    val velocityTabsPerSec =
                                        velocityTracker.calculateVelocity().x / slotWidthPx
                                    val projected =
                                        animatedFraction.value + velocityTabsPerSec * 0.08f
                                    val targetTabIndex = projected
                                        .roundToInt()
                                        .coerceIn(0, tabCount - 1)
                                    pendingReleaseVelocity = velocityTabsPerSec.coerceIn(-12f, 12f)
                                    isDragging = false
                                    coroutineScope.launch {
                                        pressProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.65f,
                                                stiffness = 360f
                                            )
                                        )
                                    }
                                    val targetTab = tabs[targetTabIndex]
                                    if (targetTab != currentSelectedTab) {
                                        ZenithHaptics.tick(context, isNav = true)
                                    }
                                    currentOnTabSelected(targetTab)
                                } else {
                                    coroutineScope.launch {
                                        pressProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.65f,
                                                stiffness = 420f
                                            )
                                        )
                                    }
                                    val tappedTab = tabs[downTabIndex]
                                    if (tappedTab != currentSelectedTab) {
                                        ZenithHaptics.tick(context, isNav = true)
                                    }
                                    currentOnTabSelected(tappedTab)
                                }
                            }
                        }
                ) {
                    val activeVisualIndex = animatedFraction.value
                        .roundToInt()
                        .coerceIn(0, tabCount - 1)

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(tabsBackdrop),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { idx, tab ->
                            val isTabHighlighted = if (isDragging) {
                                idx == activeVisualIndex
                            } else {
                                tab == selectedTab
                            }
                            FloatingGlassNavItem(
                                tab = tab,
                                isSelected = isTabHighlighted,
                                compactLabels = tabCount >= 6,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .semantics {
                                        role = Role.Tab
                                        selected = tab == selectedTab
                                    }
                            )
                        }
                    }

                    if (totalWidthPx > 0f) {
                        val velocityNorm = (abs(animatedFraction.velocity) / 14f).coerceIn(0f, 1f)
                        val slideMotionBoost by animateFloatAsState(
                            targetValue = if (isDragging || abs(animatedFraction.value - selectedIndex) > 0.08f) {
                                1f
                            } else {
                                0f
                            },
                            animationSpec = tween(durationMillis = 180),
                            label = "DropletActivity"
                        )
                        val dropletActivity = maxOf(pressProgress.value, slideMotionBoost, velocityNorm)
                            .coerceIn(0f, 1f)

                        val dropletWidthPx = (slotWidthPx * (1f + velocityNorm * 0.28f))
                            .coerceAtMost(totalWidthPx)
                        val slotCenterX = (animatedFraction.value + 0.5f) * slotWidthPx
                        val dropletOffsetXPx = (slotCenterX - dropletWidthPx / 2f)
                            .coerceIn(0f, (totalWidthPx - dropletWidthPx).coerceAtLeast(0f))

                        LiquidGlassDropletOverlay(
                            dropletBackdrop = dropletBackdrop,
                            widthDp = with(density) { dropletWidthPx.toDp() },
                            offsetXPx = dropletOffsetXPx.roundToInt(),
                            dropletActivity = dropletActivity,
                            stretchFactor = velocityNorm,
                            isApi33Plus = isApi33Plus,
                            isApi31Plus = isApi31Plus,
                            fallbackBorderBrush = fallbackDropletBorderBrush
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassDropletOverlay(
    dropletBackdrop: Backdrop,
    widthDp: Dp,
    offsetXPx: Int,
    dropletActivity: Float,
    stretchFactor: Float,
    isApi33Plus: Boolean,
    isApi31Plus: Boolean,
    fallbackBorderBrush: Brush
) {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    if (!zenithColors.liquidGlassEnabled) {
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetXPx, 0) }
                .width(widthDp)
                .fillMaxHeight()
                .clip(FloatingBarInnerPillShape)
                .background(
                    if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF111319).copy(alpha = 0.10f)
                )
                .border(
                    width = 0.8.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.10f),
                    shape = FloatingBarInnerPillShape
                )
        )
        return
    }
    Box(
        modifier = Modifier
            .offset { IntOffset(offsetXPx, 0) }
            .width(widthDp)
            .fillMaxHeight()
            .drawBackdrop(
                backdrop = dropletBackdrop,
                shape = { FloatingBarInnerPillShape },
                effects = {
                    if (dropletActivity > 0.02f) {
                        blur(0.4f.dp.toPx() * dropletActivity)
                    }
                    lens(
                        refractionHeight = lerp(8f, 15f, dropletActivity).dp.toPx(),
                        refractionAmount = lerp(16f, 32f, dropletActivity).dp.toPx(),
                        depthEffect = true,
                        chromaticAberration = true
                    )
                },
                highlight = {
                    if (isApi33Plus) {
                        Highlight(
                            width = 0.85.dp,
                            blurRadius = 1.dp,
                            alpha = lerp(0.65f, 0.90f, dropletActivity),
                            style = HighlightStyle.Default
                        )
                    } else {
                        null
                    }
                },
                innerShadow = {
                    InnerShadow(
                        radius = 12.dp,
                        offset = DpOffset.Zero,
                        color = if (isDark) {
                            Color.White.copy(alpha = lerp(0.14f, 0.28f, dropletActivity))
                        } else {
                            Color(0xFF101218).copy(alpha = lerp(0.06f, 0.14f, dropletActivity))
                        }
                    )
                },
                layerBlock = {
                    val baseScale = 1f + 0.11f * dropletActivity
                    scaleX = baseScale + stretchFactor * 0.18f
                    scaleY = baseScale - stretchFactor * 0.04f
                },
                onDrawSurface = {
                    if (isDark) {
                        val tintAlpha = when {
                            isApi33Plus -> lerp(0.14f, 0.04f, dropletActivity)
                            isApi31Plus -> lerp(0.18f, 0.10f, dropletActivity)
                            else -> lerp(0.20f, 0.14f, dropletActivity)
                        }
                        drawRect(Color.White.copy(alpha = tintAlpha))
                    } else {
                        val tintAlpha = when {
                            isApi33Plus -> lerp(0.08f, 0.04f, dropletActivity)
                            isApi31Plus -> lerp(0.11f, 0.06f, dropletActivity)
                            else -> lerp(0.12f, 0.08f, dropletActivity)
                        }
                        drawRect(Color(0xFF111319).copy(alpha = tintAlpha))
                    }
                }
            )
            .then(
                if (!isApi33Plus) {
                    Modifier.border(
                        width = 0.85.dp,
                        brush = fallbackBorderBrush,
                        shape = FloatingBarInnerPillShape
                    )
                } else {
                    Modifier
                }
            )
    )
}

@Composable
private fun FloatingGlassNavItem(
    tab: BottomNavTab,
    isSelected: Boolean,
    compactLabels: Boolean = false,
    modifier: Modifier = Modifier
) {
    val iconBounce = remember { Animatable(1f) }
    LaunchedEffect(isSelected) {
        if (isSelected) {
            iconBounce.snapTo(0.88f)
            iconBounce.animateTo(
                targetValue = 1.10f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            iconBounce.animateTo(
                targetValue = 0.96f,
                animationSpec = tween(durationMillis = 180)
            )
        }
    }

    val iconLiftDp by animateDpAsState(
        targetValue = if (isSelected) (-1).dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "NavItemLift"
    )
    val selectionProgress by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "NavIconSelection"
    )
    val zenithColors = ZenithTheme.colors
    val labelTint by animateColorAsState(
        targetValue = if (isSelected) zenithColors.navActive else zenithColors.navInactive,
        animationSpec = tween(durationMillis = 200),
        label = "NavItemTint"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(horizontal = if (compactLabels) 1.dp else 2.dp, vertical = 4.dp)
    ) {
        FloatingNavDuotoneIcon(
            tab = tab,
            selectionProgress = selectionProgress,
            isDark = zenithColors.isDark,
            accent = zenithColors.accent,
            performanceMode = zenithColors.performanceMode,
            modifier = Modifier
                .size(23.dp)
                .offset(y = iconLiftDp)
                .graphicsLayer {
                    scaleX = iconBounce.value
                    scaleY = iconBounce.value
                }
        )

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = tab.title,
            color = labelTint,
            fontSize = if (compactLabels) 9.sp else 10.sp,
            lineHeight = 11.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Borderless iOS-style frosted duotone filled navigation icon designed specifically for
 * [FloatingGlassBottomBar]: soft translucent glass silhouette when inactive, and [accent] +
 * crisp duotone highlight with subtle ambient glow when active inside the glass droplet.
 */
@Composable
internal fun FloatingNavDuotoneIcon(
    tab: BottomNavTab,
    selectionProgress: Float,
    isDark: Boolean,
    accent: Color,
    performanceMode: Boolean,
    modifier: Modifier = Modifier,
    inactiveBaseOverride: Color? = null,
    inactiveInnerOverride: Color? = null,
    activeInnerOverride: Color? = null
) {
    val activeTop = remember(accent, isDark) {
        if (isDark) colorLerp(accent, Color.White, 0.30f) else colorLerp(accent, Color.White, 0.14f)
    }
    val activeBottom = remember(accent, isDark) {
        if (isDark) accent else colorLerp(accent, Color.Black, 0.14f)
    }
    val inactiveBase = inactiveBaseOverride ?: if (isDark) {
        Color.White.copy(alpha = 0.42f)
    } else {
        Color(0xFF475069).copy(alpha = 0.36f)
    }
    val inactiveInner = inactiveInnerOverride ?: if (isDark) {
        Color.White.copy(alpha = 0.92f)
    } else {
        Color(0xFF1A2033).copy(alpha = 0.88f)
    }
    val activeInner = activeInnerOverride ?: Color.White.copy(alpha = 0.97f)

    val startColor = colorLerp(inactiveBase, activeTop, selectionProgress)
    val endColor = colorLerp(inactiveBase, activeBottom, selectionProgress)
    val innerColor = colorLerp(inactiveInner, activeInner, selectionProgress)

    Canvas(
        modifier = modifier.semantics {
            this.role = Role.Image
            this.contentDescription = tab.title
        }
    ) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 24f

        // Soft theme-colored ambient glow behind active glyph only (no box border)
        if (selectionProgress > 0.05f && !performanceMode) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = (if (isDark) 0.28f else 0.16f) * selectionProgress),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = 14f * s
                ),
                radius = 14f * s,
                center = Offset(w * 0.5f, h * 0.5f)
            )
        }

        val bodyBrush = Brush.linearGradient(
            colors = listOf(startColor, endColor),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        )

        when (tab) {
            BottomNavTab.HOME -> {
                val house = Path().apply {
                    moveTo(12f * s, 2.7f * s)
                    cubicTo(11.1f * s, 2.7f * s, 10.2f * s, 3.0f * s, 9.4f * s, 3.65f * s)
                    lineTo(4.6f * s, 7.65f * s)
                    cubicTo(3.6f * s, 8.48f * s, 3.1f * s, 9.5f * s, 3.1f * s, 10.8f * s)
                    lineTo(3.1f * s, 17.8f * s)
                    cubicTo(3.1f * s, 19.7f * s, 4.4f * s, 21.0f * s, 6.3f * s, 21.0f * s)
                    lineTo(17.7f * s, 21.0f * s)
                    cubicTo(19.6f * s, 21.0f * s, 20.9f * s, 19.7f * s, 20.9f * s, 17.8f * s)
                    lineTo(20.9f * s, 10.8f * s)
                    cubicTo(20.9f * s, 9.5f * s, 20.4f * s, 8.48f * s, 19.4f * s, 7.65f * s)
                    lineTo(14.6f * s, 3.65f * s)
                    cubicTo(13.8f * s, 3.0f * s, 12.9f * s, 2.7f * s, 12f * s, 2.7f * s)
                    close()
                }
                drawPath(house, brush = bodyBrush, style = Fill)

                val doorway = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 9.8f * s,
                            top = 13.0f * s,
                            right = 14.2f * s,
                            bottom = 18.6f * s,
                            cornerRadius = CornerRadius(2.2f * s, 2.2f * s)
                        )
                    )
                }
                drawPath(doorway, color = innerColor, style = Fill)
            }

            BottomNavTab.MOVIES -> {
                val frame = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 2.4f * s,
                            top = 4.2f * s,
                            right = 21.6f * s,
                            bottom = 19.8f * s,
                            cornerRadius = CornerRadius(4.4f * s, 4.4f * s)
                        )
                    )
                }
                drawPath(frame, brush = bodyBrush, style = Fill)

                // Film perforation accents along left and right edges
                val sprocketCoords = listOf(
                    Rect(4.3f * s, 7.2f * s, 5.7f * s, 9.6f * s),
                    Rect(4.3f * s, 14.4f * s, 5.7f * s, 16.8f * s),
                    Rect(18.3f * s, 7.2f * s, 19.7f * s, 9.6f * s),
                    Rect(18.3f * s, 14.4f * s, 19.7f * s, 16.8f * s)
                )
                sprocketCoords.forEach { r ->
                    drawRoundRect(
                        color = innerColor.copy(alpha = innerColor.alpha * 0.72f),
                        topLeft = r.topLeft,
                        size = r.size,
                        cornerRadius = CornerRadius(0.7f * s, 0.7f * s)
                    )
                }

                // Centered rounded Play badge
                val playTri = Path().apply {
                    moveTo(9.8f * s, 9.2f * s)
                    cubicTo(9.8f * s, 8.6f * s, 10.45f * s, 8.25f * s, 10.95f * s, 8.55f * s)
                    lineTo(15.35f * s, 11.35f * s)
                    cubicTo(15.85f * s, 11.67f * s, 15.85f * s, 12.33f * s, 15.35f * s, 12.65f * s)
                    lineTo(10.95f * s, 15.45f * s)
                    cubicTo(10.45f * s, 15.75f * s, 9.8f * s, 15.4f * s, 9.8f * s, 14.8f * s)
                    close()
                }
                drawPath(playTri, color = innerColor, style = Fill)
            }

            BottomNavTab.TV_SHOWS -> {
                val antennas = Path().apply {
                    moveTo(8.5f * s, 2.8f * s)
                    lineTo(12.0f * s, 5.6f * s)
                    lineTo(15.5f * s, 2.8f * s)
                }
                drawPath(
                    path = antennas,
                    brush = bodyBrush,
                    style = Stroke(
                        width = 2.0f * s,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                val tvBody = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 2.3f * s,
                            top = 5.2f * s,
                            right = 21.7f * s,
                            bottom = 17.4f * s,
                            cornerRadius = CornerRadius(3.8f * s, 3.8f * s)
                        )
                    )
                    addRoundRect(
                        RoundRect(
                            left = 7.8f * s,
                            top = 18.8f * s,
                            right = 16.2f * s,
                            bottom = 20.5f * s,
                            cornerRadius = CornerRadius(0.85f * s, 0.85f * s)
                        )
                    )
                }
                drawPath(tvBody, brush = bodyBrush, style = Fill)

                // Crisp live broadcast wave inside the screen
                val signalWave = Path().apply {
                    moveTo(7.0f * s, 11.4f * s)
                    lineTo(9.4f * s, 11.4f * s)
                    lineTo(10.9f * s, 8.7f * s)
                    lineTo(13.0f * s, 14.0f * s)
                    lineTo(14.5f * s, 11.4f * s)
                    lineTo(17.0f * s, 11.4f * s)
                }
                drawPath(
                    path = signalWave,
                    color = innerColor,
                    style = Stroke(
                        width = 2.0f * s,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            BottomNavTab.LIVE_TV -> {
                // Rounded broadcast antenna dome + radiating dual live arcs + tower mast
                val outerArcs = Path().apply {
                    addArc(
                        oval = Rect(2.8f * s, 2.2f * s, 21.2f * s, 18.6f * s),
                        startAngleDegrees = 148f,
                        sweepAngleDegrees = 64f
                    )
                    addArc(
                        oval = Rect(2.8f * s, 2.2f * s, 21.2f * s, 18.6f * s),
                        startAngleDegrees = 328f,
                        sweepAngleDegrees = 64f
                    )
                }
                drawPath(
                    path = outerArcs,
                    brush = bodyBrush,
                    style = Stroke(
                        width = 2.1f * s,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                val innerArcs = Path().apply {
                    addArc(
                        oval = Rect(5.8f * s, 4.9f * s, 18.2f * s, 15.9f * s),
                        startAngleDegrees = 145f,
                        sweepAngleDegrees = 70f
                    )
                    addArc(
                        oval = Rect(5.8f * s, 4.9f * s, 18.2f * s, 15.9f * s),
                        startAngleDegrees = 325f,
                        sweepAngleDegrees = 70f
                    )
                }
                drawPath(
                    path = innerArcs,
                    brush = bodyBrush,
                    style = Stroke(
                        width = 2.0f * s,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // Triangular broadcast pedestal
                val mast = Path().apply {
                    moveTo(12.0f * s, 12.2f * s)
                    lineTo(8.3f * s, 20.6f * s)
                    lineTo(15.7f * s, 20.6f * s)
                    close()
                }
                drawPath(mast, brush = bodyBrush, style = Fill)

                // Crisp central broadcast transmitter node
                drawCircle(
                    color = innerColor,
                    radius = 2.35f * s,
                    center = Offset(12.0f * s, 10.4f * s)
                )
            }

            BottomNavTab.DOWNLOADS -> {
                val dockTray = Path().apply {
                    moveTo(4.0f * s, 13.8f * s)
                    cubicTo(4.0f * s, 13.0f * s, 5.4f * s, 13.0f * s, 5.4f * s, 13.8f * s)
                    lineTo(5.4f * s, 16.8f * s)
                    cubicTo(5.4f * s, 18.0f * s, 6.2f * s, 18.7f * s, 7.5f * s, 18.7f * s)
                    lineTo(16.5f * s, 18.7f * s)
                    cubicTo(17.8f * s, 18.7f * s, 18.6f * s, 18.0f * s, 18.6f * s, 16.8f * s)
                    lineTo(18.6f * s, 13.8f * s)
                    cubicTo(18.6f * s, 13.0f * s, 20.2f * s, 13.0f * s, 20.2f * s, 13.8f * s)
                    lineTo(20.2f * s, 17.2f * s)
                    cubicTo(20.2f * s, 19.5f * s, 18.8f * s, 20.7f * s, 16.6f * s, 20.7f * s)
                    lineTo(7.4f * s, 20.7f * s)
                    cubicTo(5.2f * s, 20.7f * s, 4.0f * s, 19.5f * s, 4.0f * s, 17.2f * s)
                    close()
                }
                drawPath(dockTray, brush = bodyBrush, style = Fill)

                // Bold rounded download arrow
                val arrow = Path().apply {
                    moveTo(12f * s, 3.4f * s)
                    lineTo(12f * s, 14.3f * s)
                    moveTo(7.6f * s, 10.4f * s)
                    lineTo(12f * s, 14.9f * s)
                    lineTo(16.4f * s, 10.4f * s)
                }
                drawPath(
                    path = arrow,
                    color = innerColor,
                    style = Stroke(
                        width = 2.6f * s,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            BottomNavTab.SETTINGS -> {
                val gear = Path().apply {
                    val steps = 96
                    for (i in 0 until steps) {
                        val theta = (2.0 * PI * i) / steps
                        val r = (8.35 + 1.55 * cos(8.0 * theta)).toFloat() * s
                        val x = 12f * s + r * cos(theta).toFloat()
                        val y = 12f * s + r * sin(theta).toFloat()
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(gear, brush = bodyBrush, style = Fill)

                drawCircle(
                    color = innerColor,
                    radius = 3.25f * s,
                    center = Offset(12f * s, 12f * s)
                )
            }
        }
    }
}
