package com.ujjaw.lumagallery.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.ujjaw.lumagallery.util.VideoProgressStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * FrameLayout around the player that catches vertical swipes: the left half
 * changes screen brightness, the right half changes media volume. Taps and
 * horizontal swipes still reach the player controller.
 */
private class PlayerGestureLayout(context: Context) : FrameLayout(context) {
    /** Called once when a vertical drag starts: true when it began on the left half. */
    var onStart: ((left: Boolean) -> Unit)? = null
    /** Called on every move with the total vertical distance since the drag started. */
    var onDrag: ((left: Boolean, totalDy: Float, heightPx: Int) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val slop = 6f * resources.displayMetrics.density

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                if (!dragging && dy > slop && dy > dx) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onStart?.invoke(downX < width / 2f)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val totalDy = ev.y - downY
                    onDrag?.invoke(downX < width / 2f, totalDy, height.coerceAtLeast(1))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}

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
 *  - Swipe up/down on the left half for brightness, right half for volume.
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
    var hint by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(900)
            hint = null
        }
    }

    // Values at the moment the current drag started, so a swipe of 300 px moves
    // the level by 300/height of the full range instead of rounding every step.
    val dragStart = remember { floatArrayOf(0f) }
    val dragStartVol = remember { IntArray(1) }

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

    Box(modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                val layout = PlayerGestureLayout(ctx)
                val playerView = PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    setControllerVisibilityListener(object : PlayerView.ControllerVisibilityListener {
                        override fun onVisibilityChanged(visibility: Int) {
                            onControllerVisible(visibility == View.VISIBLE)
                        }
                    })
                }
                layout.addView(
                    playerView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                layout.onStart = { left ->
                    if (left) {
                        val attrs = ctx.findActivity()?.window?.attributes
                        dragStart[0] = if (attrs != null && attrs.screenBrightness >= 0f) {
                            attrs.screenBrightness
                        } else {
                            Settings.System.getInt(
                                ctx.contentResolver,
                                Settings.System.SCREEN_BRIGHTNESS,
                                128
                            ) / 255f
                        }
                    } else if (audio != null) {
                        dragStartVol[0] = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    }
                }
                layout.onDrag = { left, totalDy, heightPx ->
                    val fraction = totalDy / heightPx
                    if (left) {
                        val window = ctx.findActivity()?.window
                        if (window != null) {
                            val next = (dragStart[0] - fraction).coerceIn(0.02f, 1f)
                            val attrs = window.attributes
                            attrs.screenBrightness = next
                            window.attributes = attrs
                            hint = "Brightness" to (next * 100).roundToInt()
                        }
                    } else if (audio != null) {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val next = (dragStartVol[0] - fraction * max).roundToInt().coerceIn(0, max)
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        hint = "Volume" to (next * 100 / max)
                    }
                }
                layout
            },
            update = { layout ->
                val playerView = layout.getChildAt(0) as? PlayerView
                if (playerView?.player !== exoPlayer) playerView?.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )
        hint?.let { (label, percent) ->
            Text(
                text = "$label  $percent%",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
