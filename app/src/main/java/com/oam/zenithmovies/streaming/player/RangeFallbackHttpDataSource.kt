package com.oam.zenithmovies.streaming.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.oam.zenithmovies.core.network.RemoteSourceFailures
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import kotlin.math.min

/**
 * Pure helper rules for [RangeFallbackHttpDataSource] Content-Range validation and chunking.
 */
internal object RangeFallbackPolicy {
    const val CHUNK_SIZE_BYTES = 1024L * 1024L
    const val MAX_BOUNDED_CACHE_ENTRIES = 128
    private val RANGE_PATTERN = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)")

    data class ByteRange(val start: Long, val end: Long, val total: Long)

    fun parseContentRange(headers: Map<String, List<String>>): ByteRange? {
        for ((key, values) in headers) {
            if (!key.equals("Content-Range", ignoreCase = true) || values.size != 1) continue
            val match = RANGE_PATTERN.matcher(values[0].trim())
            if (!match.matches()) return null
            return try {
                ByteRange(
                    start = match.group(1)!!.toLong(),
                    end = match.group(2)!!.toLong(),
                    total = match.group(3)!!.toLong()
                )
            } catch (_: NumberFormatException) {
                null
            }
        }
        return null
    }

    fun isValidChunkResponse(
        responseCode: Int,
        range: ByteRange?,
        position: Long,
        requestedChunkLength: Long,
        expectedTotalLength: Long?,
        learnTotal: Boolean
    ): Boolean {
        if (responseCode != 206 || range == null) return false
        if (range.start != position || range.total <= position) return false
        if (range.end < position || range.end >= range.total) return false
        val expectedSpan = min(requestedChunkLength, range.total - position)
        if (range.end - position != expectedSpan - 1L) return false
        if (!learnTotal && expectedTotalLength != null && range.total != expectedTotalLength) return false
        return true
    }

    fun requestedRemaining(totalLength: Long, position: Long, specLength: Long): Long {
        val available = totalLength - position
        return if (specLength == C.LENGTH_UNSET.toLong()) available else min(available, specLength)
    }

    fun shouldProbeOn403(responseCode: Int, httpMethod: Int, specLength: Long): Boolean {
        return responseCode == 403 &&
            httpMethod == DataSpec.HTTP_METHOD_GET &&
            (specLength == C.LENGTH_UNSET.toLong() || specLength > CHUNK_SIZE_BYTES)
    }

    /**
     * Cloudflare Worker Drive proxies (`*.workers.dev`) rotate backend Google Drive tokens
     * per request; a single `1 MB` chunk may hit a quota-exceeded token (`403`) while
     * the immediate next request hits a healthy token (`206`).
     */
    fun maxBounded403Retries(url: String): Int {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return if (host == "workers.dev" || host.endsWith(".workers.dev")) 2 else 0
    }

    /**
     * Executes a bounded chunk open with up to [maxBounded403Retries] retries on HTTP 403
     * so transient backend Google Drive token rotations on `*.workers.dev` recover cleanly.
     */
    internal inline fun openBoundedWithRetries(
        targetUrl: String,
        openAttempt: () -> Unit,
        closeAttempt: () -> Unit
    ) {
        val maxRetries = maxBounded403Retries(targetUrl)
        var attempt = 0
        while (true) {
            try {
                openAttempt()
                return
            } catch (error: HttpDataSource.InvalidResponseCodeException) {
                closeAttempt()
                if (error.responseCode == 403 && attempt < maxRetries) {
                    attempt++
                    continue
                }
                throw error
            }
        }
    }
}

/**
 * Learns bounded-range loading when a CDN rejects an unbounded GET with HTTP 403
 * but serves 1 MB partial ranges (`206 Partial Content`) cleanly.
 */
