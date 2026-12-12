package com.ujjaw.lumagallery.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.ujjaw.lumagallery.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.min

/**
 * Builds a square-ish collage from up to six photos entirely on-device.
 * Used by memories: "Collage" turns a memory into one shareable image.
 */
suspend fun buildCollage(
    context: Context,
    items: List<MediaItem>,
    cellPx: Int = 700,
    maxCells: Int = 6
): Bitmap? = withContext(Dispatchers.IO) {
    val photos = items.filter { !it.isVideo }.take(maxCells)
    if (photos.isEmpty()) return@withContext null
    val cols = when {
        photos.size <= 2 -> photos.size
        photos.size <= 4 -> 2
        else -> 3
    }
    val rows = ceil(photos.size / cols.toDouble()).toInt()
    val gap = 8
    val width = cols * cellPx + gap * (cols + 1)
    val height = rows * cellPx + gap * (rows + 1)
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    photos.forEachIndexed { index, item ->
        val src = decodeScaled(context, Uri.parse(item.uri), cellPx * 2) ?: return@forEachIndexed
        val side = min(src.width, src.height)
        val crop = runCatching {
            Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        }.getOrNull()
        if (crop != null) {
            val col = index % cols
            val row = index / cols
            val left = gap + col * (cellPx + gap)
            val top = gap + row * (cellPx + gap)
            canvas.drawBitmap(crop, null, Rect(left, top, left + cellPx, top + cellPx), paint)
            if (crop !== src) crop.recycle()
        }
        src.recycle()
    }
    out
}
