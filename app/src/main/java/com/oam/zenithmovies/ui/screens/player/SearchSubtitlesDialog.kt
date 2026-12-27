package com.oam.zenithmovies.ui.screens.player

import com.oam.zenithmovies.ui.common.ZenithToastManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MimeTypes
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.data.repository.SubtitleRepository
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.launch

/**
 * Interactive OpenSubtitles Search Dialog modeled after Vega App's SearchSubtitles component.
 * Allows searching by Movie title or IMDb ID with language, season, and episode filtering.
 */
@Composable
fun SearchSubtitlesDialog(
    initialTitle: String,
    imdbId: String?,
    isTv: Boolean,
    currentSeason: Int,
    currentEpisode: Int,
    backdrop: LayerBackdrop? = null,
    onSubtitleSelected: (SubtitleItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA0A0B8) else zenithColors.textSecondary
    val fieldBg = if (isDark) Color(0xFF282836) else zenithColors.surfaceVariant
    val fieldBorder = if (isDark) Color(0xFF3E3E52) else zenithColors.cardBorder

    var searchQuery by remember { mutableStateOf(imdbId?.takeIf { it.isNotBlank() } ?: initialTitle) }
    var selectedLanguageCode by remember { mutableStateOf("all") }
    var selectedLanguageLabel by remember { mutableStateOf("All Languages") }
    var languageMenuExpanded by remember { mutableStateOf(false) }

    var seasonInput by remember { mutableStateOf(if (isTv && currentSeason > 0) currentSeason.toString() else "") }
    var episodeInput by remember { mutableStateOf(if (isTv && currentEpisode > 0) currentEpisode.toString() else "") }

    var isLoading by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<SubtitleRepository.OpenSubtitleResult>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun performSearch() {
        if (searchQuery.isBlank() || isLoading) return
        isLoading = true
        errorMessage = null
        hasSearched = true

        scope.launch {
            try {
                val results = SubtitleRepository.searchOpenSubtitlesOnline(
                    query = if (searchQuery.startsWith("tt", ignoreCase = true)) null else searchQuery,
                    imdbId = if (searchQuery.startsWith("tt", ignoreCase = true)) searchQuery else imdbId,
                    season = seasonInput.toIntOrNull(),
                    episode = episodeInput.toIntOrNull(),
                    subLanguageId = selectedLanguageCode
                )
                searchResults = results
                if (results.isEmpty()) {
                    errorMessage = "No matching subtitles found. Try a different release query or language."
                }
            } catch (e: Exception) {
                errorMessage = "Search failed: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    // Auto-search on open if query exists
    LaunchedEffect(Unit) {
        performSearch()
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        shape = RoundedCornerShape(22.dp),
        overlayPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        blurRadius = 24.dp,
        refractionHeight = 14.dp,
        refractionAmount = 28.dp,
        surfaceTint = zenithColors.glassModalTint,
        fallbackTint = zenithColors.glassModalFallbackTint,
        cardModifier = Modifier.fillMaxWidth(0.94f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.TravelExplore,
                        contentDescription = null,
                        tint = zenithColors.accent,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Search Subtitles",
                            fontWeight = FontWeight.Bold,
                            color = modalTextPrimary,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "OpenSubtitles Global Community Index",
                            color = modalTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = {
                    ZenithHaptics.click(context)
                    onDismiss()
                }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = modalTextSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                // Search Input Field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Title or IMDb ID (e.g. tt1234567)") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = modalTextSecondary)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = zenithColors.accent,
                        unfocusedBorderColor = fieldBorder,
                        focusedTextColor = modalTextPrimary,
                        unfocusedTextColor = modalTextPrimary,
                        focusedLabelColor = zenithColors.accent,
                        unfocusedLabelColor = modalTextSecondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Filters Row: Language dropdown + Season/Episode inputs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Language Dropdown Box
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = {
                                ZenithHaptics.tick(context)
                                languageMenuExpanded = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = fieldBg,
                            border = BorderStroke(1.dp, fieldBorder),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = selectedLanguageLabel,
                                    color = modalTextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = modalTextSecondary)
                            }
                        }

                        DropdownMenu(
                            expanded = languageMenuExpanded,
                            onDismissRequest = { languageMenuExpanded = false },
                            modifier = Modifier.background(zenithColors.surface).heightIn(max = 280.dp)
                        ) {
                            SubtitleRepository.supportedLanguages.forEach { (code, name) ->
                                DropdownMenuItem(
                                    text = { Text(name, color = modalTextPrimary, fontSize = 13.sp) },
                                    onClick = {
                                        ZenithHaptics.tick(context)
                                        selectedLanguageCode = code
                                        selectedLanguageLabel = name
                                        languageMenuExpanded = false
                                        performSearch()
                                    }
                                )
                            }
                        }
                    }

                    if (isTv) {
                        OutlinedTextField(
                            value = seasonInput,
                            onValueChange = { seasonInput = it.filter { c -> c.isDigit() } },
                            label = { Text("S") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = zenithColors.accent,
                                unfocusedBorderColor = fieldBorder,
                                focusedTextColor = modalTextPrimary,
                                unfocusedTextColor = modalTextPrimary
                            ),
                            modifier = Modifier.width(60.dp).height(54.dp)
                        )
                        OutlinedTextField(
                            value = episodeInput,
                            onValueChange = { episodeInput = it.filter { c -> c.isDigit() } },
                            label = { Text("E") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = zenithColors.accent,
                                unfocusedBorderColor = fieldBorder,
                                focusedTextColor = modalTextPrimary,
                                unfocusedTextColor = modalTextPrimary
                            ),
                            modifier = Modifier.width(60.dp).height(54.dp)
                        )
                    }

                    Button(
                        onClick = {
                            ZenithHaptics.click(context)
                            performSearch()
                        },
                        enabled = !isLoading && searchQuery.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = zenithColors.accent,
                            contentColor = zenithColors.onAccent
                        ),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Search", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Results Container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoading -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = zenithColors.accent)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Searching OpenSubtitles repository...", color = modalTextSecondary, fontSize = 12.sp)
                            }
                        }
                        errorMessage != null -> {
                            Text(
                                text = errorMessage ?: "No results",
                                color = if (isDark) Color(0xFFFFB300) else Color(0xFFB45309),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        searchResults.isEmpty() && hasSearched -> {
                            Text("No subtitles found. Try searching for a different release.", color = modalTextSecondary, fontSize = 13.sp)
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().height(260.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(searchResults) { result ->
                                    Surface(
                                        onClick = {
                                            ZenithHaptics.success(context)
                                            val mime = if (result.format.equals("vtt", ignoreCase = true)) {
                                                MimeTypes.TEXT_VTT
                                            } else {
                                                MimeTypes.APPLICATION_SUBRIP
                                            }
                                            val cleanRelease = result.releaseName
                                                .replace(Regex("""(?i)\.(srt|vtt)$"""), "")
                                                .take(45)

                                            val subItem = SubtitleItem(
                                                url = result.downloadUrl,
                                                language = result.languageCode,
                                                label = "${result.languageName} • $cleanRelease",
                                                mimeType = mime,
                                                source = SubtitleSource.OPENSUBTITLES,
                                                releaseName = result.releaseName
                                            )
                                            ZenithToastManager.show(context, "Added subtitle: ${result.languageName}")
                                            onSubtitleSelected(subItem)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isDark) Color(0xFF262634).copy(alpha = 0.78f) else zenithColors.surface.copy(alpha = 0.84f),
                                        border = BorderStroke(1.dp, fieldBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // Language Badge
                                            Box(
                                                modifier = Modifier
                                                    .background(zenithColors.accent.copy(alpha = if (isDark) 0.25f else 0.14f), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = result.languageCode.uppercase(),
                                                    color = zenithColors.accent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            Spacer(modifier = Modifier.width(10.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = result.releaseName,
                                                    color = modalTextPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = listOf(
                                                        result.languageName,
                                                        result.uploader.takeIf { it.isNotBlank() },
                                                        result.format.uppercase()
                                                    ).filterNotNull().joinToString(" • "),
                                                    color = modalTextSecondary,
                                                    fontSize = 11.sp
                                                )
                                            }

                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = "Add Subtitle",
                                                tint = zenithColors.accent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = {
                    ZenithHaptics.click(context)
                    onDismiss()
                }) {
                    Text("Close", color = zenithColors.accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
