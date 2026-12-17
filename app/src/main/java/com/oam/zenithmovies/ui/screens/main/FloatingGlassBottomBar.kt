package com.oam.zenithmovies.ui.screens.main

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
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
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val FloatingBarOuterShape = RoundedCornerShape(34.dp)
private val FloatingBarInnerPillShape = RoundedCornerShape(29.dp)

private val GlassDockDarkSurfaceTint = Color(0xFF14151E).copy(alpha = 0.44f)
private val GlassDockDarkFallbackTint = Color(0xFF14151C).copy(alpha = 0.88f)
private val GlassDockLightSurfaceTint = Color.White.copy(alpha = 0.70f)
private val GlassDockLightFallbackTint = Color(0xFFFDFEFE).copy(alpha = 0.94f)

/**
 * Bottom content clearance so scrollable lists clear the floating glass pill bar cleanly.
 */
@Composable
fun floatingBottomBarClearance(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 92.dp

/**
 * Floating iOS 26-style Liquid Glass bottom navigation dock backed by [Backdrop].
 *
 * Uses Android 13+ AGSL optical lens refraction, chromatic edge dispersion, vibrancy, and a
 * draggable magnifying glass droplet pill, while degrading cleanly to blur/tint on older Android
 * versions (`minSdk = 24`).
 */
@Composable
fun FloatingGlassBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries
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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 520.dp)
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
                            Modifier
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { FloatingBarOuterShape },
                                    effects = {
                                        vibrancy()
                                        blur(9f.dp.toPx())
                                        lens(
                                            refractionHeight = 12f.dp.toPx(),
                                            refractionAmount = 24f.dp.toPx(),
                                            depthEffect = true,
                                            chromaticAberration = true
                                        )
                                    },
                                    highlight = {
                                        if (isApi33Plus) {
                                            Highlight(
                                                width = 0.85.dp,
                                                blurRadius = 1.dp,
                                                alpha = 0.58f,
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
                                                isDark && isApi31Plus -> GlassDockDarkSurfaceTint
                                                isDark -> GlassDockDarkFallbackTint
                                                isApi31Plus -> GlassDockLightSurfaceTint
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
                            Modifier
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { FloatingBarOuterShape },
                                    effects = {
                                        if (isApi31Plus) {
                                            blur(8.dp.toPx())
                                        }
                                    },
                                    highlight = { null },
                                    shadow = {
                                        Shadow(
                                            radius = 14.dp,
                                            offset = DpOffset(0.dp, 4.dp),
                                            color = Color.Black.copy(alpha = 0.42f)
                                        )
                                    },
                                    onDrawSurface = {
                                        drawRect(
                                            color = if (isDark) {
                                                GlassDockDarkFallbackTint.copy(alpha = 0.86f)
                                            } else {
                                                GlassDockLightFallbackTint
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
    val zenithColors = ZenithTheme.colors
    val contentTint by animateColorAsState(
        targetValue = if (isSelected) zenithColors.navActive else zenithColors.navInactive,
        animationSpec = tween(durationMillis = 200),
        label = "NavItemTint"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(horizontal = 2.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.title,
            tint = contentTint,
            modifier = Modifier
                .size(21.dp)
                .offset(y = iconLiftDp)
                .graphicsLayer {
                    scaleX = iconBounce.value
                    scaleY = iconBounce.value
                }
        )

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = tab.title,
            color = contentTint,
            fontSize = 10.sp,
            lineHeight = 11.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
