package com.ujjaw.lumagallery.util

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import com.ujjaw.lumagallery.data.MediaItem
import java.io.File

/**
 * Finds photos that look out of focus.
 *
 * A sharp photo has fast changes between neighbouring pixels; a blurry one is
 * smooth. The score is the variance of a 3x3 edge filter on a small grey copy,
 * which is cheap and good enough to sort the worst photos first.
 *
 * Scores are cached per photo (URI + file size) so a second visit is instant.
 * All of this runs on the device; no photo is uploaded.
 */
object BlurDetect {
    /** Below this score a photo is offered for review. */
    const val BLURRY = 55f

    private const val CACHE = "blur_scores.txt"
    private var memory: MutableMap<String, Float>? = null

    private fun key(uri: String, size: Long) = "$uri|$size"

    private fun load(context: Context): MutableMap<String, Float> {
        memory?.let { return it }
        val map = HashMap<String, Float>()
        runCatching {
            val file = File(context.filesDir, CACHE)
            if (file.exists()) {
                file.forEachLine { line ->
                    val parts = line.split('|')
                    if (parts.size >= 3) {
                        val score = parts.last().toFloatOrNull()
                        if (score != null) map[line.substringBeforeLast('|')] = score
                    }
                }
            }
        }
        memory = map
        return map
    }

    private fun save(context: Context, map: Map<String, Float>) {
        runCatching {
            val file = File(context.filesDir, CACHE)
            val text = map.entries.joinToString("\n") { "${it.key}|${it.value}" }
            file.writeText(text)
        }
    }

    /** Returns the photos whose score is at or below [Blurry], worst first. */
    fun find(
        context: Context,
        items: List<MediaItem>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): List<MediaItem> {
        val cache = load(context)
        val photos = items.filter { !it.isVideo }
        val dirty = ArrayList<String>()
        var done = 0
        for (item in photos) {
            val k = key(item.uri, item.size)
            if (cache.containsKey(k)) {
                done++
                continue
            }
            val score = scoreOf(context, item.uri)
            if (score != null) {
                cache[k] = score
                dirty += k
            }
            done++
            if (done % 25 == 0) onProgress(done, photos.size)
        }
        if (dirty.isNotEmpty()) {
            // Drop entries for files that are gone so the cache never grows forever.
            val live = photos.map { key(it.uri, it.size) }.toSet()
            cache.keys.retainAll(live)
            save(context, cache)
        }
        onProgress(photos.size, photos.size)
        return photos
            .mapNotNull { item -> cache[key(item.uri, item.size)]?.let { item to it } }
            .filter { it.second <= BLURRY }
            .sortedBy { it.second }
            .map { it.first }
    }

    private fun scoreOf(context: Context, uri: String): Float? {
        val bmp = decodeScaled(context, Uri.parse(uri), 256) ?: return null
        return try {
            varianceOfLaplacian(bmp)
        } finally {
            bmp.recycle()
        }
    }

    /** Variance of the Laplacian on grey pixels; low means smooth (blurred). */
    private fun varianceOfLaplacian(src: Bitmap): Float {
        val w = src.width
        val h = src.height
        if (w < 8 || h < 8) return 0f
        val grey = FloatArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                grey[y * w + x] =
                    0.299f * ((p shr 16) and 0xFF) +
                        0.587f * ((p shr 8) and 0xFF) +
                        0.114f * (p and 0xFF)
            }
        }
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val v = -4f * grey[i] + grey[i - 1] + grey[i + 1] + grey[i - w] + grey[i + w]
                sum += v
                sumSq += v * v
                n++
            }
        }
        if (n == 0) return 0f
        val mean = sum / n
        return ((sumSq / n) - mean * mean).toFloat()
    }
}
