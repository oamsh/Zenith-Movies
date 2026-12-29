package com.oam.zenithmovies.data.provider

import android.content.Context
import android.util.Log
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaMetaInfo
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import com.oam.zenithmovies.data.repository.PlaybackServerPreferenceManager
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.streaming.model.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Resolves adaptive HLS streams across OTT Mirror modules (Netflix Mirror, Prime Mirror,
 * Disney+ Mirror) for any TMDB movie or TV episode, while keeping Zenith's unified TMDB UI,
 * subtitles, custom seekbars, and ExoPlayer playback engine intact.
 */
object OttMirrorStreamResolver {

    private const val TAG = "OttMirrorResolver"
    private const val PREWARM_THROTTLE_MS = 4 * 60 * 1000L

    data class MirrorProviderSpec(
        val id: String,
        val displayName: String
    )

    val MIRROR_PROVIDERS: List<MirrorProviderSpec> = listOf(
        MirrorProviderSpec(id = "netflixMirror", displayName = "Netflix Mirror"),
        MirrorProviderSpec(id = "primeMirror", displayName = "Prime Mirror"),
        MirrorProviderSpec(id = "disneyMirror", displayName = "Disney+ Mirror")
    )

    private val lastPreWarmAtMs = AtomicLong(0L)

    internal fun resetForTest() {
        lastPreWarmAtMs.set(0L)
    }

    /**
     * Silently warms the OTT Mirror base domain & shared session handshake in background OkHttp
     * when OTT Mirror Mode or auto-fallback is active (skipped in Performance Mode).
     */
    suspend fun preWarmSessionIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        OttMirrorClient.init(context)
        val perfEnabled = runCatching {
            AppearancePreferencesManager.getInstance(context).currentConfig.performanceModeEnabled
        }.getOrDefault(false)
        if (perfEnabled) return@withContext

        val prefMgr = runCatching { PlaybackServerPreferenceManager.getInstance(context) }.getOrNull()
            ?: return@withContext
        val shouldWarm = prefMgr.getStreamingSourceMode() == StreamingSourceMode.OTT_MIRRORS ||
            prefMgr.isAutoFallbackToOttMirrorsEnabled()
        if (!shouldWarm) return@withContext

        val now = System.currentTimeMillis()
        val prev = lastPreWarmAtMs.get()
        if (now - prev < PREWARM_THROTTLE_MS) return@withContext
        if (!lastPreWarmAtMs.compareAndSet(prev, now)) return@withContext

