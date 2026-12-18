package com.oam.zenithmovies.ui.common

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.PerformanceModePolicy
import com.oam.zenithmovies.data.repository.ScrollAnimationStyle
import kotlin.math.abs

data class DetailsPosterScrollValues(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val translationY: Float = 0f,
    val blurRadiusPx: Float = 0f
)

data class ScrollTransformValues(
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f
)

/**
 * Pure GPU-friendly transform math for horizontal carousels and vertical pages/grids.
 * Keeping transform math pure enables deterministic unit testing and allocation-free runtime execution.
 */
object ScrollAnimationMath {

    fun computeHorizontalTransform(
        itemCenterPx: Float,
        viewportStartPx: Float,
        viewportEndPx: Float,
        motionFactor: Float,
        style: ScrollAnimationStyle
    ): ScrollTransformValues {
        val m = motionFactor.coerceIn(0f, 1f)
        if (m <= 0.001f) return ScrollTransformValues()

        val span = (viewportEndPx - viewportStartPx).coerceAtLeast(1f)
        val halfSpan = span * 0.5f
        val viewportCenter = viewportStartPx + halfSpan
        val norm = ((itemCenterPx - viewportCenter) / halfSpan).coerceIn(-1.25f, 1.25f)
        val absDist = abs(norm).coerceIn(0f, 1f)

        val base = when (style) {
            ScrollAnimationStyle.SILK_SCALE -> ScrollTransformValues(
                scale = lerp(1f, 0.87f, absDist * absDist),
                alpha = lerp(1f, 0.58f, absDist * absDist),
                translationY = absDist * 12f
            )
            ScrollAnimationStyle.DEPTH_PERSPECTIVE -> ScrollTransformValues(
                scale = lerp(1f, 0.88f, absDist),
                alpha = lerp(1f, 0.62f, absDist * absDist),
                rotationY = -norm * 18f
            )
            ScrollAnimationStyle.CAROUSEL_DECK -> ScrollTransformValues(
                scale = lerp(1f, 0.86f, absDist),
                alpha = lerp(1f, 0.62f, absDist),
                translationY = absDist * absDist * 20f,
                rotationZ = norm * 6.5f
            )
            ScrollAnimationStyle.FLUID_GLIDE -> ScrollTransformValues(
                scale = lerp(1f, 0.91f, absDist),
                alpha = lerp(1f, 0.50f, absDist * absDist),
                translationX = -norm * 18f
            )
        }

        return interpolateWithMotion(base, m)
    }

    fun computeVerticalTransform(
        itemTopPx: Float,
        itemBottomPx: Float,
        viewportStartPx: Float,
        viewportEndPx: Float,
        motionFactor: Float,
        style: ScrollAnimationStyle,
        columnBias: Float = 0f
    ): ScrollTransformValues {
        val m = motionFactor.coerceIn(0f, 1f)
        if (m <= 0.001f) return ScrollTransformValues()

        val span = (viewportEndPx - viewportStartPx).coerceAtLeast(1f)
        val itemCenter = (itemTopPx + itemBottomPx) * 0.5f
        val topZone = span * 0.22f
        val bottomZone = span * 0.24f

        val topDist = ((viewportStartPx + topZone) - itemCenter) / topZone.coerceAtLeast(1f)
        val bottomDist = (itemCenter - (viewportEndPx - bottomZone)) / bottomZone.coerceAtLeast(1f)

        val signedEdge: Float
        val edge: Float
        when {
            topDist > 0f -> {
                edge = topDist.coerceIn(0f, 1f)
                signedEdge = -1f
            }
            bottomDist > 0f -> {
                edge = bottomDist.coerceIn(0f, 1f)
                signedEdge = 1f
            }
            else -> {
                edge = 0f
                signedEdge = 0f
            }
        }

        // Subtle whole-list motion breath plus stronger top/bottom edge reveal
        val effective = (edge * 0.85f + 0.15f).coerceIn(0f, 1f)
        val base = when (style) {
            ScrollAnimationStyle.SILK_SCALE -> ScrollTransformValues(
                scale = lerp(1f, 0.90f, edge * edge),
                alpha = lerp(1f, 0.52f, edge * edge),
                translationY = signedEdge * edge * 14f
            )
            ScrollAnimationStyle.DEPTH_PERSPECTIVE -> ScrollTransformValues(
                scale = lerp(1f, 0.91f, effective),
                alpha = lerp(1f, 0.58f, edge * edge),
                rotationX = -signedEdge * edge * 15f,
                rotationY = columnBias * edge * 7f
            )
            ScrollAnimationStyle.CAROUSEL_DECK -> ScrollTransformValues(
                scale = lerp(1f, 0.90f, edge),
                alpha = lerp(1f, 0.56f, edge),
                translationY = signedEdge * edge * 18f,
                rotationZ = columnBias * edge * 4.5f
            )
            ScrollAnimationStyle.FLUID_GLIDE -> ScrollTransformValues(
                scale = lerp(1f, 0.93f, edge),
                alpha = lerp(1f, 0.44f, edge * edge),
                translationY = signedEdge * edge * 24f
            )
        }

        return interpolateWithMotion(base, m)
    }

