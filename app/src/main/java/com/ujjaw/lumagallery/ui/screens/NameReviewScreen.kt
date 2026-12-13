package com.ujjaw.lumagallery.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.ui.components.AvatarStore
import com.ujjaw.lumagallery.ui.components.PersonAvatar
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.util.repFacesByPerson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ReviewBg = Color(0xFF0E0E13)
private val ReviewAccent = Color(0xFF82B1FF)
private val ReviewMuted = Color(0xFF8A8FA3)

/**
 * One group at a time, keyboard ready: name it, move on. Naming hundreds of
 * groups from a grid is the slowest part of People, so this turns it into a
 * queue you can clear in a few minutes.
 */
@Composable
fun NameReviewScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    // Faces don't change while naming, so snapshot them once instead of
    // recomputing every cover whenever the indexer writes a row.
    var reps by remember { mutableStateOf<Map<Long, List<FaceEntity>>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val faces = withContext(Dispatchers.IO) { AppDb.db.faceDao().allOnce() }
        val liveUris = MediaLib.items.map { MediaLib.norm(it.uri) }.toSet()
        reps = withContext(Dispatchers.Default) { repFacesByPerson(faces, liveUris) }
    }

    var showSingles by rememberSaveable { mutableStateOf(false) }
    val queue = remember(persons, showSingles) {
        persons.filter { !isNamedPerson(it.name) && (showSingles || it.count > 1) }
            .sortedByDescending { it.count }
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    val current: PersonEntity? = queue.getOrNull(index.coerceIn(0, (queue.size - 1).coerceAtLeast(0)))
    val total = persons.count { !isNamedPerson(it.name) }

    LaunchedEffect(queue.size, index) {
        if (index > queue.lastIndex) index = 0
    }
    LaunchedEffect(current?.id) {
        name = ""
        // The field only exists when there is something to name; asking before
        // it is attached throws "FocusRequester is not initialized".
        if (current != null) {
            delay(180)
            runCatching { focus.requestFocus() }
        }
    }

    fun rememberName(value: String) {
        if (value.isBlank()) return
        val prefs = context.getSharedPreferences("luma", Context.MODE_PRIVATE)
        val next = prefs.getStringSet("known_names", emptySet()).orEmpty() + value.trim()
        prefs.edit().putStringSet("known_names", next).apply()
    }

    fun save() {
        val person = current ?: return
        val value = name.trim()
        if (value.isBlank()) return
        saving = true
        rememberName(value)
        scope.launch {
            // Naming a group with an existing name adds its faces to that person
            // instead of creating a second "Dipu".
            val target = AppDb.db.personDao().allOnce()
                .firstOrNull { it.id != person.id && personLabel(it.name).equals(value, ignoreCase = true) }
            if (target != null) {
                AppDb.db.faceDao().moveFaces(person.id, target.id)
                AppDb.db.personDao().delete(person.id)
                AppDb.db.personDao().recount(target.id)
                AvatarStore.delete(person.avatarPath)
            } else {
                AppDb.db.personDao().rename(person.id, value)
            }
            saving = false
        }
    }

    fun notAPerson() {
        val person = current ?: return
        scope.launch {
            AppDb.db.faceDao().deleteForPerson(person.id)
            AppDb.db.personDao().delete(person.id)
            AvatarStore.delete(person.avatarPath)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(ReviewBg)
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
                Text("Name your people", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    if (total == 0) "Everything is named" else "$total unnamed · ${queue.size} in this queue",
                    color = ReviewMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (current == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("All caught up", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(
                    if (showSingles) "Every group has a name or was dismissed."
                    else "Every multi-photo group is named. Single-photo groups are still hidden.",
                    color = ReviewMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (!showSingles) {
                    TextButton(onClick = { showSingles = true; index = 0 }) {
                        Text("Show single-photo groups", color = ReviewAccent)
                    }
                }
                Button(onClick = { nav.popBackStack() }, modifier = Modifier.padding(top = 12.dp)) {
                    Text("Done")
                }
            }
            return@Column
        }

        val person = current
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Group ${index + 1} of ${queue.size}",
                color = ReviewMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            PersonAvatar(person, reps[person.id].orEmpty(), 190.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                "${person.count} photo${if (person.count == 1) "" else "s"}",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
            Text(
                "Type a name, or pick one you already used.",
                color = ReviewMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Name this person", color = Color(0xFF6E7385)) },
                singleLine = true,
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = ReviewAccent,
                    focusedBorderColor = ReviewAccent,
                    unfocusedBorderColor = Color(0xFF2E2E3A)
                )
            )

            val known = remember(persons) {
                persons.filter { isNamedPerson(it.name) }
                    .map { personLabel(it.name) }
                    .distinct()
                    .sorted()
                    .take(8)
            }
            if (known.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    known.take(4).forEach { k ->
                        Text(
                            k,
                            color = Color(0xFFBBBBBB),
                            fontSize = 12.sp,
                            modifier = Modifier
                                .background(Color(0xFF1B1B24), RoundedCornerShape(50))
                                .clickable { name = k }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { notAPerson() },
                    modifier = Modifier.weight(1f)
                ) { Text("Not a person", color = Color(0xFFFF8A80), fontSize = 13.sp) }
                OutlinedButton(
                    onClick = {
                        if (index < queue.lastIndex) index++ else index = queue.lastIndex
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Skip", color = Color.White, fontSize = 13.sp) }
            }
            Button(
                onClick = { save() },
                enabled = name.isNotBlank() && !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Text(if (saving) "Saving…" else "Save & next")
            }

            Text(
                "Tip: use a name that already exists to add these photos to that person.",
                color = ReviewMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            )
            TextButton(
                onClick = { showSingles = !showSingles; index = 0 },
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text(
                    if (showSingles) "Hide single-photo groups" else "Include single-photo groups",
                    color = ReviewAccent,
                    fontSize = 12.sp
                )
            }
        }
    }
}
