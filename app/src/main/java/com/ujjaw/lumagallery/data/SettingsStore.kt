package com.ujjaw.lumagallery.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object SettingsStore {
    private lateinit var prefs: android.content.SharedPreferences

    var slideshowMs by mutableStateOf(3000L)
        private set
    var gridColumns by mutableIntStateOf(4)
        private set
    /** 0 = newest first, 1 = oldest first, 2 = largest first, 3 = smallest first. */
    var sortOrder by mutableIntStateOf(0)
        private set
    var showDateHeaders by mutableStateOf(true)
        private set
    /** Only run background indexing on unmetered connections (cloud-backed photos). */
    var wifiOnly by mutableStateOf(false)
        private set
    /** Fast (small decode) indexing, or full quality for better recognition. */
    var fastIndex by mutableStateOf(true)
        private set
    /** Master switch for the "Trash holds X MB" banner on the Photos screen. */
    var trashReminder by mutableStateOf(true)
        private set
    /** Ask to remove Trash items that are 30+ days old when Trash opens. */
    var autoEmptyTrash by mutableStateOf(false)
        private set
    /** Hide the "On this day" and "Memories" rows on Photos. */
    var hideMemories by mutableStateOf(false)
        private set
    /** Person shown by the home-screen person widget. -1 = the biggest named group. */
    var widgetPersonId by mutableLongStateOf(-1L)
        private set
    /** Ask for the phone lock when the app comes back from the background. */
    var appLock by mutableStateOf(false)
        private set
    /** Last searches, newest first, so a word can be found again without typing it. */
    var recentSearches by mutableStateOf<List<String>>(emptyList())
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("luma_settings", Context.MODE_PRIVATE)
        slideshowMs = prefs.getLong("slideshow_ms", 3000L)
        gridColumns = prefs.getInt("grid_columns", 4)
        sortOrder = prefs.getInt("sort_order", 0)
        showDateHeaders = prefs.getBoolean("show_date_headers", true)
        wifiOnly = prefs.getBoolean("wifi_only", false)
        fastIndex = prefs.getBoolean("fast_index", true)
        trashReminder = prefs.getBoolean("trash_reminder", true)
        autoEmptyTrash = prefs.getBoolean("auto_empty_trash", false)
        hideMemories = prefs.getBoolean("hide_memories", false)
        widgetPersonId = prefs.getLong("widget_person", -1L)
        appLock = prefs.getBoolean("app_lock", false)
        recentSearches = prefs.getString("recent_searches", "")
            ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
    }

    fun updateWidgetPerson(id: Long) {
        widgetPersonId = id
        if (::prefs.isInitialized) prefs.edit().putLong("widget_person", id).apply()
    }

    fun updateAppLock(value: Boolean) {
        appLock = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("app_lock", value).apply()
    }

    /** Adds a search word to the front of the list, newest first. */
    fun rememberSearch(word: String) {
        val clean = word.trim()
        if (clean.length < 2) return
        val next = (listOf(clean) + recentSearches.filterNot { it.equals(clean, true) }).take(8)
        recentSearches = next
        if (::prefs.isInitialized) prefs.edit().putString("recent_searches", next.joinToString("\n")).apply()
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        if (::prefs.isInitialized) prefs.edit().remove("recent_searches").apply()
    }

    fun updateSlideshow(ms: Long) {
        slideshowMs = ms
        if (::prefs.isInitialized) prefs.edit().putLong("slideshow_ms", ms).apply()
    }

    fun updateAutoEmptyTrash(value: Boolean) {
        autoEmptyTrash = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("auto_empty_trash", value).apply()
    }

    fun updateHideMemories(value: Boolean) {
        hideMemories = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("hide_memories", value).apply()
    }

    fun updateGridColumns(n: Int) {
        gridColumns = n
        if (::prefs.isInitialized) prefs.edit().putInt("grid_columns", n).apply()
    }

    fun updateSortOrder(n: Int) {
        sortOrder = n
        if (::prefs.isInitialized) prefs.edit().putInt("sort_order", n).apply()
    }

    fun updateShowDateHeaders(value: Boolean) {
        showDateHeaders = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("show_date_headers", value).apply()
    }

    fun updateWifiOnly(value: Boolean) {
        wifiOnly = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("wifi_only", value).apply()
    }

    fun updateFastIndex(value: Boolean) {
        fastIndex = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("fast_index", value).apply()
    }

    /** Shows or hides the trash banner. */
    fun updateTrashReminder(value: Boolean) {
        trashReminder = value
        if (::prefs.isInitialized) prefs.edit().putBoolean("trash_reminder", value).apply()
    }

    /** Sorts a media list according to the user's choice. */
    fun <T> sortBy(
        items: List<T>,
        date: (T) -> Long,
        size: (T) -> Long
    ): List<T> = when (sortOrder) {
        1 -> items.sortedBy(date)
        2 -> items.sortedByDescending(size)
        3 -> items.sortedBy(size)
        else -> items.sortedByDescending(date)
    }
}