        runCatching {
            val token = OttMirrorClient.ensureSessionToken(forceRefresh = false, allowWafPrompt = false)
            Log.d(TAG, "OTT Mirror session pre-warm complete (unlocked=${!token.isNullOrBlank()})")
        }.onFailure {
            Log.d(TAG, "OTT Mirror pre-warm skipped: ${it.message}")
        }
    }

    /**
     * Searches all OTT Mirror providers in parallel and emits discovered adaptive HLS streams.
     */
    suspend fun extractStreams(
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStatusUpdate: (String) -> Unit = {},
        onStreamFound: (StreamItem) -> Unit
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val cleanTitle = cleanQueryTitle(title)
        if (cleanTitle.isBlank()) return@withContext emptyList()

        val useSandboxMock = VegaProviderRepository.sandboxInvokerOverrideForTest != null
        if (!useSandboxMock) {
            onStatusUpdate("Verifying OTT Mirror session & searching servers...")
            var token = OttMirrorClient.ensureSessionToken(
                forceRefresh = false,
                allowWafPrompt = true,
                maxWaitMs = 4_500L
            )
            // If user has the security verification dialog actively open, let them finish instead of failing early
            var waitedExtraMs = 0L
            while (token.isNullOrBlank() &&
                com.oam.zenithmovies.core.network.WafResolver.activeChallenge.value != null &&
                waitedExtraMs < 25_000L
            ) {
                kotlinx.coroutines.delay(500L)
                waitedExtraMs += 500L
                token = OttMirrorClient.ensureSessionToken(
                    forceRefresh = false,
                    allowWafPrompt = false,
                    maxWaitMs = 500L
                )
            }
            if (token.isNullOrBlank()) {
                return@withContext emptyList()
            }
        } else {
            onStatusUpdate("Searching OTT Mirror HLS servers for '$cleanTitle'...")
        }

        val enabledMirrors = MIRROR_PROVIDERS.filterNot { OttMirrorClient.isProviderDisabledRemotely(it.id) }
        val allStreams = supervisorScope {
            enabledMirrors.map { spec ->
                async {
                    extractFromSingleMirror(
                        spec = spec,
                        title = cleanTitle,
                        year = year,
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        useSandboxMock = useSandboxMock,
                        onStreamFound = onStreamFound
                    )
                }
            }.awaitAll().flatten()
        }

        allStreams.distinctBy { it.url }
    }

    private suspend fun extractFromSingleMirror(
        spec: MirrorProviderSpec,
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        useSandboxMock: Boolean,
        onStreamFound: (StreamItem) -> Unit
    ): List<StreamItem> {
        val nativeProvider = if (useSandboxMock) null else OttMirrorClient.OttProvider.fromId(spec.id)
        return try {
            val queries = buildSearchQueries(title)
            var candidates = emptyList<VegaPost>()
            for (query in queries) {
                val searchPosts = if (nativeProvider != null) {
                    OttMirrorClient.searchPosts(nativeProvider, query)
                } else {
                    VegaProviderRepository.searchPosts(spec.id, query, page = 1)
                }
                candidates = selectMatchingPosts(searchPosts, title, year, isTv)
                if (candidates.isNotEmpty()) break
            }
            if (candidates.isEmpty()) {
                Log.d(TAG, "${spec.displayName}: no matching title for '$title' ($year)")
                return emptyList()
            }

            val discovered = mutableListOf<StreamItem>()
            for (candidate in candidates.take(4)) {
                val meta = if (nativeProvider != null) {
                    OttMirrorClient.getMeta(nativeProvider, candidate.link)
                } else {
                    VegaProviderRepository.getMeta(spec.id, candidate.link)
                } ?: continue
                if (!isMetaCompatible(meta, title, year, isTv)) {
                    continue
                }

                val targetLinkAndType = resolveTargetStreamLink(
                    providerId = spec.id,
                    nativeProvider = nativeProvider,
                    meta = meta,
                    isTv = isTv,
                    season = season,
                    episode = episode
                ) ?: continue

                val streamType = if (isTv) "series" else "movie"
                val fallbackTitle = if (isTv) "$title - S${season}E${episode}" else title
                val streams = if (nativeProvider != null) {
                    OttMirrorClient.getStreams(
                        provider = nativeProvider,
                        link = targetLinkAndType.first,
                        fallbackTitle = fallbackTitle,
                        maxHandshakeWaitMs = 4_500L
                    )
                } else {
                    VegaProviderRepository.getStreams(
                        providerId = spec.id,
                        link = targetLinkAndType.first,
                        type = targetLinkAndType.second.ifBlank { streamType },
                        fallbackTitle = fallbackTitle
                    )
                }
                if (streams.isNotEmpty()) {
                    streams.forEach { raw ->
                        val tagged = raw.copy(
                            providerId = spec.id,
                            providerName = spec.displayName
                        )
                        discovered.add(tagged)
                        onStreamFound(tagged)
                    }
                    break
                }
            }
            discovered
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "${spec.displayName} extraction error: ${e.message}")
            emptyList()
        }
    }

    private suspend fun resolveTargetStreamLink(
        providerId: String,
        nativeProvider: OttMirrorClient.OttProvider?,
        meta: VegaMetaInfo,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Pair<String, String>? {
        if (!isTv) {
            val firstDirect = meta.linkList.firstOrNull { it.directLinks.isNotEmpty() }
                ?.directLinks?.firstOrNull()
            return if (firstDirect != null) {
                firstDirect.link to firstDirect.type
            } else {
                meta.link.takeIf { it.isNotBlank() }?.let { it to "movie" }
            }
        }

        val seasonGroup = selectSeasonGroup(meta.linkList, season) ?: return null
        if (seasonGroup.episodesLink.isNotBlank()) {
            val episodes = if (nativeProvider != null) {
                OttMirrorClient.getEpisodes(nativeProvider, seasonGroup.episodesLink, targetEpisode = episode)
            } else {
                VegaProviderRepository.getEpisodes(providerId, seasonGroup.episodesLink)
            }
            val matchedEpisode = selectEpisode(episodes, season, episode) ?: return null
            return matchedEpisode.link to "series"
        }

        val directEp = seasonGroup.directLinks.firstOrNull { dl ->
            extractEpisodeNumber(dl.title) == episode || extractEpisodeFromPipeLink(dl.link) == episode
        } ?: seasonGroup.directLinks.getOrNull(episode - 1)
            ?: seasonGroup.directLinks.firstOrNull()

        return directEp?.let { it.link to "series" }
    }

    internal fun cleanQueryTitle(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""\s*-\s*S\d+E\d+.*"""), "")
            .replace(Regex("""\s*\([S\d:E\d\s-]+\).*"""), "")
            .trim()
    }

    internal fun buildSearchQueries(cleanTitle: String): List<String> {
        val folded = java.text.Normalizer.normalize(cleanTitle, java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
        val sanitized = folded
            .replace(Regex("""[:–—|]+"""), " ")
            .replace(Regex("""['’"“”]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val queries = LinkedHashSet<String>()
        if (sanitized.isNotBlank()) queries.add(sanitized)
        if (cleanTitle.isNotBlank() && cleanTitle != sanitized) queries.add(cleanTitle)
        if (sanitized.contains("&")) {
            queries.add(sanitized.replace("&", "and").replace(Regex("""\s+"""), " ").trim())
        } else if (Regex("""\band\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)) {
            queries.add(sanitized.replace(Regex("""\band\b""", RegexOption.IGNORE_CASE), "&").replace(Regex("""\s+"""), " ").trim())
        }

        // Fallback to primary base title before ':' / ' - ' / ' – ' when full subtitle query yields 0 hits
        val primaryPrefix = cleanTitle
            .split(Regex("""\s*[:–—]\s*|\s+-\s+"""), limit = 2)
            .firstOrNull()
            ?.trim()
            .orEmpty()
        if (primaryPrefix.isNotBlank() && !primaryPrefix.equals(sanitized, ignoreCase = true) && primaryPrefix.length >= 3) {
            queries.add(primaryPrefix)
        }
        return queries.toList()
    }

    internal fun stripEditionNoise(rawTitle: String): String {
        return rawTitle
            .replace(
                Regex(
                    """\s*[\(\[]\s*(?:raw\s*&?\s*undekha|uncensored|unrated|reloaded(?:\s+version)?|extended(?:\s+cut)?|director'?s?\s+cut|theatrical(?:\s+cut)?|special\s+edition|hindi|tamil|telugu|malayalam|kannada|english|audio|dubbed|subbed|version)[^\)\]]*[\)\]]""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    internal fun selectMatchingPosts(
        posts: List<VegaPost>,
        expectedTitle: String,
        expectedYear: String,
        isTv: Boolean
    ): List<VegaPost> {
        val normalizedExpected = stripEditionNoise(expectedTitle)
        val expTokens = TitleMatcher.cleanTitleTokens(normalizedExpected)
        return posts.mapNotNull { post ->
            val normalizedPost = stripEditionNoise(post.title)
            val matched = TitleMatcher.isTitleMatch(normalizedExpected, normalizedPost, isTv = isTv) ||
                TitleMatcher.isTitleMatch(expectedTitle, post.title, isTv = isTv)
            if (!matched) return@mapNotNull null

            val yearText = listOfNotNull(post.tag, post.title).joinToString(" ")
            val yearOk = TitleMatcher.isYearConsistent(expectedYear, yearText, isTv = isTv)
            if (!yearOk) return@mapNotNull null

            val postTokens = TitleMatcher.cleanTitleTokens(normalizedPost)
            val exactPenalty = if (postTokens == expTokens) 0 else 1
            val tokenDelta = kotlin.math.abs(postTokens.size - expTokens.size)
            val hasYearBoost = if (expectedYear.length >= 4 && yearText.contains(expectedYear.take(4))) 0 else 1
            Triple(post, exactPenalty * 10 + tokenDelta, hasYearBoost)
        }
            .sortedWith(compareBy<Triple<VegaPost, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
    }

    internal fun isMetaCompatible(
        meta: VegaMetaInfo,
        expectedTitle: String,
        expectedYear: String,
        isTv: Boolean
    ): Boolean {
        val normalizedExpected = stripEditionNoise(expectedTitle)
        val normalizedMeta = stripEditionNoise(meta.title)
        val titleOk = TitleMatcher.isTitleMatch(normalizedExpected, normalizedMeta, isTv = isTv) ||
            TitleMatcher.isTitleMatch(expectedTitle, meta.title, isTv = isTv)
        if (!titleOk) {
            return false
        }
        if (meta.linkList.isNotEmpty() && meta.isTv != isTv) {
            return false
        }
        val yearText = (meta.tags + meta.title).joinToString(" ")
        return TitleMatcher.isYearConsistent(expectedYear, yearText, isTv = isTv)
    }

    internal fun selectSeasonGroup(groups: List<VegaLinkGroup>, targetSeason: Int): VegaLinkGroup? {
        if (groups.isEmpty()) return null
        val exactSeason = groups.firstOrNull { group ->
            extractSeasonNumber(group.title) == targetSeason
        }
        if (exactSeason != null) return exactSeason
        if (targetSeason == 1 && groups.size == 1 && extractSeasonNumber(groups.first().title) == null) {
            return groups.first()
        }
        return null
    }

    internal fun selectEpisode(
        episodes: List<VegaEpisode>,
        targetSeason: Int,
        targetEpisode: Int
    ): VegaEpisode? {
        if (episodes.isEmpty()) return null

        val byExplicitTitleOrLink = episodes.firstOrNull { ep ->
            val pipeEp = extractEpisodeFromPipeLink(ep.link)
            val pipeSeason = extractSeasonFromPipeLink(ep.link)
            val titleEp = extractEpisodeNumber(ep.title)
            val seasonOk = pipeSeason == null || pipeSeason == targetSeason
            seasonOk && (pipeEp == targetEpisode || titleEp == targetEpisode)
        }
        if (byExplicitTitleOrLink != null) return byExplicitTitleOrLink

        val anyWithoutNumber = episodes.all { extractEpisodeNumber(it.title) == null && extractEpisodeFromPipeLink(it.link) == null }
        return if (anyWithoutNumber) {
            episodes.getOrNull(targetEpisode - 1)
        } else {
            null
        }
    }

    private fun extractSeasonNumber(text: String): Int? {
        val m = Regex("""\b(?:Season|Series|S)\s*0*(\d+)\b""", RegexOption.IGNORE_CASE).find(text)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractEpisodeNumber(text: String): Int? {
        val m = Regex("""\b(?:Episode|Ep|E)\s*0*(\d+)\b""", RegexOption.IGNORE_CASE).find(text)
        if (m != null) return m.groupValues.getOrNull(1)?.toIntOrNull()
        val leadingNum = Regex("""^\s*0*(\d+)\s*(?:[.:-]|$)""").find(text)
        return leadingNum?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractSeasonFromPipeLink(link: String): Int? {
        val parts = link.split("|")
        return if (parts.size >= 5) parts[3].trim().toIntOrNull() else null
    }

    private fun extractEpisodeFromPipeLink(link: String): Int? {
        val parts = link.split("|")
        return if (parts.size >= 5) parts[4].trim().toIntOrNull() else null
    }
}
