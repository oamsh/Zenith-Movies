package com.oam.zenithmovies.ui.screens.main

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as colorLerp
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
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure layout/animation math helpers shared by the custom navigation bar styles and unit tests.
 */
internal object NavBarStyleMath {

    /**
     * Smooth normalized focus weight in `0f..1f` based on distance between an animated cursor and a tab index.
     */
    fun orbitFocusWeight(cursor: Float, tabIndex: Int): Float {
        val distance = abs(cursor - tabIndex.toFloat())
        return (1f - distance).coerceIn(0f, 1f)
    }

    /**
     * Magnetic ripple scale derived from [orbitFocusWeight], keeping inactive tabs sleek (`0.90f`)
     * while magnifying the focused tab (`1.15f`).
     */
    fun orbitRippleScale(cursor: Float, tabIndex: Int): Float {
        val focus = orbitFocusWeight(cursor, tabIndex)
        return lerp(0.90f, 1.15f, focus)
    }

    /**
     * Capsule flex weight so only the active tab expands to display its label alongside its icon.
     */
    fun auroraCapsuleWeight(isSelected: Boolean, tabCount: Int): Float {
        return if (isSelected) {
            if (tabCount >= 6) 2.25f else 2.05f
        } else {
            1.0f
        }
    }
}

/**
 * Shared glass/matte dock panel surface matching Zenith's Liquid Glass & Performance Mode pipeline.
 */
@Composable
internal fun Modifier.navDockSurface(
    backdrop: LayerBackdrop,
    shape: Shape,
    applyShadow: Boolean = true
): Modifier {
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    return if (zenithColors.liquidGlassEnabled && !zenithColors.performanceMode) {
        val blurScale = lerp(0f, 1.85f, zenithColors.blurAmount.coerceIn(0f, 1f))
        val glassStrength = zenithColors.glassEffectAmount.coerceIn(0f, 1f)
        val lensScale = lerp(0.12f, 1.35f, glassStrength)
        val highlightScale = lerp(0.12f, 1.28f, glassStrength)
        val dockBlurRadius = (9f.dp * blurScale).coerceIn(0.dp, 36.dp)
        val lightDockAlpha = lerp(0.94f, 0.72f, glassStrength)
        val darkDockAlpha = lerp(0.90f, 0.64f, glassStrength)

        this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    if (glassStrength >= 0.18f) vibrancy()
                    if (dockBlurRadius > 0.5.dp) blur(dockBlurRadius.toPx())
                    lens(
                        refractionHeight = (11f.dp * lensScale).toPx(),
                        refractionAmount = (22f.dp * lensScale).toPx(),
                        depthEffect = glassStrength >= 0.15f,
                        chromaticAberration = glassStrength >= 0.28f
                    )
                },
                highlight = {
                    val hAlpha = 0.55f * highlightScale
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
                    if (applyShadow) {
                        Shadow(
                            radius = 18.dp,
                            offset = DpOffset(0.dp, 6.dp),
                            color = if (isDark) Color.Black.copy(alpha = 0.56f) else Color(0xFF101320).copy(alpha = 0.15f)
                        )
                    } else {
                        null
                    }
                },
                onDrawSurface = {
                    drawRect(
                        color = when {
                            isDark && isApi31Plus -> Color(0xFF13141D).copy(alpha = darkDockAlpha)
                            isDark -> Color(0xFF13141C).copy(alpha = 0.88f)
                            isApi31Plus -> Color(0xFFFAFBFD).copy(alpha = lightDockAlpha)
                            else -> Color(0xFFFDFEFE).copy(alpha = 0.96f)
                        }
                    )
                }
            )
            .then(
                if (!isApi33Plus) {
                    Modifier.border(
                        width = 0.85.dp,
                        color = if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.09f),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            )
    } else if (zenithColors.performanceMode) {
        this
            .clip(shape)
            .background(
                color = if (isDark) Color(0xFF13141C).copy(alpha = 0.95f) else Color(0xFFFDFEFE),
                shape = shape
            )
            .border(
                width = 0.85.dp,
                color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                shape = shape
            )
    } else {
        val blurScale = lerp(0f, 1.85f, zenithColors.blurAmount.coerceIn(0f, 1f))
        val matteBlur = (8.dp * blurScale * 0.80f).coerceIn(0.dp, 28.dp)
        this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    if (isApi31Plus && matteBlur > 0.5.dp) blur(matteBlur.toPx())
                },
                highlight = { null },
                shadow = {
                    if (applyShadow) {
                        Shadow(
                            radius = 14.dp,
                            offset = DpOffset(0.dp, 4.dp),
                            color = if (isDark) Color.Black.copy(alpha = 0.40f) else Color(0xFF101320).copy(alpha = 0.13f)
                        )
                    } else {
                        null
                    }
                },
                onDrawSurface = {
                    drawRect(
                        color = if (isDark) Color(0xFF13141C).copy(alpha = 0.84f) else Color(0xFFFAFBFD).copy(alpha = 0.82f)
                    )
                }
            )
            .border(
                width = 0.85.dp,
                color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                shape = shape
            )
    }
}

