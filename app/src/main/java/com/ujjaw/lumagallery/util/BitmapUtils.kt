package com.ujjaw.lumagallery.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@Suppress("DEPRECATION")
private fun readExifOrientation(context: Context, uri: Uri): Int = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        android.media.ExifInterface(input).getAttributeInt(
            android.media.ExifInterface.TAG_ORIENTATION,
            android.media.ExifInterface.ORIENTATION_NORMAL
        )
    } ?: android.media.ExifInterface.ORIENTATION_NORMAL
} catch (e: Exception) {
    android.media.ExifInterface.ORIENTATION_NORMAL
}

/**
 * Applies the EXIF orientation so decoded pixels are upright.
 *
 * Face boxes are stored as fractions of the decoded bitmap, and detection runs
 * on the same decode path, so rotating here keeps every crop aligned — it also
 * fixes covers and thumbnails that used to come out sideways for photos whose
 * orientation only lives in EXIF.
 */
private fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
    val m = Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
            m.setRotate(90f); m.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
            m.setRotate(-90f); m.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
        else -> return src
    }
    return try {
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        out
    } catch (e: Exception) {
        src
    }
}

fun decodeScaled(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = context.contentResolver.openInputStream(uri) ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxSide / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decodeStream = context.contentResolver.openInputStream(uri) ?: return null
        val decoded = decodeStream.use { BitmapFactory.decodeStream(it, null, opts) }
        if (decoded == null) null
        else applyExifOrientation(decoded, readExifOrientation(context, uri))
    } catch (e: Exception) {
        null
    }
}

fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
    val d = ((degrees % 360f) + 360f) % 360f
    if (d == 0f) return src
    val m = Matrix().apply { postRotate(d) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}

/** Decodes a plain file path, scaled so its longest side is at most [maxDim]. */
fun decodeFileScaled(path: String, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxSide / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, opts)
    } catch (e: Exception) {
        null
    }
}

/** Centre square crop of [src], scaled down to [side] px when larger. */
fun centerSquareCrop(src: Bitmap, side: Int): Bitmap {
    val m = min(src.width, src.height)
    val x = (src.width - m) / 2
    val y = (src.height - m) / 2
    val cropped = if (x == 0 && y == 0 && m == src.width && m == src.height) src
        else Bitmap.createBitmap(src, x, y, m, m)
    if (cropped == src) return src
    return if (m > side) {
        val scaled = Bitmap.createScaledBitmap(cropped, side, side, true)
        cropped.recycle()
        scaled
    } else cropped
}

/** 8x8 average hash of a bitmap (perceptual fingerprint). Returns 0 if unreadable. */
fun averageHash(src: Bitmap): Long {
    if (src.isRecycled) return 0L
    val tiny = try {
        if (src.width == 8 && src.height == 8) src
        else Bitmap.createScaledBitmap(src, 8, 8, true)
    } catch (e: Exception) {
        return 0L
    }
    val pixels = IntArray(64)
    try {
        tiny.getPixels(pixels, 0, 8, 0, 0, 8, 8)
    } catch (e: Exception) {
        return 0L
    }
    var avg = 0.0
    val lum = DoubleArray(64)
    for (i in 0 until 64) {
        val p = pixels[i]
        val l = 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
        lum[i] = l
        avg += l
    }
    avg /= 64.0
    var bits = 0L
    for (i in 0 until 64) {
        if (lum[i] > avg) bits = bits or (1L shl i)
    }
    return bits
}

fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

// ---------------------------------------------------------------------------
// Face fingerprints
// ---------------------------------------------------------------------------

private const val FACE_SIZE = 96
private const val HASH_SIDE = 32

private val DCT_COS: Array<FloatArray> = Array(8) { u ->
    FloatArray(HASH_SIDE) { x -> cos(((2 * x + 1) * u * PI) / (2.0 * HASH_SIDE)).toFloat() }
}

/**
 * Fingerprint of a face, designed to survive lighting, scale, rotation and
 * expression changes:
 *
 *  1. Rotate the photo so the eyes are level (ML Kit eye landmarks).
 *  2. Scale it so the eye distance is constant and crop a square around the face.
 *  3. Compute a low-frequency DCT hash (perceptual hash) of that canonical crop.
 *
 * Returns 0 when the face cannot be read. Everything runs on-device.
 */