    private fun interpolateWithMotion(target: ScrollTransformValues, motion: Float): ScrollTransformValues {
        if (motion >= 0.999f) return target
        return ScrollTransformValues(
            scale = lerp(1f, target.scale, motion),
            alpha = lerp(1f, target.alpha, motion),
            translationX = target.translationX * motion,
            translationY = target.translationY * motion,
            rotationX = target.rotationX * motion,
            rotationY = target.rotationY * motion,
            rotationZ = target.rotationZ * motion
        )
    }

    fun computeDetailsPosterTransform(
        scrollOffsetPx: Float,
        heroHeightPx: Float
    ): DetailsPosterScrollValues {
        val safeHeight = heroHeightPx.coerceAtLeast(1f)
        val raw = (scrollOffsetPx.coerceAtLeast(0f) / (safeHeight * 0.85f)).coerceIn(0f, 1f)
        // Smoothstep S-curve for silky fade-out on scroll down and fade-in on scroll up
        val eased = raw * raw * (3f - 2f * raw)
        return DetailsPosterScrollValues(
            alpha = (1f - eased).coerceIn(0f, 1f),
            scale = lerp(1f, 1.12f, eased),
            translationY = scrollOffsetPx.coerceIn(0f, safeHeight) * 0.36f,
            blurRadiusPx = eased * 18f
        )
    }
}

data class EffectiveScrollAnimationConfig(
    val enabled: Boolean,
    val style: ScrollAnimationStyle
)

@Composable
fun rememberEffectiveScrollAnimationConfig(): EffectiveScrollAnimationConfig {
    val context = LocalContext.current
    val appearanceManager = remember(context) { AppearancePreferencesManager.getInstance(context) }
    val config by appearanceManager.configFlow.collectAsState()
    val effectiveEnabled = PerformanceModePolicy.effectiveScrollAnimationsEnabled(
        userScrollAnimationsEnabled = config.scrollAnimationsEnabled,
        performanceMode = config.performanceModeEnabled
    )
    return remember(effectiveEnabled, config.scrollAnimationStyle) {
        EffectiveScrollAnimationConfig(
            enabled = effectiveEnabled,
            style = config.scrollAnimationStyle
        )
    }
}

@Composable
fun rememberScrollMotionState(
    isScrollInProgress: Boolean,
    enabled: Boolean
): State<Float> {
    if (!enabled) {
        return rememberUpdatedState(0f)
    }
    return animateFloatAsState(
        targetValue = if (isScrollInProgress) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isScrollInProgress) 180 else 320,
            easing = FastOutSlowInEasing
        ),
        label = "ScrollMotionState"
    )
}

/**
 * GPU-only (zero-recomposition) horizontal card scroll animation modifier.
 */
fun Modifier.animatedHorizontalCard(
    listState: LazyListState,
    itemKey: Any?,
    itemIndex: Int,
    motionState: State<Float>,
    enabled: Boolean,
    style: ScrollAnimationStyle
): Modifier {
    if (!enabled) return this
    return graphicsLayer {
        val motion = motionState.value
        if (motion <= 0.001f) return@graphicsLayer
        val layoutInfo = listState.layoutInfo
        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { info ->
            (itemKey != null && info.key == itemKey) || info.index == itemIndex
        } ?: return@graphicsLayer

        val t = ScrollAnimationMath.computeHorizontalTransform(
            itemCenterPx = itemInfo.offset + (itemInfo.size * 0.5f),
            viewportStartPx = layoutInfo.viewportStartOffset.toFloat(),
            viewportEndPx = layoutInfo.viewportEndOffset.toFloat(),
            motionFactor = motion,
            style = style
        )
        scaleX = t.scale
        scaleY = t.scale
        alpha = t.alpha
        translationX = t.translationX
        translationY = t.translationY
        rotationX = t.rotationX
        rotationY = t.rotationY
        rotationZ = t.rotationZ
        if (t.rotationX != 0f || t.rotationY != 0f) {
            cameraDistance = 14f * density
        }
    }
}

