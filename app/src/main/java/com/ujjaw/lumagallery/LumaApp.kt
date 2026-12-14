package com.ujjaw.lumagallery

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.util.CrashLog

/**
 * One shared image loader for the whole app.
 *
 * The grid asks for 512 px thumbnails, so they are cached both in memory and on
 * disk. With an explicit disk budget a library of tens of thousands of photos
 * scrolls from cache instead of decoding the same files again after a restart.
 */
class LumaApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppDb.init(this)
        SettingsStore.init(this)
        CrashLog.install(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        // Gallery files never move behind the same URI in a way that matters here,
        // and ignoring HTTP-style headers keeps local photos cached across restarts.
        .respectCacheHeaders(false)
        .build()
}
