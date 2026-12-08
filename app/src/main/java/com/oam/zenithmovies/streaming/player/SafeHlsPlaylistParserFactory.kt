package com.oam.zenithmovies.streaming.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.InputStream

/**
 * Prevents Media3's LL-HLS error handler from issuing reload requests against opaque playlist URIs
 * (such as `data:` URIs or non-hierarchical redirects).
 */
@OptIn(UnstableApi::class)
class SafeHlsPlaylistParserFactory(
    private val delegate: HlsPlaylistParserFactory = DefaultHlsPlaylistParserFactory()
) : HlsPlaylistParserFactory {

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return guarded(delegate.createPlaylistParser())
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return guarded(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))
    }

    companion object {
        internal fun isHierarchicalPlaylistUri(uriString: String?): Boolean {
            if (uriString.isNullOrBlank()) return false
            val trimmed = uriString.trim()
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx <= 0) {
                return true // Relative path reference is hierarchical
            }
            val afterScheme = trimmed.substring(colonIdx + 1)
            return afterScheme.startsWith("/")
        }

        private fun guarded(
            parser: ParsingLoadable.Parser<HlsPlaylist>
        ): ParsingLoadable.Parser<HlsPlaylist> {
            return ParsingLoadable.Parser { uri: Uri, inputStream: InputStream ->
                requireHierarchical(uri)
                val playlist = parser.parse(uri, inputStream)
                if (playlist is HlsMultivariantPlaylist) {
                    for (variantUrl in playlist.mediaPlaylistUrls) {
                        requireHierarchical(variantUrl)
                    }
                }
                playlist
            }
        }

        @Throws(ParserException::class)
        private fun requireHierarchical(uri: Uri) {
            val raw = runCatching { uri.toString() }.getOrNull()
            val isHierarchical = if (!raw.isNullOrBlank()) {
                isHierarchicalPlaylistUri(raw)
            } else {
                uri.isHierarchical
            }
            if (!isHierarchical) {
                throw ParserException.createForMalformedManifest(
                    "Unsupported opaque HLS playlist URI; try another server",
                    null
                )
            }
        }
    }
}