/**
 * GPU-only (zero-recomposition) vertical LazyColumn item scroll animation modifier.
 */
fun Modifier.animatedVerticalItem(
    listState: LazyListState,
    itemKey: Any?,
    itemIndex: Int,
    motionState: State<Float>,
    enabled: Boolean,
    style: ScrollAnimationStyle
): Modifier {
    if (!enabled) return this
    return graphicsLayer {
        val motion = motionState.value
        if (motion <= 0.001f) return@graphicsLayer
        val layoutInfo = listState.layoutInfo
        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { info ->
            (itemKey != null && info.key == itemKey) || info.index == itemIndex
        } ?: return@graphicsLayer

        val t = ScrollAnimationMath.computeVerticalTransform(
            itemTopPx = itemInfo.offset.toFloat(),
            itemBottomPx = (itemInfo.offset + itemInfo.size).toFloat(),
            viewportStartPx = layoutInfo.viewportStartOffset.toFloat(),
            viewportEndPx = layoutInfo.viewportEndOffset.toFloat(),
            motionFactor = motion,
            style = style,
            columnBias = 0f
        )
        scaleX = t.scale
        scaleY = t.scale
        alpha = t.alpha
        translationX = t.translationX
        translationY = t.translationY
        rotationX = t.rotationX
        rotationY = t.rotationY
        rotationZ = t.rotationZ
        if (t.rotationX != 0f || t.rotationY != 0f) {
            cameraDistance = 14f * density
        }
    }
}

/**
 * GPU-only (zero-recomposition) vertical LazyVerticalGrid card scroll animation modifier.
 */
fun Modifier.animatedGridCard(
    gridState: LazyGridState,
    itemKey: Any?,
    itemIndex: Int,
    columnIndex: Int,
    totalColumns: Int = 3,
    motionState: State<Float>,
    enabled: Boolean,
    style: ScrollAnimationStyle
): Modifier {
    if (!enabled) return this
    return graphicsLayer {
        val motion = motionState.value
        if (motion <= 0.001f) return@graphicsLayer
        val layoutInfo = gridState.layoutInfo
        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { info ->
            (itemKey != null && info.key == itemKey) || info.index == itemIndex
        } ?: return@graphicsLayer

        val centerCol = (totalColumns - 1) * 0.5f
        val columnBias = if (centerCol > 0f) ((columnIndex - centerCol) / centerCol).coerceIn(-1f, 1f) else 0f
        val t = ScrollAnimationMath.computeVerticalTransform(
            itemTopPx = itemInfo.offset.y.toFloat(),
            itemBottomPx = (itemInfo.offset.y + itemInfo.size.height).toFloat(),
            viewportStartPx = layoutInfo.viewportStartOffset.toFloat(),
            viewportEndPx = layoutInfo.viewportEndOffset.toFloat(),
            motionFactor = motion,
            style = style,
            columnBias = columnBias
        )
        scaleX = t.scale
        scaleY = t.scale
        alpha = t.alpha
        translationX = t.translationX
        translationY = t.translationY
        rotationX = t.rotationX
        rotationY = t.rotationY
        rotationZ = t.rotationZ
        if (t.rotationX != 0f || t.rotationY != 0f) {
            cameraDistance = 14f * density
        }
    }
}

/**
 * GPU-only Details hero poster effect: slowly fades out with subtle zoom, mist blur, and parallax
 * as the user scrolls down, and reverses smoothly back in when scrolling up.
 */
fun Modifier.detailsPosterScrollEffect(
    scrollState: ScrollState,
    heroHeight: Dp = 450.dp,
    performanceMode: Boolean = false
): Modifier = graphicsLayer {
    val heroPx = heroHeight.toPx()
    val t = ScrollAnimationMath.computeDetailsPosterTransform(
        scrollOffsetPx = scrollState.value.toFloat(),
        heroHeightPx = heroPx
    )
    alpha = t.alpha
    if (!performanceMode) {
        scaleX = t.scale
        scaleY = t.scale
        translationY = t.translationY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            renderEffect = if (t.blurRadiusPx > 0.6f) {
                RenderEffect.createBlurEffect(
                    t.blurRadiusPx,
                    t.blurRadiusPx,
                    Shader.TileMode.CLAMP
                ).asComposeRenderEffect()
            } else {
                null
            }
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        renderEffect = null
    }
}
