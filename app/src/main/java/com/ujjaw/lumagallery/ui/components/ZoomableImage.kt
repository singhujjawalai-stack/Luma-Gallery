package com.ujjaw.lumagallery.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

class ZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var container by mutableStateOf(IntSize.Zero)
    var imageWidth by mutableIntStateOf(0)
    var imageHeight by mutableIntStateOf(0)
    val zoomed: Boolean get() = scale > 1.02f

    /** Size the fitted photo takes on screen at scale 1 (ContentScale.Fit). */
    private fun fitted(): Offset {
        val cw = container.width.toFloat()
        val ch = container.height.toFloat()
        if (cw <= 0f || ch <= 0f || imageWidth <= 0 || imageHeight <= 0) return Offset(cw, ch)
        val s = min(cw / imageWidth, ch / imageHeight)
        return Offset(imageWidth * s, imageHeight * s)
    }

    /**
     * Furthest the photo can move before one of its edges reaches a screen
     * edge. Uses the photo's real drawn size, so a wide photo on a tall screen
     * does not slide far into empty space.
     */
    fun maxOffset(): Offset {
        val f = fitted()
        val cw = container.width.toFloat()
        val ch = container.height.toFloat()
        return Offset(
            max(0f, (f.x * scale - cw) / 2f),
            max(0f, (f.y * scale - ch) / 2f)
        )
    }

    /** Keeps the photo on screen. Returns true when it had to be moved back. */
    fun clampPan(): Boolean {
        val m = maxOffset()
        val next = Offset(offset.x.coerceIn(-m.x, m.x), offset.y.coerceIn(-m.y, m.y))
        val limited = next != offset
        offset = next
        return limited
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /**
     * Lets the photo glide on after a quick swipe, with the same feel as a
     * scroll: the speed decays frame by frame and the glide stops when an edge
     * is reached.
     */
    suspend fun fling(velocity: Offset) {
        var v = velocity
        var last = 0L
        while (v.getDistance() > 40f) {
            val now = withFrameNanos { it }
            if (last == 0L) {
                last = now
                continue
            }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
            last = now
            offset += v * dt
            if (clampPan()) break
            v *= exp(-4.5f * dt)
        }
    }
}

@Composable
fun ZoomableImage(
    uri: String,
    modifier: Modifier = Modifier,
    onZoomChanged: (Boolean) -> Unit = {},
    onTap: () -> Unit = {},
    onState: (ZoomState) -> Unit = {}
) {
    val state = remember(uri) { ZoomState() }
    val scope = rememberCoroutineScope()
    // Plain holder: changing the running glide must not recompose the viewer.
    val glide = remember(uri) { arrayOfNulls<Job>(1) }

    // Only report a change when the photo really enters or leaves zoom, not on
    // every pinch step — that used to recompose the whole viewer while pinching.
    LaunchedEffect(state) {
        snapshotFlow { state.zoomed }.collect { onZoomChanged(it) }
    }
    LaunchedEffect(state) { onState(state) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(uri)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            onState = { painterState ->
                if (painterState is AsyncImagePainter.State.Success) {
                    val d = painterState.result.drawable
                    state.imageWidth = d.intrinsicWidth.coerceAtLeast(0)
                    state.imageHeight = d.intrinsicHeight.coerceAtLeast(0)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    state.container = it
                    onState(state)
                }
                // The touch handlers must sit OUTSIDE the layers below. Inside a
                // scaled layer the touch positions arrive divided by the zoom,
                // so a 250 px drag would move the photo only 100 px at 2.5x —
                // that is the slow, lagging drag.
                .pointerInput(uri) {
                    val tracker = VelocityTracker()
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        glide[0]?.cancel()
                        tracker.resetTracking()
                        while (true) {
                            val event = awaitPointerEvent()
                            val down = event.changes.filter { it.pressed }
                            if (down.isEmpty()) break
                            val interactive = down.size > 1 || state.zoomed
                            if (interactive) {
                                val zoom = event.calculateZoom()
                                // Take the movement straight from the finger that
                                // drives the drag, never an average, so one still
                                // finger cannot slow the photo down.
                                val pan = if (down.size > 1) event.calculatePan()
                                else down.firstOrNull()?.positionChange() ?: Offset.Zero
                                if (zoom != 1f || pan != Offset.Zero) {
                                    val next = (state.scale * zoom).coerceIn(1f, 8f)
                                    if (next <= 1f) {
                                        state.reset()
                                    } else {
                                        // Follow the finger 1:1, no easing.
                                        state.scale = next
                                        state.offset += pan
                                        state.clampPan()
                                    }
                                }
                                down.firstOrNull()?.let {
                                    tracker.addPosition(it.uptimeMillis, it.position)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChange() != Offset.Zero) change.consume()
                                }
                            }
                        }
                        // A quick swipe keeps moving for a moment, then slows
                        // down and stops at the edge.
                        val v = tracker.calculateVelocity()
                        val vOff = Offset(v.x, v.y)
                        if (state.zoomed && vOff.getDistance() > 250f) {
                            glide[0] = scope.launch { state.fling(vOff) }
                        }
                    }
                }
                .pointerInput(uri) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onDoubleTap = { tap ->
                            glide[0]?.cancel()
                            if (state.zoomed) {
                                state.reset()
                            } else {
                                state.scale = 2.5f
                                // Keep the spot you tapped under your finger instead
                                // of always zooming into the centre.
                                val centre = Offset(
                                    state.container.width / 2f,
                                    state.container.height / 2f
                                )
                                state.offset = (centre - tap) * (state.scale - 1f)
                                state.clampPan()
                            }
                        }
                    )
                }
                // The photo moves on its own layer, apart from the zoom, so a
                // drag always moves it exactly as far as the finger moves.
                .graphicsLayer {
                    translationX = state.offset.x
                    translationY = state.offset.y
                }
                .graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                }
        )
    }
}
