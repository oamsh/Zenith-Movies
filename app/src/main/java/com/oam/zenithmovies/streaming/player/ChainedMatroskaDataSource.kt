package com.oam.zenithmovies.streaming.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Makes Matroska files with a chained SeekHead seekable by Media3 without scanning clusters.
 * Ported from Vega App's `ChainedMatroskaDataSource`.
 */
@OptIn(UnstableApi::class)
class ChainedMatroskaDataSource private constructor(
    private val upstreamFactory: DataSource.Factory
) : DataSource {

    private val upstream: DataSource = upstreamFactory.createDataSource()
    private var patch: Patch = NO_PATCH
    private var readPosition: Long = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        readPosition = dataSpec.position
        patch = if (isMatroska(dataSpec.uri.toString())) getPatch(dataSpec) else NO_PATCH
        return upstream.open(dataSpec)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead == C.RESULT_END_OF_INPUT) {
            return bytesRead
        }
        applyPatch(buffer, offset, bytesRead, readPosition, patch.seekIdOffset, patch.seekIdBytes)
        applyPatch(buffer, offset, bytesRead, readPosition, patch.seekPositionOffset, patch.seekPositionBytes)
        readPosition += bytesRead
        return bytesRead
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        try {
            upstream.close()
        } finally {
            patch = NO_PATCH
            readPosition = 0L
        }
    }

    private fun getPatch(sourceSpec: DataSpec): Patch {
        val cacheKey = sourceSpec.uri.toString()
        PATCH_CACHE[cacheKey]?.let { return it }

        val discovered = try {
            discoverPatch(sourceSpec)
        } catch (_: Exception) {
            NO_PATCH
        }
        if (PATCH_CACHE.size >= MAX_PATCH_CACHE_ENTRIES) {
            PATCH_CACHE.clear()
        }
        PATCH_CACHE[cacheKey] = discovered
        return discovered
    }

    @Throws(IOException::class)
    private fun discoverPatch(sourceSpec: DataSpec): Patch {
        val header = readRange(sourceSpec, 0L, PROBE_LENGTH)
        val segmentIdOffset = indexOf(header, SEGMENT_ID, 0, header.lengthSafe())
        if (segmentIdOffset < 0) return NO_PATCH

        val segmentSizeOffset = segmentIdOffset + SEGMENT_ID.size
        val segmentSizeLength = vintLength(header, segmentSizeOffset)
        if (segmentSizeLength < 1) return NO_PATCH
        val segmentContentOffset = (segmentSizeOffset + segmentSizeLength).toLong()

        val chainedSeekIdOffset = indexOf(header, SEEK_ID_FOR_SEEK_HEAD, 0, header.size)
        if (chainedSeekIdOffset < 0) return NO_PATCH

        val chainedPosition = findUnsignedElement(
            header,
            chainedSeekIdOffset + SEEK_ID_FOR_SEEK_HEAD.size,
            minOf(header.size, chainedSeekIdOffset + SEEK_ENTRY_SCAN_LENGTH),
            SEEK_POSITION_ID
        ) ?: return NO_PATCH

        val cuesPosition = findChainedCues(sourceSpec, segmentContentOffset, chainedPosition.value)
        if (cuesPosition == null || !fitsUnsigned(cuesPosition.value, chainedPosition.payloadLength)) {
            return NO_PATCH
        }

        val seekIdPayloadOffset = chainedSeekIdOffset + 3L
        return Patch(
            seekIdOffset = seekIdPayloadOffset,
            seekIdBytes = CUES_ID,
            seekPositionOffset = chainedPosition.payloadOffset,
            seekPositionBytes = encodeUnsigned(cuesPosition.value, chainedPosition.payloadLength)
        )
    }

    private fun ByteArray.lengthSafe(): Int = size

    @Throws(IOException::class)
    private fun findChainedCues(
        sourceSpec: DataSpec,
        segmentContentOffset: Long,
        initialRelativePos: Long
    ): UnsignedElement? {
        var relativePosition = initialRelativePos
        val visited = HashSet<Long>()
        for (hop in 0 until MAX_SEEK_HEAD_HOPS) {
            if (relativePosition < 0L ||
                relativePosition > Long.MAX_VALUE - segmentContentOffset ||
                !visited.add(relativePosition)
            ) {
                return null
            }
            val seekHead = readRange(sourceSpec, segmentContentOffset + relativePosition, PROBE_LENGTH)
            if (indexOf(seekHead, SEEK_HEAD_ID, 0, SEEK_HEAD_ID.size) != 0) {
                return null
            }
            val sizeOffset = SEEK_HEAD_ID.size
            val sizeLength = vintLength(seekHead, sizeOffset)
            if (sizeLength < 1) return null

            val contentOffset = sizeOffset + sizeLength
            val contentLength = decodeVint(seekHead, sizeOffset, sizeLength, removeLengthMask = true)
            val end = minOf(seekHead.size.toLong(), contentOffset + contentLength).toInt()
            val cuesId = indexOf(seekHead, SEEK_ID_FOR_CUES, contentOffset, end)
            if (cuesId >= 0) {
                return findUnsignedElement(
                    seekHead,
                    cuesId + SEEK_ID_FOR_CUES.size,
                    minOf(end, cuesId + SEEK_ENTRY_SCAN_LENGTH),
                    SEEK_POSITION_ID
                )
            }
            val nextId = indexOf(seekHead, SEEK_ID_FOR_SEEK_HEAD, contentOffset, end)
            if (nextId < 0) return null

            val nextPosition = findUnsignedElement(
                seekHead,
                nextId + SEEK_ID_FOR_SEEK_HEAD.size,
                minOf(end, nextId + SEEK_ENTRY_SCAN_LENGTH),
                SEEK_POSITION_ID
            ) ?: return null
            relativePosition = nextPosition.value
        }
        return null
    }

    @Throws(IOException::class)
    private fun readRange(sourceSpec: DataSpec, position: Long, requestedLength: Int): ByteArray {
        val probe = upstreamFactory.createDataSource()
        val output = ByteArrayOutputStream(requestedLength)
        try {
            val probeSpec = sourceSpec.buildUpon()
                .setPosition(position)
                .setLength(requestedLength.toLong())
                .build()
            probe.open(probeSpec)
            val chunk = ByteArray(8192)
            var remaining = requestedLength
            while (remaining > 0) {
                val count = probe.read(chunk, 0, minOf(chunk.size, remaining))
                if (count == C.RESULT_END_OF_INPUT) break
                output.write(chunk, 0, count)
                remaining -= count
            }
        } finally {
            probe.close()
        }
        return output.toByteArray()
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChainedMatroskaDataSource(upstreamFactory)
    }

    private class UnsignedElement(
        val payloadOffset: Long,
        val payloadLength: Int,
        val value: Long
    )

    private class Patch(
        val seekIdOffset: Long,
        seekIdBytes: ByteArray?,
        val seekPositionOffset: Long,
        seekPositionBytes: ByteArray?
    ) {
        val seekIdBytes: ByteArray? = seekIdBytes?.copyOf()
        val seekPositionBytes: ByteArray? = seekPositionBytes?.copyOf()
    }

    companion object {
        private const val PROBE_LENGTH = 128 * 1024
        private const val SEEK_ENTRY_SCAN_LENGTH = 96
        private const val MAX_SEEK_HEAD_HOPS = 8
        private const val MAX_PATCH_CACHE_ENTRIES = 128

        private val SEEK_HEAD_ID = bytes(0x11, 0x4D, 0x9B, 0x74)
        private val SEGMENT_ID = bytes(0x18, 0x53, 0x80, 0x67)
        private val SEEK_ID_FOR_SEEK_HEAD = bytes(0x53, 0xAB, 0x84, 0x11, 0x4D, 0x9B, 0x74)
        private val SEEK_ID_FOR_CUES = bytes(0x53, 0xAB, 0x84, 0x1C, 0x53, 0xBB, 0x6B)
        private val SEEK_POSITION_ID = bytes(0x53, 0xAC)
        private val CUES_ID = bytes(0x1C, 0x53, 0xBB, 0x6B)
        private val MKV_QUERY_PATTERN = Pattern.compile("(?i)\\.mkv(?:$|[\"' ;&#\\s])")

        private val NO_PATCH = Patch(-1L, null, -1L, null)
        private val PATCH_CACHE = ConcurrentHashMap<String, Patch>()

        private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

        private fun findUnsignedElement(
            data: ByteArray,
            start: Int,
            end: Int,
            elementId: ByteArray
        ): UnsignedElement? {
            val idOffset = indexOf(data, elementId, start, end)
            if (idOffset < 0) return null

            val sizeOffset = idOffset + elementId.size
            val sizeLength = vintLength(data, sizeOffset)
            if (sizeLength < 1) return null

            val payloadLengthValue = decodeVint(data, sizeOffset, sizeLength, removeLengthMask = true)
            if (payloadLengthValue < 1 || payloadLengthValue > 8) return null

            val payloadLength = payloadLengthValue.toInt()
            val payloadOffset = sizeOffset + sizeLength
            if (payloadOffset + payloadLength > data.size) return null

            return UnsignedElement(
                payloadOffset = payloadOffset.toLong(),
                payloadLength = payloadLength,
                value = decodeUnsigned(data, payloadOffset, payloadLength)
            )
        }

        private fun vintLength(data: ByteArray, offset: Int): Int {
            if (offset < 0 || offset >= data.size || data[offset].toInt() == 0) return -1
            var mask = 0x80
            for (length in 1..8) {
                if ((data[offset].toInt() and mask) != 0) {
                    return if (offset + length <= data.size) length else -1
                }
                mask = mask ushr 1
            }
            return -1
        }

        private fun decodeVint(data: ByteArray, offset: Int, length: Int, removeLengthMask: Boolean): Long {
            var value = data[offset].toLong() and 0xFFL
            if (removeLengthMask) {
                value = value and (0x80L ushr (length - 1)).inv()
            }
            for (i in 1 until length) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFFL)
            }
            return value
        }

        private fun decodeUnsigned(data: ByteArray, offset: Int, length: Int): Long {
            var value = 0L
            for (i in 0 until length) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFFL)
            }
            return value
        }

        private fun fitsUnsigned(value: Long, byteCount: Int): Boolean {
            if (value < 0 || byteCount < 1 || byteCount > 8) return false
            return byteCount == 8 || value < (1L shl (byteCount * 8))
        }

        private fun encodeUnsigned(value: Long, byteCount: Int): ByteArray {
            var v = value
            val result = ByteArray(byteCount)
            for (i in byteCount - 1 downTo 0) {
                result[i] = (v and 0xFF).toByte()
                v = v ushr 8
            }
            return result
        }

        internal fun applyPatch(
            buffer: ByteArray,
            bufferOffset: Int,
            bytesRead: Int,
            absoluteReadOffset: Long,
            patchOffset: Long,
            replacement: ByteArray?
        ) {
            if (patchOffset < 0 || replacement == null || replacement.isEmpty()) return
            val readEnd = absoluteReadOffset + bytesRead
            val patchEnd = patchOffset + replacement.size
            val overlapStart = maxOf(absoluteReadOffset, patchOffset)
            val overlapEnd = minOf(readEnd, patchEnd)
            if (overlapStart >= overlapEnd) return

            val sourceOffset = (overlapStart - patchOffset).toInt()
            val destinationOffset = bufferOffset + (overlapStart - absoluteReadOffset).toInt()
            val count = (overlapEnd - overlapStart).toInt()
            System.arraycopy(replacement, sourceOffset, buffer, destinationOffset, count)
        }

        private fun indexOf(data: ByteArray, pattern: ByteArray, start: Int, end: Int): Int {
            val lastStart = minOf(end, data.size) - pattern.size
            for (i in maxOf(0, start)..lastStart) {
                var matches = true
                for (j in pattern.indices) {
                    if (data[i + j] != pattern[j]) {
                        matches = false
                        break
                    }
                }
                if (matches) return i
            }
            return -1
        }

        internal fun isMatroska(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank()) return false
            val parsed = runCatching { java.net.URI(rawUrl) }.getOrNull()
            val path = parsed?.path ?: rawUrl.substringBefore('?')
            if (path.lowercase(Locale.US).endsWith(".mkv")) {
                return true
            }
            val query = parsed?.rawQuery ?: rawUrl.substringAfter('?', "").takeIf { it.isNotEmpty() } ?: return false
            val decoded = runCatching { java.net.URLDecoder.decode(query, "UTF-8") }.getOrDefault(query)
            return MKV_QUERY_PATTERN.matcher(decoded).find()
        }
    }
}
