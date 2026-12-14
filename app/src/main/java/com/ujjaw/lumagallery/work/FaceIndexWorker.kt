package com.ujjaw.lumagallery.work

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDatabase
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.data.db.ScannedEntity
import com.ujjaw.lumagallery.util.FaceCropStore
import com.ujjaw.lumagallery.util.FaceEmbedder
import com.ujjaw.lumagallery.util.decodeScaled
import com.ujjaw.lumagallery.util.normalize
import com.ujjaw.lumagallery.util.similarity
import com.ujjaw.lumagallery.util.toBytes
import com.ujjaw.lumagallery.util.toFloats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * On-device face indexing and grouping.
 *
 * Identity comes from the bundled MobileFaceNet embedding model (192-d), not
 * from image hashes. Faces are clustered offline by mutual similarity, so the
 * result does not depend on scan order. People start unnamed; the UI always
 * shows the face, never "Person 37".
 *
 * Nothing leaves the phone.
 */
class FaceIndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        /**
         * Neighbours per face in the clustering graph. An edge is kept only when
         * both faces rank each other this high, which stops blurry or generic
         * crops from chaining unrelated people together.
         */
        private const val CW_K = 10

        /**
         * Similarity needed for a mutual-neighbour edge. Below this the crops are
         * not the same person often enough to join them; 0.80 was chosen by
         * checking contact sheets of the biggest groups on real photos.
         */
        private const val CW_EDGE = 0.80f

        /** Groups smaller than this are never auto-assigned to a named person. */
        private const val ANCHOR_MIN_FACES = 3

        /** Whole-group centroid similarity needed to join a named person. */
        private const val ANCHOR_SIM = 0.80f

        /** ...and it must beat the next named person by this much. */
        private const val ANCHOR_MARGIN = 0.08f

        private const val BATCH = 1500
        private const val INSERT_EVERY = 40

        /** Faces smaller than this (on the 1024 px decode) are too low-res to identify. */
        private const val MIN_FACE_PX = 64

        /** Decode size for detection: big enough for small faces in group photos. */
        private const val DECODE_PX = 1024

        private const val REGROUP_PREF = "faces_regroup"

        private val PLACEHOLDER = Regex("^Person\\s+\\d+$", RegexOption.IGNORE_CASE)

        fun isNamed(name: String): Boolean {
            val n = name.trim()
            return n.isNotEmpty() && !PLACEHOLDER.matches(n)
        }
    }

    override suspend fun doWork(): Result {
        val db = AppDb.db
        val ctx = applicationContext

        val media = try {
            MediaLib.loadSync(ctx)
            MediaLib.items
        } catch (e: Exception) {
            emptyList()
        }

        // Photos that were permanently deleted should stop counting toward a
        // group's "N photos" and stop feeding clustering. Trashed photos still
        // exist in MediaStore, so their faces survive a restore.
        val present = (MediaLib.allItems + MediaLib.trashed)
            .map { MediaLib.norm(it.uri) }
            .toSet()
        pruneMissingFaces(db, present)

        val prefs = ctx.getSharedPreferences("luma", Context.MODE_PRIVATE)
        val regroup = prefs.getBoolean(REGROUP_PREF, false)
        if (regroup) prefs.edit().putBoolean(REGROUP_PREF, false).apply()

        if (regroup) {
            android.util.Log.d("FaceIndexWorker", "regroup from stored embeddings")
            clusterUnnamed(db)
            return Result.success()
        }

        val persons = db.personDao().allOnce()
        val faces = db.faceDao().allOnce()

        // Photos with an identity vector are done; photos that still only have
        // legacy (vector-less) rows must be revisited so their faces get one.
        // The saved modification time makes the scan incremental in a second way:
        // a photo that was edited or replaced is looked at again, while an
        // untouched library costs no work at all.
        val scannedStamps = db.scannedDao().allOnce()
            .associate { MediaLib.norm(it.uri) to it.modifiedAt }
        val facesDone = faces.filter { it.embedding != null }
            .map { MediaLib.norm(it.mediaUri) }.toSet()
        val already = scannedStamps.keys + facesDone

        val images = media
            .filter { !it.isVideo }
            .filter { m ->
                val key = MediaLib.norm(m.uri)
                val stamp = scannedStamps[key]
                when {
                    stamp != null && stamp > 0L -> m.modifiedAt > 0L && m.modifiedAt != stamp
                    stamp != null -> false
                    else -> key !in facesDone
                }
            }
            .take(BATCH)

        android.util.Log.d(
            "FaceIndexWorker",
            "start: ${media.size} media, ${images.size} new images, ${already.size} already scanned"
        )

        if (images.isEmpty()) {
            // A killed scan can leave faces without a group; cluster them now so
            // they are not invisible until the next new photo arrives.
            val known = persons.map { it.id }.toSet()
            if (faces.any { it.personId !in known }) {
                android.util.Log.d("FaceIndexWorker", "nothing new to scan, clustering orphans")
                clusterUnnamed(db)
            } else {
                android.util.Log.d("FaceIndexWorker", "nothing new to scan")
            }
            return Result.success()
        }

        val namedIds = persons.filter { isNamed(it.name) }.map { it.id }.toSet()
        // Rows of named groups are matched back to detections by position, so a
        // rescan never duplicates them and their names survive.
        val byUri = HashMap<String, MutableList<FaceEntity>>()
        faces.filter { it.personId in namedIds }.forEach {
            byUri.getOrPut(it.mediaUri) { mutableListOf() }.add(it)
        }

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.15f)
            .build()
        val detector = FaceDetection.getClient(options)
        val embedder = FaceEmbedder(ctx)

        val pending = mutableListOf<FaceEntity>()
        // Scanned marks are written in batches with the face inserts instead of
        // one database call per photo.
        val scannedBatch = mutableListOf<ScannedEntity>()

        Indexing.faceRunning = true
        Indexing.faceDone = 0
        Indexing.faceTotal = images.size
        try {
            for (m in images) {
                coroutineContext.ensureActive()
                Indexing.faceDone += 1

                // Fast mode decodes small (less RAM, quicker); full mode gives the
                // detector and embedder more pixels for small/distant faces.
                val px = if (com.ujjaw.lumagallery.data.SettingsStore.fastIndex) DECODE_PX else DECODE_PX * 2
                val bmp = decodeScaled(ctx, Uri.parse(m.uri), px)
                if (bmp == null) {
                    scannedBatch += ScannedEntity(uri = m.uri, modifiedAt = m.modifiedAt)
                    if (scannedBatch.size >= INSERT_EVERY) {
                        db.scannedDao().markAll(scannedBatch)
                        scannedBatch.clear()
                    }
                    continue
                }
                try {
                    val detections = detector.process(InputImage.fromBitmap(bmp, 0)).await()
                    val legacy = byUri.remove(m.uri)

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

                        val existing = legacy?.firstOrNull {
                            iou(it, bmp.width, bmp.height, left, top, w, h) >= 0.5f
                        }
                        if (existing != null) {
                            legacy?.remove(existing)
                            if (existing.embedding == null) {
                                db.faceDao().setEmbedding(existing.id, emb.toBytes())
                            }
                            db.faceDao().setQuality(existing.id, faceQuality(f, bmp.width, bmp.height))
                            continue
                        }

                        // Faces are clustered offline after the batch, so the
                        // grouping does not depend on scan order.
                        pending += FaceEntity(
                            mediaUri = m.uri,
                            personId = 0L,
                            hash = 0L,
                            l = left / bmp.width.toFloat(),
                            t = top / bmp.height.toFloat(),
                            r = (left + w) / bmp.width.toFloat(),
                            b = (top + h) / bmp.height.toFloat(),
                            embedding = emb.toBytes(),
                            quality = faceQuality(f, bmp.width, bmp.height)
                        )
                        if (pending.size >= INSERT_EVERY) {
                            db.faceDao().insertAll(pending)
                            pending.clear()
                        }
                        // Scanned marks are flushed with the face inserts below.
                    }
                    scannedBatch += ScannedEntity(uri = m.uri, modifiedAt = m.modifiedAt)
                    if (scannedBatch.size >= INSERT_EVERY) {
                        db.scannedDao().markAll(scannedBatch)
                        scannedBatch.clear()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Unreadable photo â€” skip it, the marker still moves us forward.
                } finally {
                    if (coroutineContext.isActive) bmp.recycle()
                }
            }
            if (pending.isNotEmpty()) {
                db.faceDao().insertAll(pending)
                pending.clear()
            }
            if (scannedBatch.isNotEmpty()) {
                db.scannedDao().markAll(scannedBatch)
                scannedBatch.clear()
            }
        } finally {
            detector.close()
            embedder.close()
            Indexing.faceRunning = false
            Indexing.faceTotal = 0
            Indexing.faceDone = 0
        }

        clusterUnnamed(db)

        // More photos than one batch: queue the next slice to run right after this.
        if (images.size >= BATCH) IndexScheduler.facesNext(ctx)

        return Result.success()
    }

    /** Pixel IoU between a stored (normalised) face box and a new detection. */
    private fun iou(
        face: FaceEntity,
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        w: Int,
        h: Int
    ): Float {
        val l = face.l * width
        val t = face.t * height
        val r = face.r * width
        val b = face.b * height
        val ix = max(0f, min(r, (left + w).toFloat()) - max(l, left.toFloat()))
        val iy = max(0f, min(b, (top + h).toFloat()) - max(t, top.toFloat()))
        val inter = ix * iy
        val union = (r - l) * (b - t) + w.toFloat() * h - inter
        return if (union <= 0f) 0f else inter / union
    }

    /**
     * Groups every unnamed face by identity vector.
     *
     * Clustering runs over the whole set instead of face by face, so the result
     * does not depend on scan order and one group cannot snowball just because
     * it already contains many faces:
     *
     *  1. each face gets its k nearest neighbours by cosine similarity;
     *  2. only mutual neighbours above [CW_EDGE] are linked, so a blurry or
     *     generic crop cannot bridge two different people;
     *  3. connected components of that graph become the people.
     *
     * A finished component that clearly matches someone you already named is
     * handed to them instead of creating a duplicate, so new photos keep joining
     * the right person. The match is deliberately strict (whole-group centroid,
     * never a single photo) because a wrong merge is hard to notice.
     *
     * Splitting is preferred over mixing: the People screen lets you merge two
     * groups with a tap, and a wrong merge is much harder to notice and undo.
     * No photo is re-read, so a regroup takes seconds.
     */
    private suspend fun clusterUnnamed(db: AppDatabase) {
        val persons = db.personDao().allOnce()
        val namedIds = persons.filter { isNamed(it.name) }.map { it.id }.toSet()
        val faces = db.faceDao().allOnce()

        val unnamed = faces.filter { it.personId !in namedIds }
        // Rows without a vector cannot be compared; drop them (they are re-created
        // by the next real scan if the photo still has a face).
        unnamed.filter { it.embedding == null }.forEach { db.faceDao().deleteFace(it.id) }
        val usable = unnamed.filter { it.embedding != null }

        // Unnamed groups are rebuilt from scratch; named groups are anchors.
        if (namedIds.isEmpty()) {
            db.personDao().deleteAll()
        } else {
            db.personDao().deleteExcept(namedIds.toList())
        }

        if (usable.isEmpty()) return

        val started = System.currentTimeMillis()
        val vecs = usable.map { it.embedding!!.toFloats() }
        val labels = clusterEmbeddings(vecs, CW_K, CW_EDGE, usable.map { it.mediaUri })
        val elapsed = System.currentTimeMillis() - started

        val byLabel = HashMap<Int, MutableList<Int>>()
        for (i in labels.indices) byLabel.getOrPut(labels[i]) { mutableListOf() }.add(i)
        android.util.Log.d(
            "FaceIndexWorker",
            "clustered ${vecs.size} faces into ${byLabel.size} groups in $elapsed ms " +
                "top=${byLabel.values.map { it.size }.sortedDescending().take(12)}"
        )

        val anchors = namedCentroids(db, namedIds, faces)

        Indexing.faceRunning = true
        Indexing.faceTotal = byLabel.size
        Indexing.faceDone = 0
        try {
            var done = 0
            for ((label, idxs) in byLabel) {
                coroutineContext.ensureActive()
                Indexing.faceDone = ++done
                val anchor = matchNamed(vecs, idxs, anchors)
                if (anchor != null) {
                    android.util.Log.d(
                        "FaceIndexWorker",
                        "anchor: ${idxs.size}-face group -> ${anchor.second}"
                    )
                }
                val pid = anchor?.first ?: db.personDao().insert(
                    PersonEntity(
                        name = "",
                        centroid = 0,
                        count = 0,
                        coverUri = usable[idxs.first()].mediaUri
                    )
                )
                for (i in idxs) db.faceDao().reassign(usable[i].id, pid)
            }
        } finally {
            Indexing.faceRunning = false
            Indexing.faceTotal = 0
            Indexing.faceDone = 0
        }

        refreshPeople(db)
        pruneFaceCrops(db)
    }

    /**
     * Drops saved face-crop files whose face row no longer exists (removed,
     * merged, or re-detected in a new box). They are never shown again, so they
     * only take space in the app's private folder.
     */
    private suspend fun pruneFaceCrops(db: AppDatabase) {
        runCatching {
            val keep = db.faceDao().allOnce()
                .mapNotNull { FaceCropStore.fileName(it.id, it.l, it.t, it.r, it.b) }
                .toSet()
            FaceCropStore.prune(applicationContext, keep)
        }
    }

    /** Centroid of each named person's faces, for conservative auto-assignment. */
    private suspend fun namedCentroids(
        db: AppDatabase,
        namedIds: Set<Long>,
        faces: List<FaceEntity>
    ): Map<Long, Pair<FloatArray, String>> {
        if (namedIds.isEmpty()) return emptyMap()
        val names = db.personDao().allOnce().associate { it.id to it.name }
        val out = HashMap<Long, Pair<FloatArray, String>>()
        for ((pid, fs) in faces.groupBy { it.personId }) {
            if (pid !in namedIds) continue
            val vs = fs.mapNotNull { it.embedding?.toFloats() }
            if (vs.isEmpty()) continue
            out[pid] = centroidOf(vs) to (names[pid] ?: "")
        }
        return out
    }

    /**
     * Returns the named person this whole group clearly belongs to, or null.
     * Small groups and close calls stay unnamed on purpose.
     */
    private fun matchNamed(
        vecs: List<FloatArray>,
        idxs: List<Int>,
        anchors: Map<Long, Pair<FloatArray, String>>
    ): Pair<Long, String>? {
        if (anchors.isEmpty() || idxs.size < ANCHOR_MIN_FACES) return null
        val c = centroidOf(idxs.map { vecs[it] })
        var bestId = -1L
        var best = -1f
        var second = -1f
        for ((id, a) in anchors) {
            val s = similarity(c, a.first)
            if (s > best) {
                second = best
                best = s
                bestId = id
            } else if (s > second) {
                second = s
            }
        }
        if (bestId < 0 || best < ANCHOR_SIM || best - second < ANCHOR_MARGIN) return null
        return bestId to (anchors[bestId]?.second ?: "")
    }

    private fun centroidOf(vs: List<FloatArray>): FloatArray {
        val dim = vs.first().size
        val sum = FloatArray(dim)
        for (v in vs) for (i in 0 until dim) sum[i] += v[i]
        return normalize(sum)
    }

    /**
     * Mutual kNN graph: returns one component label per vector.
     */
    private suspend fun clusterEmbeddings(
        vecs: List<FloatArray>,
        k: Int,
        edgeMin: Float,
        photoOf: List<String>? = null
    ): IntArray {
        val n = vecs.size
        if (n <= 1) return IntArray(n)
        val kk = k.coerceIn(2, minOf(32, n - 1))

        // --- k nearest neighbours -------------------------------------------
        val nnIdx = Array(n) { IntArray(kk) { -1 } }
        val nnSim = Array(n) { FloatArray(kk) { -1f } }
        // Each row is independent, so split the O(n^2) neighbour search across
        // cores. The result is identical to the serial search; it is just faster.
        val workers = 4
        val chunkSize = (n + workers - 1) / workers
        coroutineScope {
            (0 until n step chunkSize).map { start ->
                async(Dispatchers.Default) {
                    for (i in start until minOf(start + chunkSize, n)) {
                        val vi = vecs[i]
                        val idx = nnIdx[i]
                        val sims = nnSim[i]
                        var count = 0
                        for (j in 0 until n) {
                            if (i == j) continue
                            val s = similarity(vi, vecs[j])
                            if (count == kk && s <= sims[kk - 1]) continue
                            var p = if (count < kk) count else kk - 1
                            while (p > 0 && sims[p - 1] < s) {
                                sims[p] = sims[p - 1]
                                idx[p] = idx[p - 1]
                                p--
                            }
                            sims[p] = s
                            idx[p] = j
                            if (count < kk) count++
                        }
                    }
                }
            }.awaitAll()
        }

        // --- mutual kNN components -------------------------------------------
        // An edge survives only when both faces rank each other as neighbours
        // and agree at least [edgeMin]. That prunes "hub" faces (blurry or
        // generic crops that look a bit like everyone), which is what used to
        // chain unrelated people into one giant group.
        fun isNeighbour(of: Int, who: Int): Boolean {
            val idx = nnIdx[of]
            for (p in 0 until kk) {
                val v = idx[p]
                if (v < 0) break
                if (v == who) return true
            }
            return false
        }

        val parent = HashMap<Int, Int>()
        fun find(x: Int): Int {
            var r = x
            while (true) {
                val p = parent[r] ?: return r
                r = p
            }
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        for (i in 0 until n) {
            val idx = nnIdx[i]
            val sims = nnSim[i]
            for (p in 0 until kk) {
                val j = idx[p]
                if (j < 0) break
                if (sims[p] < edgeMin) break
                // Two faces in the same photo are two different people.
                if (photoOf != null && photoOf[i] == photoOf[j]) continue
                if (isNeighbour(j, i)) union(i, j)
            }
        }

        val rootToNew = HashMap<Int, Int>()
        val out = IntArray(n)
        var next = 0
        for (i in 0 until n) {
            val r = find(i)
            out[i] = rootToNew.getOrPut(r) { next++ }
        }
        return out
    }

    /**
     * Drops face rows whose photo is gone from MediaStore, then refreshes the
     * group counts. Guarded on purpose: a failed or partial MediaStore read
     * also looks like "everything vanished", so nothing is deleted when the
     * library is tiny or when most faces would disappear at once.
     */
    private suspend fun pruneMissingFaces(db: AppDatabase, present: Set<String>) {
        if (present.size < 50) return
        val faces = db.faceDao().allOnce()
        if (faces.isEmpty()) return
        val missing = faces.filter { MediaLib.norm(it.mediaUri) !in present }
        if (missing.size > faces.size / 3) {
            android.util.Log.d(
                "FaceIndexWorker",
                "skip prune: ${missing.size}/${faces.size} faces look missing"
            )
            return
        }
        if (missing.isEmpty()) return
        android.util.Log.d("FaceIndexWorker", "pruned ${missing.size} faces for deleted photos")
        missing.forEach { db.faceDao().deleteFace(it.id) }
        refreshPeople(db)
    }

    /**
     * How suitable a detection is as a group cover: mostly frontal (small yaw
     * and roll), eyes open, and reasonably large in the frame. Without this the
     * card just took the biggest box, which often meant a blurry side profile.
     */
    private fun faceQuality(face: com.google.mlkit.vision.face.Face, w: Int, h: Int): Float {
        val yaw = abs(face.headEulerAngleY)
        val roll = abs(face.headEulerAngleZ)
        val frontal = (1f - (yaw + roll) / 60f).coerceIn(0f, 1f)
        val eyes = ((face.leftEyeOpenProbability ?: 0.6f) + (face.rightEyeOpenProbability ?: 0.6f)) / 2f
        val area = (face.boundingBox.width().toFloat() * face.boundingBox.height()) /
            (w.toFloat() * h.toFloat())
        val size = sqrt((area / 0.06f).coerceIn(0f, 1f))
        return (0.55f * frontal + 0.2f * eyes.coerceIn(0f, 1f) + 0.25f * size).coerceIn(0f, 1f)
    }

    /** Recompute photo counts and avatar faces; drop empty groups. */
    private suspend fun refreshPeople(db: AppDatabase) {
        val byPerson = db.faceDao().allOnce().groupBy { it.personId }
        for (p in db.personDao().allOnce()) {
            val fs = byPerson[p.id]
            if (fs.isNullOrEmpty()) {
                db.personDao().delete(p.id)
                continue
            }
            val best = fs.maxWithOrNull(
                compareBy<FaceEntity> { it.quality }
                    .thenBy { (it.r - it.l) * (it.b - it.t) }
            ) ?: fs.first()
            db.personDao().update(
                p.copy(
                    count = fs.map { it.mediaUri }.distinct().size,
                    coverUri = best.mediaUri,
                    centroid = 0L
                )
            )
        }
    }
}
