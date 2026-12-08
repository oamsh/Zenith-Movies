package com.oam.zenithmovies.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oam.zenithmovies.streaming.subtitles.DualSubtitleState
import com.oam.zenithmovies.streaming.subtitles.SubtitleMode

@Composable
fun DualSubtitleOverlay(
    state: DualSubtitleState,
    controlsVisible: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Translation Progress Banner (top-right corner)
        AnimatedVisibility(
            visible = state.isTranslating,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 16.dp)
        ) {
            val targetName = state.selectedLanguage?.displayName ?: "Selected Language"
            Box(
                modifier = Modifier
                    .background(Color(0xFF1E1E28).copy(alpha = 0.94f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Translating to $targetName... ${state.translationProgress}%",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Translation Error Banner
        AnimatedVisibility(
            visible = !state.translationError.isNullOrBlank() &&
                !state.isTranslating &&
                !state.translationError.contains("cancel", ignoreCase = true),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(Color(0xFFB71C1C).copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = state.translationError ?: "",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Single Active Subtitle Track (Auto-Translated or Original)
        val textToRender = state.activeCueText ?: state.secondaryCueText ?: state.primaryCueText
        if (state.mode != SubtitleMode.OFF && !textToRender.isNullOrBlank()) {
            val bottomPadding = if (controlsVisible) 92.dp else 36.dp
            val isAutoTranslated = state.mode == SubtitleMode.AUTO_TRANSLATE
            val textColor = if (isAutoTranslated) Color(0xFFFFEB3B) else Color.White

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomPadding, start = 24.dp, end = 24.dp)
            ) {
                SubtitleTextPill(
                    text = textToRender,
                    fontSizeSp = state.fontSizeSp,
                    textColor = textColor,
                    hasBackground = state.backgroundBoxEnabled
                )
            }
        }
    }
}

@Composable
private fun SubtitleTextPill(
    text: String,
    fontSizeSp: Float,
    textColor: Color,
    hasBackground: Boolean,
    modifier: Modifier = Modifier
) {
    val pillModifier = if (hasBackground) {
        modifier
            .background(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 14.dp, vertical = 6.dp)
    } else {
        modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    }

    Box(
        modifier = pillModifier,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black,
                    offset = Offset(2f, 2f),
                    blurRadius = 4f
                )
            )
        )
    }
}
