package com.ujjaw.lumagallery.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.FaceCropStore
import com.ujjaw.lumagallery.util.decodeScaled
import com.ujjaw.lumagallery.util.similarity
import com.ujjaw.lumagallery.util.toFloats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

val PeopleAccent = Color(0xFF9DB8FF)
val PeopleDanger = Color(0xFFFF5252)
val PeopleSheetBg = Color(0xFF15151B)
private val PeopleMuted = Color(0xFF8A8FA3)
private val PeopleAvatarBg = Color(0xFF26262E)

private val PERSON_NUMBER = Regex("^Person\\s+\\d+$", RegexOption.IGNORE_CASE)

/** "Person 37" is not a name — show those groups as unnamed. */
fun personLabel(name: String): String {
    val n = name.trim()
    return if (n.isEmpty() || PERSON_NUMBER.matches(n)) "Unnamed" else n
}

fun isNamedPerson(name: String): Boolean = personLabel(name) != "Unnamed"

/** Cosine identity similarity between two faces; -1 when either has no vector. */
fun faceSimilarity(a: FaceEntity?, b: FaceEntity?): Float {
    val va = a?.embedding?.toFloats() ?: return -1f
    val vb = b?.embedding?.toFloats() ?: return -1f
    return similarity(va, vb)
}

/**
 * Face crops are expensive to decode, so keep a small in-memory cache. The People
 * grid, the picker sheet and the person page all share it.
 */
object FaceBitmapCache {
    private val cache = LruCache<String, Bitmap>(160)

    private fun keyOf(face: FaceEntity, maxPx: Int) =
        "${face.mediaUri}|${face.l},${face.t},${face.r},${face.b}|$maxPx"

    /** An already-decoded crop, or null. Never decodes, so callers stay instant. */
    fun peek(face: FaceEntity, maxPx: Int = DISPLAY_PX): Bitmap? = cache.get(keyOf(face, maxPx))

    /**
     * Small display size used everywhere a face is shown. Crops are saved to
     * disk at [FaceCropStore.CROP_PX] (256) and read back instantly; 256px is
     * crisp on a 70–190dp avatar and ~10x cheaper to decode than the photo.
     */
    const val DISPLAY_PX = 256

    suspend fun load(context: Context, face: FaceEntity, maxPx: Int = DISPLAY_PX): Bitmap? {
        val key = keyOf(face, maxPx)
        cache.get(key)?.let { return it }
        // Fast path: a crop saved by an earlier visit. Reading one small JPEG
        // is far cheaper than decoding the whole photo to cut out a face.
        val saved = withContext(Dispatchers.IO) {
            FaceCropStore.load(context, face.id, face.l, face.t, face.r, face.b)
        }
        if (saved != null) {
            cache.put(key, saved)
            return saved
        }
        val bmp = withContext(Dispatchers.IO) { cropFace(context, face, maxPx) } ?: return null
        cache.put(key, bmp)
        // Remember it so the next screen — and the next app start — is instant.
        withContext(Dispatchers.IO) {
            FaceCropStore.save(context, face.id, face.l, face.t, face.r, face.b, bmp)
        }
        return bmp
    }

    /**
     * Loads crops for [faces] ahead of time, in order, so a list like the
     * merge picker shows faces instead of grey circles. First time on a
     * device this still decodes each photo once and saves the crop; after
     * that it only reads small files.
     */
    suspend fun warm(context: Context, faces: List<FaceEntity>) {
        for (face in faces) {
            if (load(context, face) == null) continue
        }
    }

