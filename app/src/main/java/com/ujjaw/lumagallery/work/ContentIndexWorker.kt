package com.ujjaw.lumagallery.work

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.ContentEntity
import com.ujjaw.lumagallery.util.decodeScaled
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * On-device content indexing so photos can be searched by *what's inside them*:
 *  - text recognition (OCR) picks up any text in the image (signs, screenshots, notes)
 *  - image labeling detects objects/scenes ("Ball", "Red", "Sky", "Dog", "Beach"…)
 * Both models come from Google Play Services (downloaded once, updated by Play) and
 * run fully on-device — no photo or result ever leaves the phone.
 */
class ContentIndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        /** Photos per run. More than this waits for the next launch or the next
         *  chained run, so one big backlog never hogs the phone for minutes. */
        private const val BATCH = 600
        /** Rows written per database call and per chained continuation. */
        private const val WRITE_EVERY = 40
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
        val indexed = db.contentDao().allOnce().map { MediaLib.norm(it.mediaUri) }.toSet()

        // Take the newest images that still need indexing (older photos are reached
        // in later runs instead of being permanently skipped by the 1500 cap).
        val images = media
            .filter { !it.isVideo && MediaLib.norm(it.uri) !in indexed }
            .take(BATCH)

        android.util.Log.d(
            "ContentIndexWorker",
            "start: ${media.size} media, ${images.size} new images to index, ${indexed.size} already indexed"
        )

        if (images.isEmpty()) {
            android.util.Log.d("ContentIndexWorker", "nothing new to index")
            return Result.success()
        }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)

        val pending = mutableListOf<ContentEntity>()

        suspend fun flush() {
            if (pending.isNotEmpty()) {
                db.contentDao().upsertAll(pending)
                pending.clear()
            }
        }

        Indexing.contentRunning = true
        try {
            for (m in images) {
                coroutineContext.ensureActive()
                if (MediaLib.norm(m.uri) in indexed) continue

                val px = if (com.ujjaw.lumagallery.data.SettingsStore.fastIndex) 768 else 1536
                val bmp = decodeScaled(ctx, Uri.parse(m.uri), px)
                if (bmp == null) {
                    // Unreadable (e.g. cloud-only) — record an empty entry so it isn't
                    // retried on every launch (which would keep the spinner alive).
                    pending += ContentEntity(mediaUri = m.uri, text = "", labels = "")
                    if (pending.size >= WRITE_EVERY) flush()
                    continue
                }
                try {
                    val input = InputImage.fromBitmap(bmp, 0)

                    // OCR and labeling run in parallel on the same picture; both are
                    // async ML Kit calls, so this nearly halves the wait per photo.
                    val (text, labels) = coroutineScope {
                        val textDeferred = async {
                            try {
                                recognizer.process(input).await()
                                    .text
                                    .replace(Regex("\\s+"), " ")
                                    .trim()
                                    .take(2000)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                ""
                            }
                        }
                        val labelsDeferred = async {
                            try {
                                labeler.process(input).await()
                                    .sortedByDescending { it.confidence }
                                    .take(8)
                                    .joinToString(",") { "${it.text}:${(it.confidence * 100).toInt()}" }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                ""
                            }
                        }
                        textDeferred.await() to labelsDeferred.await()
                    }

                    // Store even when nothing was recognized, so images without text or
                    // recognizable objects aren't re-processed on every launch.
                    pending += ContentEntity(mediaUri = m.uri, text = text, labels = labels)
                    if (pending.size >= WRITE_EVERY) flush()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Unreadable/failed image — still record it, otherwise it would be
                    // retried on every launch and keep the "indexing" spinner alive.
                    try {
                        pending += ContentEntity(mediaUri = m.uri, text = "", labels = "")
                        if (pending.size >= WRITE_EVERY) flush()
                    } catch (ignored: Exception) {
                    }
                } finally {
                    // Never recycle while cancelled work may still be reading the bitmap.
                    if (coroutineContext.isActive) bmp.recycle()
                }
            }
        } finally {
            try { flush() } catch (e: CancellationException) { throw e } catch (ignored: Exception) {}
            recognizer.close()
            labeler.close()
            Indexing.contentRunning = false
        }

        // More photos than one batch: queue the next slice to run right after this.
        if (images.size >= BATCH) IndexScheduler.contentNext(ctx)

        android.util.Log.d("ContentIndexWorker", "done: ${images.size} images scanned, ${indexed.size} already indexed")
        return Result.success()
    }
}
