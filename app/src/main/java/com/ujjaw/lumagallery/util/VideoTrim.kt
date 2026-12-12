package com.ujjaw.lumagallery.util

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Lossless trim: copies the compressed video and audio samples between two
 * timestamps into a new MP4. No re-encoding, so it is fast and the quality is
 * untouched. Cuts snap to the nearest keyframe before the requested start.
 */
suspend fun trimVideo(
    context: Context,
    source: Uri,
    startMs: Long,
    endMs: Long,
    output: File
): Boolean = withContext(Dispatchers.IO) {
    if (endMs <= startMs) return@withContext false
    var extractor: MediaExtractor? = null
    var muxer: MediaMuxer? = null
    try {
        extractor = MediaExtractor().apply { setDataSource(context, source, null) }
        val tracks = mutableListOf<Int>()
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                extractor.selectTrack(i)
                tracks += i
            }
        }
        if (tracks.isEmpty()) return@withContext false

        muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val trackMap = HashMap<Int, Int>()
        for (i in tracks) {
            trackMap[i] = muxer.addTrack(extractor.getTrackFormat(i))
        }
        muxer.start()

        val startUs = startMs * 1000
        val endUs = endMs * 1000
        // Start at the keyframe at or before the requested point, otherwise the
        // first frames would be undecodable.
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val buffer = ByteBuffer.allocateDirect(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val timeUs = extractor.sampleTime
            if (timeUs > endUs) break
            if (timeUs >= startUs) {
                val outTrack = trackMap[extractor.sampleTrackIndex]
                if (outTrack != null) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = timeUs - startUs
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(outTrack, buffer, info)
                }
            }
            if (!extractor.advance()) break
        }
        muxer.stop()
        true
    } catch (e: Exception) {
        runCatching { output.delete() }
        false
    } finally {
        runCatching { muxer?.release() }
        runCatching { extractor?.release() }
    }
}
