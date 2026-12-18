package com.oam.zenithmovies.streaming.player

import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaMetaInfo

/**
 * Pure mapping & season/episode parsing helpers for provider-locked TV series
 * (e.g., OTT Mirror shows) so [PlayerActivity] and [EpisodesSelectionDialog]
 * always list every season and episode and switch to the exact episode stream link.
 */
object ProviderEpisodeMapper {

    private val SEASON_REGEX = Regex("""(?:season|s|series|vol(?:ume)?)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
    private val ANY_NUMBER_REGEX = Regex("""\b0*(\d+)\b""")
    private val EPISODE_REGEX = Regex("""(?:episode|ep|e)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
    private val EPISODE_PREFIX_REGEX = Regex("""^(?:episode|ep)\s*\d+\s*[:\-–]\s*""", RegexOption.IGNORE_CASE)

    fun extractSeasonNumber(groupTitle: String, fallbackIndexZeroBased: Int): Int {
        val seasonMatch = SEASON_REGEX.find(groupTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (seasonMatch != null && seasonMatch > 0) return seasonMatch
        val numberMatch = ANY_NUMBER_REGEX.find(groupTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (numberMatch != null && numberMatch > 0) return numberMatch
        return (fallbackIndexZeroBased + 1).coerceAtLeast(1)
    }

    fun extractEpisodeNumber(ep: VegaEpisode, fallbackIndexOneBased: Int): Int {
        val pipeParts = ep.link.split("|")
        if (pipeParts.size >= 5) {
            val fromLink = pipeParts[4].trim().toIntOrNull()
            if (fromLink != null && fromLink > 0) return fromLink
        }
        val fromTitle = EPISODE_REGEX.find(ep.title)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (fromTitle != null && fromTitle > 0) return fromTitle
        return fallbackIndexOneBased.coerceAtLeast(1)
    }

    fun cleanEpisodeDisplayTitle(rawTitle: String, episodeNumber: Int): String {
        val trimmed = rawTitle.trim()
        if (trimmed.isBlank()) return "Episode $episodeNumber"
        val stripped = trimmed.replace(EPISODE_PREFIX_REGEX, "").trim()
        return stripped.ifBlank { trimmed }
    }

    fun buildSeasonGroups(meta: VegaMetaInfo?): Map<Int, VegaLinkGroup> {
        if (meta == null || meta.linkList.isEmpty()) return emptyMap()
        val result = linkedMapOf<Int, VegaLinkGroup>()
        meta.linkList.forEachIndexed { idx, group ->
            if (group.episodesLink.isBlank() && group.directLinks.isEmpty()) return@forEachIndexed
            var seasonNum = extractSeasonNumber(group.title, idx)
            while (result.containsKey(seasonNum)) {
                seasonNum++
            }
            result[seasonNum] = group
        }
        return result
    }

    fun findEpisodeForTarget(
        episodes: List<VegaEpisode>,
        targetEpisodeNumber: Int
    ): VegaEpisode? {
        if (episodes.isEmpty()) return null
        return episodes.firstOrNullIndexed { idx, ep ->
            extractEpisodeNumber(ep, idx + 1) == targetEpisodeNumber
        } ?: episodes.getOrNull(targetEpisodeNumber - 1)
    }

    private inline fun <T> List<T>.firstOrNullIndexed(predicate: (Int, T) -> Boolean): T? {
        for (i in indices) {
            val item = this[i]
            if (predicate(i, item)) return item
        }
        return null
    }

    fun buildTvSeasons(
        seasonGroups: Map<Int, VegaLinkGroup>,
        episodesBySeason: Map<Int, List<VegaEpisode>>,
        tmdbSeasons: List<TvSeasonSummaryDto> = emptyList(),
        fallbackSeason: Int = 1,
        fallbackTotalEpisodes: Int = 1
    ): List<TvSeasonSummaryDto> {
        val tmdbBySeason = tmdbSeasons.filter { it.seasonNumber > 0 }.associateBy { it.seasonNumber }
        val seasonNumbers = (seasonGroups.keys + episodesBySeason.keys + tmdbBySeason.keys + setOf(fallbackSeason))
            .filter { it > 0 }
            .distinct()
            .sorted()

        return seasonNumbers.map { sNum ->
            val group = seasonGroups[sNum]
            val loadedEps = episodesBySeason[sNum].orEmpty()
            val tmdbSummary = tmdbBySeason[sNum]
            val count = when {
                loadedEps.isNotEmpty() -> loadedEps.size
                group != null && group.episodesLink.isBlank() && group.directLinks.isNotEmpty() -> group.directLinks.size
                tmdbSummary?.episodeCount != null && tmdbSummary.episodeCount > 0 -> tmdbSummary.episodeCount
                sNum == fallbackSeason -> fallbackTotalEpisodes.coerceAtLeast(1)
                else -> 1
            }
            TvSeasonSummaryDto(
                id = tmdbSummary?.id ?: sNum,
                seasonNumber = sNum,
                name = group?.title?.takeIf { it.isNotBlank() } ?: tmdbSummary?.name ?: "Season $sNum",
                episodeCount = count,
                posterPath = tmdbSummary?.posterPath,
                airDate = tmdbSummary?.airDate
            )
        }
    }

    fun mergeProviderAndTmdbEpisodes(
        seasonNum: Int,
        providerEpisodes: List<VegaEpisode>,
        tmdbEpisodes: List<TvEpisodeDto>
    ): List<TvEpisodeDto> {
        if (providerEpisodes.isEmpty()) return tmdbEpisodes
        val tmdbByNumber = tmdbEpisodes.associateBy { it.episodeNumber }
        return providerEpisodes.mapIndexed { idx, vep ->
            val epNum = extractEpisodeNumber(vep, idx + 1)
            val tmdb = tmdbByNumber[epNum]
            val displayName = tmdb?.name?.takeIf { it.isNotBlank() }
                ?: cleanEpisodeDisplayTitle(vep.title, epNum)
            TvEpisodeDto(
                id = tmdb?.id ?: (seasonNum * 10_000 + epNum),
                episodeNumber = epNum,
                seasonNumber = seasonNum,
                name = displayName,
                overview = tmdb?.overview?.takeIf { it.isNotBlank() } ?: vep.description.takeIf { it.isNotBlank() },
                stillPath = tmdb?.stillPath,
                airDate = tmdb?.airDate,
                runtime = tmdb?.runtime,
                voteAverage = tmdb?.voteAverage,
                crew = tmdb?.crew
            )
        }
    }
}
