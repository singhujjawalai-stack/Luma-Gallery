package com.ujjaw.lumagallery.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.ui.components.isNamedPerson
import com.ujjaw.lumagallery.ui.components.personLabel
import com.ujjaw.lumagallery.ui.components.requireUnlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@Composable
fun SettingsScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hidden by AppDb.db.hiddenDao().all().collectAsState(initial = emptyList())
    val hiddenItems by AppDb.db.hiddenItemDao().all().collectAsState(initial = emptyList())
    val persons by AppDb.db.personDao().all().collectAsState(initial = emptyList())
    val faces by AppDb.db.faceDao().allFlow().collectAsState(initial = emptyList())
    val contentRows by AppDb.db.contentDao().all().collectAsState(initial = emptyList())

    val indexing = com.ujjaw.lumagallery.work.Indexing.contentRunning
    val faceIndexing = com.ujjaw.lumagallery.work.Indexing.faceRunning

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // Writing the file reads the photo list, so keep it off the UI thread.
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            com.ujjaw.lumagallery.util.PeopleBackup.export(AppDb.db, context, out)
                        } ?: 0
                    }.getOrDefault(0)
                }
                Toast.makeText(
                    context,
                    if (written > 0) "Backed up $written people" else "No named people to back up",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            com.ujjaw.lumagallery.util.PeopleBackup.import(AppDb.db, context, input)
                        }
                    }.getOrNull()
                }
                val extra = if (result != null && result.extras > 0) " · ${result.extras} items" else ""
                Toast.makeText(
                    context,
                    if (result == null) "That file is not a Luma backup"
                    else "Restored ${result.matched} names" +
                        if (result.avatars > 0) " · ${result.avatars} covers" else "" + extra,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val unnamed = persons.count { !isNamedPerson(it.name) }
    val namedPeople = remember(persons) {
        persons.filter { isNamedPerson(it.name) }
            .sortedBy { personLabel(it.name).lowercase() }
    }
    var widgetPick by remember { mutableStateOf(false) }

    if (widgetPick) {
        AlertDialog(
            onDismissRequest = { widgetPick = false },
            containerColor = Color(0xFF15151B),
            title = { Text("Widget person", color = Color.White) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        "The home-screen person widget shows this person's photo. Tap the widget to open their photos.",
                        color = Color.Gray,
                        fontSize = 12.sp
                    )
                    TextButton(onClick = {
                        SettingsStore.updateWidgetPerson(-1L)
                        widgetPick = false
                    }) {
                        Text(
                            if (SettingsStore.widgetPersonId < 0) "✓ Your biggest named group"
                            else "Your biggest named group",
                            color = Color.White
                        )
                    }
                    namedPeople.forEach { p ->
                        TextButton(onClick = {
                            SettingsStore.updateWidgetPerson(p.id)
                            widgetPick = false
                            com.ujjaw.lumagallery.widget.PersonWidgetProvider.refresh(context)
                        }) {
                            Text(
                                (if (p.id == SettingsStore.widgetPersonId) "✓ " else "") + personLabel(p.name),
                                color = Color.White
                            )
                        }
                    }
                    if (namedPeople.isEmpty()) {
                        Text(
                            "Name someone in People first, then pick them here.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }

    Column(
        Modifier
            .fillMaxSize()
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
            Text("Settings", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)
        ) {
            item {
                SettingsSection("Gallery") {
                    ToggleRow(
                        title = "Hide memories",
                        subtitle = "Hide On this day and memories",
                        checked = SettingsStore.hideMemories
                    ) { SettingsStore.updateHideMemories(it) }
                    ChipRow(
                        label = "Photo grid columns",
                        options = listOf("2" to 2, "3" to 3, "4" to 4, "5" to 5, "6" to 6),
                        selected = SettingsStore.gridColumns
                    ) { SettingsStore.updateGridColumns(it) }
                    ChipRow(
                        label = "Slideshow speed",
                        options = listOf("1s" to 1000, "3s" to 3000, "5s" to 5000, "10s" to 10000),
                        selected = SettingsStore.slideshowMs.toInt()
                    ) { SettingsStore.updateSlideshow(it.toLong()) }
                    ChipRow(
                        label = "Sort photos",
                        options = listOf("Newest" to 0, "Oldest" to 1, "Largest" to 2, "Smallest" to 3),
                        selected = SettingsStore.sortOrder
                    ) { SettingsStore.updateSortOrder(it) }
                    ToggleRow(
                        title = "Date headers",
                        subtitle = "Show the day above each group",
                        checked = SettingsStore.showDateHeaders,
                        onToggle = { SettingsStore.updateShowDateHeaders(it) }
                    )
                    ToggleRow(
                        title = "Trash space reminder",
                        subtitle = "Show a reminder to empty Trash",
                        checked = SettingsStore.trashReminder,
                        onToggle = { SettingsStore.updateTrashReminder(it) }
                    )
                }
            }

            item {
                SettingsSection("Indexing") {
                    ToggleRow(
                        title = "Index only on Wi-Fi",
                        subtitle = "Cloud photos wait for Wi-Fi",
                        checked = SettingsStore.wifiOnly,
                        onToggle = { SettingsStore.updateWifiOnly(it) }
                    )
                    ToggleRow(
                        title = "Fast indexing",
                        subtitle = "Quicker scans; turn off for better small faces",
                        checked = SettingsStore.fastIndex,
                        onToggle = { SettingsStore.updateFastIndex(it) }
                    )
                }
            }

            item {
                SettingsSection("Privacy") {
                    ToggleRow(
                        title = "Lock the app",
                        subtitle = "Ask for your phone lock when Luma opens",
                        checked = SettingsStore.appLock
                    ) { on ->
                        if (on) {
                            requireUnlock(context, subtitle = "Confirm it is you") {
                                SettingsStore.updateAppLock(true)
                            }
                        } else {
                            SettingsStore.updateAppLock(false)
                        }
                    }
                    NavRow(
                        title = "Hidden folders & items",
                        subtitle = if (hidden.isEmpty() && hiddenItems.isEmpty()) "Nothing hidden"
                        else "${hidden.size} folders · ${hiddenItems.size} items — tap to manage"
                    ) { requireUnlock(context) { nav.navigate("hidden") } }
                    NavRow(
                        title = "Trash",
                        subtitle = if (MediaLib.trashed.isEmpty()) "Trash is empty" else "${MediaLib.trashed.size} items in trash"
                    ) { nav.navigate("trash") }
                }
            }

            item {
                SettingsSection("Photos & cleanup") {
                    NavRow(
                        title = "Photo cleanup",
                        subtitle = "Blurry photos, large files and screenshots"
                    ) { nav.navigate("cleanup") }
                }
            }

            item {
                SettingsSection("Names & faces") {
                    val picked = persons.firstOrNull { it.id == SettingsStore.widgetPersonId }
                    DataRow(
                        title = "Widget person",
                        subtitle = picked?.let { "Home widget shows ${personLabel(it.name)}" }
                            ?: "Home widget shows your biggest named group",
                        action = "Choose",
                        onAction = { widgetPick = true }
                    )
                    NavRow(
                        title = "Name unnamed groups",
                        subtitle = if (unnamed == 0) "Every group has a name"
                        else "$unnamed group${if (unnamed == 1) "" else "s"} to name — one tap each"
                    ) { nav.navigate("name_review") }
                    NavRow(
                        title = "Find duplicate people",
                        subtitle = "Merge groups that look like the same person"
                    ) { nav.navigate("merge_review") }
                    DataRow(
                        title = "Back up names, albums & locks",
                        subtitle = "One local file with names, albums and locks",
                        action = "Export",
                        onAction = { exportLauncher.launch("luma-people.json") }
                    )
                    DataRow(
                        title = "Restore names, albums & locks",
                        subtitle = "Match a backup to the photos here",
                        action = "Import",
                        onAction = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                    )
                    DataRow(
                        title = "Face index",
                        subtitle = if (faceIndexing)
                            "Scanning ${com.ujjaw.lumagallery.work.Indexing.faceDone} of ${com.ujjaw.lumagallery.work.Indexing.faceTotal}…"
                        else "${faces.size} faces in ${persons.size} groups",
                        action = if (faceIndexing) null else "Rescan",
                        onAction = { com.ujjaw.lumagallery.work.IndexScheduler.faces(context) }
                    )
                    if (faceIndexing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF9DB8FF))
                    }
                    DataRow(
                        title = "Regroup faces",
                        subtitle = "Rebuild groups; names are kept",
                        action = if (faceIndexing) null else "Regroup",
                        onAction = { com.ujjaw.lumagallery.work.IndexScheduler.regroup(context) }
                    )
                }
            }

            item {
                SettingsSection("On-device data") {
                    DataRow(
                        title = "Content index",
                        subtitle = if (indexing) "Indexing…" else "${contentRows.size} photos indexed",
                        action = if (indexing) null else "Rebuild",
                        onAction = {
                            scope.launch {
                                AppDb.db.contentDao().clear()
                                com.ujjaw.lumagallery.work.IndexScheduler.content(context)
                            }
                        }
                    )
                    if (indexing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF9DB8FF))
                    }
                    DataRow(
                        title = "People data",
                        subtitle = if (persons.isEmpty()) "No people found" else "${persons.size} people · grouped on-device",
                        action = if (persons.isEmpty()) null else "Clear",
                        onAction = {
                            scope.launch {
                                AppDb.db.faceDao().deleteAll()
                                AppDb.db.personDao().deleteAll()
                                AppDb.db.scannedDao().clear()
                            }
                        }
                    )
                    ToggleRow(
                        title = "Auto-empty trash",
                        subtitle = "Ask to remove items kept in Trash for 30 days",
                        checked = SettingsStore.autoEmptyTrash
                    ) { SettingsStore.updateAutoEmptyTrash(it) }
                    NavRow(
                        title = "Storage",
                        subtitle = "Space used by photos, videos, folders and trash"
                    ) { nav.navigate("storage") }
                    NavRow(
                        title = "Find duplicates",
                        subtitle = "Photos that look the same, grouped on-device"
                    ) { nav.navigate("duplicates") }
                }
            }

            item { SectionHeader("About") }
            if (com.ujjaw.lumagallery.util.CrashLog.hasCrash(context)) {
                item {
                    DataRow(
                        title = "Last crash log",
                        subtitle = "Saved on this phone after an unexpected stop",
                        action = "Share",
                        onAction = {
                            val text = com.ujjaw.lumagallery.util.CrashLog.read(context)
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_SUBJECT, "Luma Gallery crash log")
                                putExtra(android.content.Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(
                                android.content.Intent.createChooser(send, "Share crash log")
                            )
                        }
                    )
                }
            }
            item {
                Text(
                    "Luma Gallery v1.1\nOn-device only. No cloud, no tracking, no internet.",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(title)
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .padding(horizontal = 12.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xFF141419))
                .border(1.dp, Color(0x14FFFFFF), shape)
                .padding(vertical = 4.dp),
            content = content
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        color = Color(0xFF9DB8FF),
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun ChipRow(
    label: String,
    options: List<Pair<String, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, color = Color(0xFFBBBBBB), fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            options.forEach { (labelText, value) ->
                val sel = value == selected
                Text(
                    labelText,
                    color = if (sel) Color.Black else Color(0xFF9A9FAE),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color(0xFF9DB8FF) else Color.Transparent)
                        .clickable { onSelect(value) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(subtitle, color = Color.Gray, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Color(0xFF9DB8FF),
                uncheckedThumbColor = Color(0xFF8A8FA3),
                uncheckedTrackColor = Color(0xFF26262E)
            )
        )
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(subtitle, color = Color.Gray, fontSize = 12.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = Color.Gray)
    }
}

@Composable
private fun DataRow(title: String, subtitle: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(subtitle, color = Color.Gray, fontSize = 12.sp)
        }
        if (action != null) {
            TextButton(onClick = onAction) { Text(action, color = Color(0xFF9DB8FF)) }
        }
        Spacer(Modifier.size(4.dp))
    }
}
