package com.oam.zenithmovies.streaming.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.EOFException
import java.io.IOException

/**
 * Resynchronizes corrupted Matroska/MKV streams on the known invalid EBML varint failure
 * (`"No valid varint length mask found"`) by scanning ahead for the next valid Cluster
 * element instead of aborting or restarting the network stream.
 */
@OptIn(UnstableApi::class)
class RecoveringMatroskaExtractor(
    private val delegate: Extractor
) : Extractor {

    private val marker = ByteArray(5)
    private var recoveries = 0

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(output)
    }

    override fun seek(position: Long, timeUs: Long) {
        recoveries = 0
        delegate.seek(position, timeUs)
    }

    override fun release() {
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation

    @Throws(IOException::class)
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        return try {
            delegate.read(input, seekPosition)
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

        private fun malformed(cause: Exception): ParserException {
            return ParserException.createForMalformedContainer(
                "Unable to resynchronize invalid MKV element",
                cause
            )
        }
    }
}
