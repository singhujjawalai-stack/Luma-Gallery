package com.ujjaw.lumagallery.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar as ExoTimeBar
import com.ujjaw.lumagallery.util.SeekThumbCache
import com.ujjaw.lumagallery.util.VideoProgressStore
import com.ujjaw.lumagallery.util.extractSeekFrame
import com.ujjaw.lumagallery.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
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

/** What the side bar shows while the user swipes. */
private data class LevelState(val brightness: Boolean, val percent: Float)

/** What the seek-bar tooltip shows while the user drags the bar. */
private data class ScrubState(val fraction: Float, val positionMs: Long)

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
    /** Called when the finger lifts. */
    var onEnd: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val slop = 3f * resources.displayMetrics.density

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
                    var parent = parent
                    while (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(true)
                        parent = parent.parent
                    }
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
                    onDrag?.invoke(downX < width / 2f, ev.y - downY, height.coerceAtLeast(1))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                onEnd?.invoke()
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
 *  - Swipe up/down on the left half for brightness, right half for volume, with
 *    a level bar on the side being adjusted.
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
    val density = LocalDensity.current
    val ended by rememberUpdatedState(onEnded)
    var level by remember { mutableStateOf<LevelState?>(null) }

    // Seek-bar preview: while the user drags the bar, show the still at that
    // point in an overflow tooltip above the finger and pause playback, so
    // the picture does not fight the drag. Playback resumes on release.
    var scrub by remember { mutableStateOf<ScrubState?>(null) }
    var scrubThumb by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var scrubXpx by remember { mutableStateOf(0) }
    var playerWidthPx by remember { mutableStateOf(0) }
    var wasPlayingBeforeScrub by remember { mutableStateOf(false) }
    // Live scrub seeks are throttled: at most one every 90 ms, and only to a
    // spot at least 250 ms from the last one. The player renders that frame
    // itself, so the preview follows the finger with no extra decoding.
    var lastScrubSeekMs by remember { mutableStateOf(0L) }
    var lastScrubSeekAt by remember { mutableStateOf(0L) }
    var scrubGen by remember { mutableStateOf(0) }
    LaunchedEffect(scrub?.positionMs) {
        val s = scrub ?: run { scrubThumb = null; return@LaunchedEffect }
        scrubGen++
        val gen = scrubGen
        // Wait for the finger to settle before asking the decoder for a still:
        // extracting on every move event pegs a codec thread and the picture
        // never lands during a fast drag.
        delay(250)
        if (scrubGen != gen || scrub == null) return@LaunchedEffect
        val bucket = (s.positionMs / 1500L).toInt()
        val cached = SeekThumbCache.get(uri, bucket)
        if (cached != null) {
            scrubThumb = cached
            return@LaunchedEffect
        }
        val frame = extractSeekFrame(context, uri, s.positionMs) ?: return@LaunchedEffect
        SeekThumbCache.put(uri, bucket, frame)
        if (scrubGen == gen && scrub != null && kotlin.math.abs(scrub!!.positionMs - s.positionMs) <= 1500L) {
            scrubThumb = frame
        }
    }
    LaunchedEffect(level) {
        if (level != null) {
            delay(700)
            level = null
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
        // While this screen is open, pressing Home can shrink playback to PiP.
        com.ujjaw.lumagallery.util.PlaybackState.videoVisible = true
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
            com.ujjaw.lumagallery.util.PlaybackState.videoVisible = false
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
    // If the live seek already shows the frame at the drag point, the tooltip
    // still is not needed; clear it so the picture is never a stale one.
    LaunchedEffect(scrub, exoPlayer.currentPosition) {
        val s = scrub ?: return@LaunchedEffect
        if (exoPlayer.playbackState == Player.STATE_READY &&
            kotlin.math.abs(exoPlayer.currentPosition - s.positionMs) <= 300L
        ) {
            scrubThumb = null
        }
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
                        level = LevelState(true, dragStart[0] * 100f)
                        // (see the about line above)
                    } else if (audio != null) {
                        dragStartVol[0] = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        level = LevelState(false, dragStartVol[0] * 100f / max)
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
                            level = LevelState(true, next * 100f)
                        }
                    } else if (audio != null) {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val exact = (dragStartVol[0] - fraction * max).coerceIn(0f, max.toFloat())
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, exact.roundToInt(), 0)
                        // Show the exact value, not the rounded step, so the bar moves smoothly.
                        level = LevelState(false, exact * 100f / max)
                    }
                }
                layout
            },
            update = { layout ->
                val playerView = layout.getChildAt(0) as? PlayerView
                if (playerView?.player !== exoPlayer) playerView?.player = exoPlayer
                // Find the built-in seek bar and listen for scrubbing, so the
                // frame at the drag point can be previewed while dragging.
                val timeBar = findTimeBar(playerView)
                if (timeBar != null && timeBar.getTag(SCRUB_TAG) !== exoPlayer) {
                    timeBar.setTag(SCRUB_TAG, exoPlayer)
                    timeBar.addListener(object : ExoTimeBar.OnScrubListener {
                        override fun onScrubStart(timeBar: ExoTimeBar, position: Long) {
                            wasPlayingBeforeScrub = exoPlayer.isPlaying
                            if (wasPlayingBeforeScrub) exoPlayer.pause()
                            lastScrubSeekMs = position
                            lastScrubSeekAt = System.currentTimeMillis()
                            val d = exoPlayer.duration.coerceAtLeast(1L)
                            scrub = ScrubState((position.toFloat() / d).coerceIn(0f, 1f), position)
                            scrubXpx = (position.toFloat() / d * playerWidthPx).roundToInt()
                        }

                        override fun onScrubMove(timeBar: ExoTimeBar, position: Long) {
                            val d = exoPlayer.duration.coerceAtLeast(1L)
                            // Throttled live seek: the player shows the frame at the
                            // drag point almost at once, so the preview tracks the
                            // finger instead of waiting for a still to be decoded.
                            val now = System.currentTimeMillis()
                            if (now - lastScrubSeekAt >= 90L &&
                                kotlin.math.abs(position - lastScrubSeekMs) >= 250L
                            ) {
                                lastScrubSeekMs = position
                                lastScrubSeekAt = now
                                exoPlayer.seekTo(position)
                            }
                            scrub = ScrubState((position.toFloat() / d).coerceIn(0f, 1f), position)
                            scrubXpx = (position.toFloat() / d * playerWidthPx).roundToInt()
                        }

                        override fun onScrubStop(timeBar: ExoTimeBar, position: Long, canceled: Boolean) {
                            if (!canceled && position != lastScrubSeekMs) exoPlayer.seekTo(position)
                            scrub = null
                            scrubThumb = null
                            if (wasPlayingBeforeScrub) exoPlayer.play()
                        }
                    })
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { playerWidthPx = it.size.width }
        )
        // Frame preview above the finger while the seek bar is dragged.
        scrub?.let { s ->
            val thumbWidthDp = 132.dp
            val thumbPx = with(density) { thumbWidthDp.toPx().roundToInt() }
            val leftPx = (scrubXpx - thumbPx / 2).coerceIn(0, (playerWidthPx - thumbPx).coerceAtLeast(0))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(leftPx, 0) }
                    .padding(bottom = 92.dp)
                    .width(thumbWidthDp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(6.dp)
            ) {
                val still = scrubThumb
                if (still != null) {
                    Image(
                        bitmap = still.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(thumbWidthDp)
                            .height(74.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                } else {
                    Box(
                        Modifier
                            .width(thumbWidthDp)
                            .height(74.dp)
                            .background(Color(0xFF2A2A33))
                    )
                }
                Text(
                    text = formatDuration(s.positionMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        level?.let { lv ->
            val percent = lv.percent.roundToInt().coerceIn(0, 100)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .align(if (lv.brightness) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 24.dp)
            ) {
                Text(
                    text = if (lv.brightness) "Brightness" else "Volume",
                    color = Color.White,
                    fontSize = 11.sp
                )
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(14.dp)
                        .height(190.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxHeight(lv.percent.coerceIn(0f, 100f) / 100f)
                            .width(14.dp)
                            .background(Color.White)
                    )
                }
                Text(
                    text = "$percent%",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private const val SCRUB_TAG = 0x6C756D61

/** Finds the player's built-in seek bar inside its controller view tree. */
private fun findTimeBar(root: View?): DefaultTimeBar? {
    if (root == null) return null
    if (root is DefaultTimeBar) return root
    if (root is android.view.ViewGroup) {
        for (i in 0 until root.childCount) {
            val found = findTimeBar(root.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}
