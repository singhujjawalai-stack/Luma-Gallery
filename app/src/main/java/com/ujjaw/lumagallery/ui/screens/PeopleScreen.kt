package com.ujjaw.lumagallery.ui.screens

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.AddFacesSheet
import com.ujjaw.lumagallery.ui.components.AvatarEditorSheet
import com.ujjaw.lumagallery.ui.components.AvatarStore
import com.ujjaw.lumagallery.ui.components.FaceAvatar
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.ui.components.NamePersonSheet
import com.ujjaw.lumagallery.ui.components.PeopleAccent
import com.ujjaw.lumagallery.ui.components.PeopleDanger
import com.ujjaw.lumagallery.ui.components.PeopleSectionHeader
import com.ujjaw.lumagallery.ui.components.PersonActionsSheet
import com.ujjaw.lumagallery.ui.components.PersonAvatar
import com.ujjaw.lumagallery.ui.components.PersonPickerSheet
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.util.FaceCropStore
import com.ujjaw.lumagallery.util.repFacesByPerson
import com.ujjaw.lumagallery.work.IndexScheduler
import com.ujjaw.lumagallery.work.Indexing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Muted = Color(0xFF8A8FA3)

/** A just-removed photo, kept in memory so Undo can put it back. */
private data class UndoRemoval(
    val faces: List<FaceEntity>,
    val person: PersonEntity,
    val label: String
)

/**
 * People, built around faces instead of numbers.
 *
 *  - Groups are shown as the actual face, so you can tell who is who at a glance.
 *  - Unnamed groups are surfaced first ("Needs a name") and get a name from a
 *    single sheet with the face on it — never "Person 37".
 *  - Any correction is done by picking a face, not by reading a list of names.
 *  - Single-photo groups are hidden by default to keep the list meaningful.
 */
