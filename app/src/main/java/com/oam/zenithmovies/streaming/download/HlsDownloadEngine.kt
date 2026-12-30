package com.oam.zenithmovies.streaming.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.provider.BingeApiProvider
import com.oam.zenithmovies.data.provider.VidPrimeProvider
import com.oam.zenithmovies.data.provider.VidRockProvider
import com.oam.zenithmovies.data.provider.VidSrcMovProvider
import com.oam.zenithmovies.data.repository.AppearancePreferencesManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * IDM-Style High-Performance Multi-Threaded Download Architecture.
 *
 * Implements Vega's parallel segmented downloading with:
 * 1. Dynamic segment bisecting over up to 16 parallel connections for progressive media (.mp4, .mkv, .webm).
 * 2. Positional concurrent writes directly to Android MediaStore / SAF FileChannel.
 * 3. Range persistence in SharedPreferences for crash/kill resilience and zero-loss resume.
 * 4. Adaptive rate-limit backoff (429 / 503 lowers concurrency automatically).
 * 5. Concurrent segment worker pool for HLS (.m3u8) streams with multi-audio parsing and stream stitching.
 * 6. System NetworkCallback to auto-pause on network loss and auto-resume on network restore.
 */
class HlsDownloadEngine(
    private val context: Context,
    private val baseOkHttpClient: OkHttpClient = NetworkClient.defaultOkHttpClient
) {

    companion object {
        private const val TAG = "HlsDownloadEngine"
        private const val PREFS_NAME = "zenith_http_downloads"
        const val DOWNLOAD_SUBDIR = "Zenith Movie/Downloads"

        fun getDownloadDirectory(context: Context): File {
            val rootDir = File(Environment.getExternalStorageDirectory(), DOWNLOAD_SUBDIR)
            if (rootDir.exists() || rootDir.mkdirs()) {
                return rootDir
            }
            val fallback = File(context.getExternalFilesDir(null), DOWNLOAD_SUBDIR)
            if (!fallback.exists()) fallback.mkdirs()
            return fallback
        }

        // Engine Concurrency & Splitting Constants (matching Vega)
        private const val MAX_CONNECTIONS = 16
        private const val MIN_SPLIT_BYTES = 2L * 1024 * 1024 // 2 MB minimum segment size to split
        private const val MAX_REQUEST_BYTES = 256L * 1024 * 1024 // 256 MB max request chunk
        private const val BUFFER_SIZE = 256 * 1024 // 256 KB buffer per connection
        private const val PROGRESS_INTERVAL_MS = 500L
        private const val PERSIST_INTERVAL_MS = 2_000L
        private const val CONNECTION_GROW_INTERVAL_MS = 30_000L
        private const val SEGMENT_RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRY_AFTER_MS = 60_000L
        private const val RATE_LIMIT_RESET_MS = 10_000L
        private const val STALL_TIMEOUT_MS = 25_000L
        private const val WORKER_STOP_TIMEOUT_MS = 10_000L
        private const val INITIAL_RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRY_DELAY_MS = 30_000L

        // HLS concurrency
        const val HLS_PARALLEL_WORKERS = 6
        private const val MAX_SEGMENT_RETRIES = 5
    }

    data class DownloadResult(
        val success: Boolean,
        val outputUri: Uri? = null,
        val filePath: String? = null,
        val totalBytes: Long = 0L,
        val subtitleFilePath: String? = null,
        val error: Throwable? = null
    )

    private val metadata by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val connectivityManager by lazy {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private val executor = Executors.newCachedThreadPool()

    private val vidSrcAwareDns = object : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            return if (VidSrcMovProvider.isKnownVidSrcHost(hostname)) {
                com.oam.zenithmovies.core.network.AntiCensorshipDns.dualStackIpv6FirstDns.lookup(hostname)
            } else {
                baseOkHttpClient.dns.lookup(hostname)
            }
        }
    }

    private val client by lazy {
        baseOkHttpClient.newBuilder()
            .dns(vidSrcAwareDns)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(VidSrcMovProvider.createMediaInterceptor())
            .addInterceptor(VidPrimeProvider.createMediaInterceptor())
            .addInterceptor(VidRockProvider.createMediaInterceptor())
            .addInterceptor(BingeApiProvider.createMediaInterceptor())
            .build()
    }

    private val segmentClient by lazy {
        baseOkHttpClient.newBuilder()
            .dns(vidSrcAwareDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(VidSrcMovProvider.createMediaInterceptor())
            .addInterceptor(VidPrimeProvider.createMediaInterceptor())
            .addInterceptor(VidRockProvider.createMediaInterceptor())
            .addInterceptor(BingeApiProvider.createMediaInterceptor())
            .build()
    }

    private class DownloadCancelledException : IOException("Download cancelled by user")
    private class HttpStatusException(val status: Int, val retryAfterMs: Long = 0L) : IOException("HTTP $status")
    private class DestinationException(message: String, cause: Throwable? = null) : IOException(message, cause)
    private class RangeResetException(message: String) : IOException(message)

    /** A byte range [pos, end) still to download. Guarded by the owning transfer's lock. */
    private class Segment(var pos: Long, var end: Long) {
        var owned = false
        var notBefore = 0L
        var receivedSinceReport = 0L
        val remaining: Long get() = end - pos
    }

    private data class HttpJob(
        val id: String,
        val url: String,
        val headers: Map<String, String>,
        val connections: Int,
        val isCancelled: () -> Boolean,
        val isPaused: () -> Boolean,
        val onWaitingForNetwork: (waiting: Boolean, reason: String) -> Unit = { _, _ -> }
    ) {
        val calls: MutableSet<Call> = ConcurrentHashMap.newKeySet()
        val monitor = Object()

        fun cancelCalls() {
            calls.forEach { runCatching { it.cancel() } }
        }
    }

    /**
     * Executes the download operation. Detects progressive media vs HLS stream,
     * delegating to the appropriate high-speed multi-threaded engine.
     */
    suspend fun download(
        movieTitle: String,
        qualityLabel: String,
        downloadUrl: String,
        audioInfo: String = "",
        headers: Map<String, String> = emptyMap(),
        estimatedSizeBytes: Long = 0L,
        audioTrackUri: String? = null,
        subtitleUrl: String? = null,
        subtitleLabel: String = "",
        fallbackUrls: List<String> = emptyList(),
        onWaitingForNetwork: (waiting: Boolean, reason: String) -> Unit = { _, _ -> },
        onProgress: (percent: Int, downloadedBytes: Long, totalEstimatedBytes: Long, speedBytesPerSec: Long, currentSegment: Int, totalSegments: Int) -> Unit,
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean = { false }
    ): DownloadResult = withContext(Dispatchers.IO) {
        val sanitizedTitle = movieTitle.replace(Regex("""[^\w\s\.-]"""), "_").trim()
        val sanitizedQuality = qualityLabel.substringBefore(" ").trim()
        val sanitizedAudio = audioInfo.replace(Regex("""[^\w\s\.-]"""), "").trim()
        val audioSuffix = if (sanitizedAudio.isNotBlank()) "_$sanitizedAudio" else ""
        val fileName = "${sanitizedTitle}_${sanitizedQuality}${audioSuffix}.mp4"
        val downloadId = "${sanitizedTitle}_${sanitizedQuality}".lowercase(Locale.ROOT)

        // Wait if Wi-Fi Only / Offline before initiating connections
        waitForEligibleNetwork(isCancelled, isPaused, onWaitingForNetwork)

        // Download optional offline subtitle sidecar concurrently/upfront
        val savedSubtitlePath = if (!subtitleUrl.isNullOrBlank()) {
            downloadOfflineSubtitle(downloadId, subtitleUrl, headers)
        } else {
            null
        }

        var activeUrl = downloadUrl
        val activeHeaders = LinkedHashMap(headers)

        // Resolve landing page/intermediate URLs if present
        activeUrl = resolveIntermediateUrl(activeUrl, movieTitle, qualityLabel, audioInfo, activeHeaders)

        if (!activeUrl.startsWith("http://", ignoreCase = true) && !activeUrl.startsWith("https://", ignoreCase = true)) {
            Log.e(TAG, "Cannot download: Invalid URL scheme in '$activeUrl'")
            return@withContext DownloadResult(
                success = false,
                error = IllegalArgumentException("Invalid stream source: '$activeUrl'. A valid HTTP or HTTPS URL is required.")
            )
        }

        // Open destination file descriptor / MediaStore entry
        val destination = openDestination(fileName)
        val pfd = destination.first
        val outputUri = destination.second
        val outputFile = destination.third

        if (pfd == null) {
            return@withContext DownloadResult(
                success = false,
                error = IOException("Unable to open output destination for $fileName")
            )
        }

        try {
            // Probe candidate URLs (primary + sibling mirrors) to auto-skip dead 403/404 or HTML pages
            val candidateUrls = (listOf(activeUrl) + fallbackUrls)
                .map { it.trim() }
                .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                .distinct()

            var probeResp: Response? = null
            var lastProbeError: Exception? = null
            for (candRawUrl in candidateUrls) {
                val candUrl = if (candRawUrl == activeUrl) {
                    candRawUrl
                } else {
                    resolveIntermediateUrl(candRawUrl, movieTitle, qualityLabel, audioInfo, activeHeaders)
                }
                val probeRequest = Request.Builder().url(candUrl).apply {
                    activeHeaders.forEach { (k, v) -> header(k, v) }
                }.build()
                try {
                    val resp = client.newCall(probeRequest).execute()
                    val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    if (resp.isSuccessful && !ct.contains("text/html") && !ct.contains("application/json")) {
                        activeUrl = candUrl
                        probeResp = resp
                        break
                    }
                    val badCode = resp.code
                    resp.close()
                    lastProbeError = if (!resp.isSuccessful) {
                        HttpStatusException(badCode)
                    } else {
                        IOException("Server returned non-media content ($ct) for $candUrl")
                    }
                    Log.w(TAG, "Download mirror failed probe ($badCode / $ct): $candUrl")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastProbeError = e
                    Log.w(TAG, "Download mirror probe error for $candUrl: ${e.message}")
                }
            }

            val validProbeResp = probeResp ?: throw (lastProbeError ?: IOException("No working download mirrors available"))
            val contentType = validProbeResp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
            val contentLength = validProbeResp.body?.contentLength() ?: -1L
            val cleanPath = activeUrl.substringBefore('?').lowercase(Locale.ROOT)

            val isProgressiveHint = cleanPath.endsWith(".mp4") ||
                cleanPath.endsWith(".mkv") ||
                cleanPath.endsWith(".webm") ||
                contentType.startsWith("video/") ||
                contentType.contains("octet-stream") ||
                contentType.contains("matroska") ||
                (contentLength > 5_000_000L && !activeUrl.contains(".m3u8", ignoreCase = true))

            val probeBodyText = if (!isProgressiveHint) {
                validProbeResp.use { it.body?.string().orEmpty() }
            } else {
                validProbeResp.close()
                ""
            }

            // Bulletproof check against error HTML landing pages
            if (contentType.contains("text/html") || probeBodyText.contains("<html", ignoreCase = true) || probeBodyText.contains("<!doctype", ignoreCase = true)) {
                throw IOException("Server returned an HTML web page instead of media ($activeUrl). Please select a different release or server.")
            }

            val isHls = !isProgressiveHint && (
                activeUrl.contains(".m3u8", ignoreCase = true) ||
                    probeBodyText.contains("#EXTM3U") ||
                    contentType.contains("mpegurl", ignoreCase = true)
                )

            val totalBytes: Long
            if (isHls) {
                // ENGINE 2: Disk-Backed Resumable Multi-Worker Concurrent HLS Downloader + MediaMuxer
                Log.i(TAG, "Starting Engine 2: Resumable Multi-Audio HLS Downloader for $fileName")
                totalBytes = downloadHlsConcurrent(
                    jobId = downloadId,
                    initialContent = probeBodyText,
                    manifestUrl = activeUrl,
                    qualityLabel = qualityLabel,
                    audioInfo = audioInfo,
                    explicitAudioTrackUri = audioTrackUri,
                    headers = activeHeaders,
                    pfd = pfd,
                    estimatedSizeBytes = estimatedSizeBytes,
                    onWaitingForNetwork = onWaitingForNetwork,
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                    isPaused = isPaused
                )
            } else {
                // ENGINE 1: Vega IDM-Style Parallel Segmented Multi-Connection Downloader
                Log.i(TAG, "Starting Engine 1: IDM-Style 16-Connection Parallel Segmented Downloader for $fileName")
                val job = HttpJob(
                    id = downloadId,
                    url = activeUrl,
                    headers = activeHeaders,
                    connections = MAX_CONNECTIONS,
                    isCancelled = isCancelled,
                    isPaused = isPaused,
                    onWaitingForNetwork = onWaitingForNetwork
                )
                totalBytes = downloadSegmentedParallel(job, pfd, onProgress)
            }

            // Finalize Destination & Index with MediaScanner
            val finalizedFile = finalizeDestination(pfd, outputUri, outputFile, fileName, totalBytes)
            onProgress(100, totalBytes, totalBytes, 0L, 1, 1)

            DownloadResult(
                success = true,
                outputUri = if (finalizedFile != null) Uri.fromFile(finalizedFile) else outputUri,
                filePath = finalizedFile?.absolutePath ?: outputFile?.absolutePath ?: outputUri?.toString(),
                totalBytes = totalBytes,
                subtitleFilePath = savedSubtitlePath
            )
        } catch (ce: CancellationException) {
            Log.i(TAG, "Download cancelled: ${ce.message}. Cleaning up...")
            cleanupDestination(pfd, outputUri, outputFile, downloadId, deleteHlsJobDir = true)
            DownloadResult(success = false, outputUri = null, filePath = null, totalBytes = 0L, error = ce)
        } catch (de: DownloadCancelledException) {
            Log.i(TAG, "Download cancelled: ${de.message}. Cleaning up...")
            cleanupDestination(pfd, outputUri, outputFile, downloadId, deleteHlsJobDir = true)
            DownloadResult(success = false, outputUri = null, filePath = null, totalBytes = 0L, error = de)
        } catch (e: Exception) {
            Log.e(TAG, "Download failed: ${e.message}", e)
            cleanupDestination(pfd, outputUri, outputFile, downloadId, deleteHlsJobDir = false)
            DownloadResult(success = false, outputUri = null, filePath = null, totalBytes = 0L, error = e)
        }
    }

    // =========================================================================
    // ENGINE 1: IDM-Style Parallel Segmented Multi-Connection Downloader
    // =========================================================================

    private fun downloadSegmentedParallel(
        job: HttpJob,
        pfd: ParcelFileDescriptor,
        onProgress: (percent: Int, downloaded: Long, total: Long, speed: Long, currentSeg: Int, totalSeg: Int) -> Unit
    ): Long {
        FileOutputStream(pfd.fileDescriptor).use { output ->
            val channel = output.channel
            val fileSize = runCatching { channel.size().coerceAtLeast(0L) }.getOrDefault(0L)

            val storedUrl = metadata.getString(metaKey(job.id, "url"), null)
            val canUseValidator = storedUrl == job.url
            val validator = if (canUseValidator) {
                metadata.getString(metaKey(job.id, "etag"), null)
                    ?: metadata.getString(metaKey(job.id, "lastModified"), null)
            } else null

            val savedTotal = if (canUseValidator) metadata.getLong(metaKey(job.id, "total"), -1L) else -1L
            var savedRanges = if (canUseValidator && savedTotal > 0L) {
                parseRanges(metadata.getString(metaKey(job.id, "remaining"), null))
            } else null

            if (savedRanges != null && fileSize == 0L && savedRanges.sumOf { it.remaining } < savedTotal) {
                savedRanges = null
            }
            if (savedRanges != null && savedRanges.isEmpty() && fileSize >= savedTotal) {
                return savedTotal
            }

            val probeStart = savedRanges?.firstOrNull()?.pos ?: fileSize
            val call = client.newCall(
                buildRangeRequest(job, probeStart, null, if (probeStart > 0L || savedRanges != null) validator else null)
            )
            job.calls.add(call)
            val response = call.execute()
            var handedOff = false
            try {
                if (response.code == 416) {
                    val expectedTotal = parseContentRangeTotal(response.header("Content-Range"))
                    if (savedRanges == null && expectedTotal >= 0L && fileSize == expectedTotal) {
                        return fileSize
                    }
                    channel.truncate(0L)
                    clearMetadata(job.id)
                    throw IOException("Server rejected saved byte range; restarting fresh")
                }
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, parseRetryAfterMs(response))
                }

                val segments = mutableListOf<Segment>()
                val totalBytes: Long
                val splittable: Boolean
                if (response.code == 206) {
                    val rangeStart = parseContentRangeStart(response.header("Content-Range"))
                    val rangeTotal = parseContentRangeTotal(response.header("Content-Range"))
                    if (rangeStart != probeStart || (savedRanges != null && rangeTotal != savedTotal)) {
                        channel.truncate(0L)
                        clearMetadata(job.id)
                        throw IOException("Server returned an invalid byte range; restarting fresh")
                    }
                    if (rangeTotal > 0L) {
                        totalBytes = rangeTotal
                        splittable = true
                        savedRanges?.let { segments.addAll(it) } ?: segments.add(Segment(probeStart, rangeTotal))
                    } else {
                        totalBytes = 0L
                        splittable = false
                        segments.add(Segment(probeStart, Long.MAX_VALUE))
                    }
                } else {
                    if (probeStart > 0L || savedRanges != null) {
                        channel.truncate(0L)
                    }
                    val length = response.body?.contentLength() ?: -1L
                    totalBytes = length.coerceAtLeast(0L)
                    splittable = false
                    segments.add(Segment(0L, if (length > 0L) length else Long.MAX_VALUE))
                }

                saveMetadata(job, response, totalBytes)
                val responseValidator = response.header("ETag") ?: response.header("Last-Modified")
                val transfer = SegmentedTransfer(
                    job = job,
                    channel = channel,
                    segments = segments,
                    totalBytes = totalBytes,
                    splittable = splittable,
                    validator = if (splittable) responseValidator ?: validator else null,
                    onProgress = onProgress
                )
                handedOff = true
                val result = transfer.run(response, call)
                output.flush()
                pfd.fileDescriptor.sync()
                clearMetadata(job.id)
                return result.second
            } finally {
                if (!handedOff) {
                    response.close()
                    job.calls.remove(call)
                }
            }
        }
    }

    private inner class SegmentedTransfer(
        private val job: HttpJob,
        private val channel: FileChannel,
        private val segments: MutableList<Segment>,
        private val totalBytes: Long,
        private val splittable: Boolean,
        private val validator: String?,
        private val onProgress: (percent: Int, downloaded: Long, total: Long, speed: Long, currentSeg: Int, totalSeg: Int) -> Unit
    ) {
        private val lock = Object()
        private var active = 0
        private val connectionLimit = if (splittable) job.connections else 1
        private var maxConnections = connectionLimit
        private var cooldownUntil = 0L
        private var growAt = Long.MAX_VALUE
        private var rateLimitStreak = 0
        private var streaming = 0
        private var fatal: Exception? = null
        private var lastError: Exception? = null
        @Volatile private var lastProgressAt = System.currentTimeMillis()
        private val downloaded = AtomicLong(
            if (totalBytes > 0L) totalBytes - segments.sumOf { it.remaining } else segments.first().pos
        )

        fun run(probe: Response, probeCall: Call): Pair<Long, Long> {
            var previousBytes = downloaded.get()
            var previousTime = System.currentTimeMillis()
            var lastPersist = previousTime

            try {
                synchronized(lock) { startWorker(segments.first(), probe, probeCall) }
                while (true) {
                    synchronized(lock) {
                        fatal?.let { throw it }
                        if (segments.isEmpty() && active == 0) {
                            val finalBytes = downloaded.get()
                            return finalBytes to if (totalBytes > 0L) totalBytes else finalBytes
                        }

                        val error = lastError
                        val netStatus = currentNetworkStatus()
                        if (netStatus != DownloadNetworkStatus.OK) {
                            job.cancelCalls()
                        } else {
                            val stalled = System.currentTimeMillis() - lastProgressAt >= STALL_TIMEOUT_MS
                            if (error != null && (!hasNetwork() || stalled)) throw error
                            schedule()
                        }
                        lock.wait(250L)
                    }

                    if (job.isCancelled()) throw DownloadCancelledException()
                    if (currentNetworkStatus() != DownloadNetworkStatus.OK) {
                        job.cancelCalls()
                        waitForEligibleNetworkBlocking(job.isCancelled, job.isPaused, job.onWaitingForNetwork)
                        synchronized(lock) { lastError = null; lastProgressAt = System.currentTimeMillis() }
                    }
                    while (job.isPaused()) {
                        job.cancelCalls()
                        Thread.sleep(400)
                        if (job.isCancelled()) throw DownloadCancelledException()
                    }

                    val now = System.currentTimeMillis()
                    val elapsed = now - previousTime
                    if (elapsed >= PROGRESS_INTERVAL_MS) {
                        val bytes = downloaded.get()
                        val speed = (((bytes - previousBytes) * 1000.0) / elapsed).toLong().coerceAtLeast(0L)
                        val percent = if (totalBytes > 0) ((bytes.toDouble() / totalBytes) * 100).toInt().coerceIn(0, 100) else 0

                        onProgress(percent, bytes, totalBytes, speed, streaming, maxConnections)
                        previousBytes = bytes
                        previousTime = now
                    }

                    if (now - lastPersist >= PERSIST_INTERVAL_MS) {
                        persistRemaining()
                        lastPersist = now
                    }
                }
            } finally {
                job.cancelCalls()
                synchronized(lock) {
                    val deadline = System.currentTimeMillis() + WORKER_STOP_TIMEOUT_MS
                    while (active > 0 && System.currentTimeMillis() < deadline) {
                        lock.wait(100L)
                    }
                }
                persistRemaining()
            }
        }

        private fun schedule() {
            val now = System.currentTimeMillis()
            if (now >= growAt && maxConnections < connectionLimit) {
                maxConnections++
                growAt = if (maxConnections < connectionLimit) now + CONNECTION_GROW_INTERVAL_MS else Long.MAX_VALUE
            }
            if (now < cooldownUntil) return

            while (active < maxConnections) {
                val waiting = segments.firstOrNull { !it.owned && it.remaining > 0L && it.notBefore <= now }
                if (waiting != null) {
                    startWorker(waiting, null, null)
                    continue
                }
                if (!splittable) return
                val largest = segments.filter { it.owned }.maxByOrNull { it.remaining } ?: return
                if (largest.remaining < MIN_SPLIT_BYTES * 2) return

                val middle = largest.pos + largest.remaining / 2
                val second = Segment(middle, largest.end)
                largest.end = middle
                segments.add(segments.indexOf(largest) + 1, second)
                startWorker(second, null, null)
            }
        }

        private fun startWorker(segment: Segment, response: Response?, call: Call?) {
            segment.owned = true
            active++
            executor.execute { work(segment, response, call) }
        }

        private fun work(segment: Segment, initialResponse: Response?, initialCall: Call?) {
            var response = initialResponse
            var call = initialCall
            try {
                while (true) {
                    val pos: Long
                    val end: Long
                    synchronized(lock) {
                        pos = segment.pos
                        end = segment.end
                    }
                    if (pos >= end) break

                    if (response == null) {
                        val lastByte = if (end == Long.MAX_VALUE) null else min(end, pos + MAX_REQUEST_BYTES) - 1
                        val request = buildRangeRequest(job, pos, lastByte, validator)
                        call = client.newCall(request).also { job.calls.add(it) }
                        response = call.execute()
                        checkRangeResponse(response, pos)
                    }

                    synchronized(lock) { streaming++ }
                    val reachedEnd = try {
                        response.use { readInto(segment, it) }
                    } finally {
                        synchronized(lock) { streaming-- }
                    }

                    call?.let { job.calls.remove(it) }
                    response = null
                    call = null

                    if (reachedEnd) continue
                    if (end == Long.MAX_VALUE) {
                        synchronized(lock) { segment.end = segment.pos }
                    } else if (!splittable || synchronized(lock) { segment.pos } == pos) {
                        throw EOFException("Connection ended before segment was complete")
                    }
                }
                synchronized(lock) {
                    segments.remove(segment)
                    lastError = null
                }
            } catch (error: Exception) {
                onWorkerError(segment, error)
            } finally {
                response?.close()
                call?.let { job.calls.remove(it) }
                synchronized(lock) {
                    segment.owned = false
                    active--
                    lock.notifyAll()
                }
            }
        }

        private fun checkRangeResponse(response: Response, pos: Long) {
            if (!response.isSuccessful) {
                val status = response.code
                val retryAfter = parseRetryAfterMs(response)
                response.close()
                throw HttpStatusException(status, retryAfter)
            }
            val contentRange = response.header("Content-Range")
            if (response.code != 206 || parseContentRangeStart(contentRange) != pos ||
                (totalBytes > 0L && parseContentRangeTotal(contentRange) != totalBytes)) {
                response.close()
                throw RangeResetException("The file changed on server; restarting")
            }
        }

        private fun readInto(segment: Segment, response: Response): Boolean {
            val body = response.body ?: throw IOException("Empty response body")
            val buffer = ByteArray(BUFFER_SIZE)

                    body.byteStream().use { input ->
                while (true) {
                    if (job.isCancelled()) throw DownloadCancelledException()
                    if (currentNetworkStatus() != DownloadNetworkStatus.OK) {
                        waitForEligibleNetworkBlocking(job.isCancelled, job.isPaused, job.onWaitingForNetwork)
                    }
                    while (job.isPaused()) {
                        Thread.sleep(400)
                        if (job.isCancelled()) throw DownloadCancelledException()
                    }

                    val read = input.read(buffer)
                    if (read < 0) return false

                    val writePos: Long
                    val count: Int
                    synchronized(lock) {
                        writePos = segment.pos
                        count = min(read.toLong(), segment.end - segment.pos).toInt()
                    }

                    if (count > 0) {
                        val byteBuffer = ByteBuffer.wrap(buffer, 0, count)
                        try {
                            var position = writePos
                            while (byteBuffer.hasRemaining()) {
                                position += channel.write(byteBuffer, position)
                            }
                        } catch (error: Exception) {
                            throw DestinationException("Unable to write to destination FileChannel", error)
                        }
                        downloaded.addAndGet(count.toLong())
                        lastProgressAt = System.currentTimeMillis()
                    }

                    synchronized(lock) {
                        segment.pos += count
                        segment.receivedSinceReport += count
                        if (segment.pos >= segment.end) return true
                    }
                }
            }
        }

        private fun onWorkerError(segment: Segment, error: Exception) {
            synchronized(lock) {
                if (job.isCancelled() || job.isPaused()) return
                val now = System.currentTimeMillis()
                when {
                    error is DestinationException || error is RangeResetException -> fatal = error
                    error is HttpStatusException && (error.status == 429 || error.status == 503) -> {
                        if (now >= cooldownUntil) {
                            if (now >= cooldownUntil + RATE_LIMIT_RESET_MS) rateLimitStreak = 0
                            val backoff = min(
                                INITIAL_RETRY_DELAY_MS shl min(rateLimitStreak, 5),
                                MAX_RETRY_DELAY_MS
                            )
                            rateLimitStreak++
                            cooldownUntil = now + if (error.retryAfterMs > 0L) error.retryAfterMs else backoff
                        }
                        maxConnections = min(maxConnections, max(1, streaming))
                        growAt = cooldownUntil + CONNECTION_GROW_INTERVAL_MS
                        segment.notBefore = cooldownUntil
                        lastError = error
                    }
                    else -> {
                        segment.notBefore = now + SEGMENT_RETRY_DELAY_MS
                        lastError = error
                    }
                }
                lock.notifyAll()
            }
        }

        private fun persistRemaining() {
            if (totalBytes <= 0L) return
            val ranges = synchronized(lock) {
                segments.filter { it.remaining > 0L }.joinToString(",") { "${it.pos}-${it.end}" }
            }
            metadata.edit()
                .putLong(metaKey(job.id, "total"), totalBytes)
                .putString(metaKey(job.id, "remaining"), ranges)
                .apply()
        }
    }

    // =========================================================================
    // ENGINE 2: Multi-Worker Concurrent HLS Downloader
    // =========================================================================

    private suspend fun downloadHlsConcurrent(
        jobId: String,
        initialContent: String,
        manifestUrl: String,
        qualityLabel: String,
        audioInfo: String,
        explicitAudioTrackUri: String?,
        headers: Map<String, String>,
        pfd: ParcelFileDescriptor,
        estimatedSizeBytes: Long,
        onWaitingForNetwork: (waiting: Boolean, reason: String) -> Unit,
        onProgress: (percent: Int, downloaded: Long, total: Long, speed: Long, currentSeg: Int, totalSeg: Int) -> Unit,
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean
    ): Long = withContext(Dispatchers.IO) {
        var mediaPlaylistContent = initialContent
        var mediaPlaylistBaseUrl = manifestUrl
        var selectedAudioPlaylistUri: String? = explicitAudioTrackUri?.takeIf { it.isNotBlank() }

        // Handle Master Playlist & Multi-Audio Detection
        if (HlsPlaylistParser.isMasterPlaylist(initialContent)) {
            Log.i(TAG, "Parsing Master playlist variants and audio tracks...")
            val masterData = HlsPlaylistParser.parseMasterPlaylistData(initialContent, manifestUrl)
            val selectedVariant = HlsPlaylistParser.selectBestVariant(masterData.variants, qualityLabel)
                ?: throw IOException("No matching quality variant stream in master playlist.")

            Log.i(TAG, "Selected HLS variant: ${selectedVariant.uri} (${selectedVariant.resolution})")
            mediaPlaylistBaseUrl = selectedVariant.uri

            if (selectedAudioPlaylistUri == null && masterData.audioTracks.isNotEmpty()) {
                val matchedByLabel = masterData.audioTracks.firstOrNull {
                    audioInfo.isNotBlank() && (
                        audioInfo.contains(it.name, ignoreCase = true) ||
                            (it.language.isNotBlank() && audioInfo.contains(it.language, ignoreCase = true))
                        )
                }
                val matchedByGroup = masterData.audioTracks.firstOrNull {
                    !selectedVariant.audioGroupId.isNullOrBlank() &&
                        it.groupId == selectedVariant.audioGroupId &&
                        it.isDefault
                } ?: masterData.audioTracks.firstOrNull {
                    !selectedVariant.audioGroupId.isNullOrBlank() && it.groupId == selectedVariant.audioGroupId
                }
                selectedAudioPlaylistUri = (matchedByLabel ?: matchedByGroup ?: masterData.audioTracks.firstOrNull { it.isDefault } ?: masterData.audioTracks.firstOrNull())?.uri
            }

            val variantReq = Request.Builder().url(selectedVariant.uri).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()

            val variantResp = client.newCall(variantReq).execute()
            if (!variantResp.isSuccessful) {
                variantResp.close()
                throw IOException("HTTP ${variantResp.code} fetching variant playlist: ${selectedVariant.uri}")
            }
            mediaPlaylistContent = variantResp.body?.string().orEmpty()
        }

        // Parse Video Media Playlist
        val mediaPlaylist = HlsPlaylistParser.parseMediaPlaylist(mediaPlaylistContent, mediaPlaylistBaseUrl)
        val videoSegments = mediaPlaylist.segments
        if (videoSegments.isEmpty()) {
            throw IOException("No playable segments found in HLS media playlist.")
        }

        // Parse optional demuxed Audio Media Playlist
        val audioMediaPlaylist = if (!selectedAudioPlaylistUri.isNullOrBlank()) {
            runCatching {
                val req = Request.Builder().url(selectedAudioPlaylistUri).apply {
                    headers.forEach { (k, v) -> header(k, v) }
                }.build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val txt = resp.body?.string().orEmpty()
                        HlsPlaylistParser.parseMediaPlaylist(txt, selectedAudioPlaylistUri)
                    } else null
                }
            }.getOrNull()?.takeIf { it.segments.isNotEmpty() }
        } else null
        val audioSegments = audioMediaPlaylist?.segments.orEmpty()

        val totalUnits = videoSegments.size + audioSegments.size
        val jobDir = HlsResumableJobState.jobWorkDir(context.filesDir, jobId)
        if (!jobDir.exists()) jobDir.mkdirs()

        val existingState = HlsResumableJobState.loadFromDir(jobDir)?.takeIf {
            it.videoPlaylistUri == mediaPlaylistBaseUrl && it.totalVideoSegments == videoSegments.size
        }
        val completedVideo = java.util.Collections.synchronizedSet(HashSet<Int>())
        val completedAudio = java.util.Collections.synchronizedSet(HashSet<Int>())

        // Reconcile existing segments on disk for crash/pause-resilient resumption
        val videoFiles = ArrayList<File>(videoSegments.size)
        var initialDiskBytes = 0L
        for (i in videoSegments.indices) {
            val f = File(jobDir, "v_$i.seg")
            videoFiles.add(f)
            if (existingState?.completedVideoIndices?.contains(i) == true && f.exists()) {
                completedVideo.add(i)
                initialDiskBytes += f.length()
            }
        }
        val audioFiles = ArrayList<File>(audioSegments.size)
        for (i in audioSegments.indices) {
            val f = File(jobDir, "a_$i.seg")
            audioFiles.add(f)
            if (existingState?.completedAudioIndices?.contains(i) == true && f.exists()) {
                completedAudio.add(i)
                initialDiskBytes += f.length()
            }
        }

        val vInitFile = if (mediaPlaylist.initSegmentUri != null) {
            val f = File(jobDir, "v_init.seg")
            if (!f.exists() || f.length() == 0L) {
                if (isCancelled()) throw CancellationException()
                waitForEligibleNetwork(isCancelled, isPaused, onWaitingForNetwork)
                downloadBinaryFile(mediaPlaylist.initSegmentUri, headers, f, unwrapTs = false)
            }
            initialDiskBytes += f.length()
            f
        } else null

        val aInitFile = if (audioMediaPlaylist?.initSegmentUri != null) {
            val f = File(jobDir, "a_init.seg")
            if (!f.exists() || f.length() == 0L) {
                if (isCancelled()) throw CancellationException()
                waitForEligibleNetwork(isCancelled, isPaused, onWaitingForNetwork)
                downloadBinaryFile(audioMediaPlaylist.initSegmentUri, headers, f, unwrapTs = false)
            }
            initialDiskBytes += f.length()
            f
        } else null

        Log.i(
            TAG,
            "HLS job $jobId: ${videoSegments.size} video + ${audioSegments.size} audio segments " +
                "(resumed ${completedVideo.size + completedAudio.size}/$totalUnits from disk)"
        )

        val downloadedBytesCounter = AtomicLong(initialDiskBytes)
        val completedCounter = AtomicInteger(completedVideo.size + completedAudio.size)
        val nextTaskCursor = AtomicInteger(0)
        val workerLimit = AtomicInteger(HLS_PARALLEL_WORKERS.coerceAtMost(totalUnits.coerceAtLeast(1)))
        val checkpointLock = Object()

        fun checkpointState() {
            synchronized(checkpointLock) {
                val vCopy = synchronized(completedVideo) { completedVideo.toSet() }
                val aCopy = synchronized(completedAudio) { completedAudio.toSet() }
                HlsResumableJobState.saveToDir(
                    jobDir,
                    HlsResumableJobState(
                        jobId = jobId,
                        manifestUrl = manifestUrl,
                        videoPlaylistUri = mediaPlaylistBaseUrl,
                        audioPlaylistUri = selectedAudioPlaylistUri.orEmpty(),
                        totalVideoSegments = videoSegments.size,
                        totalAudioSegments = audioSegments.size,
                        completedVideoIndices = vCopy,
                        completedAudioIndices = aCopy,
                        videoBytesDownloaded = downloadedBytesCounter.get(),
                        audioBytesDownloaded = 0L
                    )
                )
            }
        }

        // Remaining tasks list: first uncompleted video segments, then uncompleted audio segments
        data class SegTask(val isAudio: Boolean, val index: Int, val uri: String, val destFile: File)
        val remainingTasks = ArrayList<SegTask>(totalUnits).apply {
            for (i in videoSegments.indices) {
                if (!completedVideo.contains(i)) add(SegTask(false, i, videoSegments[i].uri, videoFiles[i]))
            }
            for (i in audioSegments.indices) {
                if (!completedAudio.contains(i)) add(SegTask(true, i, audioSegments[i].uri, audioFiles[i]))
            }
        }

        val workersDoneLock = Object()
        val activeWorkerCount = AtomicInteger(0)
        val workerCount = workerLimit.get().coerceAtMost(remainingTasks.size.coerceAtLeast(1))

        if (remainingTasks.isNotEmpty()) {
            for (w in 0 until workerCount) {
                executor.execute {
                    activeWorkerCount.incrementAndGet()
                    try {
                        while (!isCancelled()) {
                            waitForEligibleNetworkBlocking(isCancelled, isPaused, onWaitingForNetwork)
                            while (isPaused()) {
                                checkpointState()
                                Thread.sleep(400)
                                if (isCancelled()) return@execute
                            }

                            val cursor = nextTaskCursor.getAndIncrement()
                            if (cursor >= remainingTasks.size) break
                            val task = remainingTasks[cursor]

                            var attempt = 0
                            var segSuccess = false
                            while (attempt < MAX_SEGMENT_RETRIES && !segSuccess && !isCancelled()) {
                                waitForEligibleNetworkBlocking(isCancelled, isPaused, onWaitingForNetwork)
                                attempt++
                                try {
                                    val req = Request.Builder().url(task.uri).apply {
                                        headers.forEach { (k, v) -> header(k, v) }
                                    }.build()
                                    segmentClient.newCall(req).execute().use { resp ->
                                        if (resp.isSuccessful) {
                                            val rawBytes = resp.body?.bytes() ?: throw IOException("Empty body")
                                            val bytes = HlsSegmentSanitizer.unwrapTsBytes(rawBytes)
                                            val tmp = File(jobDir, "${task.destFile.name}.tmp")
                                            tmp.writeBytes(bytes)
                                            if (task.destFile.exists()) task.destFile.delete()
                                            tmp.renameTo(task.destFile)

                                            downloadedBytesCounter.addAndGet(bytes.size.toLong())
                                            if (task.isAudio) completedAudio.add(task.index) else completedVideo.add(task.index)
                                            val doneNow = completedCounter.incrementAndGet()
                                            if (doneNow % 10 == 0) checkpointState()
                                            segSuccess = true
                                        } else if (resp.code == 429 || resp.code == 503) {
                                            if (resp.code == 429) {
                                                com.oam.zenithmovies.core.network.RemoteSourceFailures.record(
                                                    task.uri,
                                                    resp.code,
                                                    resp.header("Retry-After")
                                                )
                                            }
                                            if (workerLimit.get() > 2) workerLimit.decrementAndGet()
                                            Thread.sleep(800L * attempt)
                                        } else {
                                            Thread.sleep(300L * attempt)
                                        }
                                    }
                                } catch (_: Exception) {
                                    if (attempt < MAX_SEGMENT_RETRIES) Thread.sleep(300L * attempt)
                                }
                            }

                            if (!segSuccess && !isCancelled()) {
                                // Preserve forward progress even if 1 segment 404s permanently
                                task.destFile.writeBytes(ByteArray(0))
                                if (task.isAudio) completedAudio.add(task.index) else completedVideo.add(task.index)
                                completedCounter.incrementAndGet()
                            }
                        }
                    } finally {
                        activeWorkerCount.decrementAndGet()
                        synchronized(workersDoneLock) { workersDoneLock.notifyAll() }
                    }
                }
            }

            var lastProgressTime = System.currentTimeMillis()
            var prevBytesReported = downloadedBytesCounter.get()
            while (activeWorkerCount.get() > 0) {
                if (isCancelled()) throw CancellationException()
                val now = System.currentTimeMillis()
                val elapsed = now - lastProgressTime
                if (elapsed >= PROGRESS_INTERVAL_MS) {
                    val curBytes = downloadedBytesCounter.get()
                    val doneSegs = completedCounter.get().coerceAtMost(totalUnits)
                    val speed = (((curBytes - prevBytesReported) * 1000.0) / max(1L, elapsed)).toLong().coerceAtLeast(0L)
                    val pct = ((doneSegs.toDouble() / totalUnits.coerceAtLeast(1)) * 96.0).toInt().coerceIn(0, 96)
                    val dynTotal = if (doneSegs >= 5) {
                        ((curBytes.toDouble() / doneSegs) * totalUnits).toLong()
                    } else if (estimatedSizeBytes > 0L) {
                        estimatedSizeBytes
                    } else {
                        totalUnits * 1_100_000L
                    }
                    onProgress(pct, curBytes, max(curBytes, dynTotal), speed, doneSegs, totalUnits)
                    lastProgressTime = now
                    prevBytesReported = curBytes
                }
                synchronized(workersDoneLock) { workersDoneLock.wait(250L) }
            }
        }

        if (isCancelled()) throw CancellationException()
        checkpointState()

        // Assemble video + optional demuxed audio streams and stitch into single MP4 via MediaMuxer
        onProgress(97, downloadedBytesCounter.get(), max(downloadedBytesCounter.get(), estimatedSizeBytes), 0L, totalUnits, totalUnits)
        val mergedVideo = File(jobDir, "video_merged.bin")
        val mergedAudio = if (audioFiles.isNotEmpty()) File(jobDir, "audio_merged.bin") else null
        HlsMuxerHelper.concatenateSegments(vInitFile, videoFiles, mergedVideo)
        if (mergedAudio != null) {
            HlsMuxerHelper.concatenateSegments(aInitFile, audioFiles, mergedAudio)
        }

        val tempMuxedMp4 = File(jobDir, "muxed_output.mp4")
        var finalBytesWritten = HlsMuxerHelper.muxTracksToMp4(
            videoInput = mergedVideo,
            audioInput = mergedAudio,
            tempOutputFile = tempMuxedMp4,
            destinationPfd = pfd
        )

        if (finalBytesWritten <= 0L) {
            // Fallback: write assembled video stream directly if container could not be remuxed
            var copied = 0L
            ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(pfd.fileDescriptor)).use { destOut ->
                mergedVideo.inputStream().use { srcIn ->
                    val buf = ByteArray(256 * 1024)
                    var r: Int
                    while (srcIn.read(buf).also { r = it } != -1) {
                        destOut.write(buf, 0, r)
                        copied += r
                    }
                }
                destOut.flush()
            }
            finalBytesWritten = copied
        }

        runCatching { pfd.fileDescriptor.sync() }
        runCatching { jobDir.deleteRecursively() }
        finalBytesWritten
    }

    // =========================================================================
    // Utilities & Destination Management
    // =========================================================================



    private fun openDestination(fileName: String): Triple<ParcelFileDescriptor?, Uri?, File?> {
        return try {
            val dir = getDownloadDirectory(context)
            if (!dir.exists()) dir.mkdirs()

            // Write to a temporary .part file to prevent premature scanning or partial file issues
            val partFile = File(dir, "$fileName.part")
            val raf = RandomAccessFile(partFile, "rw")
            val pfd = ParcelFileDescriptor.dup(raf.fd)
            raf.close()
            Log.i(TAG, "Opened destination part file: ${partFile.absolutePath}")
            Triple(pfd, Uri.fromFile(partFile), partFile)
        } catch (e: Exception) {
            Log.e(TAG, "Error opening destination for $fileName: ${e.message}", e)
            Triple(null, null, null)
        }
    }

    private fun finalizeDestination(pfd: ParcelFileDescriptor, uri: Uri?, file: File?, fileName: String, totalBytes: Long): File? {
        try {
            pfd.close()
        } catch (_: Exception) {}

        return try {
            if (file != null && file.exists()) {
                val dir = file.parentFile ?: getDownloadDirectory(context)
                val finalFile = File(dir, fileName)
                if (finalFile.exists()) {
                    finalFile.delete()
                }
                val renamed = file.renameTo(finalFile)
                val activeFinal = if (renamed) finalFile else file

                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(activeFinal.absolutePath),
                    arrayOf(if (fileName.endsWith(".mkv", true)) "video/x-matroska" else "video/mp4")
                ) { path, u ->
                    Log.i(TAG, "Media scanner indexed file: $path -> $u")
                }
                Log.i(TAG, "Download finalized successfully at: ${activeFinal.absolutePath} ($totalBytes bytes)")
                activeFinal
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to finalize destination: ${e.message}", e)
            file
        }
    }

    private fun cleanupDestination(
        pfd: ParcelFileDescriptor?,
        uri: Uri?,
        file: File?,
        downloadId: String,
        deleteHlsJobDir: Boolean = true
    ) {
        try { pfd?.close() } catch (_: Exception) {}
        try {
            if (file != null && file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {}
        if (deleteHlsJobDir) {
            runCatching {
                val jobDir = HlsResumableJobState.jobWorkDir(context.filesDir, downloadId)
                if (jobDir.exists()) jobDir.deleteRecursively()
            }
            clearMetadata(downloadId)
        }
    }

    private fun downloadBinaryFile(url: String, headers: Map<String, String>, dest: File, unwrapTs: Boolean) {
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Failed to fetch $url: HTTP ${resp.code}")
            val raw = resp.body?.bytes() ?: throw IOException("Empty binary body for $url")
            val finalBytes = if (unwrapTs) HlsSegmentSanitizer.unwrapTsBytes(raw) else raw
            dest.writeBytes(finalBytes)
        }
    }

    private fun downloadOfflineSubtitle(downloadId: String, subtitleUrl: String, headers: Map<String, String>): String? {
        return runCatching {
            val req = Request.Builder().url(subtitleUrl).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@runCatching null
                val cleanVtt = convertToVttIfNeeded(raw)
                val subDir = File(context.filesDir, "offline_subtitles")
                if (!subDir.exists()) subDir.mkdirs()
                val safeId = downloadId.replace(Regex("""[^\w.-]"""), "_")
                val subFile = File(subDir, "${safeId}.vtt")
                subFile.writeText(cleanVtt)
                subFile.absolutePath
            }
        }.onFailure { e ->
            Log.w(TAG, "Offline subtitle download failed ($subtitleUrl): ${e.message}")
        }.getOrNull()
    }

    private fun convertToVttIfNeeded(raw: String): String {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.startsWith("WEBVTT", ignoreCase = true)) return trimmed
        val normalized = trimmed.replace(Regex("""(\d{2}:\d{2}:\d{2}),(\d{3})"""), "$1.$2")
        return "WEBVTT\n\n$normalized"
    }

    private fun currentNetworkStatus(): DownloadNetworkStatus {
        val network = connectivityManager.activeNetwork
        val caps = network?.let { connectivityManager.getNetworkCapabilities(it) }
        val hasInternet = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isUnmeteredWifi = caps != null && (
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            )
        val wifiOnly = AppearancePreferencesManager.getInstance(context).currentConfig.wifiOnlyDownloads
        return DownloadNetworkPolicy.evaluate(
            hasValidatedInternet = hasInternet,
            isUnmeteredOrWifi = isUnmeteredWifi,
            wifiOnlyEnabled = wifiOnly
        )
    }

    private suspend fun waitForEligibleNetwork(
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean,
        onWaitingForNetwork: (waiting: Boolean, reason: String) -> Unit
    ) {
        var announced = false
        while (true) {
            if (isCancelled()) throw CancellationException()
            val status = currentNetworkStatus()
            if (status == DownloadNetworkStatus.OK) {
                if (announced) onWaitingForNetwork(false, "")
                return
            }
            if (!announced) {
                onWaitingForNetwork(true, status.waitingMessage)
                announced = true
            } else {
                onWaitingForNetwork(true, status.waitingMessage)
            }
            if (isPaused()) {
                delay(500)
                continue
            }
            delay(1000)
        }
    }

    private fun waitForEligibleNetworkBlocking(
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean,
        onWaitingForNetwork: (waiting: Boolean, reason: String) -> Unit
    ) {
        var announced = false
        while (true) {
            if (isCancelled()) throw DownloadCancelledException()
            val status = currentNetworkStatus()
            if (status == DownloadNetworkStatus.OK) {
                if (announced) onWaitingForNetwork(false, "")
                return
            }
            onWaitingForNetwork(true, status.waitingMessage)
            announced = true
            Thread.sleep(1000)
        }
    }

    private fun buildRangeRequest(job: HttpJob, start: Long, lastByte: Long?, validator: String?): Request {
        val requestBuilder = Request.Builder().url(job.url)
        var hasAcceptEncoding = false
        job.headers.forEach { (name, value) ->
            if (name.equals("accept-encoding", ignoreCase = true)) hasAcceptEncoding = true
            if (!name.equals("range", ignoreCase = true) && !name.equals("if-range", ignoreCase = true)) {
                requestBuilder.header(name, value)
            }
        }
        if (!hasAcceptEncoding) {
            requestBuilder.header("Accept-Encoding", "identity")
        }
        requestBuilder.header("Range", if (lastByte != null) "bytes=$start-$lastByte" else "bytes=$start-")
        validator?.let { requestBuilder.header("If-Range", it) }
        return requestBuilder.build()
    }

    private fun parseContentRangeStart(value: String?): Long {
        return Regex("""bytes\s+(\d+)-""", RegexOption.IGNORE_CASE)
            .find(value ?: "")?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L
    }

    private fun parseContentRangeTotal(value: String?): Long {
        return Regex("""/(\d+)$""").find(value ?: "")
            ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L
    }

    private fun parseRetryAfterMs(response: Response): Long {
        val seconds = response.header("Retry-After")?.trim()?.toLongOrNull() ?: return 0L
        return (seconds * 1000L).coerceIn(0L, MAX_RETRY_AFTER_MS)
    }

    private fun hasNetwork(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun metaKey(downloadId: String, field: String) = "$downloadId:$field"

    private fun parseRanges(value: String?): MutableList<Segment>? {
        if (value.isNullOrEmpty()) return null
        return value.split(",").mapNotNull { part ->
            val bounds = part.split("-")
            val start = bounds.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val end = bounds.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (start < 0L || end <= start) null else Segment(start, end)
        }.sortedBy { it.pos }.toMutableList()
    }

    private fun saveMetadata(job: HttpJob, response: Response, totalBytes: Long) {
        metadata.edit()
            .putString(metaKey(job.id, "url"), job.url)
            .remove(metaKey(job.id, "etag"))
            .remove(metaKey(job.id, "lastModified"))
            .apply {
                response.header("ETag")?.let { putString(metaKey(job.id, "etag"), it) }
                response.header("Last-Modified")?.let { putString(metaKey(job.id, "lastModified"), it) }
                if (response.code != 206 || totalBytes <= 0L) {
                    remove(metaKey(job.id, "total"))
                    remove(metaKey(job.id, "remaining"))
                }
            }
            .apply()
    }

    private fun clearMetadata(downloadId: String) {
        metadata.edit()
            .remove(metaKey(downloadId, "url"))
            .remove(metaKey(downloadId, "etag"))
            .remove(metaKey(downloadId, "lastModified"))
            .remove(metaKey(downloadId, "total"))
            .remove(metaKey(downloadId, "remaining"))
            .apply()
    }

    private suspend fun resolveIntermediateUrl(
        url: String,
        movieTitle: String,
        qualityLabel: String,
        audioInfo: String,
        headers: LinkedHashMap<String, String>
    ): String = withContext(Dispatchers.IO) {
        if (!com.oam.zenithmovies.data.provider.VegaMoviesProvider.isResolvableIntermediateUrl(url)) {
            return@withContext url
        }

        try {
            val candidate = com.oam.zenithmovies.data.provider.VegaMoviesProvider.VegaReleaseCandidate(
                fullTitle = movieTitle,
                downloadUrl = url,
                qualityBadge = qualityLabel,
                audioInfo = audioInfo,
                sizeFormatted = ""
            )
            val resolvedStreams = com.oam.zenithmovies.data.provider.VegaMoviesProvider.resolveReleaseToStreams(
                candidate = candidate,
                isTv = false,
                targetEpisode = 1
            )
            val directStream = resolvedStreams.firstOrNull { it.isDirectFile || it.url.startsWith("http") }
            if (directStream != null) {
                if (directStream.headers.isNotEmpty()) headers.putAll(directStream.headers)
                if (!directStream.cookie.isNullOrBlank()) headers["Cookie"] = directStream.cookie
                return@withContext directStream.url
            }
        } catch (_: Exception) {}
        url
    }
}
