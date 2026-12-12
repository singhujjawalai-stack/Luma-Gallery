package com.ujjaw.lumagallery.ui.components

import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.ujjaw.lumagallery.util.VideoProgressStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * ExoPlayer-backed video view.
 *  - `active` pauses playback when the page scrolls out of the pager viewport
 *    (fixes audio bleeding from neighbouring videos).
 *  - `onControllerVisible` mirrors the player's own controller taps so the
 *    screen chrome (top/bottom bars) can follow: tap video → controls + chrome
 *    show together, tap again → both hide.
 *  - `speed` 0.5×–2×, plus automatic resume from the last saved position and a
 *    save every couple of seconds so closing the viewer never loses the spot.
 *  - `onEnded` lets the viewer play the next clip ("play all").
 */
@Composable
fun VideoPlayer(
    uri: String,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    speed: Float = 1f,
    onControllerVisible: (Boolean) -> Unit = {},
    onEnded: () -> Unit = {}
) {
    val context = LocalContext.current
    val ended by rememberUpdatedState(onEnded)
    val exoPlayer = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(uri))
            val saved = VideoProgressStore.position(context, uri)
            if (saved > 1500) seekTo(saved)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    VideoProgressStore.save(context, uri, 0L, exoPlayer.duration)
                    ended()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            VideoProgressStore.save(
                context,
                uri,
                exoPlayer.currentPosition,
                if (exoPlayer.duration > 0) exoPlayer.duration else 0L
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }
    LaunchedEffect(exoPlayer, speed) {
        exoPlayer.setPlaybackSpeed(speed.coerceIn(0.25f, 3f))
    }
    LaunchedEffect(exoPlayer, active) {
        if (active) exoPlayer.play() else exoPlayer.pause()
        if (active) {
            while (isActive) {
                delay(2000)
                if (exoPlayer.isPlaying) {
                    VideoProgressStore.save(
                        context,
                        uri,
                        exoPlayer.currentPosition,
                        if (exoPlayer.duration > 0) exoPlayer.duration else 0L
                    )
                }
            }
        }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
                setControllerVisibilityListener(object : PlayerView.ControllerVisibilityListener {
                    override fun onVisibilityChanged(visibility: Int) {
                        onControllerVisible(visibility == View.VISIBLE)
                    }
                })
            }
        },
        update = { view ->
            if (view.player != exoPlayer) view.player = exoPlayer
        },
        modifier = modifier.fillMaxSize()
    )
}
