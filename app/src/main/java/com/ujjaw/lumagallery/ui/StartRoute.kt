package com.ujjaw.lumagallery.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A destination requested by an app shortcut. MainActivity fills this in when a
 * shortcut launches the app (or brings it back to the front); the navigation
 * host consumes it once and clears it, so the shortcut never re-fires.
 */
object StartRoute {
    var pending by mutableStateOf<String?>(null)
        private set

    fun request(route: String?) {
        if (!route.isNullOrBlank()) pending = route
    }

    fun consume(): String? {
        val value = pending
        pending = null
        return value
    }
}
