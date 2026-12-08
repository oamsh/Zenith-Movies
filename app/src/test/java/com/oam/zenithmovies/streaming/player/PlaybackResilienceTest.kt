package com.oam.zenithmovies.streaming.player

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import com.oam.zenithmovies.streaming.download.HlsSegmentSanitizer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

class PlaybackResilienceTest {

    @Test
    fun hlsSegmentSanitizerStripsVerifiedPngWrapperBeforeMpegTsPackets() {
        val pngHeader = ByteBuffer.allocate(8 + 12)
            .order(ByteOrder.BIG_ENDIAN)
            .put(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            .putInt(0) // IEND length 0
            .put(byteArrayOf(0x49, 0x45, 0x4E, 0x44)) // IEND
            .putInt(0xAE426082.toInt()) // CRC
            .array()

        val tsPayload = ByteArray(188 * 6)
        for (pkt in 0 until 6) {
            val base = pkt * 188
            tsPayload[base] = 0x47.toByte()
            tsPayload[base + 1] = 0x01
            tsPayload[base + 2] = 0x00
            tsPayload[base + 3] = 0x10 // payload-only adaptation field control (01)
            tsPayload[base + 4] = pkt.toByte()
        }

        val combined = pngHeader + tsPayload
        val unwrapped = HlsSegmentSanitizer.unwrapTsBytes(combined)

        assertArrayEquals(tsPayload, unwrapped)
    }

    @Test
    fun hlsSegmentSanitizerLeavesNormalPngAndNormalTsUntouched() {
        val fakePng = ByteBuffer.allocate(32)
            .order(ByteOrder.BIG_ENDIAN)
            .put(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            .putInt(0)
            .put(byteArrayOf(0x49, 0x45, 0x4E, 0x44))
            .putInt(0)
            .put(ByteArray(12) { 0x12 })
            .array()
        assertArrayEquals(fakePng, HlsSegmentSanitizer.unwrapTsBytes(fakePng))

        val normalTs = ByteArray(188 * 5).apply {
            for (pkt in 0 until 5) {
                this[pkt * 188] = 0x47.toByte()
                this[pkt * 188 + 3] = 0x10
            }
        }
        assertArrayEquals(normalTs, HlsSegmentSanitizer.unwrapTsBytes(normalTs))
    }

    @Test
    fun safeHlsPlaylistParserRejectsOpaqueUrisAndAllowsHierarchical() {
        assertFalse(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri("data:application/vnd.apple.mpegurl;base64,abc"))
        assertFalse(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri("mailto:user@example.com"))
        assertFalse(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri(""))
        assertTrue(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri("https://cdn.example.com/master.m3u8"))
        assertTrue(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri("http://192.168.1.5/live/index.m3u8"))
        assertTrue(SafeHlsPlaylistParserFactory.isHierarchicalPlaylistUri("variant/720p.m3u8"))
    }

    @Test
    fun rangeFallbackPolicyParsesAndValidatesBoundedChunkResponses() {
        val range = RangeFallbackPolicy.parseContentRange(
            mapOf("Content-Range" to listOf("bytes 0-1048575/5242880"))
        )
        assertNotNull(range)
        assertEquals(0L, range!!.start)
        assertEquals(1048575L, range.end)
        assertEquals(5242880L, range.total)

        assertTrue(
            RangeFallbackPolicy.isValidChunkResponse(
                responseCode = 206,
                range = range,
                position = 0L,
                requestedChunkLength = RangeFallbackPolicy.CHUNK_SIZE_BYTES,
                expectedTotalLength = null,
                learnTotal = true
            )
        )
        assertFalse(
            RangeFallbackPolicy.isValidChunkResponse(
                responseCode = 200,
                range = range,
                position = 0L,
                requestedChunkLength = RangeFallbackPolicy.CHUNK_SIZE_BYTES,
                expectedTotalLength = null,
                learnTotal = true
            )
        )
        assertFalse(
            RangeFallbackPolicy.isValidChunkResponse(
                responseCode = 206,
                range = range,
                position = 0L,
                requestedChunkLength = RangeFallbackPolicy.CHUNK_SIZE_BYTES,
                expectedTotalLength = 9999999L,
                learnTotal = false
            )
        )

        assertTrue(RangeFallbackPolicy.shouldProbeOn403(403, DataSpec.HTTP_METHOD_GET, C.LENGTH_UNSET.toLong()))
        assertFalse(RangeFallbackPolicy.shouldProbeOn403(403, DataSpec.HTTP_METHOD_GET, 512 * 1024L))
        assertFalse(RangeFallbackPolicy.shouldProbeOn403(404, DataSpec.HTTP_METHOD_GET, C.LENGTH_UNSET.toLong()))
        assertNull(RangeFallbackPolicy.parseContentRange(mapOf("Content-Range" to listOf("bytes 0-10/*"))))
    }

    @Test
    fun recoveringMatroskaExtractorResynchronizesToNextClusterHeader() {
        val streamBytes = byteArrayOf(
            0x01, 0x02, 0x1F, 0x00, 0x00, // false 0x1F start
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x00, // invalid zero VINT size
            0x99.toByte(),
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x85.toByte(), // valid Cluster at index 11
            0x42
        )
        val input = ByteArrayExtractorInput(streamBytes)
        var seekTarget = -1L
        var throwCount = 0

        val delegate = object : Extractor {
            override fun sniff(input: ExtractorInput) = true
            override fun init(output: ExtractorOutput) {}
            override fun seek(position: Long, timeUs: Long) {
                seekTarget = position
            }
            override fun release() {}
            override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
                throwCount++
                if (throwCount == 1) {
                    throw IllegalStateException(RecoveringMatroskaExtractor.VARINT_ERROR_MESSAGE)
                }
                return Extractor.RESULT_END_OF_INPUT
            }
        }

        val recovering = RecoveringMatroskaExtractor(delegate)
        val result = recovering.read(input, PositionHolder())
        assertEquals(Extractor.RESULT_CONTINUE, result)
        assertEquals(11L, seekTarget)
        assertEquals(Extractor.RESULT_END_OF_INPUT, recovering.read(input, PositionHolder()))
    }

    @Test(expected = ParserException::class)
    fun recoveringMatroskaExtractorThrowsParserExceptionAfterMaxRecoveries() {
        val validClusterStream = byteArrayOf(
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x85.toByte(), 0x00
        )
        val alwaysFails = object : Extractor {
            override fun sniff(input: ExtractorInput) = true
            override fun init(output: ExtractorOutput) {}
            override fun seek(position: Long, timeUs: Long) {}
            override fun release() {}
            override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
                throw IllegalStateException(RecoveringMatroskaExtractor.VARINT_ERROR_MESSAGE)
            }
        }

        val recovering = RecoveringMatroskaExtractor(alwaysFails)
        for (attempt in 1..RecoveringMatroskaExtractor.MAX_RECOVERIES) {
            val res = recovering.read(ByteArrayExtractorInput(validClusterStream), PositionHolder())
            assertEquals(Extractor.RESULT_CONTINUE, res)
        }
        // 9th failure without seek() exceeds MAX_RECOVERIES and throws ParserException
        recovering.read(ByteArrayExtractorInput(validClusterStream), PositionHolder())
    }