@Composable
fun PeopleScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val faces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())

    val running = Indexing.faceRunning
    val done = Indexing.faceDone
    val total = Indexing.faceTotal

    val prefs = remember {
        context.getSharedPreferences("luma", Context.MODE_PRIVATE)
    }
    var knownNames by remember {
        mutableStateOf(prefs.getStringSet("known_names", emptySet())?.sorted().orEmpty())
    }
    fun rememberName(name: String) {
        if (name.isBlank()) return
        val next = knownNames.toMutableSet().apply { add(name) }.sorted()
        if (next.size != knownNames.size) {
            knownNames = next
            prefs.edit().putStringSet("known_names", next.toSet()).apply()
        }
    }

    val liveUris = remember(MediaLib.items) {
        MediaLib.items.map { MediaLib.norm(it.uri) }.toSet()
    }
    val repFaces = remember(faces, liveUris) { repFacesByPerson(faces, liveUris) }

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSingles by rememberSaveable { mutableStateOf(false) }

    var naming by remember { mutableStateOf<PersonEntity?>(null) }
    var actions by remember { mutableStateOf<PersonEntity?>(null) }
    var merging by remember { mutableStateOf<PersonEntity?>(null) }
    var removing by remember { mutableStateOf<PersonEntity?>(null) }
    var avatarEditing by remember { mutableStateOf<PersonEntity?>(null) }
    var avatarEditingExisting by remember { mutableStateOf(false) }
    var addingFaces by remember { mutableStateOf<PersonEntity?>(null) }

    val named = remember(persons) {
        persons.filter { isNamedPerson(it.name) }
            .sortedBy { personLabel(it.name).lowercase() }
    }
    val unnamed = remember(persons) {
        persons.filter { !isNamedPerson(it.name) }
            .sortedByDescending { it.count }
    }
    val hiddenSingles = remember(unnamed) { unnamed.count { it.count <= 1 } }
    val unnamedVisible = remember(unnamed, showSingles) {
        if (showSingles) unnamed else unnamed.filter { it.count > 1 }
    }
    val results = remember(persons, query) {
        if (query.isBlank()) emptyList()
        else persons
            .filter { personLabel(it.name).contains(query.trim(), ignoreCase = true) }
            .sortedWith(
                compareBy<PersonEntity> { if (isNamedPerson(it.name)) 0 else 1 }
                    .thenBy { personLabel(it.name).lowercase() }
                    .thenByDescending { it.count }
            )
    }

    suspend fun refreshPerson(pid: Long) {
        val fs = AppDb.db.faceDao().forPersonOnce(pid)
        val p = AppDb.db.personDao().byId(pid) ?: return
        if (fs.isEmpty()) {
            AppDb.db.personDao().delete(pid)
            AvatarStore.delete(p.avatarPath)
        } else {
            val best = fs.maxWithOrNull(
                compareBy<FaceEntity> { it.quality }.thenBy { (it.r - it.l) * (it.b - it.t) }
            ) ?: fs.first()
            AppDb.db.personDao().update(
                p.copy(
                count = fs.map { it.mediaUri }.distinct().size,
                coverUri = best.mediaUri,
                centroid = best.hash
            )
            )
        }
    }

    fun mergeGroup(source: PersonEntity, target: PersonEntity) {
        scope.launch {
            AppDb.db.faceDao().moveFaces(source.id, target.id)
            AppDb.db.personDao().delete(source.id)
            AvatarStore.delete(source.avatarPath)
            refreshPerson(target.id)
        }
    }

    fun removeGroup(person: PersonEntity) {
        scope.launch {
            AppDb.db.faceDao().deleteForPerson(person.id)
            AppDb.db.personDao().delete(person.id)
            AvatarStore.delete(person.avatarPath)
        }
    }



    val subtitle = when {
        running && total > 0 -> "Scanning $done of $total photos…"
        running -> "Scanning your photos…"
        persons.isEmpty() -> "Face groups never leave this device"
        else -> "${persons.size} people · ${faces.size} faces found"
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "People",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp
                )
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            if (running) {
                CircularProgressIndicator(
                    Modifier.size(20.dp),
                    color = PeopleAccent,
                    strokeWidth = 2.dp
                )
            }
            IconButton(onClick = {
                searchOpen = !searchOpen
                if (!searchOpen) query = ""
            }) {
                Icon(Icons.Filled.Search, "Search people", tint = Color.White)
            }
            IconButton(onClick = { IndexScheduler.faces(context) }) {
                Icon(Icons.Filled.Face, "Scan faces", tint = Color.White)
            }
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, "More options", tint = Color.White)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Name unnamed groups") },
                        onClick = {
                            menuOpen = false
                            nav.navigate("name_review")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Find duplicate people") },
                        onClick = {
                            menuOpen = false
                            nav.navigate("merge_review")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Back up & restore names") },
                        onClick = {
                            menuOpen = false
                            nav.navigate("settings")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Regroup faces") },
                        onClick = {
                            menuOpen = false
                            IndexScheduler.regroup(context)
                        }
                    )
                }
            }
        }

        if (running && total > 0) {
            LinearProgressIndicator(
                progress = (done.toFloat() / total).coerceIn(0f, 1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .padding(horizontal = 16.dp),
                color = PeopleAccent,
                trackColor = Color(0xFF23232E)
            )
        }

        if (searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search named people", color = Color(0xFF6E7385)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = PeopleAccent,
                    focusedBorderColor = PeopleAccent,
                    unfocusedBorderColor = Color(0xFF2E2E3A)
                )
            )
        }

        if (persons.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    if (running) "Finding faces…" else "No people yet",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
                Text(
                    "Faces are detected and grouped entirely on your phone. " +
                        "Start a scan, then give each group a name.",
                    color = Muted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Button(
                    onClick = { IndexScheduler.faces(context) },
                    modifier = Modifier.padding(top = 20.dp)
                ) { Text(if (running) "Scanning…" else "Scan photos") }
            }
            return@Column
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (query.isBlank()) {
                if (unnamed.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NeedsNameRow(
                            groups = unnamed.take(12),
                            totalGroups = unnamed.size,
                            repFaces = repFaces,
                            onPick = { naming = it }
                        )
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    PeopleSectionHeader(
                        "People",
                        when {
                            named.isEmpty() -> null
                            else -> "${named.size} named"
                        },
                        Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                if (named.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Nothing named yet. Tap a face in “Needs a name” to add one.",
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    gridItems(named, key = { it.id }) { person ->
                        PersonCard(
                            person = person,
                            faces = repFaces[person.id].orEmpty(),
                            onClick = { nav.navigate("person/${person.id}") },
                            onLongClick = { actions = person }
                        )
                    }
                }

                if (unnamedVisible.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PeopleSectionHeader(
                            "Unnamed",
                            "${unnamed.size} group${if (unnamed.size == 1) "" else "s"}",
                            Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    gridItems(unnamedVisible, key = { it.id }) { person ->
                        PersonCard(
                            person = person,
                            faces = repFaces[person.id].orEmpty(),
                            onClick = { nav.navigate("person/${person.id}") },
                            onLongClick = { actions = person }
                        )
                    }
                }

                if (hiddenSingles > 0) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TextButton(
                            onClick = { showSingles = !showSingles },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (showSingles) "Hide single-photo groups"
                                else "Show $hiddenSingles group${if (hiddenSingles == 1) "" else "s"} with only 1 photo",
                                color = PeopleAccent,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PeopleSectionHeader(
                        "Results",
                        "${results.size} match${if (results.size == 1) "" else "es"}",
                        Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                if (results.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "No people match “${query.trim()}”.",
                            color = Muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    gridItems(results, key = { it.id }) { person ->
                        PersonCard(
                            person = person,
                            faces = repFaces[person.id].orEmpty(),
                            onClick = { nav.navigate("person/${person.id}") },
                            onLongClick = { actions = person }
                        )
                    }
                }
            }
        }
    }

    // ---- Sheets / dialogs -------------------------------------------------

    naming?.let { person ->
        NamePersonSheet(
            person = person,
            faces = repFaces[person.id].orEmpty(),
            suggestions = knownNames,
            onSave = { name ->
                rememberName(name)
                scope.launch {
                    if (name.isNotBlank()) AppDb.db.personDao().rename(person.id, name)
                }
                naming = null
            },
            onMerge = {
                naming = null
                merging = person
            },
            onRemove = {
                naming = null
                removing = person
            },
            onDismiss = { naming = null }
        )
    }

    actions?.let { person ->
        PersonActionsSheet(
            person = person,
            faces = repFaces[person.id].orEmpty(),
            onOpen = {
                actions = null
                nav.navigate("person/${person.id}")
            },
            onChangePhoto = {
                actions = null
                avatarEditingExisting = false
                avatarEditing = person
            },
            onEditPhoto = {
                actions = null
                avatarEditingExisting = true
                avatarEditing = person
            },
            onAddFaces = {
                actions = null
                addingFaces = person
            },
            onRename = {
                actions = null
                naming = person
            },
            onMerge = {
                actions = null
                merging = person
            },
            onRemove = {
                actions = null
                removing = person
            },
            onDismiss = { actions = null }
        )
    }

    merging?.let { source ->
        PersonPickerSheet(
            title = "Merge into…",
            subtitle = "All ${source.count} photos of “${personLabel(source.name)}” will join the person you pick. " +
                "The photos themselves are not changed.",
            persons = persons,
            repFaces = repFaces,
            excludeIds = setOf(source.id),
            referenceFaces = repFaces[source.id].orEmpty(),
            onSelect = { target ->
                merging = null
                mergeGroup(source, target)
            },
            onDismiss = { merging = null }
        )
    }

    avatarEditing?.let { person ->
        AvatarEditorSheet(
            person = person,
            faces = faces.filter { it.personId == person.id },
            initialSource = if (avatarEditingExisting) coverEditSourceOf(person) else null,
            initialFaces = if (avatarEditingExisting) repFaces[person.id].orEmpty() else emptyList(),
            onSaved = { path, sourceUri ->
                avatarEditing = null
                avatarEditingExisting = false
                scope.launch {
                    val fresh = AppDb.db.personDao().byId(person.id) ?: return@launch
                    AppDb.db.personDao().update(
                        fresh.copy(avatarPath = path, avatarSourceUri = sourceUri)
                    )
                }
            },
            onDismiss = {
                avatarEditing = null
                avatarEditingExisting = false
            }
        )
    }

    addingFaces?.let { person ->
        AddFacesSheet(
            person = person,
            persons = persons,
            allFaces = faces,
            onAdd = { picked ->
                addingFaces = null
                scope.launch {
                    val sources = picked.map { it.personId }.distinct()
                    picked.forEach { AppDb.db.faceDao().reassign(it.id, person.id) }
                    refreshPerson(person.id)
                    sources.filter { it != person.id }.forEach { refreshPerson(it) }
                }
            },
            onDismiss = { addingFaces = null }
        )
    }

    removing?.let { person ->
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = Color(0xFF1B1B24),
            title = { Text("Remove this group?", color = Color.White) },
            text = {
                Text(
                    "“${personLabel(person.name)}” will be forgotten, but the photos stay in your gallery.",
                    color = Muted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    removeGroup(person)
                }) { Text("Remove", color = PeopleDanger) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonCard(
    person: PersonEntity,
    faces: List<FaceEntity>,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val named = isNamedPerson(person.name)
    Column(
        Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PersonAvatar(person, faces, 92.dp)
        Text(
            personLabel(person.name),
            color = if (named) Color.White else Color(0xFFB8BCCC),
            fontWeight = if (named) FontWeight.Medium else FontWeight.Normal,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Text(
            "${person.count} photo${if (person.count == 1) "" else "s"}",
            color = Color(0xFF777C8C),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun NeedsNameRow(
    groups: List<PersonEntity>,
    totalGroups: Int,
    repFaces: Map<Long, List<FaceEntity>>,
    onPick: (PersonEntity) -> Unit
) {
    Column {
        PeopleSectionHeader(
            "Needs a name",
            "$totalGroups group${if (totalGroups == 1) "" else "s"}",
            Modifier.padding(top = 6.dp)
        )
        Text(
            "Tap a face and type who it is. Names stay on your phone.",
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            rowItems(groups, key = { it.id }) { p ->
                Column(
                    Modifier
                        .width(88.dp)
                        .clickable { onPick(p) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PersonAvatar(p, repFaces[p.id].orEmpty(), 78.dp)
                    Text(
                        "${p.count} photo${if (p.count == 1) "" else "s"}",
                        color = Color(0xFF777C8C),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        "＋ Name",
                        color = PeopleAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * One person's page: their face, their photos, and a face strip for corrections.
 * Tapping a face opens the visual picker ordered by similarity, so the right
 * person is usually the first tile.
 */
@Composable
fun PersonScreen(nav: NavHostController, id: Long) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("luma", Context.MODE_PRIVATE)
    }
    var knownNames by remember {
        mutableStateOf(prefs.getStringSet("known_names", emptySet())?.sorted().orEmpty())
    }
    fun rememberName(name: String) {
        if (name.isBlank()) return
        val next = knownNames.toMutableSet().apply { add(name) }.sorted()
        if (next.size != knownNames.size) {
            knownNames = next
            prefs.edit().putStringSet("known_names", next.toSet()).apply()
        }
    }

    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val allFaces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())
    val faces by AppDb.db.faceDao().forPerson(id).collectAsState(initial = emptyList())

    val person = persons.firstOrNull { it.id == id }
    val liveUris = remember(MediaLib.items) {
        MediaLib.items.map { MediaLib.norm(it.uri) }.toSet()
    }
    val repFaces = remember(allFaces, liveUris) { repFacesByPerson(allFaces, liveUris) }
    val rep = remember(faces, liveUris) {
        faces.sortedWith(
            compareByDescending<FaceEntity> { MediaLib.norm(it.mediaUri) in liveUris }
                .thenByDescending { it.quality }
                .thenByDescending { (it.r - it.l) * (it.b - it.t) }
        )
            .distinctBy { MediaLib.norm(it.mediaUri) }
            .take(6)
    }

    var naming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var avatarEditing by remember { mutableStateOf(false) }
    var avatarEditingExisting by remember { mutableStateOf(false) }
    var addingFaces by remember { mutableStateOf(false) }
    var personActions by remember { mutableStateOf(false) }
    var showFaces by rememberSaveable { mutableStateOf(true) }
    var correcting by remember { mutableStateOf<FaceEntity?>(null) }

    suspend fun recount(pid: Long) {
        val fs = AppDb.db.faceDao().forPersonOnce(pid)
        val p = AppDb.db.personDao().byId(pid) ?: return
        if (fs.isEmpty()) {
            AppDb.db.personDao().delete(pid)
            AvatarStore.delete(p.avatarPath)
        } else {
            val best = fs.maxWithOrNull(
                compareBy<FaceEntity> { it.quality }.thenBy { (it.r - it.l) * (it.b - it.t) }
            ) ?: fs.first()
            AppDb.db.personDao().update(
                p.copy(
                count = fs.map { it.mediaUri }.distinct().size,
                coverUri = best.mediaUri,
                centroid = best.hash
            )
            )
        }
    }

    if (person == null) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            EmptyView("Person not found", "This group may have been merged or removed.")
        }
        return
    }

    // Same photo can be reached through two faces (or old/new MediaStore URIs).
    val media = faces.mapNotNull { MediaLib.find(it.mediaUri) }
        .distinctBy { it.uri }
        .sortedByDescending { it.dateTaken }

    // Faces whose photo was deleted can no longer be reviewed (their crops cannot
    // be decoded), so keep them out of the strip instead of showing empty circles.
    val reviewFaces = remember(faces) {
        faces.filter { MediaLib.find(it.mediaUri) != null }
    }

    var undoRemoval by remember { mutableStateOf<UndoRemoval?>(null) }
    var undoToken by remember { mutableIntStateOf(0) }

    /**
     * Takes one photo out of this group: every face of that photo inside this
     * group is dropped, so a photo that does not belong stops showing up. The
     * photo stays in the gallery untouched. A bar with Undo stays up for a few
     * seconds so a wrong tap is easy to put back.
     */
    fun removePhotoFromGroup(item: MediaItem) {
        scope.launch {
            val target = MediaLib.norm(item.uri)
            val victims = AppDb.db.faceDao().forPersonOnce(person.id)
                .filter { MediaLib.norm(it.mediaUri) == target }
            if (victims.isEmpty()) return@launch
            victims.forEach {
                AppDb.db.faceDao().deleteFace(it.id)
                FaceCropStore.delete(context, it.id, it.l, it.t, it.r, it.b)
            }
            recount(person.id)
            val token = undoToken + 1
            undoToken = token
            undoRemoval = UndoRemoval(
                faces = victims,
                person = person,
                label = "Removed from ${personLabel(person.name)}"
            )
            delay(6000)
            if (undoToken == token) undoRemoval = null
        }
    }

    /** Puts the removed faces back exactly as they were. */
    fun undoRemovalOf(state: UndoRemoval) {
        undoRemoval = null
        undoToken += 1
        scope.launch {
            val pid = if (AppDb.db.personDao().byId(state.person.id) != null) state.person.id
            else AppDb.db.personDao().insert(
                state.person.copy(id = 0, count = 0, coverUri = "")
            )
            AppDb.db.faceDao().insertAll(state.faces.map { it.copy(id = 0, personId = pid) })
            recount(pid)
            android.widget.Toast.makeText(
                context,
                "Photo is back in ${personLabel(state.person.name)}",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }


    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            PersonAvatar(person, rep, 38.dp)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 10.dp)
            ) {
                Text(
                    personLabel(person.name),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${person.count} photo${if (person.count == 1) "" else "s"} · ${faces.size} face${if (faces.size == 1) "" else "s"}",
                    color = Muted,
                    fontSize = 11.sp
                )
            }
            IconButton(onClick = { merging = true }) {
                Icon(Icons.AutoMirrored.Filled.CallMerge, "Merge person", tint = Color.White)
            }
            IconButton(onClick = { naming = true }) {
                Icon(Icons.Filled.Edit, "Rename", tint = Color.White)
            }
            IconButton(onClick = { personActions = true }) {
                Icon(Icons.Filled.MoreVert, "More actions", tint = Color.White)
            }
        }

        if (reviewFaces.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Wrong face in this group?",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showFaces = !showFaces }) {
                    Text(
                        if (showFaces) "Hide"
                        else "Review ${reviewFaces.size} face${if (reviewFaces.size == 1) "" else "s"}",
                        color = PeopleAccent,
                        fontSize = 13.sp
                    )
                }
            }
            if (showFaces) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems(reviewFaces, key = { it.id }) { f ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FaceAvatar(
                                face = f,
                                size = 68.dp,
                                modifier = Modifier.clickable { correcting = f }
                            )
                            Text(
                                "Fix",
                                color = PeopleAccent,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        if (media.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Photos of ${personLabel(person.name)}",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    com.ujjaw.lumagallery.ui.MemorySession.set(
                        "${personLabel(person.name)} memories",
                        "${media.size} photos",
                        media
                    )
                    nav.navigate("memory")
                }) { Text("Memories", color = PeopleAccent, fontSize = 13.sp) }
            }
            Text(
                "Long-press a photo to remove it from this group.",
                color = Muted,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
            )
        }

        if (media.isEmpty()) {
            EmptyView("No photos", "This group has faces but its photos aren't available right now.")
        } else {
            MediaGrid(
                items = media,
                onOpen = { idx ->
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(media)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f),
                extraActions = listOf<Pair<String, (MediaItem) -> Unit>>(
                    "Remove from ${personLabel(person.name)}" to { removePhotoFromGroup(it) }
                )
            )
        }
    }

    undoRemoval?.let { state ->
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF2C2C3A))
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                state.label,
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f, fill = false)
            )
            TextButton(onClick = { undoRemovalOf(state) }) {
                Text("Undo", color = PeopleAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    }

    // ---- Sheets / dialogs -------------------------------------------------

    if (naming) {
        NamePersonSheet(
            person = person,
            faces = rep,
            suggestions = knownNames,
            onSave = { name ->
                rememberName(name)
                scope.launch {
                    if (name.isNotBlank()) AppDb.db.personDao().rename(person.id, name)
                }
                naming = false
            },
            onMerge = {
                naming = false
                merging = true
            },
            onRemove = {
                naming = false
                removing = true
            },
            onDismiss = { naming = false }
        )
    }

    if (personActions) {
        PersonActionsSheet(
            person = person,
            faces = rep,
            onChangePhoto = {
                personActions = false
                avatarEditingExisting = false
                avatarEditing = true
            },
            onEditPhoto = {
                personActions = false
                avatarEditingExisting = true
                avatarEditing = true
            },
            onAddFaces = {
                personActions = false
                addingFaces = true
            },
            onRename = {
                personActions = false
                naming = true
            },
            onMerge = {
                personActions = false
                merging = true
            },
            onRemove = {
                personActions = false
                removing = true
            },
            onDismiss = { personActions = false }
        )
    }

    if (avatarEditing) {
        AvatarEditorSheet(
            person = person,
            faces = faces,
            initialSource = if (avatarEditingExisting) coverEditSourceOf(person) else null,
            initialFaces = if (avatarEditingExisting) rep else emptyList(),
            onSaved = { path, sourceUri ->
                avatarEditing = false
                avatarEditingExisting = false
                scope.launch {
                    val fresh = AppDb.db.personDao().byId(person.id) ?: return@launch
                    AppDb.db.personDao().update(
                        fresh.copy(avatarPath = path, avatarSourceUri = sourceUri)
                    )
                }
            },
            onDismiss = {
                avatarEditing = false
                avatarEditingExisting = false
            }
        )
    }

    if (addingFaces) {
        AddFacesSheet(
            person = person,
            persons = persons,
            allFaces = allFaces,
            onAdd = { picked ->
                addingFaces = false
                scope.launch {
                    val sources = picked.map { it.personId }.distinct()
                    picked.forEach { AppDb.db.faceDao().reassign(it.id, person.id) }
                    recount(person.id)
                    sources.filter { it != person.id }.forEach { recount(it) }
                }
            },
            onDismiss = { addingFaces = false }
        )
    }

    if (merging) {
        PersonPickerSheet(
            title = "Merge into…",
            subtitle = "All ${person.count} photos of “${personLabel(person.name)}” will join the person you pick.",
            persons = persons,
            repFaces = repFaces,
            excludeIds = setOf(person.id),
            referenceFaces = rep,
            onSelect = { target ->
                merging = false
                scope.launch {
                    AppDb.db.faceDao().moveFaces(person.id, target.id)
                    AppDb.db.personDao().delete(person.id)
                    AvatarStore.delete(person.avatarPath)
                    recount(target.id)
                    nav.popBackStack()
                }
            },
            onDismiss = { merging = false }
        )
    }

    correcting?.let { face ->
        PersonPickerSheet(
            title = "Who is this face?",
            subtitle = "Currently grouped with “${personLabel(person.name)}”. Closest matches are shown first.",
            persons = persons,
            repFaces = repFaces,
            excludeIds = setOf(person.id),
            referenceFaces = listOf(face),
            onSelect = { target ->
                correcting = null
                scope.launch {
                    AppDb.db.faceDao().reassign(face.id, target.id)
                    recount(target.id)
                    recount(person.id)
                    if (AppDb.db.personDao().byId(person.id) == null) nav.popBackStack()
                }
            },
            onRemoveFromPerson = {
                correcting = null
                scope.launch {
                    val newId = AppDb.db.personDao().insert(
                        PersonEntity(
                            name = "",
                            centroid = face.hash,
                            count = 1,
                            coverUri = face.mediaUri
                        )
                    )
                    AppDb.db.faceDao().reassign(face.id, newId)
                    recount(person.id)
                    if (AppDb.db.personDao().byId(person.id) == null) nav.popBackStack()
                }
            },
            onNotAPerson = {
                correcting = null
                scope.launch {
                    AppDb.db.faceDao().deleteFace(face.id)
                    recount(person.id)
                    if (AppDb.db.personDao().byId(person.id) == null) nav.popBackStack()
                }
            },
            onDismiss = { correcting = null }
        )
    }

    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            containerColor = Color(0xFF1B1B24),
            title = { Text("Remove this group?", color = Color.White) },
            text = {
                Text(
                    "“${personLabel(person.name)}” will be forgotten, but the photos stay in your gallery.",
                    color = Muted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    scope.launch {
                        AppDb.db.faceDao().deleteForPerson(person.id)
                        AppDb.db.personDao().delete(person.id)
                        AvatarStore.delete(person.avatarPath)
                        nav.popBackStack()
                    }
                }) { Text("Remove", color = PeopleDanger) }
            },
            dismissButton = {
                TextButton(onClick = { removing = false }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}

/**
 * What "Edit cover photo" should reopen: the original gallery photo while it is
 * still on the device, else the saved cover file while it exists, else nothing
 * (the person has no usable custom cover).
 */
private fun coverEditSourceOf(person: PersonEntity): String? {
    val original = person.avatarSourceUri
    if (original.isNotBlank()) {
        val usable = if (original.startsWith("content://")) {
            MediaLib.find(original) != null
        } else {
            java.io.File(original).exists()
        }
        if (usable) return original
    }
    return person.avatarPath.takeIf { it.isNotBlank() && java.io.File(it).exists() }
}
