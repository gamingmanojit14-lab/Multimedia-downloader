package com.example.domain.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class LocalMediaProbe(
    val width: Int?,
    val height: Int?,
    val durationSeconds: Long?,
    val videoCodec: String?,
    val audioCodec: String?,
    val fps: Int?
)

object MediaMuxerProcessor {

    suspend fun probeLocalFile(file: File): LocalMediaProbe = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext LocalMediaProbe(null, null, null, null, null, null)
        var width: Int? = null
        var height: Int? = null
        var durationSeconds: Long? = null
        var videoCodec: String? = null
        var audioCodec: String? = null
        var fps: Int? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            durationSeconds = durMs?.div(1000L)
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoCodec = mapMimeToCodec(mime)
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = format.getInteger(MediaFormat.KEY_FRAME_RATE)
                    }
                    if (width == null && format.containsKey(MediaFormat.KEY_WIDTH)) {
                        width = format.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (height == null && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                } else if (mime.startsWith("audio/")) {
                    audioCodec = mapMimeToCodec(mime)
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { extractor.release() }
        }

        LocalMediaProbe(width, height, durationSeconds, videoCodec, audioCodec, fps)
    }

    /**
     * Merges separate video and audio files (e.g., adaptive DASH/HLS streams) into a single MP4
     * using Android's built-in MediaExtractor + MediaMuxer without requiring external binaries.
     */
    suspend fun mergeVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val videoExtractor = MediaExtractor()
            val audioExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null

            try {
                videoExtractor.setDataSource(videoFile.absolutePath)
                audioExtractor.setDataSource(audioFile.absolutePath)

                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                var videoTrackIdx = -1
                var muxerVideoTrack = -1
                for (i in 0 until videoExtractor.trackCount) {
                    val fmt = videoExtractor.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                        videoTrackIdx = i
                        muxerVideoTrack = muxer.addTrack(fmt)
                        break
                    }
                }

                var audioTrackIdx = -1
                var muxerAudioTrack = -1
                for (i in 0 until audioExtractor.trackCount) {
                    val fmt = audioExtractor.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        audioTrackIdx = i
                        muxerAudioTrack = muxer.addTrack(fmt)
                        break
                    }
                }

                if (videoTrackIdx == -1 && audioTrackIdx == -1) {
                    throw IllegalStateException("No compatible video or audio tracks found to merge.")
                }

                muxer.start()
                val buffer = ByteBuffer.allocate(1024 * 512)
                val bufferInfo = MediaCodec.BufferInfo()

                if (videoTrackIdx != -1) {
                    videoExtractor.selectTrack(videoTrackIdx)
                    while (true) {
                        val size = videoExtractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        bufferInfo.offset = 0
                        bufferInfo.size = size
                        bufferInfo.presentationTimeUs = videoExtractor.sampleTime
                        bufferInfo.flags = videoExtractor.sampleFlags
                        muxer.writeSampleData(muxerVideoTrack, buffer, bufferInfo)
                        videoExtractor.advance()
                    }
                }

                if (audioTrackIdx != -1) {
                    audioExtractor.selectTrack(audioTrackIdx)
                    while (true) {
                        val size = audioExtractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        bufferInfo.offset = 0
                        bufferInfo.size = size
                        bufferInfo.presentationTimeUs = audioExtractor.sampleTime
                        bufferInfo.flags = audioExtractor.sampleFlags
                        muxer.writeSampleData(muxerAudioTrack, buffer, bufferInfo)
                        audioExtractor.advance()
                    }
                }

                outputFile
            } finally {
                runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                runCatching { videoExtractor.release() }
                runCatching { audioExtractor.release() }
            }
        }
    }

    private fun mapMimeToCodec(mime: String): String = when {
        mime.contains("avc", true) -> "H.264"
        mime.contains("hevc", true) -> "H.265/HEVC"
        mime.contains("av01", true) -> "AV1"
        mime.contains("vp9", true) -> "VP9"
        mime.contains("mp4a", true) -> "AAC"
        mime.contains("opus", true) -> "Opus"
        mime.contains("flac", true) -> "FLAC"
        mime.contains("mpeg", true) -> "MP3"
        else -> mime.substringAfter("/")
    }
}