/**
 * Shared tap + horizontal drag scrubber that animates an `Animatable` tab index cursor smoothly.
 */
@Composable
private fun Modifier.navDragScrubber(
    tabCount: Int,
    slotWidthPx: Float,
    tabs: List<BottomNavTab>,
    animatedFraction: Animatable<Float, *>,
    currentSelectedTab: BottomNavTab,
    onDraggingChange: (Boolean) -> Unit,
    onReleaseVelocity: (Float) -> Unit,
    onPressProgress: (Float) -> Unit,
    onTabSelected: (BottomNavTab) -> Unit
): Modifier {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val latestTab by rememberUpdatedState(currentSelectedTab)
    val latestCallback by rememberUpdatedState(onTabSelected)

    return this.pointerInput(tabCount, slotWidthPx) {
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
            onPressProgress(0.35f)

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
                    onDraggingChange(true)
                    onPressProgress(1f)
                    val fingerFraction = ((change.position.x / slotWidthPx) - 0.5f)
                        .coerceIn(0f, (tabCount - 1).toFloat())
                    coroutineScope.launch { animatedFraction.snapTo(fingerFraction) }
                }

                if (didDrag) {
                    val dx = change.positionChange().x
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val nextFraction = (animatedFraction.value + dx / slotWidthPx)
                        .coerceIn(0f, (tabCount - 1).toFloat())
                    coroutineScope.launch { animatedFraction.snapTo(nextFraction) }
                    val hoveredTab = nextFraction.roundToInt().coerceIn(0, tabCount - 1)
                    if (hoveredTab != lastTickedTab) {
                        lastTickedTab = hoveredTab
                        ZenithHaptics.tick(context, isNav = true)
                    }
                }
            }

            if (didDrag) {
                val velocityTabsPerSec = velocityTracker.calculateVelocity().x / slotWidthPx
                val projected = animatedFraction.value + velocityTabsPerSec * 0.08f
                val targetTabIndex = projected.roundToInt().coerceIn(0, tabCount - 1)
                onReleaseVelocity(velocityTabsPerSec.coerceIn(-12f, 12f))
                onDraggingChange(false)
                onPressProgress(0f)
                val targetTab = tabs[targetTabIndex]
                if (targetTab != latestTab) ZenithHaptics.tick(context, isNav = true)
                latestCallback(targetTab)
            } else {
                onPressProgress(0f)
                val tappedTab = tabs[downTabIndex]
                if (tappedTab != latestTab) ZenithHaptics.tick(context, isNav = true)
                latestCallback(tappedTab)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Style 2: AURORA CAPSULE — Expanding Luminous Pill with Sliding Label Reveal
// ---------------------------------------------------------------------------

@Composable
internal fun AuroraCapsuleBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val dockShape = RoundedCornerShape(30.dp)
    val accentStart = zenithColors.accent
    val accentEnd = remember(accentStart, isDark) {
        if (isDark) colorLerp(accentStart, Color(0xFFFF8A65), 0.28f)
        else colorLerp(accentStart, Color.Black, 0.16f)
    }

    val outerModifier = if (applySystemBarInsets) {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Box(modifier = outerModifier, contentAlignment = Alignment.Center) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(60.dp)
                .navDockSurface(backdrop = backdrop, shape = dockShape)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            tabs.forEach { tab ->
                val isSelected = tab == selectedTab
                val slotWeight by animateFloatAsState(
                    targetValue = NavBarStyleMath.auroraCapsuleWeight(isSelected, tabs.size),
                    animationSpec = if (zenithColors.performanceMode) tween(140) else spring(
                        dampingRatio = 0.72f,
                        stiffness = 380f
                    ),
                    label = "AuroraWeight_${tab.name}"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.06f else 0.94f,
                    animationSpec = if (zenithColors.performanceMode) tween(120) else spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "AuroraIconScale_${tab.name}"
                )

                val pillShape = RoundedCornerShape(24.dp)
                val interactionSource = remember { MutableInteractionSource() }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(slotWeight)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .shadow(
                                        elevation = if (zenithColors.performanceMode) 0.dp else 8.dp,
                                        shape = pillShape,
                                        ambientColor = accentStart.copy(alpha = 0.45f),
                                        spotColor = accentStart.copy(alpha = 0.45f)
                                    )
                                    .background(
                                        brush = Brush.horizontalGradient(listOf(accentStart, accentEnd)),
                                        shape = pillShape
                                    )
                                    .border(
                                        width = 0.8.dp,
                                        brush = Brush.verticalGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.36f),
                                                Color.White.copy(alpha = 0.06f)
                                            )
                                        ),
                                        shape = pillShape
                                    )
                            } else {
                                Modifier.background(Color.Transparent, pillShape)
                            }
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (!isSelected) ZenithHaptics.tick(context, isNav = true)
                            onTabSelected(tab)
                        }
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .padding(horizontal = if (isSelected) 10.dp else 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        FloatingNavDuotoneIcon(
                            tab = tab,
                            selectionProgress = if (isSelected) 1f else 0f,
                            isDark = if (isSelected) true else isDark,
                            accent = if (isSelected) Color.White else accentStart,
                            performanceMode = zenithColors.performanceMode,
                            inactiveBaseOverride = if (isDark) {
                                Color.White.copy(alpha = 0.62f)
                            } else {
                                Color(0xFF334155).copy(alpha = 0.58f)
                            },
                            inactiveInnerOverride = if (isDark) {
                                Color.White.copy(alpha = 0.96f)
                            } else {
                                Color(0xFF0F172A).copy(alpha = 0.92f)
                            },
                            activeInnerOverride = accentStart,
                            modifier = Modifier
                                .size(21.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                        )

                        AnimatedVisibility(
                            visible = isSelected,
                            enter = fadeIn(tween(200, delayMillis = 35)) +
                                expandHorizontally(
                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                                    expandFrom = Alignment.Start
                                ),
                            exit = fadeOut(tween(90)) +
                                shrinkHorizontally(
                                    animationSpec = tween(140),
                                    shrinkTowards = Alignment.Start
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = tab.title,
                                    color = zenithColors.onAccent,
                                    fontSize = if (tabs.size >= 6) 11.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Style 3: SPATIAL GLASS TILES — Detached Floating Frosted Tiles with Lift
// ---------------------------------------------------------------------------

@Composable
internal fun SpatialGlassTilesBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val accent = zenithColors.accent
    val tileShape = RoundedCornerShape(18.dp)

    val outerModifier = if (applySystemBarInsets) {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Box(modifier = outerModifier, contentAlignment = Alignment.Center) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (tabs.size >= 6) 5.dp else 7.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(66.dp)
        ) {
            tabs.forEach { tab ->
                val isSelected = tab == selectedTab
                val liftY by animateDpAsState(
                    targetValue = if (isSelected) (-5).dp else 0.dp,
                    animationSpec = if (zenithColors.performanceMode) tween(120) else spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "SpatialLift_${tab.name}"
                )
                val tileScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.04f else 0.97f,
                    animationSpec = if (zenithColors.performanceMode) tween(120) else spring(
                        dampingRatio = 0.68f,
                        stiffness = 380f
                    ),
                    label = "SpatialScale_${tab.name}"
                )
                val tiltDeg = remember { Animatable(0f) }
                LaunchedEffect(isSelected) {
                    if (isSelected && !zenithColors.performanceMode) {
                        tiltDeg.snapTo(-6.5f)
                        tiltDeg.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    } else {
                        tiltDeg.snapTo(0f)
                    }
                }
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (isDark) Color.White else accent
                    } else {
                        zenithColors.navInactive
                    },
                    animationSpec = tween(180),
                    label = "SpatialLabel_${tab.name}"
                )
                val selectionProgress by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = tween(200),
                    label = "SpatialSelection_${tab.name}"
                )
                val interactionSource = remember { MutableInteractionSource() }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .offset(y = liftY)
                        .graphicsLayer {
                            scaleX = tileScale
                            scaleY = tileScale
                            rotationZ = tiltDeg.value
                        }
                        .then(
                            if (isSelected && !zenithColors.performanceMode) {
                                Modifier.shadow(
                                    elevation = 10.dp,
                                    shape = tileShape,
                                    ambientColor = accent.copy(alpha = 0.55f),
                                    spotColor = accent.copy(alpha = 0.55f)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .navDockSurface(
                            backdrop = backdrop,
                            shape = tileShape,
                            applyShadow = !isSelected
                        )
                        .then(
                            if (isSelected) {
                                Modifier
                                    .background(
                                        brush = Brush.verticalGradient(
                                            colors = if (isDark) {
                                                listOf(
                                                    accent.copy(alpha = 0.28f),
                                                    accent.copy(alpha = 0.14f)
                                                )
                                            } else {
                                                listOf(
                                                    accent.copy(alpha = 0.16f),
                                                    accent.copy(alpha = 0.08f)
                                                )
                                            }
                                        ),
                                        shape = tileShape
                                    )
                                    .border(
                                        width = 1.15.dp,
                                        brush = Brush.verticalGradient(
                                            listOf(
                                                accent.copy(alpha = 0.85f),
                                                accent.copy(alpha = 0.35f)
                                            )
                                        ),
                                        shape = tileShape
                                    )
                            } else {
                                Modifier
                            }
                        )
                        .clip(tileShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (!isSelected) ZenithHaptics.tick(context, isNav = true)
                            onTabSelected(tab)
                        }
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .padding(horizontal = 2.dp, vertical = 5.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        FloatingNavDuotoneIcon(
                            tab = tab,
                            selectionProgress = selectionProgress,
                            isDark = isDark,
                            accent = accent,
                            performanceMode = zenithColors.performanceMode,
                            inactiveBaseOverride = if (isDark) {
                                Color.White.copy(alpha = 0.60f)
                            } else {
                                Color(0xFF334155).copy(alpha = 0.56f)
                            },
                            inactiveInnerOverride = if (isDark) {
                                Color.White.copy(alpha = 0.94f)
                            } else {
                                Color(0xFF0F172A).copy(alpha = 0.90f)
                            },
                            modifier = Modifier.size(21.dp)
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        Text(
                            text = tab.title,
                            color = labelColor,
                            fontSize = if (tabs.size >= 6) 8.4.sp else 9.4.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Style 4: CYBER BEAM — Architectural Dock with Gliding Laser Rail & Spotlight
// ---------------------------------------------------------------------------

@Composable
internal fun SpotlightBeamBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val tabCount = tabs.size.coerceAtLeast(1)
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val accent = zenithColors.accent
    val dockShape = RoundedCornerShape(22.dp)

    val animatedFraction = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingReleaseVelocity by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedIndex, isDragging) {
        if (!isDragging) {
            val v = pendingReleaseVelocity
            pendingReleaseVelocity = 0f
            animatedFraction.animateTo(
                targetValue = selectedIndex.toFloat(),
                initialVelocity = v,
                animationSpec = if (zenithColors.performanceMode) tween(140) else spring(
                    dampingRatio = 0.70f,
                    stiffness = 380f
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

    Box(modifier = outerModifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(62.dp)
                .navDockSurface(backdrop = backdrop, shape = dockShape)
                .clip(dockShape)
        ) {
            val density = LocalDensity.current
            val totalWidthPx = with(density) { maxWidth.toPx() }
            val slotWidthPx = (totalWidthPx / tabCount).coerceAtLeast(1f)
            val velocityNorm = (abs(animatedFraction.velocity) / 14f).coerceIn(0f, 1f)
            val beamCenterX = (animatedFraction.value + 0.5f) * slotWidthPx

            // Laser top rail + downward volumetric spotlight cone
            Canvas(modifier = Modifier.fillMaxSize()) {
                val h = size.height
                val topBarWidth = (28.dp.toPx() + velocityNorm * 22.dp.toPx()).coerceAtMost(slotWidthPx * 0.9f)
                val bottomConeWidth = (56.dp.toPx() + velocityNorm * 14.dp.toPx()).coerceAtMost(slotWidthPx * 1.3f)

                val conePath = Path().apply {
                    moveTo(beamCenterX - topBarWidth * 0.42f, 2.dp.toPx())
                    lineTo(beamCenterX + topBarWidth * 0.42f, 2.dp.toPx())
                    lineTo(beamCenterX + bottomConeWidth * 0.5f, h)
                    lineTo(beamCenterX - bottomConeWidth * 0.5f, h)
                    close()
                }

                drawPath(
                    path = conePath,
                    brush = Brush.verticalGradient(
                        0.0f to accent.copy(alpha = if (isDark) 0.30f else 0.20f),
                        0.55f to accent.copy(alpha = if (isDark) 0.11f else 0.08f),
                        1.0f to Color.Transparent
                    )
                )

                // Crisp top laser bar with glowing core
                drawRoundRect(
                    color = accent.copy(alpha = 0.45f),
                    topLeft = Offset(beamCenterX - topBarWidth * 0.56f, 0f),
                    size = androidx.compose.ui.geometry.Size(topBarWidth * 1.12f, 5.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(beamCenterX - topBarWidth * 0.5f, 0f),
                    size = androidx.compose.ui.geometry.Size(topBarWidth, 3.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                // Inner bright filament
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.72f),
                    topLeft = Offset(beamCenterX - topBarWidth * 0.28f, 0.5.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(topBarWidth * 0.56f, 1.4.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navDragScrubber(
                        tabCount = tabCount,
                        slotWidthPx = slotWidthPx,
                        tabs = tabs,
                        animatedFraction = animatedFraction,
                        currentSelectedTab = selectedTab,
                        onDraggingChange = { isDragging = it },
                        onReleaseVelocity = { pendingReleaseVelocity = it },
                        onPressProgress = {},
                        onTabSelected = onTabSelected
                    )
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val activeVisualIndex = animatedFraction.value.roundToInt().coerceIn(0, tabCount - 1)
                tabs.forEachIndexed { idx, tab ->
                    val isHighlighted = if (isDragging) idx == activeVisualIndex else tab == selectedTab
                    val focus = NavBarStyleMath.orbitFocusWeight(animatedFraction.value, idx)
                    val iconScale by animateFloatAsState(
                        targetValue = if (isHighlighted) 1.12f else 0.94f,
                        animationSpec = if (zenithColors.performanceMode) tween(120) else spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "BeamScale_${tab.name}"
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isHighlighted) zenithColors.navActive else zenithColors.navInactive,
                        animationSpec = tween(180),
                        label = "BeamLabel_${tab.name}"
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics {
                                role = Role.Tab
                                selected = tab == selectedTab
                            }
                            .padding(top = 4.dp, bottom = 3.dp, start = 2.dp, end = 2.dp)
                    ) {
                        FloatingNavDuotoneIcon(
                            tab = tab,
                            selectionProgress = focus,
                            isDark = isDark,
                            accent = accent,
                            performanceMode = zenithColors.performanceMode,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                    translationY = -focus * 1.5.dp.toPx()
                                }
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = tab.title,
                            color = labelColor,
                            fontSize = if (tabs.size >= 6) 8.8.sp else 9.8.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Style 5: ORBIT BAR — Rotating Orbital Halo & Magnetic Distance Magnification
// ---------------------------------------------------------------------------

@Composable
internal fun OrbitalHaloBottomBar(
    selectedTab: BottomNavTab,
    backdrop: LayerBackdrop,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val tabCount = tabs.size.coerceAtLeast(1)
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val accent = zenithColors.accent
    val dockShape = RoundedCornerShape(32.dp)

    val animatedFraction = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingReleaseVelocity by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedIndex, isDragging) {
        if (!isDragging) {
            val v = pendingReleaseVelocity
            pendingReleaseVelocity = 0f
            animatedFraction.animateTo(
                targetValue = selectedIndex.toFloat(),
                initialVelocity = v,
                animationSpec = if (zenithColors.performanceMode) tween(160) else spring(
                    dampingRatio = 0.66f,
                    stiffness = 320f
                )
            )
        }
    }

    val orbitAngle: Float = if (zenithColors.performanceMode) {
        35f
    } else {
        val transition = rememberInfiniteTransition(label = "OrbitHaloSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "OrbitRingAngle"
        )
        angle
    }

    val outerModifier = if (applySystemBarInsets) {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Box(modifier = outerModifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(64.dp)
                .navDockSurface(backdrop = backdrop, shape = dockShape)
                .padding(horizontal = 6.dp)
        ) {
            val density = LocalDensity.current
            val totalWidthPx = with(density) { maxWidth.toPx() }
            val slotWidthPx = (totalWidthPx / tabCount).coerceAtLeast(1f)
            val haloCenterX = (animatedFraction.value + 0.5f) * slotWidthPx

            // Traveling Orbital Halo Ring positioned smoothly behind active icon
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerY = size.height * 0.40f
                val ringRadius = 17.5.dp.toPx()

                // Soft glowing disk
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isDark) 0.30f else 0.20f),
                            accent.copy(alpha = if (isDark) 0.10f else 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(haloCenterX, centerY),
                        radius = ringRadius * 1.35f
                    ),
                    radius = ringRadius * 1.35f,
                    center = Offset(haloCenterX, centerY)
                )

                // Rotating dual orbital arcs
                val arcRect = Rect(
                    haloCenterX - ringRadius,
                    centerY - ringRadius,
                    haloCenterX + ringRadius,
                    centerY + ringRadius
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            accent.copy(alpha = 0.05f),
                            accent,
                            Color.White.copy(alpha = 0.85f),
                            accent.copy(alpha = 0.05f)
                        ),
                        center = Offset(haloCenterX, centerY)
                    ),
                    startAngle = orbitAngle,
                    sweepAngle = 135f,
                    useCenter = false,
                    topLeft = arcRect.topLeft,
                    size = arcRect.size,
                    style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent.copy(alpha = 0.60f),
                    startAngle = orbitAngle + 180f,
                    sweepAngle = 105f,
                    useCenter = false,
                    topLeft = arcRect.topLeft,
                    size = arcRect.size,
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navDragScrubber(
                        tabCount = tabCount,
                        slotWidthPx = slotWidthPx,
                        tabs = tabs,
                        animatedFraction = animatedFraction,
                        currentSelectedTab = selectedTab,
                        onDraggingChange = { isDragging = it },
                        onReleaseVelocity = { pendingReleaseVelocity = it },
                        onPressProgress = {},
                        onTabSelected = onTabSelected
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val activeVisualIndex = animatedFraction.value.roundToInt().coerceIn(0, tabCount - 1)
                tabs.forEachIndexed { idx, tab ->
                    val isHighlighted = if (isDragging) idx == activeVisualIndex else tab == selectedTab
                    val focus = NavBarStyleMath.orbitFocusWeight(animatedFraction.value, idx)
                    val rippleScale = NavBarStyleMath.orbitRippleScale(animatedFraction.value, idx)
                    val labelColor by animateColorAsState(
                        targetValue = if (isHighlighted) accent else zenithColors.navInactive,
                        animationSpec = tween(180),
                        label = "OrbitLabel_${tab.name}"
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics {
                                role = Role.Tab
                                selected = tab == selectedTab
                            }
                            .padding(horizontal = 2.dp, vertical = 4.dp)
                    ) {
                        FloatingNavDuotoneIcon(
                            tab = tab,
                            selectionProgress = focus,
                            isDark = isDark,
                            accent = accent,
                            performanceMode = zenithColors.performanceMode,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = rippleScale
                                    scaleY = rippleScale
                                    translationY = -focus * 2.dp.toPx()
                                }
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        Text(
                            text = tab.title,
                            color = labelColor,
                            fontSize = if (tabs.size >= 6) 8.8.sp else 9.8.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Style 6: CLASSIC MATERIAL — Standard Full-Width Android Material 3 Bar
// ---------------------------------------------------------------------------

@Composable
internal fun ClassicMaterialBottomBar(
    selectedTab: BottomNavTab,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    applySystemBarInsets: Boolean = true
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val accent = zenithColors.accent
    val barBg = if (isDark) Color(0xFF101118) else Color(0xFFFFFFFF)
    val indicatorColor = accent.copy(alpha = if (isDark) 0.22f else 0.14f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .then(if (applySystemBarInsets) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
    ) {
        HorizontalDivider(
            color = zenithColors.divider,
            thickness = 0.75.dp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val isSelected = tab == selectedTab
                val indicatorScale by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0.35f,
                    animationSpec = if (zenithColors.performanceMode) tween(100) else spring(
                        dampingRatio = 0.74f,
                        stiffness = 460f
                    ),
                    label = "MaterialPillScale_${tab.name}"
                )
                val indicatorAlpha by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = tween(160),
                    label = "MaterialPillAlpha_${tab.name}"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) accent else zenithColors.navInactive,
                    animationSpec = tween(180),
                    label = "MaterialTint_${tab.name}"
                )
                val interactionSource = remember { MutableInteractionSource() }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (!isSelected) ZenithHaptics.tick(context, isNav = true)
                            onTabSelected(tab)
                        }
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .padding(horizontal = 2.dp, vertical = 6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.height(30.dp)
                    ) {
                        // Material 3 expanding indicator pill
                        Box(
                            modifier = Modifier
                                .width(54.dp)
                                .height(30.dp)
                                .graphicsLayer {
                                    scaleX = indicatorScale
                                    alpha = indicatorAlpha
                                }
                                .clip(RoundedCornerShape(15.dp))
                                .background(indicatorColor)
                        )
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(3.dp))

                    Text(
                        text = tab.title,
                        color = contentColor,
                        fontSize = if (tabs.size >= 6) 9.2.sp else 10.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
