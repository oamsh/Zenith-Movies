package com.oam.zenithmovies.assistant.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.ui.theme.ZenithTheme

@Composable
fun AssistantScreen(
    onBackClick: () -> Unit,
    onMovieClick: (Int) -> Unit,
    viewModel: AssistantViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val zenithColors = ZenithTheme.colors
    val contentBackdrop = rememberLayerBackdrop()
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size, uiState.isTyping) {
        val targetIndex = (uiState.messages.size + if (uiState.isTyping) 1 else 0) - 1
        if (targetIndex >= 0 && uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(targetIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "assistant_state:${uiState.messages.size}:${uiState.isTyping}"
            }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        zenithColors.background,
                        zenithColors.surface.copy(alpha = if (zenithColors.isDark) 0.35f else 0.7f),
                        zenithColors.background
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AssistantHeader(
                backdrop = contentBackdrop,
                isOnlineHealthy = uiState.isOnlineHealthy,
                showResetAction = uiState.messages.isNotEmpty() || uiState.activeFilters.hasAnyFilter,
                onBackClick = onBackClick,
                onResetClick = { viewModel.resetConversation() }
            )

            ActiveContextFilterBar(
                filters = uiState.activeFilters,
                onRemoveCountry = { viewModel.removeActiveCountryFilter() },
                onRemoveLanguage = { viewModel.removeActiveLanguageFilter() },
                onRemoveGenre = { viewModel.removeActiveGenreFilter(it) },
                onRemoveYear = { viewModel.removeActiveYearFilter() },
                onRemoveKeyword = { viewModel.removeActiveKeywordFilter(it) },
                onRemoveMood = { viewModel.removeActiveMoodFilter() },
                onRemoveSimilar = { viewModel.removeActiveSimilarFilter() },
                onRemoveTitle = { viewModel.removeActiveTitleFilter() },
                onRemoveSort = { viewModel.removeActiveSortFilter() }
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .layerBackdrop(contentBackdrop),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (uiState.isWelcomeVisible) {
                    item(key = "assistant_welcome") {
                        AssistantWelcomeContent(
                            prompts = uiState.welcomePrompts,
                            onPromptClick = { viewModel.submitQuery(it) }
                        )
                    }
                } else {
                    items(uiState.messages, key = { it.id }) { msg ->
                        AssistantMessageBubble(
                            message = msg,
                            onSuggestionClick = { viewModel.submitQuery(it) },
                            onViewDetails = onMovieClick
                        )
                    }
                    if (uiState.isTyping) {
                        item(key = "assistant_typing") {
                            AssistantTypingBubble()
                        }
                    }
                }
            }

            AssistantInputBar(
                inputText = uiState.inputText,
                livePreviewBadges = uiState.liveFilterPreviewBadges,
                backdrop = contentBackdrop,
                onInputChanged = { viewModel.onInputChanged(it) },
                onClearInput = { viewModel.clearInput() },
                onSend = { viewModel.submitQuery() }
            )
        }
    }
}
