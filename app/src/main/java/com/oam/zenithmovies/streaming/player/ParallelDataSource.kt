package com.oam.zenithmovies.streaming.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics
import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plays progressive HTTP files over up to [MAX_CONNECTIONS] parallel range requests when a
 * single connection delivers slower than [SLOW_BYTES_PER_SECOND].
 * Ported from Vega App's `ParallelDataSource`.
 */
@OptIn(UnstableApi::class)
class ParallelDataSource private constructor(
    private val upstreamFactory: DataSource.Factory
) : DataSource {

    private class UrlState {
        @Volatile var parallel: Boolean = false
        @Volatile var unsuitable: Boolean = false
        @Volatile var totalLength: Long = C.LENGTH_UNSET.toLong()
    }

    private val single: DataSource = upstreamFactory.createDataSource()
    private val transferListeners = mutableListOf<TransferListener>()

    private var dataSpec: DataSpec? = null
    private var engine: Engine? = null
    private var singleOpen = false
    private var position = 0L
    private var endPosition = C.LENGTH_UNSET.toLong()

    private var measuring = false
    private var measuredBytes = 0L
    private var measuredNanos = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        single.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        position = dataSpec.position
        measuring = false
        measuredBytes = 0L
        measuredNanos = 0L

        val state = if (suitable(dataSpec)) urlState(dataSpec.uri) else null
        if (state != null && state.parallel && state.totalLength > 0L) {
            val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                state.totalLength
            } else {
                dataSpec.position + dataSpec.length
            }
            val limit = hostLimit(dataSpec.uri).get()
            if (limit > 1 && end - position >= MIN_PARALLEL_BYTES) {
                endPosition = end
                engine = Engine(dataSpec, position, end, state)
                return end - position
            }
        }

        singleOpen = true
        val length = single.open(dataSpec)
        endPosition = if (length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else position + length
        measuring = state != null &&
            !RangeFallbackHttpDataSource.requiresBoundedRanges(dataSpec.uri) &&
            dataSpec.length == C.LENGTH_UNSET.toLong() &&
            length != C.LENGTH_UNSET.toLong() &&
            hostLimit(dataSpec.uri).get() > 1 &&
            supportsRanges(single.responseHeaders, position, endPosition)
        if (measuring && state != null) {
            state.totalLength = endPosition
        }
        return length
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val activeEngine = engine
        if (activeEngine != null) {
            try {
                val read = activeEngine.read(buffer, offset, length)
                if (read > 0) {
                    position += read
                }
                return read
            } catch (fallback: FallbackException) {
                Log.i(TAG, "Back to one connection: ${fallback.message}")
                StreamingDiagnostics.recordPlayerEvent(
                    provider = "parallel_source",
                    streamUrl = dataSpec?.uri?.toString(),
                    eventType = "PARALLEL_FALLBACK",
                    detail = fallback.message
                )
                activeEngine.close()
                engine = null
                reopenSingle()
            }
        }

        val started = if (measuring) System.nanoTime() else 0L
        val read = single.read(buffer, offset, length)
        if (read > 0) {
            position += read
        }
        if (measuring && read > 0) {
            measuredNanos += System.nanoTime() - started
            measuredBytes += read
            if (measuredNanos >= MEASURE_MIN_NANOS && measuredBytes >= MEASURE_MIN_BYTES) {
                measuring = false
                maybeSwitchToParallel()
            }
        }
        return read
    }

    private fun maybeSwitchToParallel() {
        val bytesPerSecond = measuredBytes * 1_000_000_000L / maxOf(1L, measuredNanos)
        val spec = dataSpec ?: return
        if (bytesPerSecond >= SLOW_BYTES_PER_SECOND || endPosition - position < MIN_PARALLEL_BYTES) {
            return
        }
        val state = urlState(spec.uri)
        state.parallel = true
        val kbps = bytesPerSecond / 1024L
        Log.i(TAG, String.format(Locale.US, "One connection gives %d KB/s; using parallel requests", kbps))
        StreamingDiagnostics.recordPlayerEvent(
            provider = "parallel_source",
            streamUrl = spec.uri.toString(),
            eventType = "PARALLEL_SWITCH",
            bandwidthEstimateMbps = (bytesPerSecond * 8.0) / 1_000_000.0,
            detail = "Switched to up to $MAX_CONNECTIONS parallel Range connections (${kbps} KB/s single)"
        )
        closeSingleQuietly()
        engine = Engine(spec, position, endPosition, state)
    }

    @Throws(IOException::class)
    private fun reopenSingle() {
        val spec = dataSpec ?: throw IOException("Source is not open")
        val length = if (endPosition == C.LENGTH_UNSET.toLong() || spec.length == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            endPosition - position
        }
        closeSingleQuietly()
        val rest = spec.buildUpon().setPosition(position).setLength(length).build()
        var attempt = 1
        while (true) {
            try {
                singleOpen = true
                single.open(rest)
                return
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if ((e.responseCode != 429 && e.responseCode != 503) || attempt >= MAX_REOPEN_ATTEMPTS) {
                    throw e
                }
                closeSingleQuietly()
                try {
                    Thread.sleep(1000L shl (attempt - 1))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
                attempt++
            }
        }
    }

    override fun getUri(): Uri? = dataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (singleOpen) single.responseHeaders else emptyMap()

    @Throws(IOException::class)
    override fun close() {
        engine?.let {
            it.close()
            engine = null
        }
        dataSpec = null
        measuring = false
        if (singleOpen) {
            singleOpen = false
            single.close()
        }
    }

    private fun closeSingleQuietly() {
        if (!singleOpen) return
        singleOpen = false
        try {
            single.close()
        } catch (_: IOException) {
        }
    }

    private class FallbackException(message: String) : IOException(message)

    private class Chunk(val start: Long, length: Int) {
        val data = ByteArray(length)
        var filled = 0
        var running = false
        var attempts = 0
        var notBefore = 0L

        fun end(): Long = start + data.size
    }

    private inner class Engine(
        private val spec: DataSpec,
        start: Long,
        private val end: Long,
        private val state: UrlState
    ) {
        private val lock = Object()
        private val hostLimit = hostLimit(spec.uri)
        private val chunks = ArrayDeque<Chunk>()

        private var readPosition = start
        private var nextChunkStart = start
        private var nextChunkBytes = FIRST_CHUNK_BYTES
        private var consumed = 0L
        private var running = 0
        private var streaming = 0
        private var lastCutAt = 0L
        private var cuts = 0
        private var closed = false
        private var fallbackReason: String? = null

        init {
            synchronized(lock) {
                schedule()
            }
        }

        @Throws(IOException::class)
        fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            synchronized(lock) {
                while (true) {
                    if (closed) throw IOException("Source closed")
                    if (readPosition >= end) return C.RESULT_END_OF_INPUT
                    fallbackReason?.let { throw FallbackException(it) }

                    val head = chunks.peekFirst()
                    if (head != null) {
                        val offsetInChunk = (readPosition - head.start).toInt()
                        val available = head.filled - offsetInChunk
                        if (available > 0) {
                            val count = minOf(length, available)
                            System.arraycopy(head.data, offsetInChunk, buffer, offset, count)
                            readPosition += count
                            consumed += count
                            if (readPosition >= head.end()) {
                                chunks.pollFirst()
                            }
                            schedule()
                            return count
                        }
                    }
                    schedule()
                    try {
                        lock.wait(500)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw InterruptedIOException()
                    }
                }
            }
        }

        fun close() {
            synchronized(lock) {
                closed = true
                chunks.clear()
                lock.notifyAll()
            }
        }

        private fun schedule() {
            if (closed || fallbackReason != null) return
            val limit = minOf(MAX_CONNECTIONS, hostLimit.get())
            val window = if (consumed >= CONFIRM_PLAYBACK_BYTES) limit else minOf(2, limit)
            while (chunks.size < window && nextChunkStart < end) {
                val size = minOf(nextChunkBytes.toLong(), end - nextChunkStart).toInt()
                chunks.addLast(Chunk(nextChunkStart, size))
                nextChunkStart += size
                nextChunkBytes = minOf(MAX_CHUNK_BYTES, nextChunkBytes * 2)
            }
            val now = System.currentTimeMillis()
            for (chunk in chunks) {
                if (running >= window) break
                if (!chunk.running && chunk.filled < chunk.data.size && now >= chunk.notBefore) {
                    chunk.running = true
                    running++
                    WORKERS.execute { download(chunk) }
                }
            }
        }

        private fun download(chunk: Chunk) {
            val source = upstreamFactory.createDataSource()
            for (listener in transferListeners) {
                source.addTransferListener(listener)
            }
            var error: IOException? = null
            var counted = false
            try {
                val from = synchronized(lock) {
                    if (closed) return
                    chunk.start + chunk.filled
                }
                source.open(
                    spec.buildUpon()
                        .setPosition(from)
                        .setLength(chunk.end() - from)
                        .build()
                )
                if (!isChunkRange(source.responseHeaders, from, chunk.end(), state.totalLength)) {
                    state.unsuitable = true
                    state.parallel = false
                    fail("server ignored the byte range")
                    return
                }
                synchronized(lock) {
                    streaming++
                    counted = true
                }
                val buffer = ByteArray(READ_BUFFER_BYTES)
                while (true) {
                    val want = synchronized(lock) {
                        if (closed) return
                        minOf(buffer.size, chunk.data.size - chunk.filled)
                    }
                    if (want == 0) break
                    val read = source.read(buffer, 0, want)
                    if (read == C.RESULT_END_OF_INPUT) {
                        throw IOException("Range ended early")
                    }
                    synchronized(lock) {
                        if (closed) return
                        System.arraycopy(buffer, 0, chunk.data, chunk.filled, read)
                        chunk.filled += read
                        lock.notifyAll()
                    }
                }
            } catch (e: IOException) {
                error = e
            } finally {
                try {
                    source.close()
                } catch (_: IOException) {
                }
                synchronized(lock) {
                    chunk.running = false
                    running--
                    if (counted) streaming--
                    if (error != null) {
                        onChunkError(chunk, error)
                    }
                    schedule()
                    lock.notifyAll()
                }
            }
        }

        private fun onChunkError(chunk: Chunk, error: IOException) {
            if (closed || fallbackReason != null) return
            val status = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
            if (status == 429 || status == 503) {
                val now = System.currentTimeMillis()
                if (now - lastCutAt >= RATE_LIMIT_BURST_MS) {
                    lastCutAt = now
                    val floor = if (cuts++ == 0) 2 else 1
                    val working = streaming
                    val limit = hostLimit.updateAndGet { value ->
                        maxOf(minOf(floor, value), minOf(value - 1, working))
                    }
                    Log.i(TAG, "Server answered $status; connection limit now $limit")
                    if (limit <= 1) {
                        state.parallel = false
                        fail("server limits connections")
                        return
                    }
                }
                chunk.notBefore = now + 1000L * minOf(8, 1 shl minOf(3, chunk.attempts))
                chunk.attempts = minOf(chunk.attempts + 1, MAX_CHUNK_ATTEMPTS - 1)
                return
            } else if (status in 400..499) {
                fail("HTTP $status")
                return
            }
            chunk.attempts++
            if (chunk.attempts >= MAX_CHUNK_ATTEMPTS) {
                fail(error.message ?: "repeated errors")
                return
            }
            chunk.notBefore = System.currentTimeMillis() + (1000L shl chunk.attempts)
        }

        private fun fail(reason: String) {
            synchronized(lock) {
                if (fallbackReason == null) {
                    fallbackReason = reason
                }
                lock.notifyAll()
            }
        }
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = ParallelDataSource(upstreamFactory)
    }

    companion object {
        private const val TAG = "ZenithParallelStream"
        internal const val MAX_CONNECTIONS = 4
        internal const val SLOW_BYTES_PER_SECOND = 1_500_000L
        private const val MEASURE_MIN_NANOS = 3_000_000_000L
        private const val MEASURE_MIN_BYTES = 512L * 1024L
        private const val FIRST_CHUNK_BYTES = 1024 * 1024
        private const val MAX_CHUNK_BYTES = 8 * 1024 * 1024
        private const val MIN_PARALLEL_BYTES = 16L * 1024 * 1024L
        private const val CONFIRM_PLAYBACK_BYTES = 512L * 1024L
        private const val READ_BUFFER_BYTES = 64 * 1024
        private const val MAX_CHUNK_ATTEMPTS = 3
        private const val MAX_REMEMBERED_URLS = 32
        private const val RATE_LIMIT_BURST_MS = 3000L
        private const val MAX_REOPEN_ATTEMPTS = 4

        @Volatile
        private var enabled: Boolean = true

        private val URL_STATES = ConcurrentHashMap<String, UrlState>()
        private val HOST_LIMITS = ConcurrentHashMap<String, AtomicInteger>()
        private val WORKERS = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "ZenithParallelStream").apply { isDaemon = true }
        }

        fun setEnabled(value: Boolean) {
            enabled = value
        }

        fun isEnabled(): Boolean = enabled

        private fun suitable(dataSpec: DataSpec): Boolean {
            if (!enabled ||
                dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET ||
                RangeFallbackHttpDataSource.requiresBoundedRanges(dataSpec.uri)
            ) {
                return false
            }
            val scheme = dataSpec.uri.scheme
            if (!"http".equals(scheme, ignoreCase = true) && !"https".equals(scheme, ignoreCase = true)) {
                return false
            }
            if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length < MIN_PARALLEL_BYTES) {
                return false
            }
            val state = URL_STATES[dataSpec.uri.toString()]
            return state == null || !state.unsuitable
        }

        private fun urlState(uri: Uri): UrlState {
            if (URL_STATES.size > MAX_REMEMBERED_URLS) {
                URL_STATES.clear()
            }
            return URL_STATES.computeIfAbsent(uri.toString()) { UrlState() }
        }

        private fun hostLimit(uri: Uri): AtomicInteger {
            val host = uri.host ?: ""
            return HOST_LIMITS.computeIfAbsent(host) { AtomicInteger(MAX_CONNECTIONS) }
        }

        internal fun supportsRanges(
            headers: Map<String, List<String>>,
            start: Long,
            end: Long
        ): Boolean {
            val range = parseContentRange(headers)
            if (range != null) {
                return range[0] == start && range[1] == end - 1 && range[2] == end
            }
            if (start != 0L) return false
            for ((key, value) in headers) {
                if (key.equals("Accept-Ranges", ignoreCase = true) &&
                    value.isNotEmpty() &&
                    value[0].trim().equals("bytes", ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }

        internal fun isChunkRange(
            headers: Map<String, List<String>>,
            start: Long,
            end: Long,
            totalLength: Long
        ): Boolean {
            val range = parseContentRange(headers)
            return range != null &&
                range[0] == start &&
                range[1] == end - 1 &&
                (totalLength <= 0L || range[2] == totalLength)
        }

        internal fun parseContentRange(headers: Map<String, List<String>>): LongArray? {
            for ((key, value) in headers) {
                if (!key.equals("Content-Range", ignoreCase = true) || value.isEmpty()) continue
                val raw = value[0].trim().lowercase(Locale.US)
                if (!raw.startsWith("bytes ")) return null
                return try {
                    val rangeAndTotal = raw.substring(6).split("/")
                    val firstAndLast = rangeAndTotal[0].split("-")
                    longArrayOf(
                        firstAndLast[0].trim().toLong(),
                        firstAndLast[1].trim().toLong(),
                        rangeAndTotal[1].trim().toLong()
                    )
                } catch (_: RuntimeException) {
                    null
                }
            }
            return null
        }
    }
}
