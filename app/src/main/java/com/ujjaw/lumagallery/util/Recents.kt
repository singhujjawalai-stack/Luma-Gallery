package com.ujjaw.lumagallery.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Recently opened photos, kept only on this device. One small text list in the
 * app's own preferences — no history leaves the phone and it clears with the app.
 */
object RecentStore {
    private const val PREFS = "luma"
    private const val KEY = "recent_uris"
    private const val MAX = 40

    var uris by mutableStateOf<List<String>>(emptyList())
        private set

    fun load(context: Context) {
        uris = parse(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "").orEmpty()
        )
    }

    /** Most recent first, de-duplicated, capped so the list never grows forever. */
    fun record(context: Context, uri: String) {
        if (uri.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = if (uris.isEmpty()) parse(prefs.getString(KEY, "").orEmpty()) else uris
        if (current.firstOrNull() == uri) return
        val next = (listOf(uri) + current.filterNot { it == uri }).take(MAX)
        uris = next
        prefs.edit().putString(KEY, next.joinToString("\n")).apply()
    }

    private fun parse(raw: String): List<String> =
        if (raw.isBlank()) emptyList() else raw.split("\n").filter { it.isNotBlank() }
}
