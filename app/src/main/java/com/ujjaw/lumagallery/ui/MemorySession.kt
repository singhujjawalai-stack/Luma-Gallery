package com.ujjaw.lumagallery.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ujjaw.lumagallery.data.MediaItem

/**
 * Holds the media behind a memory (a month, or "on this day" years ago) so the
 * memory screen can show everything as a grid before opening the viewer.
 */
object MemorySession {
    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")
    val items = mutableStateListOf<MediaItem>()

    fun set(title: String, subtitle: String, media: List<MediaItem>) {
        this.title = title
        this.subtitle = subtitle
        items.clear()
        items.addAll(media)
    }
}
