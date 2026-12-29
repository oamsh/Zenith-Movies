package com.oam.zenithmovies.assistant.presentation

import com.oam.zenithmovies.assistant.domain.QueryFilters
import com.oam.zenithmovies.assistant.domain.ScoredMovieRecommendation
import java.util.UUID

enum class ChatSender {
    USER,
    ASSISTANT
}

data class AssistantChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: ChatSender,
    val text: String,
    val recommendations: List<ScoredMovieRecommendation> = emptyList(),
    val totalMatchCount: Int = 0,
    val appliedFilterBadges: List<String> = emptyList(),
    val quickSuggestions: List<String> = emptyList(),
    val footerActions: List<String> = emptyList(),
    val isFallback: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AssistantUiState(
    val messages: List<AssistantChatMessage> = emptyList(),
    val inputText: String = "",
    val isTyping: Boolean = false,
    val isOnlineHealthy: Boolean = true,
    val activeFilters: QueryFilters = QueryFilters(),
    val liveFilterPreviewBadges: List<String> = emptyList(),
    val welcomePrompts: List<String> = DEFAULT_WELCOME_PROMPTS
) {
    val isWelcomeVisible: Boolean
        get() = messages.isEmpty()

    companion object {
        val DEFAULT_WELCOME_PROMPTS: List<String> = listOf(
            "Indonesian Horror",
            "Korean Thrillers",
            "Mind-Bending Sci-Fi",
            "Iron Man movie",
            "Movies starring Tom Cruise",
            "Space Adventures",
            "Psychological Thrillers",
            "Latest Action Movies"
        )
    }
}
