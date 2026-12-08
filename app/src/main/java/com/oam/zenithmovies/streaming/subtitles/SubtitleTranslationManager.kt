package com.oam.zenithmovies.streaming.subtitles

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class TranslationLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val flagEmoji: String
)

object SubtitleTranslationManager {

    private const val TAG = "SubtitleTranslation"
    private val gson = Gson()
    private val modelManager = RemoteModelManager.getInstance()

    // Supported language targets for on-device translation
    val supportedLanguages = listOf(
        TranslationLanguage(TranslateLanguage.HINDI, "Hindi", "हिन्दी", "🇮🇳"),
        TranslationLanguage(TranslateLanguage.SPANISH, "Spanish", "Español", "🇪🇸"),
        TranslationLanguage(TranslateLanguage.FRENCH, "French", "Français", "🇫🇷"),
        TranslationLanguage(TranslateLanguage.GERMAN, "German", "Deutsch", "🇩🇪"),
        TranslationLanguage(TranslateLanguage.JAPANESE, "Japanese", "日本語", "🇯🇵"),
        TranslationLanguage(TranslateLanguage.KOREAN, "Korean", "한국어", "🇰🇷"),
        TranslationLanguage(TranslateLanguage.ARABIC, "Arabic", "العربية", "🇸🇦"),
        TranslationLanguage(TranslateLanguage.RUSSIAN, "Russian", "Русский", "🇷🇺"),
        TranslationLanguage(TranslateLanguage.PORTUGUESE, "Portuguese", "Português", "🇧🇷"),
        TranslationLanguage(TranslateLanguage.ITALIAN, "Italian", "Italiano", "🇮🇹"),
        TranslationLanguage(TranslateLanguage.BENGALI, "Bengali", "বাংলা", "🇮🇳"),
        TranslationLanguage(TranslateLanguage.TELUGU, "Telugu", "తెలుగు", "🇮🇳"),
        TranslationLanguage(TranslateLanguage.MARATHI, "Marathi", "मराठी", "🇮🇳"),
        TranslationLanguage(TranslateLanguage.TAMIL, "Tamil", "தமிழ்", "🇮🇳"),
        TranslationLanguage(TranslateLanguage.URDU, "Urdu", "اردو", "🇵🇰"),
        TranslationLanguage(TranslateLanguage.CHINESE, "Chinese", "中文", "🇨🇳")
    )

    private val _downloadingLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadingLanguages: StateFlow<Set<String>> = _downloadingLanguages.asStateFlow()

    private val _downloadedLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadedLanguages: StateFlow<Set<String>> = _downloadedLanguages.asStateFlow()

