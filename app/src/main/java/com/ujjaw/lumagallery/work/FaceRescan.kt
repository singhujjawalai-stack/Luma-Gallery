package com.ujjaw.lumagallery.work

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.AppDatabase
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.FaceCropStore
import com.ujjaw.lumagallery.util.FaceEmbedder
import com.ujjaw.lumagallery.util.decodeScaled
import com.ujjaw.lumagallery.util.similarity
import com.ujjaw.lumagallery.util.toBytes
import com.ujjaw.lumagallery.util.toFloats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Re-detects the faces of one photo and puts each face back into the group it
 * looks most like.
 *
 * Used to undo a wrong "remove from group": the removed face row is gone, so the
 * only way back is to look at the photo again. Named people keep their name; a
 * face that matches nobody well enough starts a new unnamed group. The photo
 * itself is never touched.
 */
object FaceRescan {
    private const val DECODE_PX = 1024
    private const val MIN_FACE_PX = 64

    /** Similarity needed to join an existing person. */
    private const val MATCH = 0.55f

    /** Returns the number of faces found in the photo. */
    suspend fun photo(context: Context, uri: String): Int = withContext(Dispatchers.Default) {
        val db = AppDb.db
        val key = MediaLib.norm(uri)

        // Faces of this photo are replaced, so a re-scan never duplicates them.
        val old = db.faceDao().allOnce().filter { MediaLib.norm(it.mediaUri) == key }
        old.forEach {
            db.faceDao().deleteFace(it.id)
            FaceCropStore.delete(context, it.id, it.l, it.t, it.r, it.b)
        }

        val bmp = decodeScaled(context, Uri.parse(uri), DECODE_PX) ?: return@withContext 0
        var found = 0
        try {
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.15f)
                .build()
            val detections = FaceDetection.getClient(options)
                .process(InputImage.fromBitmap(bmp, 0)).await()
            val embedder = FaceEmbedder(context)
            val known = db.faceDao().allOnce().filter { it.embedding != null }
            val named = db.personDao().allOnce().filter { FaceIndexWorker.isNamed(it.name) }
            val namedIds = named.map { it.id }.toSet()

            val added = mutableListOf<FaceEntity>()
            for (f in detections) {
                val bb = f.boundingBox
                val left = bb.left.coerceAtLeast(0)
                val top = bb.top.coerceAtLeast(0)
                val w = bb.width().coerceAtMost(bmp.width - left)
                val h = bb.height().coerceAtMost(bmp.height - top)
                if (w < MIN_FACE_PX || h < MIN_FACE_PX) continue

                val emb = embedder.embed(
                    bmp,
                    f.getLandmark(FaceLandmark.LEFT_EYE)?.position,
                    f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                ) ?: continue

                // Closest named person wins; otherwise the face waits in a fresh
                // unnamed group instead of disappearing.
                var bestId = 0L
                var best = -1f
                for (k in known) {
                    if (k.personId !in namedIds) continue
                    val v = k.embedding?.toFloats() ?: continue
                    val s = similarity(emb, v)
                    if (s > best) {
                        best = s
                        bestId = k.personId
                    }
                }
                val pid = if (best >= MATCH) bestId else db.personDao().insert(
                    PersonEntity(name = "", centroid = 0L, count = 1, coverUri = uri)
                )

                added += FaceEntity(
                    mediaUri = uri,
                    personId = pid,
                    hash = 0L,
                    l = left / bmp.width.toFloat(),
                    t = top / bmp.height.toFloat(),
                    r = (left + w) / bmp.width.toFloat(),
                    b = (top + h) / bmp.height.toFloat(),
                    embedding = emb.toBytes(),
                    quality = 0.5f
                )
                found++
            }
            if (added.isNotEmpty()) {
                db.faceDao().insertAll(added)
                added.map { it.personId }.distinct().forEach { refreshCount(db, it) }
            }
        } catch (e: Exception) {
            // Unreadable photo: nothing to add back.
        } finally {
            bmp.recycle()
        }
        found
    }

    /** Keeps a group's photo count and cover right after faces move around. */
    private suspend fun refreshCount(db: AppDatabase, personId: Long) {
        val p = db.personDao().byId(personId) ?: return
        val fs = db.faceDao().forPersonOnce(personId)
        if (fs.isEmpty()) {
            db.personDao().delete(personId)
            return
        }
        val best = fs.maxWithOrNull(compareBy<FaceEntity> { (it.r - it.l) * (it.b - it.t) }) ?: fs.first()
        db.personDao().update(
            p.copy(
                count = fs.map { it.mediaUri }.distinct().size,
                coverUri = best.mediaUri
            )
        )
    }
}
