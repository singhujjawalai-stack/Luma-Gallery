package com.ujjaw.lumagallery.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small stills pulled from a video at the point the user is dragging to, so the
 * seek bar can show a frame preview instead of a blind drag. Everything runs
 * on-device; nothing is uploaded.
 *
 * Frames are cached by uri + 1.5-second bucket in a small LRU, so dragging back
 * and forth over the same stretch does not re-decode the same frame.
 */
object SeekThumbCache {
    private const val MAX = 24

    // accessOrder = true: a get() makes the entry most-recently-used.
    private val map = java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true)

    @Synchronized
    fun get(uri: String, bucket: Int): Bitmap? = map["$uri#$bucket"]

    @Synchronized
    fun put(uri: String, bucket: Int, bmp: Bitmap) {
        map["$uri#$bucket"] = bmp
        while (map.size > MAX) {
            val eldest = map.entries.first().key
            map.remove(eldest)
        }
    }
}

/**
 * One frame at [positionMs], scaled down to [maxWidth] px wide. Uses the
 * nearest sync frame, which is fast to grab while scrubbing; the exact frame
 * lands when the finger lifts and playback seeks for real.
 */
suspend fun extractSeekFrame(
    context: Context,
    uri: String,
    positionMs: Long,
    maxWidth: Int = 360
): Bitmap? = withContext(Dispatchers.IO) {
    var retriever: MediaMetadataRetriever? = null
    try {
        retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, Uri.parse(uri))
        val frame = retriever.getFrameAtTime(
            positionMs.coerceAtLeast(0L) * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        ) ?: return@withContext null
        if (frame.width <= maxWidth || frame.width <= 0) {
            frame
        } else {
            val scaled = Bitmap.createScaledBitmap(
                frame,
                maxWidth,
                (frame.height * maxWidth / frame.width).coerceAtLeast(1),
                true
            )
            if (scaled !== frame) frame.recycle()
            scaled
        }
    } catch (e: Exception) {
        null
    } finally {
        try {
            retriever?.release()
        } catch (_: Exception) {
        }
    }
}