    private fun cropFace(context: Context, face: FaceEntity, maxPx: Int): Bitmap? {
        return try {
            // Faces can store an older, volume-less URI; prefer the live item and
            // normalize otherwise so the decoder can still open the photo.
            val uri = Uri.parse(MediaLib.find(face.mediaUri)?.uri ?: MediaLib.norm(face.mediaUri))
            val src = decodeScaled(context, uri, maxPx) ?: return null
            val l = (face.l * src.width).toInt()
            val t = (face.t * src.height).toInt()
            val r = (face.r * src.width).toInt()
            val b = (face.b * src.height).toInt()
            val w = (r - l).coerceAtLeast(1)
            val h = (b - t).coerceAtLeast(1)
            // A little padding makes the crop read as a portrait instead of a tight box.
            val pad = (max(w, h) * 0.18f).toInt()
            val left = (l - pad).coerceIn(0, src.width - 1)
            val top = (t - pad).coerceIn(0, src.height - 1)
            val right = (r + pad).coerceIn(left + 1, src.width)
            val bottom = (b + pad).coerceIn(top + 1, src.height)
            val cropped = Bitmap.createBitmap(src, left, top, right - left, bottom - top)
            if (cropped !== src) src.recycle()
            cropped
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Custom group avatars live in the app's own storage, so choosing or cropping one
 * never modifies the original photo. A missing file simply falls back to a face
 * crop.
 */
object AvatarStore {
    private val cache = LruCache<String, Bitmap>(24)

    fun peek(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        return cache.get(path)
    }

    fun load(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        cache.get(path)?.let { return it }
        val bmp = try {
            BitmapFactory.decodeFile(path)
        } catch (e: Exception) {
            null
        }
        if (bmp != null) cache.put(path, bmp)
        return bmp
    }

    suspend fun save(context: Context, personId: Long, bitmap: Bitmap): String? =
        withContext(Dispatchers.IO) {
            try {
                val dir = File(context.filesDir, "person_avatars").apply { mkdirs() }
                // A fresh name per save: avatar loaders are keyed by path, so
                // writing over the old file would keep showing the old crop.
                val file = File(dir, "person_${personId}_${System.currentTimeMillis()}.jpg")
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                cache.put(file.absolutePath, bitmap)
                file.absolutePath
            } catch (e: Exception) {
                null
            }
        }

    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        cache.remove(path)
        runCatching { File(path).delete() }
    }
}

/** Circular avatar built from an actual face crop (never the whole photo). */
@Composable
fun FaceAvatar(
    face: FaceEntity?,
    size: Dp,
    modifier: Modifier = Modifier
) {
    FaceAvatar(listOfNotNull(face), size, modifier)
}

/**
 * Avatar with fallbacks: a group's largest face can come from a photo the
 * decoder cannot open (cloud-backed, corrupt or unsupported), which used to
 * leave the card blank. Each candidate crop is tried in order until one loads.
 * When [customPath] is set, that saved image wins over the face crops.
 */
@Composable
fun FaceAvatar(
    faces: List<FaceEntity?>,
    size: Dp,
    modifier: Modifier = Modifier,
    customPath: String? = null
) {
    val context = LocalContext.current
    val candidates = faces.filterNotNull().distinctBy { it.id }
    val key = candidates.joinToString("|") { it.id.toString() }
    // Anything already decoded (cache or a just-saved custom cover) shows
    // at once, so cards never flash blank while the sheet opens.
    val instant = remember(key, customPath) {
        AvatarStore.peek(customPath) ?: candidates.firstNotNullOfOrNull { FaceBitmapCache.peek(it) }
    }
    var bmp by remember(key, customPath) { mutableStateOf(instant) }
    LaunchedEffect(key, customPath) {
        if (bmp != null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) { AvatarStore.load(customPath) }
        if (bmp != null) return@LaunchedEffect
        for (candidate in candidates) {
            val loaded = FaceBitmapCache.load(context, candidate)
            if (loaded != null) {
                bmp = loaded
                break
            }
        }
    }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(PeopleAvatarBg),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Filled.Person,
                contentDescription = null,
                tint = Color(0xFF4A4A5A),
                modifier = Modifier.size(size * 0.55f)
            )
        }
    }
}

/** A person's chosen photo when set, otherwise the best available face crop. */
@Composable
fun PersonAvatar(
    person: PersonEntity,
    faces: List<FaceEntity?>,
    size: Dp,
    modifier: Modifier = Modifier
) {
    FaceAvatar(faces, size, modifier, person.avatarPath)
}

