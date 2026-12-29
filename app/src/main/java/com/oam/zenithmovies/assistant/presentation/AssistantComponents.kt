package com.oam.zenithmovies.assistant.presentation

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.oam.zenithmovies.assistant.domain.QueryFilters
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.common.liquidGlassSurface
import com.oam.zenithmovies.ui.theme.ZenithTheme

@Composable
fun AssistantHeader(
    backdrop: Backdrop,
    isOnlineHealthy: Boolean,
    showResetAction: Boolean,
    onBackClick: () -> Unit,
    onResetClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val statusColor = if (isOnlineHealthy) Color(0xFF10B981) else Color(0xFFF59E0B)
    val statusLabel = if (isOnlineHealthy) "Online • Real-time Discovery" else "Connection Issue • Tap Retry"

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .liquidGlassSurface(
                            backdrop = backdrop,
                            shape = CircleShape,
                            blurRadius = 10.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 16.dp,
                            surfaceTint = zenithColors.glassSurfaceTint,
                            fallbackTint = zenithColors.glassFallbackTint
                        )
                        .clip(CircleShape)
                        .clickable {
                            ZenithHaptics.tick(context, isNav = true)
                            onBackClick()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = zenithColors.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(zenithColors.accent, zenithColors.accent.copy(alpha = 0.72f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Zenith Assistant",
                            tint = zenithColors.onAccent,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "Zenith Assistant",
                            color = zenithColors.textPrimary,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.5.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = statusLabel,
                                color = statusColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (showResetAction) {
                Surface(
                    onClick = {
                        ZenithHaptics.click(context)
                        onResetClick()
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = zenithColors.surfaceElevated,
                    border = BorderStroke(0.8.dp, zenithColors.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Clear Conversation",
                            tint = zenithColors.textPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Clear",
                            color = zenithColors.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActiveContextFilterBar(
    filters: QueryFilters,
    onRemoveCountry: () -> Unit,
    onRemoveLanguage: () -> Unit,
    onRemoveGenre: (String) -> Unit,
    onRemoveYear: () -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onRemoveMood: () -> Unit,
    onRemoveSimilar: () -> Unit,
    onRemoveTitle: () -> Unit,
    onRemoveSort: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasVisibleChip = filters.country != null ||
        filters.language != null ||
        filters.genreSpecs.isNotEmpty() ||
        filters.keywords.isNotEmpty() ||
        filters.mood != null ||
        !filters.similarToTitle.isNullOrBlank() ||
        !filters.titleQuery.isNullOrBlank() ||
        filters.yearFilter != null ||
        filters.actors.isNotEmpty() ||
        filters.directors.isNotEmpty() ||
        !filters.personQuery.isNullOrBlank() ||
        filters.sortPreference.name != "RELEVANCE"
    if (!hasVisibleChip) return
    val zenithColors = ZenithTheme.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Active:",
            color = zenithColors.textMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        filters.country?.let { c ->
            RemovableFilterChip(label = c.demonym, onRemove = onRemoveCountry)
        }
        filters.language?.let { lang ->
            RemovableFilterChip(label = lang.displayName, onRemove = onRemoveLanguage)
        }
        filters.genreSpecs.forEach { spec ->
            val name = spec.displayNames.joinToString(" / ")
            RemovableFilterChip(label = name, onRemove = { onRemoveGenre(spec.displayNames.first()) })
        }
        filters.keywords.forEach { kw ->
            RemovableFilterChip(label = kw.canonicalName, onRemove = { onRemoveKeyword(kw.canonicalName) })
        }
        filters.mood?.let { m ->
            RemovableFilterChip(label = m.label, onRemove = onRemoveMood)
        }
        filters.similarToTitle?.let { sim ->
            RemovableFilterChip(label = "Like: $sim", onRemove = onRemoveSimilar)
        }
        filters.titleQuery?.let { tq ->
            RemovableFilterChip(label = "Title: $tq", onRemove = onRemoveTitle)
        }
        filters.yearFilter?.let { yf ->
            RemovableFilterChip(label = yf.displayLabel, onRemove = onRemoveYear)
        }
        filters.actors.forEach { actor ->
            StaticFilterPill(label = "Cast: $actor")
        }
        filters.directors.forEach { dir ->
            StaticFilterPill(label = "Dir: $dir")
        }
        if (filters.actors.isEmpty() && filters.directors.isEmpty() && !filters.personQuery.isNullOrBlank()) {
            StaticFilterPill(label = filters.personQuery)
        }
        if (filters.sortPreference.name != "RELEVANCE") {
            RemovableFilterChip(label = filters.sortPreference.displayLabel, onRemove = onRemoveSort)
        }
    }
}

@Composable
private fun RemovableFilterChip(label: String, onRemove: () -> Unit) {
    val zenithColors = ZenithTheme.colors
    Surface(
        onClick = onRemove,
        shape = RoundedCornerShape(999.dp),
        color = zenithColors.accentSoft,
        border = BorderStroke(0.8.dp, zenithColors.accentBorder)
    ) {
        Row(
            modifier = Modifier.padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                color = zenithColors.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Remove $label",
                tint = zenithColors.accent,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
private fun StaticFilterPill(label: String) {
    val zenithColors = ZenithTheme.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = zenithColors.accentSoft,
        border = BorderStroke(0.8.dp, zenithColors.accentBorder)
    ) {
        Text(
            text = label,
            color = zenithColors.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantWelcomeContent(
    prompts: List<String>,
    onPromptClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(zenithColors.accentSoft)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = zenithColors.accent,
                modifier = Modifier.size(30.dp)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Your next movie starts here.",
                color = zenithColors.textPrimary,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Discover movies by genre, country, mood, actors and more.",
                color = zenithColors.textSecondary,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center
            )
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = zenithColors.surface,
            border = BorderStroke(0.8.dp, zenithColors.cardBorder)
        ) {
            Text(
                text = "Real-time Live TMDB Discovery · Movies, Cast, Genres & Moods",
                color = zenithColors.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            prompts.forEach { prompt ->
                Surface(
                    onClick = {
                        ZenithHaptics.tick(context)
                        onPromptClick(prompt)
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = zenithColors.surface,
                    border = BorderStroke(0.9.dp, zenithColors.cardBorder)
                ) {
                    Text(
                        text = prompt,
                        color = zenithColors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantMessageBubble(
    message: AssistantChatMessage,
    onSuggestionClick: (String) -> Unit,
    onViewDetails: (Int) -> Unit
) {
    val zenithColors = ZenithTheme.colors
    val context = LocalContext.current

    if (message.sender == ChatSender.USER) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                color = zenithColors.accent,
                modifier = Modifier.widthIn(max = 290.dp)
            ) {
                Text(
                    text = message.text,
                    color = zenithColors.onAccent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(zenithColors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = zenithColors.accent,
                    modifier = Modifier.size(14.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                shape = RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                color = zenithColors.surface,
                border = BorderStroke(0.9.dp, zenithColors.cardBorder),
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = message.text,
                        color = zenithColors.textPrimary,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )

                    if (message.appliedFilterBadges.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            message.appliedFilterBadges.forEach { badge ->
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = zenithColors.surfaceElevated,
                                    border = BorderStroke(0.6.dp, zenithColors.cardBorder)
                                ) {
                                    Text(
                                        text = badge,
                                        color = zenithColors.textSecondary,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (message.quickSuggestions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            message.quickSuggestions.forEach { chip ->
                                Surface(
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        onSuggestionClick(chip)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = zenithColors.accentSoft,
                                    border = BorderStroke(0.8.dp, zenithColors.accentBorder)
                                ) {
                                    Text(
                                        text = chip,
                                        color = zenithColors.accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (message.recommendations.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                message.recommendations.forEach { rec ->
                    MovieRecommendationCard(
                        recommendation = rec,
                        onViewDetails = onViewDetails
                    )
                }

                if (message.footerActions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        message.footerActions.forEach { actionChip ->
                            Surface(
                                onClick = {
                                    ZenithHaptics.tick(context)
                                    onSuggestionClick(actionChip)
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = zenithColors.accentSoft,
                                border = BorderStroke(0.9.dp, zenithColors.accentBorder)
                            ) {
                                Text(
                                    text = actionChip,
                                    color = zenithColors.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AssistantTypingBubble() {
    val zenithColors = ZenithTheme.colors
    val infinite = rememberInfiniteTransition(label = "AssistantTyping")
    val alpha1 by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "dot1"
    )
    val alpha2 by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, delayMillis = 140), RepeatMode.Reverse),
        label = "dot2"
    )
    val alpha3 by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, delayMillis = 280), RepeatMode.Reverse),
        label = "dot3"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(zenithColors.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = zenithColors.accent,
                modifier = Modifier.size(14.dp)
            )
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = zenithColors.surface,
            border = BorderStroke(0.9.dp, zenithColors.cardBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(alpha1, alpha2, alpha3).forEach { a ->
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .alpha(a)
                            .clip(CircleShape)
                            .background(zenithColors.accent)
                    )
                }
            }
        }
    }
}

@Composable
fun AssistantInputBar(
    inputText: String,
    livePreviewBadges: List<String>,
    backdrop: Backdrop,
    onInputChanged: (String) -> Unit,
    onClearInput: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (livePreviewBadges.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Detected:",
                    color = zenithColors.textMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                livePreviewBadges.forEach { badge ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = zenithColors.surfaceElevated,
                        border = BorderStroke(0.6.dp, zenithColors.cardBorder)
                    ) {
                        Text(
                            text = badge,
                            color = zenithColors.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = RoundedCornerShape(26.dp),
                    blurRadius = 16.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 20.dp,
                    surfaceTint = zenithColors.glassSurfaceTint,
                    fallbackTint = zenithColors.glassFallbackTint
                )
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (inputText.isEmpty()) {
                    Text(
                        text = "Ask e.g. \"Korean thrillers after 2020\"...",
                        color = zenithColors.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = inputText,
                    onValueChange = onInputChanged,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = zenithColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(zenithColors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (inputText.isNotBlank()) {
                            ZenithHaptics.click(context)
                            onSend()
                        }
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (inputText.isNotEmpty()) {
                IconButton(
                    onClick = {
                        ZenithHaptics.tick(context)
                        onClearInput()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear input",
                        tint = zenithColors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            val canSend = inputText.isNotBlank()
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (canSend) zenithColors.accent else zenithColors.surfaceElevated)
                    .clickable(enabled = canSend) {
                        ZenithHaptics.click(context)
                        onSend()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (canSend) zenithColors.onAccent else zenithColors.textMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
