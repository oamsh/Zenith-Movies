package com.oam.zenithmovies.assistant.presentation

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oam.zenithmovies.assistant.domain.ConversationContextManager
import com.oam.zenithmovies.assistant.domain.OnlineDiscoveryOutcome
import com.oam.zenithmovies.assistant.domain.OnlineMovieDiscoveryEngine
import com.oam.zenithmovies.assistant.domain.QueryFilters
import com.oam.zenithmovies.assistant.domain.QueryIntentType
import com.oam.zenithmovies.assistant.domain.QueryParseOutput
import com.oam.zenithmovies.assistant.domain.QueryParser
import com.oam.zenithmovies.assistant.domain.RecommendationResult
import com.oam.zenithmovies.assistant.domain.SortPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure Real-Time Online ViewModel driving Zenith Assistant using rule-based Kotlin query parsing
 * paired with live TMDB discovery/title/person/keyword/similarity search (no external LLM/AI APIs, no offline cache).
 */
class AssistantViewModel(
    private val onlineEngine: OnlineMovieDiscoveryEngine = OnlineMovieDiscoveryEngine()
) : ViewModel() {

    private val contextManager = ConversationContextManager()
    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var previewDebounceJob: Job? = null
    private var queryExecutionJob: Job? = null
    private var lastSubmittedQuery: String? = null
    private var evalTurnCounter: Int = 0

    private val hasActivePerson: Boolean
        get() = contextManager.activeFilters.actors.isNotEmpty() ||
            contextManager.activeFilters.directors.isNotEmpty() ||
            !contextManager.activeFilters.personQuery.isNullOrBlank()

    fun onInputChanged(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
        previewDebounceJob?.cancel()
        if (newText.isBlank()) {
            _uiState.update { it.copy(liveFilterPreviewBadges = emptyList()) }
            return
        }
        previewDebounceJob = viewModelScope.launch {
            delay(180L)
            val badges = withContext(Dispatchers.Default) {
                val parsed = QueryParser.parse(
                    rawQuery = newText,
                    hasActiveSessionContext = contextManager.hasActiveContext,
                    hasActivePerson = hasActivePerson
                )
                val baseBadges = parsed.filters.activeBadgeLabels()
                when {
                    parsed.intent == QueryIntentType.LOAD_MORE && contextManager.hasActiveContext ->
                        (contextManager.activeFilters.activeBadgeLabels() + "Next Page").distinct()
                    parsed.refersToActivePerson && contextManager.hasActiveContext -> {
                        val personBadges = contextManager.activeFilters.actors.map { "Cast: $it" } +
                            contextManager.activeFilters.directors.map { "Director: $it" }
                        (personBadges + baseBadges).distinct()
                    }
                    else -> baseBadges
                }
            }
            _uiState.update { it.copy(liveFilterPreviewBadges = badges) }
        }
    }

    fun clearInput() {
        previewDebounceJob?.cancel()
        _uiState.update { it.copy(inputText = "", liveFilterPreviewBadges = emptyList()) }
    }

    fun submitQuery(rawQuery: String = _uiState.value.inputText) {
        val rawTrimmed = rawQuery.trim()
        if (rawTrimmed.isBlank()) return

        val effectiveQuery = if (rawTrimmed.equals("Retry", ignoreCase = true) && !lastSubmittedQuery.isNullOrBlank()) {
            lastSubmittedQuery!!
        } else {
            lastSubmittedQuery = rawTrimmed
            rawTrimmed
        }

        previewDebounceJob?.cancel()
        queryExecutionJob?.cancel()

        val userMsg = AssistantChatMessage(
            sender = ChatSender.USER,
            text = rawTrimmed
        )

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMsg,
                inputText = "",
                liveFilterPreviewBadges = emptyList(),
                isTyping = true
            )
        }

        queryExecutionJob = viewModelScope.launch {
            val turnId = ++evalTurnCounter
            val startMs = System.currentTimeMillis()
            val (responseMsg, isHealthy) = withContext(Dispatchers.IO) {
                processUserTurn(effectiveQuery, turnId)
            }
            val elapsedMs = System.currentTimeMillis() - startMs
            val topMovies = responseMsg.recommendations.take(3).joinToString("; ") { rec ->
                val m = rec.movie
                val yr = m.releaseYear?.toString() ?: "?"
                val cc = if (m.originCountryCodes.isEmpty()) "-" else m.originCountryCodes.joinToString("/")
                val gg = if (m.genreNames.isEmpty()) "-" else m.genreNames.take(2).joinToString("/")
                "${m.title} ($yr, ★${String.format("%.1f", m.voteAverage)}, $cc, $gg)"
            }
            val activeSummary = contextManager.activeFilters.activeBadgeLabels().joinToString(" | ")
            val replyOneLine = responseMsg.text.replace('\n', ' ').take(160)
            runCatching {
                Log.i(
                    "ZenithAssistantEval",
                    "RESULT #$turnId | ms=$elapsedMs | healthy=$isHealthy | fallback=${responseMsg.isFallback} | " +
                        "totalMatch=${responseMsg.totalMatchCount} | shown=${responseMsg.recommendations.size} | " +
                        "page=${contextManager.currentPage} | active=[$activeSummary] | top=[$topMovies] | reply=\"$replyOneLine\""
                )
            }

            _uiState.update { state ->
                val clearedOldFooters = state.messages.map { m ->
                    if (m.footerActions.isNotEmpty()) m.copy(footerActions = emptyList()) else m
                }
                state.copy(
                    messages = clearedOldFooters + responseMsg,
                    activeFilters = contextManager.activeFilters,
                    isOnlineHealthy = isHealthy,
                    isTyping = false
                )
            }
        }
    }

    fun resetConversation() {
        previewDebounceJob?.cancel()
        queryExecutionJob?.cancel()
        lastSubmittedQuery = null
        contextManager.reset()
        _uiState.update {
            AssistantUiState(isOnlineHealthy = true)
        }
    }

    fun removeActiveCountryFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(country = null), "Removed country filter")
    }

    fun removeActiveGenreFilter(genreDisplayName: String) {
        val updatedSpecs = contextManager.activeFilters.genreSpecs.filterNot { spec ->
            spec.displayNames.any { it.equals(genreDisplayName, ignoreCase = true) }
        }
        applyDirectFilterEdit(contextManager.activeFilters.copy(genreSpecs = updatedSpecs), "Removed $genreDisplayName filter")
    }

    fun removeActiveYearFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(yearFilter = null), "Removed year filter")
    }

    fun removeActiveKeywordFilter(keywordName: String) {
        val updated = contextManager.activeFilters.keywords.filterNot {
            it.canonicalName.equals(keywordName, ignoreCase = true)
        }
        applyDirectFilterEdit(contextManager.activeFilters.copy(keywords = updated), "Removed $keywordName filter")
    }

    fun removeActiveSortFilter() {
        applyDirectFilterEdit(
            contextManager.activeFilters.copy(sortPreference = SortPreference.RELEVANCE),
            "Reset sorting to Best Match"
        )
    }

    fun removeActiveLanguageFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(language = null), "Removed language filter")
    }

    fun removeActiveMoodFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(mood = null), "Removed mood filter")
    }

    fun removeActiveSimilarFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(similarToTitle = null), "Removed similarity filter")
    }

    fun removeActiveTitleFilter() {
        applyDirectFilterEdit(contextManager.activeFilters.copy(titleQuery = null), "Removed title filter")
    }

    private fun applyDirectFilterEdit(updated: QueryFilters, actionNote: String) {
        contextManager.updateFiltersDirectly(updated)
        if (!updated.hasAnyFilter) {
            resetConversation()
            return
        }
        queryExecutionJob?.cancel()
        _uiState.update { it.copy(isTyping = true) }
        queryExecutionJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                onlineEngine.discover(
                    filters = updated,
                    page = contextManager.currentPage,
                    excludeMovieIds = contextManager.shownMovieIds
                )
            }
            if (!outcome.usedLiveNetwork) {
                val errMsg = buildNetworkErrorBubble(outcome.networkErrorMessage)
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages + errMsg,
                        activeFilters = outcome.effectiveFilters,
                        isOnlineHealthy = false,
                        isTyping = false
                    )
                }
                return@launch
            }
            contextManager.recordShownMovies(outcome.result.items.map { it.movie.id })
            val msg = buildRecommendationBubble(
                summaryLead = "$actionNote. Showing matches ${formatWithConnector(describeFiltersReadable(outcome.effectiveFilters))}:",
                filters = outcome.effectiveFilters,
                result = outcome.result,
                hasMoreResults = outcome.hasMoreResults,
                isLoadMoreTurn = false
            )
            _uiState.update { state ->
                val clearedOldFooters = state.messages.map { m ->
                    if (m.footerActions.isNotEmpty()) m.copy(footerActions = emptyList()) else m
                }
                state.copy(
                    messages = clearedOldFooters + msg,
                    activeFilters = outcome.effectiveFilters,
                    isOnlineHealthy = true,
                    isTyping = false
                )
            }
        }
    }

    private suspend fun processUserTurn(
        query: String,
        turnId: Int = 0
    ): Pair<AssistantChatMessage, Boolean> {
        val parsed = QueryParser.parse(
            rawQuery = query,
            hasActiveSessionContext = contextManager.hasActiveContext,
            hasActivePerson = hasActivePerson
        )
        runCatching {
            val pBadges = parsed.filters.activeBadgeLabels().joinToString(" | ")
            Log.i(
                "ZenithAssistantEval",
                "TURN #$turnId | query=\"$query\" | norm=\"${parsed.normalizedQuery}\" | intent=${parsed.intent} | " +
                    "parsed=[$pBadges] | unmatched=${parsed.unmatchedPersonHint} | pronoun=${parsed.refersToActivePerson} | loadMore=${parsed.isLoadMoreRequest}"
            )
        }

        if (parsed.clarificationPrompt != null) {
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = parsed.clarificationPrompt,
                quickSuggestions = listOf("Movies like Inception", "The Dark Knight", "Korean Thrillers"),
                isFallback = true
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.filters.isContradictoryDateRange) {
            val label = parsed.filters.yearFilter?.displayLabel ?: "those dates"
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "Those date filters contradict each other ($label) — a movie cannot be released in both ranges. Try a valid range like \"Between 2015 and 2020\".",
                quickSuggestions = listOf("Between 2015 and 2020", "Horror movies after 2020", "Thrillers before 2015"),
                isFallback = true
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.refersToActivePerson && !hasActivePerson && contextManager.hasActiveContext) {
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "I'm not sure which actor or director you mean yet. Name one first, e.g. \"Salman Khan\" or \"Movies starring Tom Cruise\".",
                quickSuggestions = listOf("Salman Khan", "Movies starring Tom Cruise", "Directed by Christopher Nolan"),
                isFallback = true
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.intent == QueryIntentType.RESET) {
            contextManager.reset()
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "Conversation context cleared. Tell me a movie title, genre, country, actor, director, mood, or release year to start fresh.",
                quickSuggestions = AssistantUiState.DEFAULT_WELCOME_PROMPTS.take(4)
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.intent == QueryIntentType.GREETING || parsed.intent == QueryIntentType.HELP) {
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "Hi! I'm Zenith Assistant. Ask me naturally by movie title, genre, country, language, actor, director, mood, similar movie, or release year — e.g. \"Iron Man movie\", \"Japanese supernatural horror\", or \"Movies starring Tom Cruise\".",
                quickSuggestions = listOf(
                    "Iron Man movie",
                    "Korean Thrillers",
                    "Movies starring Tom Cruise",
                    "Movies like Inception"
                )
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.intent == QueryIntentType.INCOMPLETE) {
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "Are you looking for horror, thriller, or science fiction movies?",
                quickSuggestions = listOf("Horror movies", "Thriller movies", "Science Fiction movies", "Latest Action Movies"),
                isFallback = true
            ) to _uiState.value.isOnlineHealthy
        }

        if (parsed.intent == QueryIntentType.UNSUPPORTED ||
            (parsed.intent != QueryIntentType.LOAD_MORE &&
                parsed.intent != QueryIntentType.REMOVE_FILTER &&
                !parsed.filters.hasAnyFilter &&
                parsed.unmatchedPersonHint == null)
        ) {
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "I couldn't identify exactly what you're looking for. Try searching by movie title, genre, country, actor, director, or release year.",
                quickSuggestions = listOf("Iron Man movie", "Indonesian Horror", "Korean Thrillers", "Movies after 2020"),
                isFallback = true
            ) to _uiState.value.isOnlineHealthy
        }

        val sessionFilters = contextManager.applyParsedTurn(parsed)

        if (parsed.intent == QueryIntentType.REMOVE_FILTER && !sessionFilters.hasAnyFilter) {
            contextManager.reset()
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "Removed that filter. No active filters remain — ask for any movie, genre, country, actor, or mood.",
                quickSuggestions = AssistantUiState.DEFAULT_WELCOME_PROMPTS.take(4)
            ) to _uiState.value.isOnlineHealthy
        }

        val outcome: OnlineDiscoveryOutcome = onlineEngine.discover(
            filters = sessionFilters,
            unmatchedPersonHint = if (parsed.intent == QueryIntentType.LOAD_MORE) null else parsed.unmatchedPersonHint,
            page = contextManager.currentPage,
            excludeMovieIds = contextManager.shownMovieIds
        )

        if (!outcome.usedLiveNetwork) {
            return buildNetworkErrorBubble(outcome.networkErrorMessage) to false
        }

        contextManager.syncResolvedFilters(outcome.effectiveFilters)
        contextManager.recordShownMovies(outcome.result.items.map { it.movie.id })

        if (outcome.personNotFoundHint != null) {
            val formattedName = outcome.personNotFoundHint.replaceFirstChar { it.uppercase() }
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "I couldn't find any live movies or cast matching \"$formattedName\". Check the spelling or try another title, actor, or genre.",
                quickSuggestions = listOf("Iron Man movie", "Movies starring Tom Cruise", "Korean Thrillers"),
                isFallback = true
            ) to true
        }

        val isLoadMoreTurn = parsed.intent == QueryIntentType.LOAD_MORE
        val baseLead = buildLeadResponseText(
            parsed = parsed,
            filters = outcome.effectiveFilters,
            shownCount = outcome.result.items.size,
            matchCount = outcome.result.totalMatchedCount,
            anchorTitle = outcome.resolvedAnchorTitle
        )
        val lead = parsed.filters.unsupportedExclusionNote?.let { note ->
            "$baseLead ($note)"
        } ?: baseLead
        return buildRecommendationBubble(
            summaryLead = lead,
            filters = outcome.effectiveFilters,
            result = outcome.result,
            hasMoreResults = outcome.hasMoreResults,
            isLoadMoreTurn = isLoadMoreTurn
        ) to true
    }

    private fun buildNetworkErrorBubble(reason: String?): AssistantChatMessage {
        val detail = reason?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return AssistantChatMessage(
            sender = ChatSender.ASSISTANT,
            text = "Couldn't reach live TMDB discovery right now$detail. Please check your internet connection and tap Retry.",
            quickSuggestions = listOf("Retry", "Start over"),
            isFallback = true
        )
    }

    private fun buildLeadResponseText(
        parsed: QueryParseOutput,
        filters: QueryFilters,
        shownCount: Int,
        matchCount: Int,
        anchorTitle: String?
    ): String {
        val desc = describeFiltersReadable(filters)
        val connectedDesc = formatWithConnector(desc)
        if (parsed.intent == QueryIntentType.LOAD_MORE) {
            if (shownCount == 0) {
                return "You've reached the end of the results $connectedDesc."
            }
            return if (anchorTitle != null) {
                "Showing $shownCount more ${if (shownCount == 1) "movie" else "movies"} similar to $anchorTitle:"
            } else {
                "Showing $shownCount more ${if (shownCount == 1) "movie" else "movies"} $connectedDesc:"
            }
        }
        if (matchCount == 0) {
            return "No live movies matched $desc."
        }
        if (anchorTitle != null) {
            return "Movies similar to $anchorTitle ($matchCount found):"
        }
        return when (parsed.intent) {
            QueryIntentType.REFINE_FILTER -> "Refined your results ($matchCount found) $connectedDesc:"
            QueryIntentType.REMOVE_FILTER -> "Removed filter. Showing $matchCount ${if (matchCount == 1) "movie" else "movies"} $connectedDesc:"
            QueryIntentType.CHANGE_COUNTRY -> "Switched to $desc ($matchCount found):"
            QueryIntentType.CHANGE_GENRE -> "Updated genre to $desc ($matchCount found):"
            QueryIntentType.CHANGE_SORT -> "Sorted your $desc selection ($matchCount found):"
            else -> "Found $matchCount ${if (matchCount == 1) "movie" else "movies"} $connectedDesc:"
        }
    }

    private fun formatWithConnector(desc: String): String {
        val trimmed = desc.trim()
        return if (trimmed.startsWith("featuring ") ||
            trimmed.startsWith("directed by ") ||
            trimmed.startsWith("similar to ") ||
            trimmed.startsWith("matching ")
        ) {
            trimmed
        } else {
            "for $trimmed"
        }
    }

    private fun buildRecommendationBubble(
        summaryLead: String,
        filters: QueryFilters,
        result: RecommendationResult,
        hasMoreResults: Boolean,
        isLoadMoreTurn: Boolean
    ): AssistantChatMessage {
        if (result.items.isEmpty()) {
            if (isLoadMoreTurn) {
                val endSuggestions = buildList {
                    if (filters.actors.isNotEmpty() || filters.directors.isNotEmpty()) {
                        add("Best rated")
                        add("Latest releases")
                    }
                    add("Start over")
                }
                return AssistantChatMessage(
                    sender = ChatSender.ASSISTANT,
                    text = summaryLead,
                    appliedFilterBadges = filters.activeBadgeLabels(),
                    quickSuggestions = endSuggestions,
                    isFallback = false
                )
            }
            return AssistantChatMessage(
                sender = ChatSender.ASSISTANT,
                text = "I couldn't find live matching movies for those exact filters. Try removing a filter or choosing another genre.",
                appliedFilterBadges = filters.activeBadgeLabels(),
                quickSuggestions = result.suggestedAlternatives.ifEmpty {
                    listOf("Indonesian Horror", "Korean Thrillers", "Latest Action Movies")
                },
                isFallback = true
            )
        }

        val footerChips = buildList {
            if (hasMoreResults) {
                add("Show more")
            }
            if ((filters.actors.isNotEmpty() || filters.directors.isNotEmpty()) && filters.sortPreference != SortPreference.TOP_RATED) {
                add("Top rated")
            }
            if (filters.sortPreference != SortPreference.LATEST_RELEASE) {
                add("Latest releases")
            }
        }.distinct().take(2)

        return AssistantChatMessage(
            sender = ChatSender.ASSISTANT,
            text = summaryLead,
            recommendations = result.items,
            totalMatchCount = result.totalMatchedCount,
            appliedFilterBadges = filters.activeBadgeLabels(),
            footerActions = footerChips
        )
    }

    private fun describeFiltersReadable(filters: QueryFilters): String {
        val parts = mutableListOf<String>()
        filters.country?.let { parts.add(it.demonym) }
        filters.language?.let { parts.add(it.displayName) }
        val kwLowerNames = filters.keywords.map { it.canonicalName.lowercase() }
        filters.keywords.forEach { parts.add(it.canonicalName.lowercase()) }
        if (filters.genreSpecs.isNotEmpty()) {
            val nonRedundantGenres = filters.primaryGenreNames.filter { gName ->
                val gLower = gName.lowercase()
                kwLowerNames.none { kw -> kw.contains(gLower) }
            }
            if (nonRedundantGenres.isNotEmpty()) {
                parts.add(nonRedundantGenres.joinToString(" & ").lowercase())
            }
        }
        filters.mood?.let { parts.add("${it.label.lowercase()} mood") }
        filters.similarToTitle?.let { parts.add("similar to $it") }
        filters.titleQuery?.let { parts.add("matching \"$it\"") }
        filters.yearFilter?.let { parts.add("(${it.displayLabel})") }
        filters.actors.forEach { parts.add("featuring $it") }
        filters.directors.forEach { parts.add("directed by $it") }
        if (filters.actors.isEmpty() && filters.directors.isEmpty() && filters.titleQuery.isNullOrBlank() && !filters.personQuery.isNullOrBlank()) {
            parts.add("featuring ${filters.personQuery}")
        }
        if (filters.excludedGenreIds.isNotEmpty()) {
            val noGenres = filters.excludedGenreIds.mapNotNull {
                com.oam.zenithmovies.assistant.data.GenreDictionary.GENRE_NAME_BY_ID[it]?.lowercase()
            }
            if (noGenres.isNotEmpty()) parts.add("without ${noGenres.joinToString(", ")}")
        }
        if (filters.excludedKeywords.isNotEmpty()) {
            parts.add("without ${filters.excludedKeywords.joinToString(", ") { it.canonicalName.lowercase() }}")
        }
        if (parts.isEmpty()) {
            parts.add(
                if (filters.sortPreference != SortPreference.RELEVANCE) {
                    filters.sortPreference.displayLabel.lowercase()
                } else {
                    "popular"
                }
            )
        }
        return parts.joinToString(" ")
    }
}