/**
 * Visual person chooser. Instead of a text list of "Person 1…Person 350", this
 * shows the faces themselves, optionally ordered by similarity to the face being
 * corrected so the right person is usually the first tile.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonPickerSheet(
    title: String,
    persons: List<PersonEntity>,
    repFaces: Map<Long, List<FaceEntity>>,
    subtitle: String? = null,
    excludeIds: Set<Long> = emptySet(),
    referenceFaces: List<FaceEntity> = emptyList(),
    onSelect: (PersonEntity) -> Unit,
    onNewPerson: (() -> Unit)? = null,
    onNotAPerson: (() -> Unit)? = null,
    onRemoveFromPerson: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val referenceFace = referenceFaces.firstOrNull()
    val pickerContext = LocalContext.current
    val warmKey = remember(persons, excludeIds) {
        persons.filter { it.id !in excludeIds }.joinToString(",") { it.id.toString() }
    }
    // Decode (once) and save each cover crop before the tiles ask for them,
    // so the picker opens with faces present instead of blank circles.
    LaunchedEffect(warmKey) {
        val covers = persons.asSequence()
            .filter { it.id !in excludeIds }
            .mapNotNull { p -> repFaces[p.id]?.firstOrNull() }
            .toList()
        FaceBitmapCache.warm(pickerContext, covers)
    }

    val candidates = remember(persons, excludeIds, query, referenceFace) {
        persons.asSequence()
            .filter { it.id !in excludeIds }
            .filter { query.isBlank() || personLabel(it.name).contains(query, ignoreCase = true) }
            .sortedWith(
                if (referenceFace != null) {
                    compareByDescending { p -> faceSimilarity(repFaces[p.id]?.firstOrNull(), referenceFace) }
                } else {
                    compareByDescending { it.count }
                }
            )
            .toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PeopleSheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (referenceFace != null) {
                    FaceAvatar(referenceFaces, 46.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            }
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = PeopleMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
            }

            if (persons.size > 6) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search names", color = Color(0xFF6E7385)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = PeopleAccent,
                        focusedBorderColor = PeopleAccent,
                        unfocusedBorderColor = Color(0xFF2A2A33)
                    )
                )
            }

            if (candidates.isEmpty()) {
                Text(
                    if (query.isBlank()) "No other people yet" else "No match for \"$query\"",
                    color = PeopleMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(candidates, key = { it.id }) { p ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(p) }
                                .padding(vertical = 4.dp)
                        ) {
                            PersonAvatar(p, repFaces[p.id].orEmpty(), 70.dp)
                            Text(
                                personLabel(p.name),
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                            Text("${p.count}", color = PeopleMuted, fontSize = 10.sp)
                        }
                    }
                }
            }

            if (onNewPerson != null || onNotAPerson != null || onRemoveFromPerson != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (onNewPerson != null) {
                        TextButton(onClick = onNewPerson) {
                            Icon(Icons.Filled.PersonAdd, null, tint = PeopleAccent, modifier = Modifier.size(18.dp))
                            Text("New person", color = PeopleAccent, fontSize = 13.sp)
                        }
                    }
                    if (onRemoveFromPerson != null) {
                        TextButton(onClick = onRemoveFromPerson) {
                            Icon(Icons.Filled.PersonOff, null, tint = PeopleAccent, modifier = Modifier.size(18.dp))
                            Text("Remove", color = PeopleAccent, fontSize = 13.sp)
                        }
                    }
                    if (onNotAPerson != null) {
                        TextButton(onClick = onNotAPerson) {
                            Icon(Icons.Filled.Face, null, tint = PeopleDanger, modifier = Modifier.size(18.dp))
                            Text("Not a face", color = PeopleDanger, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Name / merge / remove sheet for one group — the face is front and centre. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NamePersonSheet(
    person: PersonEntity,
    faces: List<FaceEntity>,
    suggestions: List<String> = emptyList(),
    onSave: (String) -> Unit,
    onMerge: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(person.id) {
        mutableStateOf(if (isNamedPerson(person.name)) person.name else "")
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PeopleSheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PersonAvatar(person, faces, 112.dp)
            Text(
                "Who is this?",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
            Text(
                "${person.count} photo${if (person.count == 1) "" else "s"} in this group",
                color = PeopleMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Type a name", color = Color(0xFF6E7385)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = PeopleAccent,
                    focusedBorderColor = PeopleAccent,
                    unfocusedBorderColor = Color(0xFF2A2A33)
                )
            )
            Button(
                onClick = { onSave(name.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) { Text("Save name") }

            if (suggestions.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems(suggestions) { s ->
                        SuggestionChip(
                            onClick = { name = s },
                            label = { Text(s) }
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onMerge) {
                    Text("Merge with someone…", color = PeopleAccent, fontSize = 13.sp)
                }
                TextButton(onClick = onRemove) {
                    Text("Not a person", color = PeopleDanger, fontSize = 13.sp)
                }
            }
        }
    }
}

/** Bottom action list for a group (long-press in the grid, or ⋮ on the person page). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonActionsSheet(
    person: PersonEntity,
    faces: List<FaceEntity>,
    onOpen: (() -> Unit)? = null,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onRemove: () -> Unit,
    onChangePhoto: (() -> Unit)? = null,
    onEditPhoto: (() -> Unit)? = null,
    onAddFaces: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PeopleSheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonAvatar(person, faces, 56.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(
                        personLabel(person.name),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp
                    )
                    Text("${person.count} photos", color = PeopleMuted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (onOpen != null) {
                PeopleActionRow(Icons.Filled.Person, "Open photos", onClick = onOpen)
            }
            if (onChangePhoto != null) {
                PeopleActionRow(Icons.Filled.PhotoCamera, "Change group photo", onClick = onChangePhoto)
            }
            if (onEditPhoto != null) {
                PeopleActionRow(Icons.Filled.Crop, "Edit cover photo", onClick = onEditPhoto)
            }
            if (onAddFaces != null) {
                PeopleActionRow(Icons.Filled.Face, "Add faces to this person", onClick = onAddFaces)
            }
            PeopleActionRow(
                Icons.Filled.Edit,
                if (isNamedPerson(person.name)) "Rename" else "Add a name",
                onClick = onRename
            )
            PeopleActionRow(
                Icons.Filled.PersonAdd,
                "Merge with someone…",
                onClick = onMerge
            )
            PeopleActionRow(
                Icons.Filled.PersonOff,
                "Not a person — remove group",
                danger = true,
                onClick = onRemove
            )
        }
    }
}

@Composable
fun PeopleActionRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (danger) PeopleDanger else Color(0xFFB8BCCC),
            modifier = Modifier.size(20.dp)
        )
        Text(
            label,
            color = if (danger) PeopleDanger else Color.White,
            fontSize = 15.sp,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}

/** Small heading used between sections of the People page. */
@Composable
fun PeopleSectionHeader(
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f)
        )
        if (hint != null) {
            Text(hint, color = PeopleMuted, fontSize = 12.sp)
        }
    }
}
