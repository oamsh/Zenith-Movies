# Subtitles

## Overview
Parses local and raw `.srt`/`.vtt` subtitle tracks into sorted cue lists, tracks real-time cue lookup with user delay offsets, and translates subtitle cues on-device using Google ML Kit with disk caching.

## Interface
- [DualSubtitleManager.kt:SubtitleMode]: Active subtitle rendering mode (`OFF`, `ORIGINAL`, `AUTO_TRANSLATE`).
- [DualSubtitleManager.kt:DualSubtitleDisplayMode]: Legacy layout mode (`STACKED_BOTTOM`, `SPLIT_TOP_BOTTOM`).
- [DualSubtitleManager.kt:DualSubtitleState]: Immutable subtitle UI and translation progress state.
- [DualSubtitleManager.kt:DualSubtitleManager]: Stateful cue and translation coordinator exposing `state`, `updatePlaybackPosition(positionMs, delayMs)`, `updateEmbeddedPrimaryCue(cueText)`, `setPrimaryTrack(track)`, `translateTo(targetLang, sourceCues)`, `translatePrimaryToSecondary(...)`, `turnOff()`, `setOriginalOnly()`, `setSecondaryTrack(track)`, `setDisplayMode(mode)`, `setDualEnabled(enabled)`, `setPrimaryFontSize(sizeSp)`, `setSecondaryFontSize(sizeSp)`, `setBackgroundBox(enabled)`, and `clear()`.
- [SubtitleParser.kt:SubtitleCue], [SubtitleParser.kt:ParsedSubtitleTrack]: Timestamped cue (`startTimeMs`, `endTimeMs`, `text`) and parsed track descriptors.
- [SubtitleParser.kt:SubtitleParser]: Parses `.srt`/`.vtt` files or strings (`parse(file)`, `parse(content)`) and searches active cues in $O(\log N)$ time (`findActiveCue(cues, positionMs)`).
- [SubtitleTranslationManager.kt:TranslationLanguage]: Supported target language descriptor (`code`, `displayName`, `nativeName`, `flagEmoji`).
- [SubtitleTranslationManager.kt:SubtitleTranslationManager]: ML Kit translation manager exposing `supportedLanguages`, `downloadingLanguages`, `downloadedLanguages`, `isModelDownloaded(languageCode)`, `downloadModel(languageCode)`, `detectSourceLanguage(cues, hint)`, and `translateCues(context, cues, sourceLang, targetLang, onProgress)`.
- Subdirectories: None.

## Invariants
- [SubtitleParser.kt:SubtitleParser.parse] strips UTF-8 BOMs, WebVTT header/metadata blocks, and HTML tags, and always returns cues sorted ascending by `startTimeMs`.
- [DualSubtitleManager.kt:DualSubtitleManager.updatePlaybackPosition] computes `effectivePosMs = (positionMs - delayMs).coerceAtLeast(0L)` and short-circuits if both `positionMs` and `delayMs` match the last processed values.
- [SubtitleTranslationManager.kt:SubtitleTranslationManager.translateCues] preserves exact cue timestamps (`cue.copy(text = translatedText)`), short-circuits when detected source and target languages match, and limits concurrent ML Kit translation calls with a `Semaphore(12)`.

## Side Effects
- [SubtitleTranslationManager.kt:SubtitleTranslationManager] downloads ML Kit translation models via `RemoteModelManager`, invokes on-device `Translation.getClient(...)` inference, and reads/writes JSON translation cache files under `context.cacheDir/translated_subtitles`.
- [SubtitleParser.kt:SubtitleParser.parse] reads files from disk using UTF-8.
- [DualSubtitleManager.kt:DualSubtitleManager] launches and cancels coroutine `Job` instances on its injected `CoroutineScope` and updates `_state`.

## Verification
- Run: `./gradlew testDebugUnitTest`