    /**
     * Checks if a language model is downloaded locally on the device.
     */
    suspend fun isModelDownloaded(languageCode: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val model = TranslateRemoteModel.Builder(languageCode).build()
            val downloadedModels = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).awaitTask()
            val exists = downloadedModels.any { it.language == languageCode }
            if (exists) {
                _downloadedLanguages.value = _downloadedLanguages.value + languageCode
            }
            exists
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Error checking model status for $languageCode: ${e.message}")
            false
        }
    }

    /**
     * Downloads an on-device translation model pack (~30 MB).
     */
    suspend fun downloadModel(languageCode: String): Boolean = withContext(Dispatchers.IO) {
        try {
            _downloadingLanguages.value = _downloadingLanguages.value + languageCode
            val model = TranslateRemoteModel.Builder(languageCode).build()
            val conditions = DownloadConditions.Builder().build()
            modelManager.download(model, conditions).awaitTask()
            _downloadedLanguages.value = _downloadedLanguages.value + languageCode
            Log.i(TAG, "Successfully downloaded translation model: $languageCode")
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to download model for $languageCode: ${e.message}", e)
            false
        } finally {
            _downloadingLanguages.value = _downloadingLanguages.value - languageCode
        }
    }

    /**
     * Detects source language by inspecting script characters in cues.
     */
    fun detectSourceLanguage(cues: List<SubtitleCue>, hint: String? = null): String {
        val sample = cues.asSequence()
            .map { it.text.trim() }
            .filter { it.isNotBlank() }
            .take(25)
            .joinToString(" ")

        if (sample.isNotBlank()) {
            val hasArabic = sample.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\u08A0'..'\u08FF' }
            if (hasArabic) return TranslateLanguage.ARABIC

            val hasDevanagari = sample.any { it in '\u0900'..'\u097F' }
            if (hasDevanagari) return TranslateLanguage.HINDI

            val hasJapanese = sample.any { it in '\u3040'..'\u30FF' }
            if (hasJapanese) return TranslateLanguage.JAPANESE

            val hasKorean = sample.any { it in '\uAC00'..'\uD7AF' || it in '\u1100'..'\u11FF' }
            if (hasKorean) return TranslateLanguage.KOREAN

            val hasCyrillic = sample.any { it in '\u0400'..'\u04FF' }
            if (hasCyrillic) return TranslateLanguage.RUSSIAN

            val hasChinese = sample.any { it in '\u4E00'..'\u9FFF' }
            if (hasChinese) return TranslateLanguage.CHINESE
        }

        if (!hint.isNullOrBlank()) {
            val norm = hint.take(2).lowercase()
            val supported = TranslateLanguage.getAllLanguages()
            if (supported.contains(norm)) {
                return norm
            }
        }

        return TranslateLanguage.ENGLISH
    }

    /**
     * Translates a list of [SubtitleCue] to [targetLang] with 100% timestamp preservation.
     * Uses disk caching to return instantly on subsequent viewings.
     */
    suspend fun translateCues(
        context: Context,
        cues: List<SubtitleCue>,
        sourceLang: String? = null,
        targetLang: String,
        onProgress: (percent: Int) -> Unit = {}
    ): List<SubtitleCue> = withContext(Dispatchers.IO) {
        if (cues.isEmpty()) return@withContext emptyList()

        val effectiveSource = detectSourceLanguage(cues, sourceLang)
        Log.i(TAG, "Translating cues from detected [$effectiveSource] to target [$targetLang]")

        if (effectiveSource.equals(targetLang, ignoreCase = true)) {
            onProgress(100)
            return@withContext cues
        }

        // 1. Check local disk cache
        val cacheHash = hashCues(cues)
        val cacheDir = File(context.cacheDir, "translated_subtitles").apply { if (!exists()) mkdirs() }
        val cacheFile = File(cacheDir, "${cacheHash}_${effectiveSource}_${targetLang}.json")

        if (cacheFile.exists() && cacheFile.length() > 0) {
            try {
                val json = cacheFile.readText()
                val type = object : TypeToken<List<SubtitleCue>>() {}.type
                val cached: List<SubtitleCue> = gson.fromJson(json, type)
                if (cached.isNotEmpty()) {
                    Log.i(TAG, "Loaded ${cached.size} translated cues from local cache for $targetLang")
                    onProgress(100)
                    return@withContext cached
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed reading cache for $targetLang: ${e.message}")
            }
        }

        // 2. Ensure target model (and non-English source model if needed) is downloaded
        if (!isModelDownloaded(targetLang)) {
            val downloadOk = downloadModel(targetLang)
            if (!downloadOk) {
                throw IllegalStateException("Failed to download translation model for $targetLang")
            }
        }
        if (effectiveSource != TranslateLanguage.ENGLISH && !isModelDownloaded(effectiveSource)) {
            downloadModel(effectiveSource)
        }

        // 3. Build ML Kit Translator client
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(effectiveSource)
            .setTargetLanguage(targetLang)
            .build()
        val translator: Translator = Translation.getClient(options)

        try {
            // Prepare translator engine
            translator.downloadModelIfNeeded().awaitTask()

            // 4. Concurrently translate cues with controlled concurrency semaphore
            val total = cues.size
            var completedCount = 0
            val semaphore = Semaphore(12) // 12 parallel threads on device CPU/NPU

            val translatedCues = coroutineScope {
                cues.map { cue ->
                    async {
                        val translatedText = semaphore.withPermit {
                            try {
                                if (cue.text.isBlank()) ""
                                else translator.translate(cue.text).awaitTask()
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                Log.w(TAG, "Single line translation skipped: ${e.message}")
                                cue.text
                            }
                        }

                        synchronized(this@SubtitleTranslationManager) {
                            completedCount++
                            val pct = ((completedCount.toDouble() / total) * 100).toInt()
                            if (completedCount % 25 == 0 || completedCount == total) {
                                onProgress(pct)
                            }
                        }

                        cue.copy(text = translatedText)
                    }
                }.awaitAll()
            }

            // 5. Persist to disk cache
            try {
                val json = gson.toJson(translatedCues)
                cacheFile.writeText(json)
                Log.i(TAG, "Persisted ${translatedCues.size} translated cues to cache: ${cacheFile.name}")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to persist translation cache: ${e.message}")
            }

            translatedCues
        } finally {
            translator.close()
        }
    }

    private fun hashCues(cues: List<SubtitleCue>): String {
        val sample = buildString {
            append(cues.size)
            append("_")
            cues.take(20).forEach {
                append(it.startTimeMs)
                append(it.text.take(15))
            }
        }
        val bytes = MessageDigest.getInstance("MD5").digest(sample.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Extension helper to await Task without external play-services-tasks-coroutines artifact.
 */
private suspend fun <T> Task<T>.awaitTask(): T = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exception ->
        if (cont.isActive) cont.resumeWithException(exception)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
