package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.ui.components.FaceAvatar
import com.ujjaw.lumagallery.ui.components.PeopleAccent
import com.ujjaw.lumagallery.ui.components.PeopleDanger
import com.ujjaw.lumagallery.ui.components.PeopleSheetBg
import com.ujjaw.lumagallery.ui.components.PersonPickerSheet
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.util.refreshPersonRow
import com.ujjaw.lumagallery.util.repFacesByPerson
import kotlinx.coroutines.launch

private val SheetMuted = Color(0xFF8A8FA3)

/**
 * "People in this photo" — naming straight from the viewer. Instead of tapping
 * tiny boxes over the image, this lists every detected face in the photo with
 * its current group, so one tap can name the group or move the face to the
 * right person.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoPeopleSheet(uri: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val allFaces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())
    val liveUris = remember(MediaLib.items) { MediaLib.items.map { MediaLib.norm(it.uri) }.toSet() }
    val reps = remember(allFaces, liveUris) { repFacesByPerson(allFaces, liveUris) }
    val normalised = remember(uri) { MediaLib.norm(uri) }
    val mediaFaces = remember(allFaces, normalised) {
        allFaces.filter { MediaLib.norm(it.mediaUri) == normalised }
            .sortedByDescending { (it.r - it.l) * (it.b - it.t) }
    }
    val byId = remember(persons) { persons.associateBy { it.id } }

    var picking by remember { mutableStateOf<FaceEntity?>(null) }
    var renaming by remember { mutableStateOf<PersonEntity?>(null) }
    var renamingText by remember { mutableStateOf("") }
    var newFace by remember { mutableStateOf<FaceEntity?>(null) }
    var newName by remember { mutableStateOf("") }

    fun rememberName(value: String) {
        if (value.isBlank()) return
        val prefs = context.getSharedPreferences("luma", android.content.Context.MODE_PRIVATE)
        val next = prefs.getStringSet("known_names", emptySet()).orEmpty() + value.trim()
        prefs.edit().putStringSet("known_names", next.toSet()).apply()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PeopleSheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(
                "People in this photo",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Text(
                if (mediaFaces.isEmpty()) "No faces detected here."
                else "Tap a face to name it or fix who it is.",
                color = SheetMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            if (mediaFaces.isNotEmpty()) {
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(mediaFaces, key = { it.id }) { face ->
                        val person = byId[face.personId]
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { picking = face }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FaceAvatar(listOf(face), 54.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    person?.let { personLabel(it.name) } ?: "Unnamed",
                                    color = if (person != null && isNamedPerson(person.name)) Color.White else SheetMuted,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    person?.let { "${it.count} photo${if (it.count == 1) "" else "s"} in this group" } ?: "Not grouped yet",
                                    color = SheetMuted,
                                    fontSize = 11.sp
                                )
                            }
                            if (person != null) {
                                IconButton(onClick = {
                                    renaming = person
                                    renamingText = if (isNamedPerson(person.name)) personLabel(person.name) else ""
                                }) {
                                    Icon(Icons.Filled.Edit, "Rename group", tint = PeopleAccent, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    picking?.let { face ->
        PersonPickerSheet(
            title = "Who is this?",
            persons = persons,
            repFaces = reps,
            subtitle = "Pick the person, create a new group, or mark this as not a face.",
            excludeIds = setOf(face.personId),
            referenceFaces = listOf(face),
            onSelect = { target ->
                val old = face.personId
                picking = null
                scope.launch {
                    AppDb.db.faceDao().reassign(face.id, target.id)
                    refreshPersonRow(AppDb.db, target.id)
                    refreshPersonRow(AppDb.db, old)
                }
            },
            onNewPerson = {
                picking = null
                newFace = face
                newName = ""
            },
            onNotAPerson = {
                val old = face.personId
                picking = null
                scope.launch {
                    AppDb.db.faceDao().deleteFace(face.id)
                    refreshPersonRow(AppDb.db, old)
                }
            },
            onDismiss = { picking = null }
        )
    }

    renaming?.let { person ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = Color(0xFF16161E),
            title = { Text("Name this person", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = renamingText,
                    onValueChange = { renamingText = it },
                    singleLine = true,
                    placeholder = { Text("Name", color = Color(0xFF6E7385)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = PeopleAccent,
                        focusedBorderColor = PeopleAccent,
                        unfocusedBorderColor = Color(0xFF2E2E3A)
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val value = renamingText.trim()
                        if (value.isNotEmpty()) {
                            scope.launch {
                                AppDb.db.personDao().rename(person.id, value)
                                rememberName(renamingText)
                            }
                        }
                        renaming = null
                    }
                ) { Text("Save", color = PeopleAccent) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }

    newFace?.let { face ->
        AlertDialog(
            onDismissRequest = { newFace = null },
            containerColor = Color(0xFF16161E),
            title = { Text("New person", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text("Name", color = Color(0xFF6E7385)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = PeopleAccent,
                        focusedBorderColor = PeopleAccent,
                        unfocusedBorderColor = Color(0xFF2E2E3A)
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val value = newName.trim()
                        if (value.isNotEmpty()) {
                            scope.launch {
                                val newId = AppDb.db.personDao().insert(
                                    PersonEntity(
                                        name = value,
                                        centroid = face.hash,
                                        count = 1,
                                        coverUri = face.mediaUri
                                    )
                                )
                                AppDb.db.faceDao().reassign(face.id, newId)
                                refreshPersonRow(AppDb.db, face.personId)
                                refreshPersonRow(AppDb.db, newId)
                                rememberName(value)
                            }
                        }
                        newFace = null
                    }
                ) { Text("Save", color = PeopleAccent) }
            },
            dismissButton = {
                TextButton(onClick = { newFace = null }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}
