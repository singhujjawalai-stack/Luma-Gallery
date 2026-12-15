package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.ContentEntity
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.ui.components.PersonAvatar
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.util.repFacesByPerson
import java.util.Calendar

/** Every query word must appear in the image's detected labels or recognized text. */
private fun contentMatch(row: ContentEntity, query: String): Boolean {
    val hay = (row.labels + " " + row.text).lowercase()
    val tokens = query.lowercase().trim().split(Regex("\\s+")).filter { it.length >= 2 }
    if (tokens.isEmpty()) return false
    return tokens.all { hay.contains(it) }
}

private enum class DateFilter(val label: String) {
    ANY("Any time"),
    YEAR("This year"),
    MONTH("This month"),
    RECENT("Last 30 days")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: NavHostController) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = names, 1 = content, 2 = people
    var dateFilter by rememberSaveable { mutableStateOf(DateFilter.ANY) }
    var personId by rememberSaveable { mutableStateOf(-1L) }
    // Empty = every folder. A folder name narrows any of the three tabs.
    var folder by rememberSaveable { mutableStateOf("") }

    val folders = remember(MediaLib.items) {
        MediaLib.items.groupBy { it.bucketName }
            .entries.sortedByDescending { it.value.size }
            .take(10)
            .map { it.key }
    }
    fun inFolder(m: com.ujjaw.lumagallery.data.MediaItem): Boolean =
        folder.isEmpty() || m.bucketName.equals(folder, ignoreCase = true)

    val contentRows by AppDb.db.contentDao().all().collectAsState(initial = emptyList())
    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val faces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())
    val indexing = com.ujjaw.lumagallery.work.Indexing.contentRunning

    val namedPeople = remember(persons) {
        persons.filter { isNamedPerson(it.name) }.sortedBy { personLabel(it.name).lowercase() }
    }
    val liveUris = remember(MediaLib.items) { MediaLib.items.map { MediaLib.norm(it.uri) }.toSet() }
    val reps = remember(faces, liveUris) { repFacesByPerson(faces, liveUris) }

    val cutoff = remember(dateFilter) {
        when (dateFilter) {
            DateFilter.ANY -> Long.MIN_VALUE
            DateFilter.RECENT -> System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
            DateFilter.YEAR -> Calendar.getInstance().apply {
                set(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            DateFilter.MONTH -> Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }
    fun inRange(ms: Long): Boolean = ms >= cutoff

    val nameResults = remember(query, MediaLib.items, cutoff, folder) {
        val q = query.trim()
        MediaLib.items
            .filter { inRange(it.dateTaken) && inFolder(it) }
            .filter { m ->
                q.isEmpty() || m.name.contains(q, ignoreCase = true) || m.bucketName.contains(q, ignoreCase = true)
            }
    }

    val contentResults = remember(query, contentRows, MediaLib.items, cutoff, folder) {
        if (query.isBlank()) emptyList()
        else contentRows
            .filter { contentMatch(it, query) }
            .mapNotNull { MediaLib.find(it.mediaUri) }
            .filter { inRange(it.dateTaken) && inFolder(it) }
            .distinctBy { it.uri }
    }

    // Typing a name finds that person even when no avatar was picked.
    val matchedPeople = remember(query, namedPeople) {
        val q = query.trim()
        if (q.length < 2) emptyList()
        else namedPeople.filter { personLabel(it.name).contains(q, ignoreCase = true) }
    }
    val targetPersonIds = remember(personId, matchedPeople) {
        if (personId >= 0) setOf(personId) else matchedPeople.map { it.id }.toSet()
    }
    val personUris = remember(faces, targetPersonIds) {
        if (targetPersonIds.isEmpty()) emptySet()
        else faces.filter { it.personId in targetPersonIds }
            .map { MediaLib.norm(it.mediaUri) }
            .toSet()
    }
    val peopleResults = remember(personUris, MediaLib.items, cutoff, folder) {
        if (personUris.isEmpty()) emptyList()
        else MediaLib.items
            .filter { MediaLib.norm(it.uri) in personUris && inRange(it.dateTaken) && inFolder(it) }
            .distinctBy { it.uri }
    }

    val results = when (mode) {
        0 -> nameResults
        1 -> contentResults
        else -> peopleResults
    }
    val selectedPerson = namedPeople.firstOrNull { it.id == personId }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Text(
            "Search",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    when (mode) {
                        0 -> "Search file names and folders"
                        1 -> "Search what's in your photos…"
                        else -> "Or search names below"
                    },
                    color = Color.Gray
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { if (query.isNotBlank()) SettingsStore.rememberSearch(query) }
            ),
            shape = RoundedCornerShape(14.dp),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Color.Gray)
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF1A1A20),
                unfocusedContainerColor = Color(0xFF1A1A20),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Color(0xFF9DB8FF),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val counts = intArrayOf(nameResults.size, contentResults.size, peopleResults.size)
            listOf("Files" to 0, "Text" to 1, "People" to 2).forEach { (label, v) ->
                FilterChip(
                    selected = mode == v,
                    onClick = { mode = v },
                    label = { Text(if (counts[v] > 0) "$label ${counts[v]}" else label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Transparent,
                        labelColor = Color(0xFF9A9FAE),
                        selectedContainerColor = Color(0xFF9DB8FF),
                        selectedLabelColor = Color.Black
                    )
                )
            }
            if (mode == 1 && contentRows.isNotEmpty()) {
                Text("${contentRows.size} indexed", color = Color(0xFF777777), fontSize = 12.sp)
            }
            if (indexing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF9DB8FF))
            }
        }
        // Date filter: applies to every mode, so "people in 2023" or "last month" works.
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(DateFilter.values().toList()) { filter ->
                val sel = dateFilter == filter
                Text(
                    filter.label,
                    color = if (sel) Color.Black else Color(0xFF9A9FAE),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color(0xFF9DB8FF) else Color.Transparent)
                        .clickable { dateFilter = filter }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Folder chips: narrow every tab to one folder, e.g. WhatsApp or Camera.
        if (folders.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(listOf("") + folders) { name ->
                    val sel = if (name.isEmpty()) folder.isEmpty() else name == folder
                    Text(
                        name.ifEmpty { "All folders" },
                        color = if (sel) Color.Black else Color(0xFF9A9FAE),
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) Color(0xFF9DB8FF) else Color.Transparent)
                            .clickable { folder = name }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Words you searched before, kept on this phone only.
        if (query.isBlank() && SettingsStore.recentSearches.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent searches", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(
                        "Clear",
                        color = Color(0xFF9DB8FF),
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { SettingsStore.clearRecentSearches() }
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    items(SettingsStore.recentSearches) { word ->
                        Text(
                            word,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1A1A20))
                                .clickable { query = word }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (mode == 2 && namedPeople.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(namedPeople, key = { it.id }) { person ->
                    val sel = person.id == personId
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(72.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (sel) Modifier.border(2.dp, Color(0xFF9DB8FF), RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .clickable { personId = if (sel) -1L else person.id }
                            .padding(vertical = 6.dp)
                    ) {
                        PersonAvatar(person, reps[person.id].orEmpty(), 52.dp)
                        Text(
                            personLabel(person.name),
                            color = Color.White,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }

        if (mode == 1 && contentRows.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (indexing) {
                    CircularProgressIndicator(color = Color(0xFF9DB8FF))
                    Text(
                        "Building content index…",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                    Text(
                        "Reading text and objects from your photos, right on this device.",
                        color = Color.Gray,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    Text(
                        "Search inside your photos",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp
                    )
                    Text(
                        "Find photos by what they contain — like \"red ball\" or any text in a picture. Everything is analyzed on your phone; nothing goes online.",
                        color = Color.Gray,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Button(
                        onClick = {
                            com.ujjaw.lumagallery.work.IndexScheduler.content(context)
                        },
                        modifier = Modifier.padding(top = 20.dp)
                    ) { Text("Index photos") }
                }
            }
        } else if (mode == 2 && results.isEmpty() && matchedPeople.isEmpty() && personId < 0) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    if (namedPeople.isEmpty()) "No named people yet" else "Pick a person, or type a name",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp
                )
                Text(
                    if (namedPeople.isEmpty())
                        "Name your face groups in the People tab, then find every photo of someone here."
                    else "Tap a face above to see every photo of that person, filtered by date.",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        } else if (results.isEmpty()) {
            if (mode == 1 && query.isBlank() && contentRows.isNotEmpty()) {
                EmptyView(
                    "Search inside your photos",
                    "Type a word — objects, scenes, or text you remember in a picture."
                )
            } else {
                EmptyView(
                    "No results",
                    when (mode) {
                        1 -> "Try another word, or check that indexing has finished."
                        2 -> "No photos of ${selectedPerson?.let { personLabel(it.name) } ?: "this person"} in that date range."
                        else -> "Try a different search term."
                    }
                )
            }
        } else {
            MediaGrid(
                items = results,
                onOpen = { idx ->
                    if (query.isNotBlank()) SettingsStore.rememberSearch(query)
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(results)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f),
                bottomPad = 128.dp
            )
        }
    }
}