fun faceHash(src: Bitmap, face: Face): Long {
    if (src.isRecycled) return 0L
    val left = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
    val right = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
    val bb = face.boundingBox

    val crop = try {
        if (left != null && right != null) {
            val dx = right.x - left.x
            val dy = right.y - left.y
            val eyeDist = sqrt(dx * dx + dy * dy)
            if (eyeDist >= 10f) {
                canonicalCrop(src, left.x, left.y, right.x, right.y, eyeDist)
            } else {
                bboxCrop(src, bb.left, bb.top, bb.width(), bb.height())
            }
        } else {
            bboxCrop(src, bb.left, bb.top, bb.width(), bb.height())
        }
    } catch (e: Exception) {
        null
    } ?: return 0L

    return try {
        dctHash(crop)
    } catch (e: Exception) {
        0L
    } finally {
        if (crop !== src && !crop.isRecycled) crop.recycle()
    }
}

/** Eye-level, scale-normalised square crop of the face. */
private fun canonicalCrop(
    src: Bitmap,
    lx: Float,
    ly: Float,
    rx: Float,
    ry: Float,
    eyeDist: Float
): Bitmap {
    val angle = Math.toDegrees(atan2((ry - ly).toDouble(), (rx - lx).toDouble())).toFloat()
    val midX = (lx + rx) / 2f
    val midY = (ly + ry) / 2f
    // A face is roughly 2.6 eye-widths wide; eyes sit ~40% down the face.
    val side = eyeDist * 2.6f
    val cx = midX
    val cy = midY + eyeDist * 0.55f

    val out = Bitmap.createBitmap(FACE_SIZE, FACE_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    val scale = FACE_SIZE / side
    canvas.translate(FACE_SIZE / 2f, FACE_SIZE / 2f)
    canvas.rotate(-angle)
    canvas.scale(scale, scale)
    canvas.translate(-cx, -cy)
    canvas.drawBitmap(src, 0f, 0f, paint)
    return out
}

private fun bboxCrop(src: Bitmap, leftF: Int, topF: Int, wF: Int, hF: Int): Bitmap {
    val l = leftF.coerceIn(0, src.width - 1)
    val t = topF.coerceIn(0, src.height - 1)
    val w = wF.coerceAtMost(src.width - l).coerceAtLeast(1)
    val h = hF.coerceAtMost(src.height - t).coerceAtLeast(1)
    return Bitmap.createBitmap(src, l, t, w, h)
}

/** 64-bit DCT perceptual hash (uses the 8x8 lowest frequencies, DC excluded). */
private fun dctHash(src: Bitmap): Long {
    if (src.isRecycled) return 0L
    val small = if (src.width == HASH_SIDE && src.height == HASH_SIDE) src
    else Bitmap.createScaledBitmap(src, HASH_SIDE, HASH_SIDE, true)
    try {
        val px = IntArray(HASH_SIDE * HASH_SIDE)
        try {
            small.getPixels(px, 0, HASH_SIDE, 0, 0, HASH_SIDE, HASH_SIDE)
        } catch (e: Exception) {
            return 0L
        }
        val lum = FloatArray(HASH_SIDE * HASH_SIDE)
        for (i in lum.indices) {
            val p = px[i]
            lum[i] = 0.299f * ((p shr 16) and 0xFF) +
                0.587f * ((p shr 8) and 0xFF) +
                0.114f * (p and 0xFF)
        }

        val coeffs = FloatArray(64)
        for (v in 0 until 8) {
            for (u in 0 until 8) {
                var sum = 0f
                for (y in 0 until HASH_SIDE) {
                    val cy = DCT_COS[v][y]
                    if (cy == 0f) continue
                    var row = 0f
                    for (x in 0 until HASH_SIDE) row += lum[y * HASH_SIDE + x] * DCT_COS[u][x]
                    sum += row * cy
                }
                coeffs[v * 8 + u] = sum
            }
        }

        val median = coeffs.copyOfRange(1, 64).sortedArray()[31]
        var bits = 0L
        var bit = 0
        for (i in 1 until 64) {
            if (coeffs[i] > median) bits = bits or (1L shl bit)
            bit++
        }
        return bits
    } finally {
        if (small !== src && !small.isRecycled) small.recycle()
    }
}