@OptIn(UnstableApi::class)
class RangeFallbackHttpDataSource private constructor(
    private val upstream: HttpDataSource
) : HttpDataSource {

    private var spec: DataSpec? = null
    private var position = 0L
    private var remaining = 0L
    private var chunkRemaining = 0L
    private var totalLength = 0L
    private var bounded = false
    private var upstreamOpen = false

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        bounded = false
        val urlKey = dataSpec.uri.toString()
        try {
            RemoteSourceFailures.check(urlKey)
        } catch (denied: RemoteSourceFailures.Denied) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                denied,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        val knownLength = BOUNDED_URLS[urlKey]

        if (dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
            knownLength != null &&
            position < knownLength
        ) {
            totalLength = knownLength
            bounded = true
            remaining = RangeFallbackPolicy.requestedRemaining(totalLength, position, dataSpec.length)
            openChunk(min(RangeFallbackPolicy.CHUNK_SIZE_BYTES, remaining), learn = false)
            return remaining
        }

        upstreamOpen = true
        return try {
            upstream.open(dataSpec)
        } catch (original: HttpDataSource.InvalidResponseCodeException) {
            val retryAfter = retryAfterHeader(original.headerFields)
            if (original.responseCode == 429) {
                RemoteSourceFailures.record(urlKey, 429, retryAfter)
                throw original
            }
            if (!RangeFallbackPolicy.shouldProbeOn403(
                    original.responseCode,
                    dataSpec.httpMethod,
                    dataSpec.length
                )
            ) {
                RemoteSourceFailures.record(urlKey, original.responseCode, retryAfter)
                throw original
            }
            try {
                closeUpstream()
                val probeLength = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                    RangeFallbackPolicy.CHUNK_SIZE_BYTES
                } else {
                    min(RangeFallbackPolicy.CHUNK_SIZE_BYTES, dataSpec.length)
                }
                openChunk(probeLength, learn = true)
                remaining = RangeFallbackPolicy.requestedRemaining(totalLength, position, dataSpec.length)
                bounded = true
                if (BOUNDED_URLS.size >= RangeFallbackPolicy.MAX_BOUNDED_CACHE_ENTRIES) {
                    BOUNDED_URLS.clear()
                }
                BOUNDED_URLS[urlKey] = totalLength
                remaining
            } catch (probeFailure: HttpDataSource.HttpDataSourceException) {
                RemoteSourceFailures.record(urlKey, original.responseCode, retryAfter)
                try {
                    closeUpstream()
                } catch (closeFailure: HttpDataSource.HttpDataSourceException) {
                    probeFailure.addSuppressed(closeFailure)
                }
                original.addSuppressed(probeFailure)
                throw original
            }
        } catch (error: IOException) {
            if (RemoteSourceFailures.isConnectFailure(error)) {
                RemoteSourceFailures.recordHostUnreachable(urlKey)
            }
            throw error
        }
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    private fun openChunk(length: Long, learn: Boolean) {
        val activeSpec = spec ?: throw IllegalStateException("DataSpec missing")
        val targetUrl = activeSpec.uri.toString()
        val chunkSpec = activeSpec.buildUpon().setPosition(position).setLength(length).build()
        try {
            RangeFallbackPolicy.openBoundedWithRetries(
                targetUrl = targetUrl,
                openAttempt = {
                    upstreamOpen = true
                    upstream.open(chunkSpec)
                },
                closeAttempt = { closeUpstream() }
            )
        } catch (error: HttpDataSource.InvalidResponseCodeException) {
            RemoteSourceFailures.record(
                targetUrl,
                error.responseCode,
                retryAfterHeader(error.headerFields)
            )
            throw error
        }
        val range = RangeFallbackPolicy.parseContentRange(upstream.responseHeaders)
        val expectedTotal = if (learn) null else totalLength
        if (!RangeFallbackPolicy.isValidChunkResponse(
                responseCode = upstream.responseCode,
                range = range,
                position = position,
                requestedChunkLength = length,
                expectedTotalLength = expectedTotal,
                learnTotal = learn
            ) || range == null
        ) {
            BOUNDED_URLS.remove(activeSpec.uri.toString())
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                IOException("Server did not return the requested bounded range"),
                activeSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        totalLength = range.total
        chunkRemaining = range.end - range.start + 1L
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!bounded) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) {
            closeUpstream()
            openChunk(min(RangeFallbackPolicy.CHUNK_SIZE_BYTES, remaining), learn = false)
        }
        val toRead = min(length.toLong(), chunkRemaining).toInt()
        val bytesRead = upstream.read(buffer, offset, toRead)
        if (bytesRead == C.RESULT_END_OF_INPUT) {
            val activeSpec = spec ?: throw EOFException("Bounded response ended prematurely")
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                EOFException("Bounded response ended before the requested bytes"),
                activeSpec,
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
        position += bytesRead
        remaining -= bytesRead
        chunkRemaining -= bytesRead
        return bytesRead
    }

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun setRequestProperty(name: String, value: String) {
        upstream.setRequestProperty(name, value)
    }

    override fun clearRequestProperty(name: String) {
        upstream.clearRequestProperty(name)
    }

    override fun clearAllRequestProperties() {
        upstream.clearAllRequestProperties()
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseCode(): Int = upstream.responseCode

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(HttpDataSource.HttpDataSourceException::class)
    private fun closeUpstream() {
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun close() {
        closeUpstream()
    }

    class Factory(
        private val upstream: HttpDataSource.Factory
    ) : HttpDataSource.Factory {

        override fun createDataSource(): HttpDataSource {
            return RangeFallbackHttpDataSource(upstream.createDataSource())
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>
        ): HttpDataSource.Factory {
            upstream.setDefaultRequestProperties(defaultRequestProperties)
            return this
        }
    }

    companion object {
        private val BOUNDED_URLS = ConcurrentHashMap<String, Long>()

        internal fun requiresBoundedRanges(uri: Uri): Boolean =
            BOUNDED_URLS.containsKey(uri.toString())

        private fun retryAfterHeader(headers: Map<String, List<String>>): String? {
            return headers.entries
                .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
        }
    }
}
