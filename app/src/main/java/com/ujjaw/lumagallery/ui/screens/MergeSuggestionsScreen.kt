package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.MergeDismissedEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.ui.components.AvatarStore
import com.ujjaw.lumagallery.ui.components.PeopleDanger
import com.ujjaw.lumagallery.ui.components.PeopleAccent
import com.ujjaw.lumagallery.ui.components.PersonAvatar
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.util.centroidOf
import com.ujjaw.lumagallery.util.refreshPersonRow
import com.ujjaw.lumagallery.util.repFacesByPerson
import com.ujjaw.lumagallery.util.similarity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val MergeBg = Color(0xFF0E0E13)
private val MergeMuted = Color(0xFF8A8FA3)
private val MergeCard = Color(0xFF16161E)

/** One suggestion to merge two groups that look like the same person. */
private data class MergePair(
    val a: PersonEntity,
    val b: PersonEntity,
    val score: Float
)

/**
 * Clustering over-separates people (different lighting, age, glasses), so the
 * gallery surfaces likely duplicates and lets the user decide. Similarity is
 * computed from the mean identity vector of each group — never merged
 * automatically, and a "Not the same" answer is remembered.
 */
@Composable
fun MergeSuggestionsScreen(nav: NavHostController) {
    val scope = rememberCoroutineScope()
    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val faces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())
    val liveUris = remember(MediaLib.items) { MediaLib.items.map { MediaLib.norm(it.uri) }.toSet() }
    val reps = remember(faces, liveUris) { repFacesByPerson(faces, liveUris) }

    var dismissed by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(Unit) {
        dismissed = withContext(Dispatchers.IO) {
            AppDb.db.mergeDismissedDao().allOnce()
                .map { "${minOf(it.a, it.b)}:${maxOf(it.a, it.b)}" }
                .toSet()
        }
    }

    var scanning by remember { mutableStateOf(true) }
    var pairs by remember { mutableStateOf<List<MergePair>>(emptyList()) }
    var working by remember { mutableStateOf<Long?>(null) }
    var doneCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(persons, faces, dismissed) {
        scanning = true
        val result = withContext(Dispatchers.Default) {
            val byPerson = faces.groupBy { it.personId }
            val vectors = persons.mapNotNull { p ->
                val fs = byPerson[p.id].orEmpty()
                if (fs.map { it.mediaUri }.distinct().size < 1) null
                else centroidOf(fs)?.let { p to it }
            }
            val found = mutableListOf<MergePair>()
            for (i in vectors.indices) {
                for (j in i + 1 until vectors.size) {
                    val (pa, va) = vectors[i]
                    val (pb, vb) = vectors[j]
                    if (pa.name.isNotBlank() && pa.name == pb.name) continue
                    val key = "${minOf(pa.id, pb.id)}:${maxOf(pa.id, pb.id)}"
                    if (key in dismissed) continue
                    val s = similarity(va, vb)
                    if (s >= 0.55f) {
                        val (first, second) = if (pa.count >= pb.count) pa to pb else pb to pa
                        found += MergePair(first, second, s)
                    }
                }
            }
            found.sortedByDescending { it.score }
        }
        pairs = result
        scanning = false
    }

    fun merge(pair: MergePair) {
        working = pair.a.id
        scope.launch {
            AppDb.db.faceDao().moveFaces(pair.b.id, pair.a.id)
            AppDb.db.personDao().delete(pair.b.id)
            AvatarStore.delete(pair.b.avatarPath)
            refreshPersonRow(AppDb.db, pair.a.id)
            pairs = pairs.filterNot { it == pair }
            doneCount++
            working = null
        }
    }

    fun dismiss(pair: MergePair) {
        scope.launch {
            AppDb.db.mergeDismissedDao().add(
                MergeDismissedEntity(minOf(pair.a.id, pair.b.id), maxOf(pair.a.id, pair.b.id))
            )
            dismissed = dismissed + "${minOf(pair.a.id, pair.b.id)}:${maxOf(pair.a.id, pair.b.id)}"
            pairs = pairs.filterNot { it == pair }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MergeBg)
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text("Possible duplicates", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    if (scanning) "Comparing groups on-device…"
                    else "${pairs.size} suggestion${if (pairs.size == 1) "" else "s"} · ${doneCount} merged",
                    color = MergeMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (scanning) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = PeopleAccent, strokeWidth = 2.dp)
                Text("Looking for the same face in different groups", color = MergeMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
            return@Column
        }

        if (pairs.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("No duplicates found", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(
                    "Groups that look like the same person will show up here. " +
                        "Nothing is merged until you say so.",
                    color = MergeMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Button(onClick = { nav.popBackStack() }, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Done")
                }
            }
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(pairs, key = { "${it.a.id}:${it.b.id}" }) { pair ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MergeCard, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PersonAvatar(pair.a, reps[pair.a.id].orEmpty(), 62.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                personLabel(pair.a.name),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("  ·  ", color = MergeMuted, fontSize = 12.sp)
                            Text(
                                personLabel(pair.b.name),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            "${pair.a.count} + ${pair.b.count} photos · ${(pair.score * 100).toInt()}% match",
                            color = MergeMuted,
                            fontSize = 11.sp
                        )
                        Row(
                            Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { merge(pair) },
                                enabled = working == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (working == pair.a.id) {
                                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.Black)
                                } else {
                                    Text("Same person", fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(
                                onClick = { dismiss(pair) },
                                enabled = working == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Not the same", color = PeopleDanger, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    PersonAvatar(pair.b, reps[pair.b.id].orEmpty(), 62.dp)
                }
            }
        }
    }
}
