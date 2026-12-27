package com.oam.zenithmovies.ui.screens.player

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.streaming.subtitles.DualSubtitleManager
import com.oam.zenithmovies.streaming.subtitles.SubtitleMode
import com.oam.zenithmovies.streaming.subtitles.SubtitleTranslationManager
import com.oam.zenithmovies.streaming.subtitles.TranslationLanguage
import com.oam.zenithmovies.ui.common.LiquidGlassCardItem
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.theme.ZenithTheme

@Composable
fun DualSubtitleDialog(
    dualSubtitleManager: DualSubtitleManager,
    tracks: List<NativePlayerEngine.SubtitleTrackInfo>,
    selectedIndex: Int,
    subtitleDelayMs: Long = 0L,
    backdrop: LayerBackdrop? = null,
    onSelectPrimaryTrack: (Int) -> Unit = {},
    onAdjustSubtitleDelay: (Long) -> Unit = {},
    onResetSubtitleDelay: () -> Unit = {},
    onOpenSearchOnline: () -> Unit = {},
    onPickLocalSubtitle: () -> Unit = {},
    onSelectLanguage: (TranslationLanguage) -> Unit = {},
    onSelectOriginal: () -> Unit = {},
    onTurnOff: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8C0) else zenithColors.textSecondary
    val modalDivider = if (isDark) Color.White.copy(alpha = 0.14f) else zenithColors.divider
    val state by dualSubtitleManager.state.collectAsState()
    val downloadedLangs by SubtitleTranslationManager.downloadedLanguages.collectAsState()
    val downloadingLangs by SubtitleTranslationManager.downloadingLanguages.collectAsState()

    val isAutoTranslateActive = state.mode == SubtitleMode.AUTO_TRANSLATE
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // Header Bar (Title, Icon, Close button)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Auto-Translate Subtitles",
                            fontWeight = FontWeight.Bold,
                            color = modalTextPrimary,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Instant Offline AI Translation",
                            color = modalTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context)
                        onDismiss()
                    },
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint
                )
            }

            if (isLandscape) {
                // 2-COLUMN LANDSCAPE LAYOUT: Spacious, large scroll area
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // LEFT PANEL: Controls, Quick Toggles, Status & Done Button
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Master Switch Card
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(12.dp),
                                isSelected = isAutoTranslateActive,
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Auto-Translate",
                                            fontWeight = FontWeight.SemiBold,
                                            color = modalTextPrimary,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            text = if (isAutoTranslateActive)
                                                "Active • ${state.selectedLanguage?.displayName ?: ""}"
                                            else
                                                "Select any language",
                                            color = if (isAutoTranslateActive) MaterialTheme.colorScheme.primary else modalTextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1
                                        )
                                    }
                                    Switch(
                                        checked = isAutoTranslateActive,
                                        onCheckedChange = { checked ->
                                            ZenithHaptics.click(context)
                                            if (checked) {
                                                val target = state.selectedLanguage ?: SubtitleTranslationManager.supportedLanguages.first()
                                                onSelectLanguage(target)
                                            } else {
                                                onTurnOff()
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary
                                        ),
                                        modifier = Modifier.scale(0.85f)
                                    )
                                }
                            }

                            // Quick Choices: Off & Original
                            SubtitleOptionRow(
                                title = "Off",
                                subtitle = "Hide subtitles",
                                isSelected = state.mode == SubtitleMode.OFF,
                                backdrop = innerBackdrop,
                                onClick = onTurnOff
                            )

                            SubtitleOptionRow(
                                title = "Original Track",
                                subtitle = "Stream subtitles (no translation)",
                                isSelected = state.mode == SubtitleMode.ORIGINAL,
                                backdrop = innerBackdrop,
                                onClick = onSelectOriginal
                            )

                            // Offline feature note
                            LiquidGlassCardItem(
                                backdrop = innerBackdrop,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "⚡ Powered by Google ML Kit\n0 Data Usage • 100% Private",
                                    color = modalTextSecondary,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        LiquidGlassPillButton(
                            backdrop = innerBackdrop,
                            onClick = {
                                ZenithHaptics.click(context)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(10.dp),
                            isPrimaryGlass = true,
                            surfaceTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.62f),
                            fallbackTint = MaterialTheme.colorScheme.primary,
                            contentPadding = PaddingValues(vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    // Vertical subtle separator line
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(modalDivider)
                    )

                    // RIGHT PANEL: Full-height Scrollable Languages List
                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp, start = 2.dp, end = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "TRANSLATE INTO (${SubtitleTranslationManager.supportedLanguages.size} LANGUAGES)",
                                color = modalTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (isAutoTranslateActive && state.selectedLanguage != null) {
                                Text(
                                    text = state.selectedLanguage!!.displayName,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            items(items = SubtitleTranslationManager.supportedLanguages, key = { it.code }) { lang ->
                                val isSelected = isAutoTranslateActive && state.selectedLanguage?.code == lang.code
                                val isDownloaded = downloadedLangs.contains(lang.code)
                                val isDownloading = downloadingLangs.contains(lang.code)

                                LanguageOptionRow(
                                    language = lang,
                                    isSelected = isSelected,
                                    isDownloaded = isDownloaded,
                                    isDownloading = isDownloading,
                                    isTranslating = isSelected && state.isTranslating,
                                    translationProgress = if (isSelected) state.translationProgress else 0,
                                    backdrop = innerBackdrop,
                                    onClick = { onSelectLanguage(lang) }
                                )
                            }
                        }
                    }
                }
            } else {
                // PORTRAIT LAYOUT: Responsive single column with large LazyColumn
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 18.dp, end = 18.dp, bottom = 14.dp)
                ) {
                    // Master Switch Card
                    LiquidGlassCardItem(
                        backdrop = innerBackdrop,
                        shape = RoundedCornerShape(12.dp),
                        isSelected = isAutoTranslateActive,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable Auto-Translate",
                                    fontWeight = FontWeight.SemiBold,
                                    color = modalTextPrimary,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = if (isAutoTranslateActive)
                                        "Active • Translating to ${state.selectedLanguage?.displayName ?: "Selected Language"}"
                                    else
                                        "Select any language below to translate instantly",
                                    color = if (isAutoTranslateActive) MaterialTheme.colorScheme.primary else modalTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = isAutoTranslateActive,
                                onCheckedChange = { checked ->
                                    ZenithHaptics.click(context)
                                    if (checked) {
                                        val target = state.selectedLanguage ?: SubtitleTranslationManager.supportedLanguages.first()
                                        onSelectLanguage(target)
                                    } else {
                                        onTurnOff()
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Scrollable list
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            SubtitleOptionRow(
                                title = "Off",
                                subtitle = "Do not display any subtitles",
                                isSelected = state.mode == SubtitleMode.OFF,
                                backdrop = innerBackdrop,
                                onClick = onTurnOff
                            )
                        }

                        item {
                            SubtitleOptionRow(
                                title = "Original Subtitles",
                                subtitle = "Original stream subtitles (no translation)",
                                isSelected = state.mode == SubtitleMode.ORIGINAL,
                                backdrop = innerBackdrop,
                                onClick = onSelectOriginal
                            )
                        }

                        item {
                            Text(
                                text = "TRANSLATE INTO (${SubtitleTranslationManager.supportedLanguages.size} LANGUAGES)",
                                color = modalTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp)
                            )
                        }

                        items(items = SubtitleTranslationManager.supportedLanguages, key = { it.code }) { lang ->
                            val isSelected = isAutoTranslateActive && state.selectedLanguage?.code == lang.code
                            val isDownloaded = downloadedLangs.contains(lang.code)
                            val isDownloading = downloadingLangs.contains(lang.code)

                            LanguageOptionRow(
                                language = lang,
                                isSelected = isSelected,
                                isDownloaded = isDownloaded,
                                isDownloading = isDownloading,
                                isTranslating = isSelected && state.isTranslating,
                                translationProgress = if (isSelected) state.translationProgress else 0,
                                backdrop = innerBackdrop,
                                onClick = { onSelectLanguage(lang) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LiquidGlassPillButton(
                        backdrop = innerBackdrop,
                        onClick = {
                            ZenithHaptics.click(context)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp),
                        isPrimaryGlass = true,
                        surfaceTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.62f),
                        fallbackTint = MaterialTheme.colorScheme.primary,
                        contentPadding = PaddingValues(vertical = 11.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleOptionRow(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = com.oam.zenithmovies.ui.theme.ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val rowTextSecondary = if (isDark) Color(0xFF9C9CB0) else zenithColors.textSecondary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = isSelected,
        accentColor = MaterialTheme.colorScheme.primary,
        onClick = {
            ZenithHaptics.tick(context)
            onClick()
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = {
                    ZenithHaptics.tick(context)
                    onClick()
                },
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = if (isDark) Color(0xFF7A7A90) else zenithColors.textMuted
                ),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = if (isSelected) rowTextPrimary else if (isDark) Color(0xFFE4E4EE) else zenithColors.textPrimary,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp
                )
                Text(
                    text = subtitle,
                    color = rowTextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun LanguageOptionRow(
    language: TranslationLanguage,
    isSelected: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    isTranslating: Boolean,
    translationProgress: Int,
    backdrop: Backdrop,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = com.oam.zenithmovies.ui.theme.ZenithTheme.colors
    val isDark = zenithColors.isDark
    val rowTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    LiquidGlassCardItem(
        backdrop = backdrop,
        shape = RoundedCornerShape(12.dp),
        isSelected = isSelected,
        accentColor = MaterialTheme.colorScheme.primary,
        onClick = {
            ZenithHaptics.tick(context)
            onClick()
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = {
                    ZenithHaptics.tick(context)
                    onClick()
                },
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = if (isDark) Color(0xFF707086) else zenithColors.textMuted
                ),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${language.flagEmoji}  ${language.displayName}",
                        color = if (isSelected) rowTextPrimary else if (isDark) Color(0xFFE0E0EC) else zenithColors.textPrimary,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp
                    )
                }

                // Status text
                val statusText = when {
                    isTranslating -> "Translating cues... $translationProgress%"
                    isDownloading -> "Downloading ML model pack (~30MB)..."
                    isSelected -> "Active (Rendering in Gold/Yellow)"
                    isDownloaded -> "Downloaded • Ready offline"
                    else -> "Tap to translate"
                }
                val statusColor = when {
                    isTranslating -> if (isDark) Color(0xFFFFCA28) else Color(0xFFB45309)
                    isDownloading -> if (isDark) Color(0xFF64B5F6) else Color(0xFF1D4ED8)
                    isSelected -> MaterialTheme.colorScheme.primary
                    isDownloaded -> if (isDark) Color(0xFF81C784) else Color(0xFF15803D)
                    else -> if (isDark) Color(0xFF808096) else zenithColors.textMuted
                }
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = 11.sp
                )
            }

            // Right side badges / indicators
            when {
                isTranslating || isDownloading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                isSelected -> {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                isDownloaded -> {
                    Icon(
                        imageVector = Icons.Default.CloudDone,
                        contentDescription = "Downloaded",
                        tint = Color(0xFF81C784),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
