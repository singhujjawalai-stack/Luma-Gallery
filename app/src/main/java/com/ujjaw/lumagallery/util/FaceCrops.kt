package com.ujjaw.lumagallery.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Small saved face crops, one JPEG per face row, under `filesDir/face_crops`.
 *
 * The merge picker, the People grid and the person pages all show the same
 * face. Decoding a whole photo just to cut out a 70dp face is the slow path,
 * so the first time a crop is decoded it is written here at 256px and every
 * later screen reads the small file. Files are named by face id plus a hash
 * of the face box, so a face that moves after a re-scan never reuses a stale
 * crop.
 *
 * A group's saved custom cover (`person_avatars`) always wins over these
 * automatic crops — see `FaceAvatar`, which checks it first.
 *
 * Nothing leaves the phone: crops are cut from photos already on the device.
 */
object FaceCropStore {
    private const val DIR = "face_crops"
    const val CROP_PX = 256

    private fun dirOf(context: Context): File =
        File(context.filesDir, DIR).apply { mkdirs() }

    /** Stable file name for one face box, or null before the row has an id. */
    fun fileName(faceId: Long, l: Float, t: Float, r: Float, b: Float): String? {
        if (faceId <= 0L) return null
        val h = listOf(l, t, r, b).joinToString("_") { (it * 10000f).roundToInt().toString() }
        return "face_${faceId}_$h.jpg"
    }

    fun fileFor(context: Context, faceId: Long, l: Float, t: Float, r: Float, b: Float): File? =
        fileName(faceId, l, t, r, b)?.let { File(dirOf(context), it) }

    /** Reads a saved crop, or null when none exists yet. Small file only. */
    fun load(context: Context, faceId: Long, l: Float, t: Float, r: Float, b: Float): Bitmap? {
        val f = fileFor(context, faceId, l, t, r, b) ?: return null
        if (!f.exists()) return null
        return try {
            BitmapFactory.decodeFile(f.absolutePath)
        } catch (e: Exception) {
            null
        }
    }

    /** Writes [bitmap] as this face's saved crop. Returns the file, or null. */
    fun save(context: Context, faceId: Long, l: Float, t: Float, r: Float, b: Float, bitmap: Bitmap): File? {
        val f = fileFor(context, faceId, l, t, r, b) ?: return null
        return try {
            val small = if (max(bitmap.width, bitmap.height) > CROP_PX) {
                Bitmap.createScaledBitmap(bitmap, CROP_PX, CROP_PX, true)
            } else bitmap
            FileOutputStream(f).use { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (small !== bitmap) small.recycle()
            f
        } catch (e: Exception) {
            null
        }
    }

    /** Deletes every saved crop. Call when the face rows are rebuilt. */
    fun clearAll(context: Context) {
        try {
            dirOf(context).listFiles()?.forEach { runCatching { it.delete() } }
        } catch (e: Exception) {
            // Best effort only: names are box-hashed, so leftovers stay unused.
        }
    }

    /** Deletes the saved crop of one face, after that face left a group. */
    fun delete(context: Context, faceId: Long, l: Float, t: Float, r: Float, b: Float) {
        runCatching { fileFor(context, faceId, l, t, r, b)?.delete() }
    }

    /**
     * Deletes saved crops that no longer belong to any face row — the faces were
     * removed, merged or moved to a new box by a re-scan. [keep] holds the file
     * names of the faces that still exist.
     */
    fun prune(context: Context, keep: Set<String>) {
        try {
            dirOf(context).listFiles()?.forEach { f ->
                if (f.name !in keep) runCatching { f.delete() }
            }
        } catch (e: Exception) {
            // Best effort only: a leftover file is never shown, it just uses space.
        }
    }
}
