package com.ujjaw.lumagallery.work

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ujjaw.lumagallery.data.SettingsStore

/**
 * Single place that schedules the incremental indexing workers.
 *
 * Uses KEEP so a running scan is never restarted (repeated taps are a no-op), but
 * detects the one case KEEP gets wrong: work left in RUNNING by a process that was
 * killed mid-scan. The in-process [Indexing] flags prove whether a worker is really
 * alive, so a RUNNING request without a live worker is cancelled and re-queued.
 */
object IndexScheduler {

    // onResume fires on every screen change; re-checking WorkManager that often
    // is wasted work. At most one schedule attempt per worker per 30 s.
    @Volatile private var lastContentMs = 0L
    @Volatile private var lastFacesMs = 0L

    fun content(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastContentMs < 30_000L) return
        lastContentMs = now
        schedule(context, "content_index", Indexing.contentRunning) {
            OneTimeWorkRequestBuilder<ContentIndexWorker>()
        }
    }

    fun faces(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastFacesMs < 30_000L) return
        lastFacesMs = now
        schedule(context, "face_index", Indexing.faceRunning) {
            OneTimeWorkRequestBuilder<FaceIndexWorker>()
        }
    }

    /** Queues the next slice of content indexing behind the running worker. */
    fun contentNext(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val req = OneTimeWorkRequestBuilder<ContentIndexWorker>()
            .setConstraints(constraints())
            .build()
        wm.enqueueUniqueWork("content_index", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /**
     * Queues the next slice of a long scan behind the currently running worker.
     * KEEP cannot be used here because the current request is still RUNNING.
     */
    fun facesNext(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val req = OneTimeWorkRequestBuilder<FaceIndexWorker>()
            .setConstraints(constraints())
            .build()
        wm.enqueueUniqueWork("face_index", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /**
     * Rebuilds the unnamed groups from the identity vectors already stored on
     * device — seconds instead of a full re-scan. Named groups are kept.
     */
    fun regroup(context: Context) {
        context.applicationContext.getSharedPreferences("luma", Context.MODE_PRIVATE)
            .edit().putBoolean("faces_regroup", true).apply()
        schedule(context, "face_index", Indexing.faceRunning, replace = true) {
            OneTimeWorkRequestBuilder<FaceIndexWorker>()
        }
    }

    private inline fun schedule(
        context: Context,
        name: String,
        live: Boolean,
        replace: Boolean = false,
        request: () -> OneTimeWorkRequest.Builder
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val req = request().setConstraints(constraints()).build()

        if (replace) {
            // User asked for a fresh regroup: drop any running scan and start now.
            wm.cancelUniqueWork(name).result.addListener({
                wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
            }, ContextCompat.getMainExecutor(context))
            return
        }

        val future = wm.getWorkInfosForUniqueWork(name)
        future.addListener({
            val infos = try {
                future.get()
            } catch (e: Exception) {
                emptyList<WorkInfo>()
            }
            val executor = ContextCompat.getMainExecutor(context)
            if (!live && infos.any { it.state == WorkInfo.State.RUNNING }) {
                // Stale request from a dead process — clear it, then queue a fresh one
                // (waiting for the cancel to land, otherwise KEEP would still see it).
                wm.cancelUniqueWork(name).result.addListener({
                    wm.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, req)
                }, executor)
            } else {
                wm.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, req)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Battery-friendly unless the user asked for Wi-Fi-only indexing. */
    private fun constraints(): Constraints = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .apply {
            if (SettingsStore.wifiOnly) setRequiredNetworkType(NetworkType.UNMETERED)
        }
        .build()
}
