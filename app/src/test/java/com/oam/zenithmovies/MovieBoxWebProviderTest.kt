package com.oam.zenithmovies

import com.oam.zenithmovies.data.provider.MovieBoxWebProvider
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieBoxWebProviderTest {

    @Test
    fun testMovieBoxWebExtractionMirzapur() = runBlocking {
        println("Testing MovieBoxWebProvider.extractStreams for Mirzapur S1E1...")
        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "",
            title = "Mirzapur",
            year = "2018",
            isTv = true,
            season = 1,
            episode = 1
        )

        println("Found streams: ${streams.size}")
        streams.forEach { stream ->
            println("Server: ${stream.serverName} | Quality: ${stream.qualityBadge} | Audio: ${stream.audioInfo} | URL: ${stream.url}")
        }

        assertTrue("Expected at least 1 stream for Mirzapur on MovieBox Web", streams.isNotEmpty())
        val first = streams.first()
        assertTrue("Stream URL should not be blank", first.url.isNotBlank())
        assertTrue("Server name should be populated", first.serverName.isNotBlank())
    }

    @Test
    fun testMultiProviderResolverFallbackMirzapur() = runBlocking {
        println("Testing MultiProviderResolver.resolveAllStreams fallback for Mirzapur...")
        val collected = mutableListOf<String>()
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 84439, // Mirzapur TMDB ID
            initialTitle = "Mirzapur",
            isTv = true,
            season = 1,
            episode = 1,
            onFirstStream = {
                println("First stream emitted: ${it.serverName} -> ${it.url}")
                collected.add(it.serverName)
            },
            onStreamsUpdated = { updated ->
                println("Streams updated: ${updated.map { it.serverName }}")
            }
        )

        println("Final resolved streams count: ${streams.size}")
        assertTrue("Expected fallback to resolve streams for Mirzapur", streams.isNotEmpty())
        assertTrue("Expected at least one stream emitted", collected.isNotEmpty())
    }
}