    private class ByteArrayExtractorInput(private val data: ByteArray) : ExtractorInput {
        private var pos = 0
        private var peekPos = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= data.size) return C.RESULT_END_OF_INPUT
            val n = min(length, data.size - pos)
            System.arraycopy(data, pos, buffer, offset, n)
            pos += n
            peekPos = pos
            return n
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (pos + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            System.arraycopy(data, pos, target, offset, length)
            pos += length
            peekPos = pos
            return true
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int) {
            readFully(target, offset, length, false)
        }

        override fun skip(length: Int): Int {
            if (pos >= data.size) return C.RESULT_END_OF_INPUT
            val n = min(length, data.size - pos)
            pos += n
            peekPos = pos
            return n
        }

        override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean {
            if (pos + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            pos += length
            peekPos = pos
            return true
        }

        override fun skipFully(length: Int) {
            skipFully(length, false)
        }

        override fun peek(target: ByteArray, offset: Int, length: Int): Int {
            if (peekPos >= data.size) return C.RESULT_END_OF_INPUT
            val n = min(length, data.size - peekPos)
            System.arraycopy(data, peekPos, target, offset, n)
            peekPos += n
            return n
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPos + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            System.arraycopy(data, peekPos, target, offset, length)
            peekPos += length
            return true
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int) {
            peekFully(target, offset, length, false)
        }

        override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPos + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            peekPos += length
            return true
        }

        override fun advancePeekPosition(length: Int) {
            advancePeekPosition(length, false)
        }

        override fun resetPeekPosition() {
            peekPos = pos
        }

        override fun getPeekPosition(): Long = peekPos.toLong()
        override fun getPosition(): Long = pos.toLong()
        override fun getLength(): Long = data.size.toLong()
        override fun <E : Throwable?> setRetryPosition(position: Long, e: E) {
            if (e != null) throw e
        }
    }
}
