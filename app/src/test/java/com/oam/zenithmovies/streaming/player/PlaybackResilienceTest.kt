package com.oam.zenithmovies.streaming.player

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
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
        assertEquals(2, RangeFallbackPolicy.maxBounded403Retries("https://purple-fire-deb1.maxifi91007948.workers.dev/file.mkv"))
        assertEquals(0, RangeFallbackPolicy.maxBounded403Retries("https://pixeldrain.dev/api/file/abc?download"))
    }

    @Test
    fun rangeFallbackRetriesTransient403TokenRotationOnWorkersDevBoundedChunks() {
        val workerUrl = "https://files.sacow27583.workers.dev/hash::sig/123/test-retry.mkv"
        val regularUrl = "https://cdn.example.com/movie.mkv"
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        val dummySpec = unsafe.allocateInstance(DataSpec::class.java) as DataSpec

        // Succeeds on 3rd attempt (after 2 transient 403s on *.workers.dev)
        var workerAttempts = 0
        var workerCloses = 0
        RangeFallbackPolicy.openBoundedWithRetries(
            targetUrl = workerUrl,
            openAttempt = {
                workerAttempts++
                if (workerAttempts <= 2) {
                    throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                        403,
                        "Forbidden",
                        null,
                        emptyMap(),
                        dummySpec,
                        ByteArray(0)
                    )
                }
            },
            closeAttempt = { workerCloses++ }
        )
        assertEquals(3, workerAttempts)
        assertEquals(2, workerCloses)

        // Fails after exhausting 2 retries (3 total attempts) if every backend token returns 403
        var exhaustedAttempts = 0
        var threw = false
        try {
            RangeFallbackPolicy.openBoundedWithRetries(
                targetUrl = workerUrl,
                openAttempt = {
                    exhaustedAttempts++
                    throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                        403,
                        "Forbidden",
                        null,
                        emptyMap(),
                        dummySpec,
                        ByteArray(0)
                    )
                },
                closeAttempt = {}
            )
        } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
            threw = e.responseCode == 403
        }
        assertTrue(threw)
        assertEquals(3, exhaustedAttempts)

        // Non-worker hosts do not retry bounded 403s
        var regularAttempts = 0
        var regularThrew = false
        try {
            RangeFallbackPolicy.openBoundedWithRetries(
                targetUrl = regularUrl,
                openAttempt = {
                    regularAttempts++
                    throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                        403,
                        "Forbidden",
                        null,
                        emptyMap(),
                        dummySpec,
                        ByteArray(0)
                    )
                },
                closeAttempt = {}
            )
        } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
            regularThrew = e.responseCode == 403
        }
        assertTrue(regularThrew)
        assertEquals(1, regularAttempts)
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

    @Test
    fun recoveringMatroskaExtractorSynthesizesSeekMapAndAlignsSeekToClusterTimecode() {
        val streamBytes = byteArrayOf(
            // Fake header bytes 0..19 (Cluster #1 at offset 20)
            0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            // Byte 20: Cluster #1
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x8A.toByte(), 0xE7.toByte(), 0x81.toByte(), 0x00,
            // False cluster inside video payload at offset 28 (missing Timecode 0xE7)
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x85.toByte(), 0xA3.toByte(), 0x11, 0x22,
            // Mid-cluster compressed payload noise
            0x01, 0x02, 0x03, 0x04, 0x05,
            // Byte 41: True Cluster #2 with Timecode element (0xE7 0x82 ...)
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x90.toByte(), 0xE7.toByte(), 0x82.toByte(), 0x03, 0xE8.toByte(),
            0xA3.toByte(), 0x01
        )
        var capturedSeekMap: SeekMap? = null
        var delegateSeekPos = -1L
        var delegateSeekTimeUs = -1L
        var observedReadStartPos = -1L
        var outputRef: ExtractorOutput? = null

        val delegate = object : Extractor {
            override fun sniff(input: ExtractorInput) = true
            override fun init(output: ExtractorOutput) {
                outputRef = output
            }
            override fun seek(position: Long, timeUs: Long) {
                delegateSeekPos = position
                delegateSeekTimeUs = timeUs
            }
            override fun release() {}
            override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
                observedReadStartPos = input.position
                if (capturedSeekMap == null) {
                    input.skipFully(25) // advance past Cluster #1 header
                    outputRef?.seekMap(SeekMap.Unseekable(10_000_000L))
                }
                return Extractor.RESULT_CONTINUE
            }
        }

        val recovering = RecoveringMatroskaExtractor(delegate)
        recovering.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput {
                throw UnsupportedOperationException()
            }
            override fun endTracks() {}
            override fun seekMap(seekMap: SeekMap) {
                capturedSeekMap = seekMap
            }
        })

        // Initial read emits synthetic seekable SeekMap
        val initialInput = ByteArrayExtractorInput(streamBytes)
        recovering.read(initialInput, PositionHolder())

        val seekMap = capturedSeekMap
        assertNotNull(seekMap)
        assertTrue(seekMap!!.isSeekable)
        assertEquals(10_000_000L, seekMap.durationUs)
        val midpoint = seekMap.getSeekPoints(5_000_000L).first
        assertTrue(midpoint.position in 9L until streamBytes.size.toLong())

        // Simulate player seeking to byte offset 26 (mid-payload before Cluster #2 at byte 41)
        val seekInput = ByteArrayExtractorInput(streamBytes)
        seekInput.skipFully(26)
        recovering.seek(26L, 5_000_000L)
        recovering.read(seekInput, PositionHolder())

        assertEquals(41L, delegateSeekPos)
        assertEquals(5_000_000L, delegateSeekTimeUs)
        assertEquals(41L, observedReadStartPos)
    }

    @Test
    fun estimatedMkvSeekMapScalesLargeMultiGigabyteStreamsWithoutOverflow() {
        val sizeBytes = 18_000_000_000L // ~18 GB 4K MKV
        val durationUs = 8_839_000_000L // ~147 min
        val map = RecoveringMatroskaExtractor.EstimatedMkvSeekMap(
            durationUs = durationUs,
            dataStartOffset = 4096L,
            streamLength = sizeBytes
        )
        assertTrue(map.isSeekable)
        val start = map.getSeekPoints(0L).first
        assertEquals(4096L, start.position)
        val half = map.getSeekPoints(durationUs / 2L).first
        assertTrue(half.position in 8_900_000_000L..9_100_000_000L)
        val end = map.getSeekPoints(durationUs * 2L).first
        assertEquals(sizeBytes - 1L, end.position)
    }

    @Test
    fun recoveringMatroskaExtractorRefinesVbrSeekWithResultSeek() {
        val totalLen = 20_000_000L
        val durationUs = 1_000_000_000L // 1000s
        val initialSeekPos = 10_000_000L // 50% byte offset
        val targetSeekTimeUs = 500_000_000L // 500s
        val earlyPtsUs = 200_000_000L // VBR landing is 300s earlier than target -> must refine forward
        val clusterHeader = byteArrayOf(
            0x1F, 0x43, 0xB6.toByte(), 0x75, 0x90.toByte(), 0xE7.toByte(), 0x82.toByte(), 0x00, 0x01
        )
        var videoTrack: TrackOutput? = null
        var outputRef: ExtractorOutput? = null
        var firstReadDone = false

        val delegate = object : Extractor {
            override fun sniff(input: ExtractorInput) = true
            override fun init(output: ExtractorOutput) {
                outputRef = output
                videoTrack = output.track(1, C.TRACK_TYPE_VIDEO)
            }
            override fun seek(position: Long, timeUs: Long) {}
            override fun release() {}
            override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
                if (!firstReadDone) {
                    firstReadDone = true
                    input.skipFully(64)
                    outputRef?.seekMap(SeekMap.Unseekable(durationUs))
                    return Extractor.RESULT_CONTINUE
                }
                videoTrack?.sampleMetadata(earlyPtsUs, 0, 100, 0, null)
                return Extractor.RESULT_CONTINUE
            }
        }

        val recovering = RecoveringMatroskaExtractor(delegate)
        recovering.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = DiscardingTrackOutput()
            override fun endTracks() {}
            override fun seekMap(seekMap: SeekMap) {}
        })

        // Initial read emits Unseekable -> enables synthetic seeking
        recovering.read(SparseExtractorInput(totalLen, 0L, clusterHeader, clusterHeaderAt = 64L), PositionHolder())

        // Simulate seek to 500s at 10MB where observed PTS is 200s -> expects RESULT_SEEK forward toward ~13.7MB
        val positionHolder = PositionHolder()
        recovering.seek(initialSeekPos, targetSeekTimeUs)
        val result = recovering.read(
            SparseExtractorInput(totalLen, initialSeekPos, clusterHeader, clusterHeaderAt = initialSeekPos + 10L),
            positionHolder
        )

        assertEquals(Extractor.RESULT_SEEK, result)
        assertTrue(
            "Expected refined position > initialSeekPos ($initialSeekPos), got ${positionHolder.position}",
            positionHolder.position > initialSeekPos + 2_000_000L
        )
        assertTrue(positionHolder.position < totalLen - RecoveringMatroskaExtractor.MIN_REFINE_STEP_BYTES)
    }

    @Test
    fun cookieMergeAndHlsSanityProtectHdPlaybackCookies() {
        com.oam.zenithmovies.core.network.CookieSyncManager.clearAll()
        com.oam.zenithmovies.core.network.CookieSyncManager.setCookie("https://net89.cc/mobile/hls/82647423.m3u8", "cf_clearance=cf_ok; Path=/")
        com.oam.zenithmovies.core.network.CookieSyncManager.setCookie("https://net89.cc/mobile/hls/82647423.m3u8", "t_hash_t=old_tok; Path=/")

        val merged = com.oam.zenithmovies.core.network.CookieSyncManager.mergeCookieHeaders(
            url = "https://net89.cc/mobile/hls/82647423.m3u8?q=1080p",
            suppliedCookie = "t_hash_t=fresh_tok; hd=on; ext_name=abc; ott=nf"
        ).orEmpty()
        assertTrue(merged.contains("cf_clearance=cf_ok"))
        assertTrue(merged.contains("t_hash_t=fresh_tok"))
        assertFalse(merged.contains("t_hash_t=old_tok"))
        assertTrue(merged.contains("hd=on"))

        val audioOnly1080 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="eng",NAME="English",URI="https://cdn.test/a/1.m3u8"
        """.trimIndent()
        assertTrue(com.oam.zenithmovies.streaming.engine.StreamFastArbiter.isUnplayableHlsSample(audioOnly1080))

        val valid1080 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="eng",NAME="English",URI="https://cdn.test/a/1.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000002,RESOLUTION=1920x1080
            https://cdn.test/1080p.m3u8
        """.trimIndent()
        assertFalse(com.oam.zenithmovies.streaming.engine.StreamFastArbiter.isUnplayableHlsSample(valid1080))
    }

    private class SparseExtractorInput(
        private val totalLength: Long,
        initialPos: Long,
        private val clusterHeader: ByteArray,
        private val clusterHeaderAt: Long
    ) : ExtractorInput {
        private var pos = initialPos
        private var peekPos = initialPos

        private fun byteAt(index: Long): Byte {
            val rel = (index - clusterHeaderAt).toInt()
            return if (rel in clusterHeader.indices) clusterHeader[rel] else 0x11
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= totalLength) return C.RESULT_END_OF_INPUT
            val n = min(length.toLong(), totalLength - pos).toInt()
            for (i in 0 until n) buffer[offset + i] = byteAt(pos + i)
            pos += n
            peekPos = pos
            return n
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (pos + length > totalLength) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            for (i in 0 until length) target[offset + i] = byteAt(pos + i)
            pos += length
            peekPos = pos
            return true
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int) {
            readFully(target, offset, length, false)
        }

        override fun skip(length: Int): Int {
            if (pos >= totalLength) return C.RESULT_END_OF_INPUT
            val n = min(length.toLong(), totalLength - pos).toInt()
            pos += n
            peekPos = pos
            return n
        }

        override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean {
            if (pos + length > totalLength) {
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
            if (peekPos >= totalLength) return C.RESULT_END_OF_INPUT
            val n = min(length.toLong(), totalLength - peekPos).toInt()
            for (i in 0 until n) target[offset + i] = byteAt(peekPos + i)
            peekPos += n
            return n
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPos + length > totalLength) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            for (i in 0 until length) target[offset + i] = byteAt(peekPos + i)
            peekPos += length
            return true
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int) {
            peekFully(target, offset, length, false)
        }

        override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPos + length > totalLength) {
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

        override fun getPeekPosition(): Long = peekPos
        override fun getPosition(): Long = pos
        override fun getLength(): Long = totalLength
        override fun <E : Throwable?> setRetryPosition(position: Long, e: E) {
            if (e != null) throw e
        }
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
