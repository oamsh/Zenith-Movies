package com.oam.zenithmovies.streaming.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.EOFException
import java.io.IOException
import java.math.BigInteger

/**
 * Resynchronizes corrupted Matroska/MKV streams on the known invalid EBML varint failure
 * (`"No valid varint length mask found"`) and synthesizes byte-estimated Cluster-aligned
 * seeking when an MKV omits SeekHead Cues metadata over a range-capable source.
 */
@OptIn(UnstableApi::class)
class RecoveringMatroskaExtractor(
    private val delegate: Extractor
) : Extractor {

    private val marker = ByteArray(5)
    private var recoveries = 0
    private var totalStreamLength: Long = C.LENGTH_UNSET.toLong()
    private var clusterDataStartOffset: Long = 0L
    private var estimatedDurationUs: Long = C.TIME_UNSET
    private var syntheticSeekEnabled: Boolean = false
    private var pendingClusterAlign: Boolean = false
    private var pendingClusterSeekTimeUs: Long = 0L
    private var activeInput: ExtractorInput? = null
    private var hasVideoTrack: Boolean = false
    private var activeAlignedClusterPos: Long = 0L
    private var waitingFirstPostSeekSample: Boolean = false
    private var firstPostSeekSamplePtsUs: Long = C.TIME_UNSET
    private var refineTargetTimeUs: Long = 0L
    private var refineLowPos: Long = 0L
    private var refineLowTimeUs: Long = 0L
    private var refineHighPos: Long = 0L
    private var refineHighTimeUs: Long = 0L
    private var refineAttempts: Int = 0

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(
            object : ExtractorOutput by output {
                override fun track(id: Int, type: Int): TrackOutput {
                    val downstream = output.track(id, type)
                    return when (type) {
                        C.TRACK_TYPE_VIDEO -> {
                            hasVideoTrack = true
                            TrackingTrackOutput(downstream, isVideo = true)
                        }
                        C.TRACK_TYPE_AUDIO -> TrackingTrackOutput(downstream, isVideo = false)
                        else -> downstream
                    }
                }

                override fun seekMap(seekMap: SeekMap) {
                    val observedPos = activeInput?.position ?: 0L
                    if (observedPos > 0L) {
                        clusterDataStartOffset = (observedPos - CLUSTER_HEADER_BACKTRACK_BYTES).coerceAtLeast(0L)
                    }
                    if (!seekMap.isSeekable &&
                        seekMap.durationUs > 0L &&
                        seekMap.durationUs != C.TIME_UNSET &&
                        totalStreamLength > clusterDataStartOffset
                    ) {
                        syntheticSeekEnabled = true
                        estimatedDurationUs = seekMap.durationUs
                        output.seekMap(
                            EstimatedMkvSeekMap(
                                durationUs = seekMap.durationUs,
                                dataStartOffset = clusterDataStartOffset,
                                streamLength = totalStreamLength
                            )
                        )
                    } else {
                        syntheticSeekEnabled = false
                        estimatedDurationUs = seekMap.durationUs
                        output.seekMap(seekMap)
                    }
                }
            }
        )
    }

    override fun seek(position: Long, timeUs: Long) {
        recoveries = 0
        if (syntheticSeekEnabled && position > 0L && (position > clusterDataStartOffset || timeUs > 0L)) {
            pendingClusterAlign = true
            pendingClusterSeekTimeUs = timeUs.coerceAtLeast(0L)
            activeAlignedClusterPos = position
            refineTargetTimeUs = timeUs.coerceAtLeast(0L)
            refineLowPos = clusterDataStartOffset
            refineLowTimeUs = 0L
            refineHighPos = (totalStreamLength - 1L).coerceAtLeast(clusterDataStartOffset)
            refineHighTimeUs = estimatedDurationUs.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
            refineAttempts = 0
            waitingFirstPostSeekSample = timeUs > 0L && refineHighTimeUs > 0L
            firstPostSeekSamplePtsUs = C.TIME_UNSET
        } else {
            pendingClusterAlign = false
            pendingClusterSeekTimeUs = 0L
            waitingFirstPostSeekSample = false
            firstPostSeekSamplePtsUs = C.TIME_UNSET
        }
        delegate.seek(position, timeUs)
    }

    override fun release() {
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation

    @Throws(IOException::class)
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val len = input.length
        if (len != C.LENGTH_UNSET.toLong() && len > 0L) {
            totalStreamLength = len
        }
        if (pendingClusterAlign) {
            pendingClusterAlign = false
            val aligned = alignToNextCluster(input, pendingClusterSeekTimeUs)
            if (!aligned) {
                return Extractor.RESULT_END_OF_INPUT
            }
        }
        return try {
            activeInput = input
            val readResult = delegate.read(input, seekPosition)
            if (readResult == Extractor.RESULT_CONTINUE &&
                syntheticSeekEnabled &&
                !waitingFirstPostSeekSample &&
                firstPostSeekSamplePtsUs != C.TIME_UNSET
            ) {
                val samplePtsUs = firstPostSeekSamplePtsUs
                firstPostSeekSamplePtsUs = C.TIME_UNSET
                val refinedPos = computeRefinedSeekPosition(samplePtsUs)
                if (refinedPos != null) {
                    pendingClusterAlign = true
                    pendingClusterSeekTimeUs = refineTargetTimeUs
                    waitingFirstPostSeekSample = true
                    seekPosition.position = refinedPos
                    delegate.seek(refinedPos, refineTargetTimeUs)
                    return Extractor.RESULT_SEEK
                }
            }
            readResult
        } catch (error: IllegalStateException) {
            if (error.message != VARINT_ERROR_MESSAGE) throw error
            if (++recoveries > MAX_RECOVERIES) throw malformed(error)

            for (scanned in 0 until MAX_SCAN_BYTES) {
                input.resetPeekPosition()
                if (!input.peekFully(marker, 0, 1, true)) {
                    runCatching { Log.w(TAG, "Reached EOF after invalid MKV marker") }
                    return Extractor.RESULT_END_OF_INPUT
                }
                if ((marker[0].toInt() and 0xFF) == 0x1F) {
                    val hasClusterHeader = try {
                        input.peekFully(marker, 1, 4, true)
                    } catch (_: EOFException) {
                        false
                    }
                    if (hasClusterHeader &&
                        (marker[1].toInt() and 0xFF) == 0x43 &&
                        (marker[2].toInt() and 0xFF) == 0xB6 &&
                        (marker[3].toInt() and 0xFF) == 0x75 &&
                        marker[4] != 0.toByte()
                    ) {
                        input.resetPeekPosition()
                        delegate.seek(input.position, 0)
                        runCatching { Log.w(TAG, "Resynchronized MKV at ${input.position}") }
                        return Extractor.RESULT_CONTINUE
                    }
                }
                input.resetPeekPosition()
                try {
                    input.skipFully(1)
                } catch (_: EOFException) {
                    return Extractor.RESULT_END_OF_INPUT
                }
            }
            throw malformed(error)
        } finally {
            activeInput = null
        }
    }

    @Throws(IOException::class)
    private fun alignToNextCluster(input: ExtractorInput, seekTimeUs: Long): Boolean {
        val chunk = ByteArray(SCAN_CHUNK_BYTES)
        var scannedTotal = 0
        while (scannedTotal < MAX_CLUSTER_SEEK_SCAN_BYTES) {
            input.resetPeekPosition()
            var filled = 0
            var hitEof = false
            while (filled < chunk.size) {
                val readCount = input.peek(chunk, filled, chunk.size - filled)
                if (readCount == C.RESULT_END_OF_INPUT) {
                    hitEof = true
                    break
                }
                if (readCount <= 0) break
                filled += readCount
            }
            if (filled < MIN_CLUSTER_TIME_HEADER_BYTES) {
                return false
            }

            val searchEnd = if (hitEof) {
                filled - MIN_CLUSTER_TIME_HEADER_BYTES
            } else {
                (filled - MAX_CLUSTER_HEADER_BYTES).coerceAtLeast(0)
            }
            for (i in 0..searchEnd) {
                if (isValidClusterWithTimecode(chunk, i, filled)) {
                    input.resetPeekPosition()
                    if (i > 0) {
                        input.skipFully(i)
                    }
                    activeAlignedClusterPos = input.position
                    delegate.seek(input.position, seekTimeUs)
                    runCatching {
                        Log.d(TAG, "Aligned synthetic MKV seek to Cluster at ${input.position} (timeUs=$seekTimeUs)")
                    }
                    return true
                }
            }

            if (hitEof) {
                return false
            }
            val advance = (filled - MAX_CLUSTER_HEADER_BYTES).coerceAtLeast(1)
            input.resetPeekPosition()
            try {
                input.skipFully(advance)
            } catch (_: EOFException) {
                return false
            }
            scannedTotal += advance
        }
        runCatching {
            Log.w(TAG, "Exceeded ${MAX_CLUSTER_SEEK_SCAN_BYTES / (1024 * 1024)}MB scanning for MKV Cluster after seek")
        }
        return true
    }

    private fun computeRefinedSeekPosition(samplePtsUs: Long): Long? {
        if (refineAttempts >= MAX_REFINE_ATTEMPTS ||
            refineHighTimeUs <= refineLowTimeUs
        ) {
            return null
        }
        val driftUs = refineTargetTimeUs - samplePtsUs
        if (driftUs in -LATE_DRIFT_THRESHOLD_US..EARLY_DRIFT_THRESHOLD_US) {
            return null
        }

        val currentPos = activeAlignedClusterPos
        if (samplePtsUs < refineTargetTimeUs) {
            if (currentPos >= refineLowPos && samplePtsUs > refineLowTimeUs && samplePtsUs < refineHighTimeUs) {
                refineLowPos = currentPos
                refineLowTimeUs = samplePtsUs
            }
        } else {
            if (currentPos <= refineHighPos && samplePtsUs > refineLowTimeUs && samplePtsUs < refineHighTimeUs) {
                refineHighPos = currentPos
                refineHighTimeUs = samplePtsUs
            }
        }

        val spanPos = refineHighPos - refineLowPos
        val spanTimeUs = refineHighTimeUs - refineLowTimeUs
        if (spanPos <= MIN_REFINE_STEP_BYTES * 2L || spanTimeUs <= 0L) {
            return null
        }

        val aimTimeUs = (refineTargetTimeUs - SEEK_AIM_LEAD_US)
            .coerceIn(refineLowTimeUs, refineHighTimeUs)
        val offset = BigInteger.valueOf(spanPos)
            .multiply(BigInteger.valueOf(aimTimeUs - refineLowTimeUs))
            .divide(BigInteger.valueOf(spanTimeUs))
            .toLong()
        val candidate = (refineLowPos + offset).coerceIn(
            refineLowPos + MIN_REFINE_STEP_BYTES,
            refineHighPos - MIN_REFINE_STEP_BYTES
        )
        if (kotlin.math.abs(candidate - currentPos) < MIN_REFINE_STEP_BYTES) {
            return null
        }
        refineAttempts++
        runCatching {
            Log.d(
                TAG,
                "Refining VBR MKV seek hop=$refineAttempts: observed=${samplePtsUs / 1000}ms " +
                    "target=${refineTargetTimeUs / 1000}ms nextPos=$candidate"
            )
        }
        return candidate
    }

    private inner class TrackingTrackOutput(
        private val delegateTrack: TrackOutput,
        private val isVideo: Boolean
    ) : TrackOutput by delegateTrack {
        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?
        ) {
            if (waitingFirstPostSeekSample &&
                (isVideo || !hasVideoTrack) &&
                timeUs >= 0L &&
                timeUs != C.TIME_UNSET
            ) {
                firstPostSeekSamplePtsUs = timeUs
                waitingFirstPostSeekSample = false
            }
            delegateTrack.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }
    }

    /**
     * Synthesizes seek points linearly over a Matroska payload when the file omits Cues from SeekHead.
     */
    internal class EstimatedMkvSeekMap(
        private val durationUs: Long,
        private val dataStartOffset: Long,
        private val streamLength: Long
    ) : SeekMap {
        override fun isSeekable(): Boolean = true
        override fun getDurationUs(): Long = durationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val safeStart = dataStartOffset.coerceAtLeast(0L)
            if (durationUs <= 0L || streamLength <= safeStart) {
                return SeekMap.SeekPoints(SeekPoint(0L, safeStart))
            }
            val clampedTimeUs = timeUs.coerceIn(0L, durationUs)
            val maxOffset = (streamLength - 1L).coerceAtLeast(safeStart)
            val payloadBytes = (maxOffset - safeStart).coerceAtLeast(0L)
            val estimatedOffset = if (clampedTimeUs == 0L || payloadBytes == 0L) {
                safeStart
            } else {
                safeStart + BigInteger.valueOf(payloadBytes)
                    .multiply(BigInteger.valueOf(clampedTimeUs))
                    .divide(BigInteger.valueOf(durationUs))
                    .toLong()
            }.coerceIn(safeStart, maxOffset)
            return SeekMap.SeekPoints(SeekPoint(clampedTimeUs, estimatedOffset))
        }
    }

    class Factory(
        private val delegate: ExtractorsFactory = DefaultExtractorsFactory()
    ) : ExtractorsFactory {

        override fun setSubtitleParserFactory(
            subtitleParserFactory: SubtitleParser.Factory
        ): ExtractorsFactory {
            delegate.setSubtitleParserFactory(subtitleParserFactory)
            return this
        }

        @Deprecated("Deprecated in Media3")
        override fun experimentalSetTextTrackTranscodingEnabled(
            textTrackTranscodingEnabled: Boolean
        ): ExtractorsFactory {
            delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
            return this
        }

        override fun createExtractors(): Array<Extractor> = wrap(delegate.createExtractors())

        override fun createExtractors(
            uri: Uri,
            responseHeaders: Map<String, List<String>>
        ): Array<Extractor> = wrap(delegate.createExtractors(uri, responseHeaders))

        private fun wrap(extractors: Array<Extractor>): Array<Extractor> {
            for (i in extractors.indices) {
                if (extractors[i] is MatroskaExtractor) {
                    extractors[i] = RecoveringMatroskaExtractor(extractors[i])
                }
            }
            return extractors
        }
    }

    companion object {
        private const val TAG = "RecoveringMkvExtractor"
        internal const val VARINT_ERROR_MESSAGE = "No valid varint length mask found"
        internal const val MAX_SCAN_BYTES = 1024 * 1024
        internal const val MAX_RECOVERIES = 8
        internal const val MAX_CLUSTER_SEEK_SCAN_BYTES = 24 * 1024 * 1024
        private const val SCAN_CHUNK_BYTES = 16 * 1024
        private const val CLUSTER_HEADER_BACKTRACK_BYTES = 16L
        private const val MIN_CLUSTER_TIME_HEADER_BYTES = 7
        private const val MAX_CLUSTER_HEADER_BYTES = 14
        internal const val EARLY_DRIFT_THRESHOLD_US = 35_000_000L
        internal const val LATE_DRIFT_THRESHOLD_US = 60_000_000L
        private const val SEEK_AIM_LEAD_US = 6_000_000L
        internal const val MIN_REFINE_STEP_BYTES = 256 * 1024L
        internal const val MAX_REFINE_ATTEMPTS = 3

        internal fun isValidClusterWithTimecode(buffer: ByteArray, offset: Int, limit: Int): Boolean {
            if (offset + MIN_CLUSTER_TIME_HEADER_BYTES > limit) return false
            if ((buffer[offset].toInt() and 0xFF) != 0x1F ||
                (buffer[offset + 1].toInt() and 0xFF) != 0x43 ||
                (buffer[offset + 2].toInt() and 0xFF) != 0xB6 ||
                (buffer[offset + 3].toInt() and 0xFF) != 0x75
            ) {
                return false
            }
            val firstVint = buffer[offset + 4].toInt() and 0xFF
            if (firstVint == 0) return false
            var mask = 0x80
            var vintLength = 1
            while (vintLength <= 8 && (firstVint and mask) == 0) {
                mask = mask ushr 1
                vintLength++
            }
            if (vintLength > 8) return false
            val childStart = offset + 4 + vintLength
            if (childStart + 2 > limit) return false
            if ((buffer[childStart].toInt() and 0xFF) != 0xE7) return false
            val timecodeSize = buffer[childStart + 1].toInt() and 0xFF
            return timecodeSize in 0x81..0x88
        }

        private fun malformed(cause: Exception): ParserException {
            return ParserException.createForMalformedContainer(
                "Unable to resynchronize invalid MKV element",
                cause
            )
        }
    }
}
