package com.oam.zenithmovies.data.repository

import com.oam.zenithmovies.streaming.model.StreamItem

/**
 * Pure policy for excluding low-quality releases (modeled after Vega's `streamQuality.ts`)
 * and managing user-configured provider enable/disable + priority ordering (modeled after
 * Vega's `providerOrder.ts` and `DisableProviders.tsx`).
 */
object StreamPreferencePolicy {

    data class ProviderDescriptor(
        val id: String,
        val displayName: String,
        val subtitle: String
    )

    val ALL_PROVIDERS: List<ProviderDescriptor> = listOf(
        ProviderDescriptor("vegamovies", "VegaMovies & MoviesDrive", "Direct cloud lockers (CF Storage, Pixeldrain, Gofile)"),
        ProviderDescriptor("hdhub4u", "HDHub4u", "Multi-quality cloud mirrors & HubCloud"),
        ProviderDescriptor("moviesmod", "MoviesMod", "Fast Drive & cloud mirrors"),
        ProviderDescriptor("moviebox_web", "MovieBox Web", "Direct web streams & multi-audio series"),
        ProviderDescriptor("freekz", "Freekz StreamHub", "Ultra-fast direct MP4 CDN (4K/1080p/Hindi)"),
        ProviderDescriptor("vidvault", "VidVault", "Ultra-fast direct MKV/MP4 CDN (1080p/720p · Cloudflare Workers)"),
        ProviderDescriptor("fmovies", "FMovies", "Dual Vidnest & Vidrock 4K/1080p HLS & MP4 (Hindi & Multi)"),
        ProviderDescriptor("vegaplay", "VegaPlay", "Sub-second adaptive 1080p/720p/480p HLS (Hindi & Multi-Audio + VTT)"),
        ProviderDescriptor("zxcstream", "ZxcStream", "Multi-server 4K/1080p/480p MP4, HLS & DASH with Hindi/Regional dubs & subtitles"),
        ProviderDescriptor("vidrift", "VidRift", "Multi-lane 1080p/720p HLS & MP4 (Polaris, BigBang, Lyra, Orion Hindi/Multi + VTT)"),
        ProviderDescriptor("cinesrc", "CineSrc", "17-server 1080p/720p HLS & MP4 (Nebula, Light, Thunder, Paris, Brisa + Multi-Sub)"),
        ProviderDescriptor("bingeapi", "BingeAPI", "14-server 4K/1080p HLS & MP4 (Sirius, Aldebaran, Vega, Yildun + Multi-Audio & VTT)"),
        ProviderDescriptor("vidsrc_mov", "VidSrc.mov", "Fast 1080p/720p adaptive HLS with multi-language subtitles & dual mirrors"),
        ProviderDescriptor("vidprime", "VidPrime", "Multi-server 1080p/720p/480p adaptive HLS & OpenSubtitles (Echo, Nimbus, Quasar)"),
        ProviderDescriptor("vidrock", "VidRock", "Fast multi-quality 1080p/720p/360p HLS, Hindi/Multi-Audio & VTT subs (Astra, Lyra, Elara, Vega)"),
        ProviderDescriptor("castle", "Castle", "Sub-second 1080p/720p/480p with Hindi/Regional audio & subs"),
        ProviderDescriptor("cinejoy", "Cinejoy", "Sub-second sealed 4K & 1080p HLS with native captions"),
        ProviderDescriptor("movy", "Movy", "17 regional CDN servers with Hindi/Multi dubs & adaptive HLS"),
        ProviderDescriptor("netout", "NetOut", "Watchout multi-audio HLS (Hindi, English, Tamil, Telugu)"),
        ProviderDescriptor("bingr", "Bingr Edge", "Multi-server 4K/1080p Edge HLS (English & Hindi)"),
        ProviderDescriptor("seven_movies", "7Movies & Cinezo", "4K Cinezo HLS & Google CDN multi-audio links"),
        ProviderDescriptor("arrow_tv", "ArrowTV VidCine", "Fast HEVC DASH & multi-server backup"),
        ProviderDescriptor("dahmer_tv", "DahmerMovies", "Direct 4K REMUX & 1080p BluRay movies & series"),
        ProviderDescriptor("vidy", "Vidy (Embed)", "Fast 4K & HD adaptive HLS mirror"),
        ProviderDescriptor("vidlink", "VidLink (Embed)", "Adaptive HLS backup sniffer"),
        ProviderDescriptor("vidfast", "VidFast (Embed)", "Adaptive HLS backup sniffer")
    )

