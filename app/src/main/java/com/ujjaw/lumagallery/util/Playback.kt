package com.ujjaw.lumagallery.util

/** True while a video player screen is on top, so Home can switch to picture-in-picture. */
object PlaybackState {
    @Volatile var videoVisible: Boolean = false
}
