package com.oam.zenithmovies.streaming.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Stitches separated HLS video and audio segment streams into a single playable MP4
 * via Android's hardware-free [MediaExtractor] + [MediaMuxer] pipeline.
 */
object HlsMuxerHelper {

    private const val TAG = "HlsMuxerHelper"
    private const val SAMPLE_BUFFER_BYTES = 1024 * 1024 // 1 MB sample buffer

    /**
     * Concatenates segment files `[v_0..v_N]` (and optional `initFile`) into [outputFile].
     */
    fun concatenateSegments(
        initFile: File?,
        segmentFiles: List<File>,
        outputFile: File
    ): Long {
        var totalWritten = 0L
        FileOutputStream(outputFile).use { fos ->
            val buf = ByteArray(128 * 1024)
            if (initFile != null && initFile.exists() && initFile.length() > 0L) {
                initFile.inputStream().use { ins ->
                    var read: Int
                    while (ins.read(buf).also { read = it } != -1) {
                        fos.write(buf, 0, read)
                        totalWritten += read
                    }
                }
            }
            for (seg in segmentFiles) {
                if (!seg.exists() || seg.length() == 0L) continue
                seg.inputStream().use { ins ->
                    var read: Int
                    while (ins.read(buf).also { read = it } != -1) {
                        fos.write(buf, 0, read)
                        totalWritten += read
                    }
                }
            }
            fos.flush()
        }
        return totalWritten
    }

    /**
     * Muxes separate [videoInput] and optional [audioInput] media files directly into [outputPfd]
     * as an MP4 container. Returns total bytes written or `-1L` if muxing was unsupported
     * (caller can then copy the merged video stream directly).
     */
    fun muxTracksToMp4(
        videoInput: File,
        audioInput: File?,
        tempOutputFile: File,
        destinationPfd: ParcelFileDescriptor
    ): Long {
        if (!videoInput.exists() || videoInput.length() <= 0L) return -1L

        val videoExtractor = MediaExtractor()
        val audioExtractor = if (audioInput != null && audioInput.exists() && audioInput.length() > 0L) {
            MediaExtractor()
        } else {
            null
        }
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor.setDataSource(videoInput.absolutePath)

            var srcVideoTrack = -1
            var srcEmbeddedAudioTrack = -1
            var muxVideoTrack = -1
            var muxAudioTrack = -1

            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && srcVideoTrack == -1) {
                    srcVideoTrack = i
                } else if (mime.startsWith("audio/") && audioExtractor == null && srcEmbeddedAudioTrack == -1) {
                    srcEmbeddedAudioTrack = i
                }
            }

            if (srcVideoTrack == -1) {
                Log.w(TAG, "No video track found by MediaExtractor in ${videoInput.name}")
                return -1L
            }

            var extAudioTrack = -1
            if (audioExtractor != null) {
                audioExtractor.setDataSource(audioInput!!.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val mime = audioExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        extAudioTrack = i
                        break
                    }
                }
            }

            if (tempOutputFile.exists()) tempOutputFile.delete()
            muxer = MediaMuxer(tempOutputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            muxVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(srcVideoTrack))
            videoExtractor.selectTrack(srcVideoTrack)

            val activeAudioExtractor: MediaExtractor?
            val activeAudioSrcTrack: Int
            when {
                audioExtractor != null && extAudioTrack != -1 -> {
                    activeAudioExtractor = audioExtractor
                    activeAudioSrcTrack = extAudioTrack
                    muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(extAudioTrack))
                    audioExtractor.selectTrack(extAudioTrack)
                }
                srcEmbeddedAudioTrack != -1 -> {
                    activeAudioExtractor = videoExtractor
                    activeAudioSrcTrack = srcEmbeddedAudioTrack
                    muxAudioTrack = muxer.addTrack(videoExtractor.getTrackFormat(srcEmbeddedAudioTrack))
                    videoExtractor.selectTrack(srcEmbeddedAudioTrack)
                }
                else -> {
                    activeAudioExtractor = null
                    activeAudioSrcTrack = -1
                }
            }

            muxer.start()

            val buffer = ByteBuffer.allocate(SAMPLE_BUFFER_BYTES)
            val bufferInfo = MediaCodec.BufferInfo()

            // Write video (and embedded audio if sourced from videoExtractor)
            while (true) {
                val trackIdx = videoExtractor.sampleTrackIndex
                if (trackIdx < 0) break

                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break

                val pts = videoExtractor.sampleTime
                if (pts >= 0L) {
                    bufferInfo.offset = 0
                    bufferInfo.size = size
                    bufferInfo.presentationTimeUs = pts
                    @Suppress("DEPRECATION")
                    bufferInfo.flags = videoExtractor.sampleFlags

                    val destTrack = if (trackIdx == srcVideoTrack) {
                        muxVideoTrack
                    } else if (activeAudioExtractor === videoExtractor && trackIdx == activeAudioSrcTrack) {
                        muxAudioTrack
                    } else {
                        -1
                    }
                    if (destTrack != -1) {
                        muxer.writeSampleData(destTrack, buffer, bufferInfo)
                    }
                }
                videoExtractor.advance()
            }

            // Write demuxed external audio track if separate extractor was used
            if (audioExtractor != null && activeAudioExtractor === audioExtractor && muxAudioTrack != -1) {
                while (true) {
                    val size = audioExtractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val pts = audioExtractor.sampleTime
                    if (pts >= 0L) {
                        bufferInfo.offset = 0
                        bufferInfo.size = size
                        bufferInfo.presentationTimeUs = pts
                        @Suppress("DEPRECATION")
                        bufferInfo.flags = audioExtractor.sampleFlags
                        muxer.writeSampleData(muxAudioTrack, buffer, bufferInfo)
                    }
                    audioExtractor.advance()
                }
            }

            muxer.stop()
            muxer.release()
            muxer = null

            val outLen = tempOutputFile.length()
            if (outLen <= 0L) return -1L

            // Stream finalized MP4 into destination ParcelFileDescriptor via dup so caller keeps ownership
            var copied = 0L
            ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(destinationPfd.fileDescriptor)).use { destOut ->
                tempOutputFile.inputStream().use { srcIn ->
                    val copyBuf = ByteArray(256 * 1024)
                    var read: Int
                    while (srcIn.read(copyBuf).also { read = it } != -1) {
                        destOut.write(copyBuf, 0, read)
                        copied += read
                    }
                }
                destOut.flush()
            }
            Log.i(TAG, "Successfully muxed HLS video + audio into MP4 ($copied bytes)")
            copied
        } catch (e: Exception) {
            Log.w(TAG, "MediaMuxer stitching failed (${e.message}); caller will fall back to raw stream copy")
            -1L
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
            runCatching { if (tempOutputFile.exists()) tempOutputFile.delete() }
        }
    }
}
