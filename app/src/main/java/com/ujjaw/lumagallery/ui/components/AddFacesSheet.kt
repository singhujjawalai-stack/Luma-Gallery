package com.ujjaw.lumagallery.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.FaceEntity
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.normalize
import com.ujjaw.lumagallery.util.similarity
import com.ujjaw.lumagallery.util.toFloats
import kotlin.math.min

private val AddMuted = Color(0xFF8A8FA3)

/**
 * Lets the user pull faces from other groups into this person. Candidates are
 * ordered by similarity to the person's current faces, so the right ones are
 * usually on the first screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFacesSheet(
    person: PersonEntity,
    persons: List<PersonEntity>,
    allFaces: List<FaceEntity>,
    onAdd: (List<FaceEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val selected = remember { mutableStateListOf<Long>() }

    val reference = remember(person.id, allFaces) {
        val vs = allFaces.filter { it.personId == person.id }
            .mapNotNull { it.embedding?.toFloats() }
        if (vs.isEmpty()) null else {
            val dim = vs.first().size
            val sum = FloatArray(dim)
            for (v in vs) for (i in 0 until min(dim, v.size)) sum[i] += v[i]
            normalize(sum)
        }
    }
    val names = remember(persons) { persons.associate { it.id to personLabel(it.name) } }

    val candidates = remember(person.id, allFaces, reference) {
        allFaces.asSequence()
            .filter { it.personId != person.id }
            .filter { MediaLib.find(it.mediaUri) != null }
            .sortedWith(
                compareByDescending<FaceEntity> { f ->
                    val v = f.embedding?.toFloats()
                    if (reference != null && v != null) similarity(reference, v) else -1f
                }
            )
            .take(160)
            .toList()
    }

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
            Row(
                Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PersonAvatar(person, allFaces.filter { it.personId == person.id }, 48.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        "Add faces",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    Text(
                        "Closest matches first. Faces move out of their old group.",
                        color = AddMuted,
                        fontSize = 12.sp
                    )
                }
            }

            if (candidates.isEmpty()) {
                Text(
                    "No other faces to add.",
                    color = AddMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(candidates, key = { it.id }) { f ->
                        val isSelected = f.id in selected
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (isSelected) selected.remove(f.id) else selected.add(f.id)
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Box {
                                FaceAvatar(listOf(f), 74.dp)
                                if (isSelected) {
                                    Box(
                                        Modifier
                                            .size(74.dp)
                                            .clip(CircleShape)
                                            .border(3.dp, PeopleAccent, CircleShape)
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(PeopleAccent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = Color.Black,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                names[f.personId] ?: "Unnamed",
                                color = Color(0xFFB8BCCC),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = Color.Gray) }
                Text(
                    if (selected.isEmpty()) "Tap faces to select"
                    else "${selected.size} selected",
                    color = AddMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        val picked = candidates.filter { it.id in selected }
                        if (picked.isNotEmpty()) onAdd(picked)
                    },
                    enabled = selected.isNotEmpty()
                ) {
                    Text(if (selected.isEmpty()) "Add" else "Add ${selected.size}")
                }
            }
        }
    }
}
