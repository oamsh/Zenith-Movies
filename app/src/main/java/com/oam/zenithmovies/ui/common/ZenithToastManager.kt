package com.oam.zenithmovies.ui.common

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Global Liquid Glass toast coordinator.
 *
 * When a [LiquidGlassToastHost] is mounted in the foreground Activity, messages render inside an
 * iOS-style blurred, specular-rimmed Liquid Glass pill overlay. When invoked while no UI host is
 * active (such as a background download notification service), it falls back to the system toast.
 */
object ZenithToastManager {

    data class ToastMessage(
        val id: Long,
        val text: String,
        val durationMs: Long
    )

    private val idCounter = AtomicLong(0L)
    private val activeHosts = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    private val _currentToast = MutableStateFlow<ToastMessage?>(null)
    val currentToast: StateFlow<ToastMessage?> = _currentToast.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun registerHost() {
        activeHosts.incrementAndGet()
    }

    fun unregisterHost() {
        val next = activeHosts.decrementAndGet()
        if (next < 0) {
            activeHosts.set(0)
        }
    }

    fun show(message: String, isLong: Boolean = false) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val ctx = appContext
        if (activeHosts.get() > 0 || ctx == null) {
            _currentToast.value = ToastMessage(
                id = idCounter.incrementAndGet(),
                text = clean,
                durationMs = if (isLong) 3400L else 2200L
            )
            return
        }
        mainHandler.post {
            Toast.makeText(
                ctx,
                clean,
                if (isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun show(context: Context, message: String, isLong: Boolean = false) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        show(message = message, isLong = isLong)
    }

    fun dismiss(id: Long) {
        val current = _currentToast.value
        if (current != null && current.id == id) {
            _currentToast.value = null
        }
    }
}

@Composable
fun LiquidGlassToastHost(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 88.dp
) {
    DisposableEffect(Unit) {
        ZenithToastManager.registerHost()
        onDispose {
            ZenithToastManager.unregisterHost()
        }
    }

    val latestToast by ZenithToastManager.currentToast.collectAsState()
    var renderedToast by remember { mutableStateOf<ZenithToastManager.ToastMessage?>(null) }
    if (latestToast != null) {
        renderedToast = latestToast
    }

    LaunchedEffect(latestToast?.id) {
        val toast = latestToast ?: return@LaunchedEffect
        delay(toast.durationMs)
        ZenithToastManager.dismiss(toast.id)
    }

    val accent = MaterialTheme.colorScheme.primary
    val pillShape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = latestToast != null,
            enter = fadeIn(animationSpec = tween(durationMillis = 190)) +
                scaleIn(initialScale = 0.92f, animationSpec = tween(durationMillis = 210)) +
                slideInVertically(animationSpec = tween(durationMillis = 210)) { it / 3 },
            exit = fadeOut(animationSpec = tween(durationMillis = 170)) +
                scaleOut(targetScale = 0.94f, animationSpec = tween(durationMillis = 160))
        ) {
            val zenithColors = ZenithTheme.colors
            val active = renderedToast ?: return@AnimatedVisibility
            val isDark = zenithColors.isDark
            val glassModifier = if (backdrop != null) {
                Modifier.liquidGlassSurface(
                    backdrop = backdrop,
                    shape = pillShape,
                    blurRadius = 22.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 22.dp,
                    surfaceTint = zenithColors.glassModalTint,
                    fallbackTint = zenithColors.glassModalFallbackTint,
                    highlightAlpha = if (isDark) 0.72f else 0.45f,
                    shadowRadius = 22.dp,
                    shadowAlpha = if (isDark) 0.56f else 0.18f,
                    innerShadowColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f),
                    borderWidth = 0.85.dp
                )
            } else {
                Modifier
                    .clip(pillShape)
                    .background(zenithColors.glassModalFallbackTint, pillShape)
                    .border(
                        width = 0.85.dp,
                        brush = Brush.verticalGradient(
                            colors = if (isDark) {
                                listOf(
                                    Color.White.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.10f),
                                    Color.White.copy(alpha = 0.20f)
                                )
                            } else {
                                listOf(
                                    Color.Black.copy(alpha = 0.08f),
                                    Color.Black.copy(alpha = 0.14f)
                                )
                            }
                        ),
                        shape = pillShape
                    )
            }

            Row(
                modifier = glassModifier
                    .widthIn(max = 360.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = active.text,
                    color = zenithColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
