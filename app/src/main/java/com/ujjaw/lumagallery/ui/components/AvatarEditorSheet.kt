package com.ujjaw.lumagallery.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Rotate90DegreesCcw
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.decodeFileScaled
import com.ujjaw.lumagallery.util.decodeScaled
import com.ujjaw.lumagallery.util.rotateBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SheetMuted = Color(0xFF8A8FA3)

/**
 * Choose the photo that represents a person, then frame it with drag/pinch and
 * rotate it. The result is saved inside the app as the person's avatar, so the
 * original photo in the gallery is never modified.
 *
 * [initialSource] opens the crop editor straight away on an existing cover (the
 * original gallery photo when known, otherwise the saved avatar file), so a
 * cover that is already set can be re-framed instead of only replaced.
 *
 * [initialFaces] are the group's candidate face crops, used when there is no
 * saved cover: editing then works on the automatic crop the card shows, so
 * "Edit cover photo" never drops the user into the picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvatarEditorSheet(
    person: PersonEntity,
    faces: List<FaceEntity>,
    initialSource: String? = null,
    initialFaces: List<FaceEntity> = emptyList(),
    onSaved: (path: String, sourceUri: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember(faces) {
        faces.mapNotNull { MediaLib.find(it.mediaUri) }
            .distinctBy { it.uri }
            .sortedByDescending { it.dateTaken }
            .take(80)
    }
    // Either a gallery photo the user just picked, or an existing cover being
    // re-edited. Null means nothing has been picked yet.
    // The automatic face crop shown on the card, taken straight from the bitmap
    // cache so "Edit cover photo" opens instantly on exactly the crop the user
    // sees. When it isn't cached yet, fall back to the photo the cover comes
    // from — still an editor, never the picker.
    val cachedAuto = remember(initialSource, initialFaces) {
        if (initialSource != null) null
        else initialFaces.firstNotNullOfOrNull { FaceBitmapCache.peek(it) }
    }
    var source by remember {
        mutableStateOf(
            initialSource ?: if (cachedAuto == null && initialFaces.isNotEmpty()) {
                val face = initialFaces.first()
                MediaLib.find(face.mediaUri)?.uri ?: MediaLib.norm(face.mediaUri)
            } else null
        )
    }
    var autoCrop by remember { mutableStateOf(cachedAuto) }
    var saving by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PeopleSheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
        ) {
            when {
                source == null && autoCrop == null -> {
                    Row(
                        Modifier.padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    PersonAvatar(person, faces, 56.dp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(
                            "Group photo",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        Text(
                            "Pick a photo, then frame the face.",
                            color = SheetMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                Text(
                    "The original photo is not modified — the avatar is saved only in Luma.",
                    color = SheetMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                if (person.avatarPath.isNotBlank()) {
                    TextButton(
                        onClick = {
                            AvatarStore.delete(person.avatarPath)
                            onSaved("", "")
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Text("Reset to automatic cover", color = PeopleAccent, fontSize = 13.sp)
                    }
                }
                if (photos.isEmpty()) {
                    Text(
                        "No photos available for this person right now.",
                        color = SheetMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(photos, key = { it.uri }) { p ->
                            AsyncImage(
                                model = p.uri,
                                contentDescription = p.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { source = p.uri }
                            )
                        }
                    }
                }
            } else -> {
                val from = source ?: ""
                CropEditor(
                    source = from.ifBlank { null },
                    bitmap = if (source == null) autoCrop else null,
                    autoCrop = source == null,
                    fallbackSource = person.avatarPath.takeIf { it.isNotBlank() && it != from },
                    saving = saving,
                    // Editing the automatic crop has no photo screen behind it,
                    // so Back closes the sheet instead of returning to the picker.
                    onCancel = {
                        if (source == null) onDismiss() else source = null
                    },
                    onSave = { out ->
                        saving = true
                        scope.launch {
                            val path = AvatarStore.save(context, person.id, out)
                            saving = false
                            if (path != null) {
                                if (path != person.avatarPath) AvatarStore.delete(person.avatarPath)
                                // Reopen a gallery photo next time, but if we were
                                // editing the saved cover itself, point at the new
                                // file — the old one has just been deleted.
                                val nextSource = if (from.startsWith("content://")) from else path
                                onSaved(path, nextSource)
                            }
                            source = null
                        }
                    }
                )
                }
            }
        }
    }
}

@Composable
private fun CropEditor(
    source: String?,
    bitmap: Bitmap?,
    autoCrop: Boolean,
    fallbackSource: String?,
    saving: Boolean,
    onCancel: () -> Unit,
    onSave: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val key = source ?: "auto"
    var original by remember(key, bitmap) { mutableStateOf(bitmap) }
    var rotated by remember(key, bitmap) { mutableStateOf<Bitmap?>(null) }
    var rotation by remember(key, bitmap) { mutableStateOf(0) }
    var scale by remember(key, bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(key, bitmap) { mutableStateOf(Offset.Zero) }
    var canvasPx by remember { mutableFloatStateOf(0f) }
    var failed by remember(key, bitmap) { mutableStateOf(false) }

    LaunchedEffect(key, bitmap) {
        if (bitmap != null) {
            original = bitmap
            failed = false
            return@LaunchedEffect
        }
        suspend fun load(path: String): Bitmap? = withContext(Dispatchers.IO) {
            // Existing covers are reopened from their saved file (a plain path);
            // freshly picked photos come from MediaStore (a content URI).
            // Decode at the editor's own size (about 380dp wide on screen):
            // bigger only wastes memory, and the full photo — not a
            // pre-cropped centre — is what the user frames.
            val isFile = !path.startsWith("content://") && !path.startsWith("file://")
            if (isFile) decodeFileScaled(path, 1200)
            else decodeScaled(context, Uri.parse(path), 1200)
        }
        val first = source
        original = first?.let { load(it) } ?: fallbackSource?.let { load(it) }
        failed = original == null
    }
    LaunchedEffect(original, rotation) {
        val src = original ?: return@LaunchedEffect
        rotated = withContext(Dispatchers.IO) {
            if (rotation % 360 == 0) src else rotateBitmap(src, rotation.toFloat())
        }
        scale = 1f
        offset = Offset.Zero
    }

    fun clampPan(w: Float, h: Float, c: Float) {
        if (c <= 0f) return
        // Fit: the whole photo height/width fits the square canvas.
        val baseScale = c / max(w, h)
        val maxX = ((w * baseScale * scale) - c) / 2f
        val maxY = ((h * baseScale * scale) - c) / 2f
        offset = Offset(
            offset.x.coerceIn(-maxX.coerceAtLeast(0f), maxX.coerceAtLeast(0f)),
            offset.y.coerceIn(-maxY.coerceAtLeast(0f), maxY.coerceAtLeast(0f))
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Frame the group photo",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
        )
        Text("Drag to move · pinch to zoom", color = SheetMuted, fontSize = 12.sp)
        Text(
            "The bright square is exactly what gets saved.",
            color = SheetMuted,
            fontSize = 11.sp,
            textAlign = TextAlign.Center
        )
        if (autoCrop) {
            Text(
                "Editing this group's automatic face crop",
                color = SheetMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }

        val bmp = rotated
        Box(
            Modifier
                // Cap the square so it fits the sheet in landscape too and the
                // rotate/save buttons stay reachable.
                .sizeIn(maxWidth = 380.dp)
                .fillMaxWidth()
                .padding(top = 12.dp)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, Color(0xFF3A3A48), RoundedCornerShape(14.dp))
                .background(Color(0xFF23232E)),
            contentAlignment = Alignment.Center
        ) {
            if (bmp == null && failed) {
                Text(
                    "Couldn't open this photo. Pick another one.",
                    color = SheetMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(24.dp)
                )
            } else if (bmp == null) {
                CircularProgressIndicator(color = PeopleAccent)
            } else {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    // Fit (not Crop): the whole photo is visible first. Pinch
                    // in to frame the part you want — nothing is forced.
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasPx = it.width.toFloat() }
                        // The gesture handler sits OUTSIDE the layers: inside a
                        // scaled layer the touch movement arrives divided by the
                        // zoom, so the frame would crawl behind the finger.
                        .pointerInput(bmp) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val next = (scale * zoom).coerceIn(1f, 5f)
                                if (next <= 1f) offset = Offset.Zero else offset += pan
                                scale = next
                                clampPan(bmp.width.toFloat(), bmp.height.toFloat(), canvasPx)
                            }
                        }
                        // The photo moves on its own layer, apart from the zoom.
                        .graphicsLayer {
                            translationX = offset.x
                            translationY = offset.y
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                )
                // The photo is shown whole (Fit), so at rest it is wider or
                // taller than the square frame. Dim everything outside the crop
                // and outline the crop, so the preview is exactly the saved
                // square — not a guess.
                Canvas(Modifier.fillMaxSize()) {
                    val c = canvasPx
                    if (c <= 0f) return@Canvas
                    val w = bmp.width.toFloat()
                    val h = bmp.height.toFloat()
                    val eff = (c / max(w, h) * scale).coerceAtLeast(0.0001f)
                    val cropPx = (min(min(w, h), c / eff) * eff).coerceIn(1f, c)
                    val cx = (c / 2f + offset.x).coerceIn(cropPx / 2f, c - cropPx / 2f)
                    val cy = (c / 2f + offset.y).coerceIn(cropPx / 2f, c - cropPx / 2f)
                    val left = cx - cropPx / 2f
                    val top = cy - cropPx / 2f
                    val dim = Color.Black.copy(alpha = 0.6f)
                    drawRect(dim, Offset.Zero, Size(c, top))
                    drawRect(dim, Offset(0f, top + cropPx), Size(c, c - top - cropPx))
                    drawRect(dim, Offset(0f, top), Size(left, cropPx))
                    drawRect(dim, Offset(left + cropPx, top), Size(c - left - cropPx, cropPx))
                    drawRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset(left, top),
                        size = Size(cropPx, cropPx),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = {
                    rotation = (rotation + 90) % 360
                    scale = 1f
                    offset = Offset.Zero
                },
                enabled = !saving
            ) {
                Icon(Icons.Filled.Rotate90DegreesCcw, null, tint = PeopleAccent, modifier = Modifier.size(18.dp))
                Text("Rotate", color = PeopleAccent, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, enabled = !saving) { Text("Back") }
                Button(
                    onClick = {
                        val src = bmp ?: return@Button
                        val c = canvasPx
                        if (c <= 0f) return@Button
                        val w = src.width.toFloat()
                        val h = src.height.toFloat()
                        // The bitmap is painted centred with ContentScale.Fit
                        // (the longer side fits the square), then the layer is
                        // scaled around its centre and translated. Invert
                        // exactly that so the saved square matches the framing.
                        val baseScale = c / max(w, h)
                        fun imgX(px: Float) = w / 2f + (px - c / 2f - offset.x) / (scale * baseScale)
                        fun imgY(py: Float) = h / 2f + (py - c / 2f - offset.y) / (scale * baseScale)
                        val left = imgX(0f).roundToInt().coerceIn(0, src.width - 1)
                        val top = imgY(0f).roundToInt().coerceIn(0, src.height - 1)
                        val right = imgX(c).roundToInt().coerceIn(left + 1, src.width)
                        val bottom = imgY(c).roundToInt().coerceIn(top + 1, src.height)
                        val side = min(right - left, bottom - top).coerceAtLeast(1)
                        val x = ((left + right - side) / 2).coerceIn(0, src.width - side)
                        val y = ((top + bottom - side) / 2).coerceIn(0, src.height - side)
                        val crop = Bitmap.createBitmap(src, x, y, side, side)
                        val out = Bitmap.createScaledBitmap(crop, 512, 512, true)
                        if (crop !== src) crop.recycle()
                        onSave(out)
                    },
                    enabled = !saving && bmp != null
                ) {
                    Text(if (saving) "Saving…" else "Use photo")
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}
