package com.ujjaw.lumagallery.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * Per-video playback position and the last chosen speed, stored in the app's own
 * preferences. Lets a long video resume where it was left, and keeps the speed
 * consistent between viewing sessions. Purely local.
 */
object VideoProgressStore {
    private const val PREFS = "luma"

    var speed by mutableFloatStateOf(1f)
        private set

    fun load(context: Context) {
        speed = prefs(context).getFloat("video_speed", 1f).takeIf { it > 0f } ?: 1f
    }

    fun setSpeed(context: Context, value: Float) {
        speed = value
        prefs(context).edit().putFloat("video_speed", value).apply()
    }

    fun position(context: Context, uri: String): Long =
        prefs(context).getLong(key(uri), 0L)

    /**
     * Saves the position. A position within the last 3 seconds is stored as 0 so
     * finished videos start over instead of immediately ending again.
     */
    fun save(context: Context, uri: String, position: Long, duration: Long) {
        val value = if (duration > 0 && position > duration - 3000) 0L else position.coerceAtLeast(0L)
        prefs(context).edit().putLong(key(uri), value).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(uri: String) = "vp_${uri.hashCode()}"
}