    val DEFAULT_PROVIDER_ORDER: List<String> = ALL_PROVIDERS.map { it.id }

    val EXCLUDABLE_QUALITY_OPTIONS: List<Pair<String, String>> = listOf(
        "CAM" to "CAM / TS / Pre-DVD Rips",
        "360p" to "360p Low SD",
        "480p" to "480p SD",
        "720p" to "720p HD",
        "1080p" to "1080p Full HD",
        "4K" to "4K / 2160p UHD"
    )

    fun normalizeQualityTag(raw: String): String {
        val label = raw.trim().lowercase()
        return when {
            label == "4k" || label == "uhd" || label == "4k uhd" || label.contains("2160") -> "4K"
            label == "cam" || label == "camrip" || label == "hdcam" || label == "ts" || label == "telesync" -> "CAM"
            label.contains("1080") -> "1080p"
            label.contains("720") -> "720p"
            label.contains("480") -> "480p"
            label.contains("360") -> "360p"
            Regex("""^\d{3,4}$""").matches(label) -> "${label}p"
            else -> label.uppercase()
        }
    }

    fun isCamOrTelesyncTitle(text: String): Boolean {
        if (text.isBlank()) return false
        return Regex("""\b(cam|camrip|hdcam|hd-ts|telesync|hdts|ts\s*rip|dvdscr|pre-dvd|predvd)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
    }

    fun isStreamQualityExcluded(stream: StreamItem, excludedQualities: Set<String>): Boolean {
        if (excludedQualities.isEmpty()) return false
        val normalizedExcluded = excludedQualities.mapTo(HashSet()) { normalizeQualityTag(it) }
        if ("CAM" in normalizedExcluded &&
            (isCamOrTelesyncTitle(stream.title) || isCamOrTelesyncTitle(stream.qualityBadge) || isCamOrTelesyncTitle(stream.serverName))
        ) {
            return true
        }
        val badge = stream.qualityBadge.trim()
        if (badge.isNotBlank()) {
            val normalizedBadge = normalizeQualityTag(badge)
            if (normalizedBadge in normalizedExcluded) return true
        }
        return false
    }

    /**
     * Filters out excluded qualities when at least one non-excluded stream exists;
     * falls back to the unfiltered list if every stream would be removed (matching Vega).
     */
    fun filterExcludedQualities(
        streams: List<StreamItem>,
        excludedQualities: Set<String>
    ): List<StreamItem> {
        if (excludedQualities.isEmpty() || streams.isEmpty()) return streams
        val filtered = streams.filterNot { isStreamQualityExcluded(it, excludedQualities) }
        return filtered.ifEmpty { streams }
    }

    fun sanitizeProviderOrder(savedOrder: List<String>): List<String> {
        val validIds = DEFAULT_PROVIDER_ORDER.toSet()
        val deduped = savedOrder
            .map { it.trim().lowercase() }
            .filter { it in validIds }
            .distinct()
            .toMutableList()
        for (defaultId in DEFAULT_PROVIDER_ORDER) {
            if (defaultId !in deduped) {
                deduped.add(defaultId)
            }
        }
        return deduped
    }

    fun effectiveEnabledProviders(
        providerOrder: List<String>,
        disabledProviders: Set<String>
    ): List<String> {
        val normalizedDisabled = disabledProviders.mapTo(HashSet()) { it.trim().lowercase() }
        val ordered = sanitizeProviderOrder(providerOrder)
        val enabled = ordered.filter { it !in normalizedDisabled }
        return enabled.ifEmpty { ordered }
    }

    fun moveProvider(order: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        val sanitized = sanitizeProviderOrder(order).toMutableList()
        if (fromIndex !in sanitized.indices || toIndex !in sanitized.indices || fromIndex == toIndex) {
            return sanitized
        }
        val item = sanitized.removeAt(fromIndex)
        sanitized.add(toIndex, item)
        return sanitized
    }

    fun isCustomProviderOrder(order: List<String>): Boolean {
        return sanitizeProviderOrder(order) != DEFAULT_PROVIDER_ORDER
    }

    fun providerPriorityRank(providerId: String, effectiveOrder: List<String>): Int {
        val idx = effectiveOrder.indexOfFirst { it.equals(providerId, ignoreCase = true) }
        return if (idx >= 0) idx else effectiveOrder.size + 10
    }
}
