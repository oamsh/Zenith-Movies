package com.oam.zenithmovies.streaming.subtitles

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SubtitleMode {
    OFF,
    ORIGINAL,
    AUTO_TRANSLATE
}

// Kept for backward compatibility
enum class DualSubtitleDisplayMode {
    STACKED_BOTTOM,
    SPLIT_TOP_BOTTOM
}

data class DualSubtitleState(
    val mode: SubtitleMode = SubtitleMode.OFF,
    val selectedLanguage: TranslationLanguage? = null,
    val primaryTrack: ParsedSubtitleTrack? = null,
    val secondaryTrack: ParsedSubtitleTrack? = null, // Holds translated track
    val activeCueText: String? = null,
    val isTranslating: Boolean = false,
    val translationProgress: Int = 0,
    val translationError: String? = null,
    val fontSizeSp: Float = 20f,
    val backgroundBoxEnabled: Boolean = true,

    // Backward compatibility fields
    val isDualEnabled: Boolean = false,
    val primaryCueText: String? = null,
    val secondaryCueText: String? = null,
    val primaryFontSizeSp: Float = 20f,
    val secondaryFontSizeSp: Float = 19f,
    val primaryColorHex: Long = 0xFFFFFFFF,
    val secondaryColorHex: Long = 0xFFFFEB3B,
    val displayMode: DualSubtitleDisplayMode = DualSubtitleDisplayMode.STACKED_BOTTOM
)

