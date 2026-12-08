package com.oam.zenithmovies.streaming.download

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.min

/**
 * Strips disguised PNG image headers prepended before MPEG-TS packets on certain HLS CDNs.
 * Only unwraps segments whose PNG IEND trailer is followed by five verified 188-byte MPEG-TS
 * sync packets (`0x47`), leaving normal PNG images, fMP4 segments, and playlists untouched.
 */
object HlsSegmentSanitizer {

    private const val TS_PACKET_SIZE = 188
    private const val REQUIRED_SYNC_PACKETS = 5
    internal const val MAX_PROBE_BYTES = 64 * 1024
    private const val MAX_PREFIX_CACHE_ENTRIES = 256

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    private val URI_PREFIX_CACHE: MutableMap<String, Int> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Int>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean {
                return size > MAX_PREFIX_CACHE_ENTRIES
            }
        }
    )

    internal fun startsWithPngSignature(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length < PNG_SIGNATURE.size) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        return true
    }

    /**
     * Returns the byte offset where verified MPEG-TS packets start after a complete PNG header,
     * or `0` if [bytes] is not a PNG-disguised MPEG-TS segment.
     */
    fun findPngMpegTsPayloadOffset(bytes: ByteArray, length: Int = bytes.size): Int {
        val cappedLength = min(length, bytes.size).coerceAtMost(MAX_PROBE_BYTES)
        if (!startsWithPngSignature(bytes, cappedLength)) return 0

        var offset = PNG_SIGNATURE.size
        while (offset + 12 <= cappedLength) {
            val chunkLength = ByteBuffer.wrap(bytes, offset, 4)
                .order(ByteOrder.BIG_ENDIAN)
                .int
            if (chunkLength < 0 || chunkLength > cappedLength - offset - 12) {
                return 0
            }
            val isEnd = bytes[offset + 4] == 0x49.toByte() && // 'I'
                bytes[offset + 5] == 0x45.toByte() && // 'E'
                bytes[offset + 6] == 0x4E.toByte() && // 'N'
                bytes[offset + 7] == 0x44.toByte() // 'D'
            offset += chunkLength + 12
            if (isEnd) {
                val maxStart = cappedLength - (TS_PACKET_SIZE * (REQUIRED_SYNC_PACKETS - 1)) - 4
                for (start in offset..maxStart) {
                    if (isAlignedMpegTsSequence(bytes, start)) {
                        return start
                    }
                }
                return 0
            }
        }
        return 0
    }

    private fun isAlignedMpegTsSequence(bytes: ByteArray, start: Int): Boolean {
        for (packet in 0 until REQUIRED_SYNC_PACKETS) {
            val pos = start + packet * TS_PACKET_SIZE
            if (bytes[pos] != 0x47.toByte()) return false
            // MPEG-TS adaptation field control bits (bits 4..5) must not be reserved (00).
            if ((bytes[pos + 3].toInt() and 0x30) == 0) return false
        }
        return true
    }

    /**
     * Returns [bytes] with any verified PNG wrapper stripped, or [bytes] unchanged otherwise.
     */
    fun unwrapTsBytes(bytes: ByteArray): ByteArray {
        val offset = findPngMpegTsPayloadOffset(bytes)
        if (offset <= 0 || offset >= bytes.size) return bytes
        return bytes.copyOfRange(offset, bytes.size)
    }

    @OptIn(UnstableApi::class)
    class SanitizingDataSourceFactory(
        private val upstreamFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return SanitizingHlsDataSource(upstreamFactory.createDataSource())
        }
    }

    @OptIn(UnstableApi::class)
    private class SanitizingHlsDataSource(
        private val upstream: DataSource
    ) : DataSource {

        private var probeBuffer: ByteArray? = null
        private var probePos = 0
        private var probeLen = 0
        private var hitUpstreamEof = false

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        @Throws(IOException::class)
        override fun open(dataSpec: DataSpec): Long {
            probeBuffer = null
            probePos = 0
            probeLen = 0
            hitUpstreamEof = false

            val cacheKey = dataSpec.uri.toString()
            if (dataSpec.position > 0L) {
                val cachedPrefix = URI_PREFIX_CACHE[cacheKey] ?: 0
                val adjustedSpec = if (cachedPrefix > 0) {
                    dataSpec.buildUpon().setPosition(dataSpec.position + cachedPrefix).build()
                } else {
                    dataSpec
                }
                return upstream.open(adjustedSpec)
            }

            val upstreamLength = upstream.open(dataSpec)
            val buffer = ByteArray(MAX_PROBE_BYTES)
            var count = 0

            while (count < PNG_SIGNATURE.size) {
                val n = upstream.read(buffer, count, PNG_SIGNATURE.size - count)
                if (n == C.RESULT_END_OF_INPUT) {
                    hitUpstreamEof = true
                    break
                }
                if (n > 0) count += n
            }

            var skipped = 0
            if (startsWithPngSignature(buffer, count)) {
                while (count < buffer.size) {
                    val n = upstream.read(buffer, count, buffer.size - count)
                    if (n == C.RESULT_END_OF_INPUT) {
                        hitUpstreamEof = true
                        break
                    }
                    if (n > 0) count += n
                }
                skipped = findPngMpegTsPayloadOffset(buffer, count)
                if (skipped > 0) {
                    URI_PREFIX_CACHE[cacheKey] = skipped
                }
            }

            probeBuffer = if (count > 0) buffer else null
            probePos = skipped
            probeLen = count

            return if (upstreamLength != C.LENGTH_UNSET.toLong() && upstreamLength >= skipped) {
                upstreamLength - skipped
            } else {
                upstreamLength
            }
        }

        @Throws(IOException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val activeProbe = probeBuffer
            if (activeProbe != null && probePos < probeLen) {
                val available = probeLen - probePos
                val toCopy = min(length, available)
                System.arraycopy(activeProbe, probePos, buffer, offset, toCopy)
                probePos += toCopy
                if (probePos >= probeLen) {
                    probeBuffer = null
                }
                return toCopy
            }
            if (hitUpstreamEof) return C.RESULT_END_OF_INPUT
            return upstream.read(buffer, offset, length)
        }

        override fun getUri(): Uri? = upstream.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        @Throws(IOException::class)
        override fun close() {
            probeBuffer = null
            probePos = 0
            probeLen = 0
            hitUpstreamEof = false
            upstream.close()
        }
    }
}