class DualSubtitleManager(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main)
) {
    companion object {
        private const val TAG = "DualSubtitleManager"
    }

    private val _state = MutableStateFlow(DualSubtitleState())
    val state: StateFlow<DualSubtitleState> = _state.asStateFlow()

    private var translationJob: Job? = null
    private var lastReportedPos = -1L
    private var lastReportedDelayMs = 0L
    private var embeddedPrimaryCueText: String? = null

    /**
     * Updates active subtitle cue in real-time according to playhead position and user delay offset.
     * Positive [delayMs] shows subtitles later (effective lookup time = positionMs - delayMs).
     */
    fun updatePlaybackPosition(positionMs: Long, delayMs: Long = lastReportedDelayMs) {
        if (positionMs == lastReportedPos && delayMs == lastReportedDelayMs) return
        lastReportedPos = positionMs
        lastReportedDelayMs = delayMs

        val effectivePosMs = (positionMs - delayMs).coerceAtLeast(0L)
        val cur = _state.value
        val activeText = when (cur.mode) {
            SubtitleMode.OFF -> null
            SubtitleMode.AUTO_TRANSLATE -> {
                val secCues = cur.secondaryTrack?.cues
                if (!secCues.isNullOrEmpty()) {
                    SubtitleParser.findActiveCue(secCues, effectivePosMs)?.text
                } else null
            }
            SubtitleMode.ORIGINAL -> {
                val primCues = cur.primaryTrack?.cues
                if (!primCues.isNullOrEmpty()) {
                    SubtitleParser.findActiveCue(primCues, effectivePosMs)?.text
                } else embeddedPrimaryCueText
            }
        }

        if (activeText != cur.activeCueText || activeText != cur.primaryCueText) {
            _state.update {
                it.copy(
                    activeCueText = activeText,
                    primaryCueText = activeText,
                    secondaryCueText = activeText
                )
            }
        }
    }

    /**
     * Fallback for embedded cues (e.g. from ExoPlayer TextRenderer).
     */
    fun updateEmbeddedPrimaryCue(cueText: String?) {
        embeddedPrimaryCueText = cueText
        if (_state.value.mode == SubtitleMode.ORIGINAL && _state.value.primaryTrack == null) {
            _state.update {
                it.copy(
                    activeCueText = cueText,
                    primaryCueText = cueText
                )
            }
        }
    }

    /**
     * Sets the primary (original) subtitle track.
     */
    fun setPrimaryTrack(track: ParsedSubtitleTrack?) {
        _state.update {
            it.copy(
                primaryTrack = track,
                activeCueText = if (it.mode == SubtitleMode.ORIGINAL) null else it.activeCueText
            )
        }
        lastReportedPos = -1L

        // If auto-translate is active, and we got new primary track cues, auto-translate
        val curState = _state.value
        if (curState.mode == SubtitleMode.AUTO_TRANSLATE && curState.selectedLanguage != null && track?.cues?.isNotEmpty() == true) {
            translateTo(curState.selectedLanguage, track.cues)
        }
    }

    /**
     * Translates subtitle track to [targetLang] using on-device ML Kit.
     */
    fun translateTo(
        targetLang: TranslationLanguage,
        sourceCues: List<SubtitleCue>? = _state.value.primaryTrack?.cues
    ) {
        val cues = sourceCues ?: _state.value.primaryTrack?.cues
        if (cues.isNullOrEmpty()) {
            _state.update {
                it.copy(
                    mode = SubtitleMode.AUTO_TRANSLATE,
                    selectedLanguage = targetLang,
                    isDualEnabled = true,
                    translationError = "No subtitle track available to translate"
                )
            }
            return
        }

        translationJob?.cancel()
        translationJob = scope.launch {
            _state.update {
                it.copy(
                    mode = SubtitleMode.AUTO_TRANSLATE,
                    selectedLanguage = targetLang,
                    isDualEnabled = true,
                    isTranslating = true,
                    translationProgress = 0,
                    translationError = null
                )
            }

            try {
                val translated = SubtitleTranslationManager.translateCues(
                    context = context,
                    cues = cues,
                    sourceLang = _state.value.primaryTrack?.language,
                    targetLang = targetLang.code,
                    onProgress = { pct ->
                        _state.update { it.copy(translationProgress = pct) }
                    }
                )

                val secTrack = ParsedSubtitleTrack(
                    id = "translated_${targetLang.code}",
                    label = "Auto-Translated (${targetLang.displayName})",
                    language = targetLang.code,
                    cues = translated
                )

                _state.update {
                    it.copy(
                        isTranslating = false,
                        translationProgress = 100,
                        secondaryTrack = secTrack,
                        mode = SubtitleMode.AUTO_TRANSLATE,
                        isDualEnabled = true,
                        translationError = null
                    )
                }
                lastReportedPos = -1L
                Log.i(TAG, "Translated ${translated.size} cues to ${targetLang.displayName} successfully")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException || e is java.util.concurrent.CancellationException) {
                    return@launch
                }
                Log.e(TAG, "Translation error: ${e.message}", e)
                _state.update {
                    it.copy(
                        isTranslating = false,
                        translationError = e.localizedMessage ?: "Translation failed"
                    )
                }
            }
        }
    }

    // Alias for backward compatibility
    fun translatePrimaryToSecondary(
        targetLang: TranslationLanguage,
        sourceCues: List<SubtitleCue>? = _state.value.primaryTrack?.cues
    ) {
        translateTo(targetLang, sourceCues)
    }

    /**
     * Turns off all subtitles.
     */
    fun turnOff() {
        translationJob?.cancel()
        _state.update {
            it.copy(
                mode = SubtitleMode.OFF,
                isDualEnabled = false,
                activeCueText = null,
                primaryCueText = null,
                secondaryCueText = null,
                isTranslating = false
            )
        }
        lastReportedPos = -1L
    }

    /**
     * Shows original subtitles without translation.
     */
    fun setOriginalOnly() {
        translationJob?.cancel()
        _state.update {
            it.copy(
                mode = SubtitleMode.ORIGINAL,
                isDualEnabled = true,
                selectedLanguage = null,
                isTranslating = false,
                translationError = null
            )
        }
        lastReportedPos = -1L
    }

    fun setSecondaryTrack(track: ParsedSubtitleTrack?) {
        _state.update {
            it.copy(
                secondaryTrack = track,
                isDualEnabled = track != null
            )
        }
        lastReportedPos = -1L
    }

    fun setDisplayMode(mode: DualSubtitleDisplayMode) {
        _state.update { it.copy(displayMode = mode) }
    }

    fun setDualEnabled(enabled: Boolean) {
        if (!enabled) {
            turnOff()
        } else {
            _state.update { it.copy(isDualEnabled = true) }
        }
    }

    fun setPrimaryFontSize(sizeSp: Float) {
        _state.update { it.copy(fontSizeSp = sizeSp, primaryFontSizeSp = sizeSp) }
    }

    fun setSecondaryFontSize(sizeSp: Float) {
        _state.update { it.copy(fontSizeSp = sizeSp, secondaryFontSizeSp = sizeSp) }
    }

    fun setBackgroundBox(enabled: Boolean) {
        _state.update { it.copy(backgroundBoxEnabled = enabled) }
    }

    fun clear() {
        translationJob?.cancel()
        _state.value = DualSubtitleState()
        lastReportedPos = -1L
        embeddedPrimaryCueText = null
    }
}
