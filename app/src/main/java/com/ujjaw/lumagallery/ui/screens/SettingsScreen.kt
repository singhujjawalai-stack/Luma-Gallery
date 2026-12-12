package com.ujjaw.lumagallery.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import kotlinx.coroutines.launch

/** Once unlocked with biometrics, stays unlocked for the current app session. */
object BiometricGate {
    var unlocked = false
}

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
                val written = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        com.ujjaw.lumagallery.util.PeopleBackup.export(AppDb.db, context, out)
                    } ?: 0
                }.getOrDefault(0)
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
                val result = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        com.ujjaw.lumagallery.util.PeopleBackup.import(AppDb.db, context, input)
                    }
                }.getOrNull()
                Toast.makeText(
                    context,
                    if (result == null) "That file is not a Luma names backup"
                    else "Restored ${result.matched} names" + if (result.avatars > 0) " · ${result.avatars} covers" else "",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val unnamed = persons.count { !com.ujjaw.lumagallery.ui.components.isNamedPerson(it.name) }

    fun gate(onPass: () -> Unit) {
        if (BiometricGate.unlocked) {
            onPass()
            return
        }
        val activity = context as? androidx.fragment.app.FragmentActivity
        if (activity == null) {
            onPass()
            return
        }
        val manager = BiometricManager.from(context)
        val supported = if (Build.VERSION.SDK_INT >= 30) {
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            manager.canAuthenticate()
        }
        if (supported != BiometricManager.BIOMETRIC_SUCCESS) {
            // No biometrics/lock set — don't lock the user out of their own data
            BiometricGate.unlocked = true
            onPass()
            return
        }
        val info = if (Build.VERSION.SDK_INT >= 30) {
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock private area")
                .setSubtitle("Verify to view trash and hidden items")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
        } else {
            @Suppress("DEPRECATION")
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock private area")
                .setSubtitle("Verify to view trash and hidden items")
                .setDeviceCredentialAllowed(true)
                .build()
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    BiometricGate.unlocked = true
                    onPass()
                }
            }
        )
        prompt.authenticate(info)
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
            item { SectionHeader("Gallery") }
            item {
                ChipRow(
                    label = "Photo grid columns",
                    options = listOf("3" to 3, "4" to 4, "5" to 5),
                    selected = SettingsStore.gridColumns
                ) { SettingsStore.updateGridColumns(it) }
            }
            item {
                ChipRow(
                    label = "Slideshow speed",
                    options = listOf("1s" to 1000, "3s" to 3000, "5s" to 5000, "10s" to 10000),
                    selected = SettingsStore.slideshowMs.toInt()
                ) { SettingsStore.updateSlideshow(it.toLong()) }
            }
            item {
                ChipRow(
                    label = "Sort photos",
                    options = listOf("Newest" to 0, "Oldest" to 1, "Largest" to 2, "Smallest" to 3),
                    selected = SettingsStore.sortOrder
                ) { SettingsStore.updateSortOrder(it) }
            }
            item {
                ToggleRow(
                    title = "Date headers",
                    subtitle = "Show the day above each group in the grid",
                    checked = SettingsStore.showDateHeaders,
                    onToggle = { SettingsStore.updateShowDateHeaders(it) }
                )
            }

            item { SectionHeader("Indexing") }
            item {
                ToggleRow(
                    title = "Index only on Wi-Fi",
                    subtitle = "Cloud-backed photos wait for an unmetered network",
                    checked = SettingsStore.wifiOnly,
                    onToggle = { SettingsStore.updateWifiOnly(it) }
                )
            }
            item {
                ToggleRow(
                    title = "Fast indexing",
                    subtitle = "Lighter and quicker — turn off for better small-face recognition on new scans",
                    checked = SettingsStore.fastIndex,
                    onToggle = { SettingsStore.updateFastIndex(it) }
                )
            }

            item { SectionHeader("Privacy") }
            item {
                NavRow(
                    title = "Hidden folders & items",
                    subtitle = if (hidden.isEmpty() && hiddenItems.isEmpty()) "Nothing hidden"
                    else "${hidden.size} folders · ${hiddenItems.size} items — tap to manage"
                ) { gate { nav.navigate("hidden") } }
            }
            item {
                NavRow(
                    title = "Trash",
                    subtitle = if (MediaLib.trashed.isEmpty()) "Trash is empty" else "${MediaLib.trashed.size} items in trash"
                ) { gate { nav.navigate("trash") } }
            }

            item { SectionHeader("Names & faces") }
            item {
                NavRow(
                    title = "Name unnamed groups",
                    subtitle = if (unnamed == 0) "Every group has a name"
                    else "$unnamed group${if (unnamed == 1) "" else "s"} to name — one tap each"
                ) { nav.navigate("name_review") }
            }
            item {
                NavRow(
                    title = "Find duplicate people",
                    subtitle = "Merge groups that look like the same person"
                ) { nav.navigate("merge_review") }
            }
            item {
                DataRow(
                    title = "Back up names & covers",
                    subtitle = "One local file — nothing uploaded",
                    action = "Export",
                    onAction = { exportLauncher.launch("luma-people.json") }
                )
            }
            item {
                DataRow(
                    title = "Restore names & covers",
                    subtitle = "Match a backup to the groups on this phone",
                    action = "Import",
                    onAction = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                )
            }
            item {
                DataRow(
                    title = "Face index",
                    subtitle = if (faceIndexing)
                        "Scanning ${com.ujjaw.lumagallery.work.Indexing.faceDone} of ${com.ujjaw.lumagallery.work.Indexing.faceTotal}…"
                    else "${faces.size} faces in ${persons.size} groups",
                    action = if (faceIndexing) null else "Rescan",
                    onAction = { com.ujjaw.lumagallery.work.IndexScheduler.faces(context) }
                )
                if (faceIndexing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF82B1FF))
                }
            }
            item {
                DataRow(
                    title = "Regroup faces",
                    subtitle = "Rebuild groups from stored vectors — names are kept",
                    action = if (faceIndexing) null else "Regroup",
                    onAction = { com.ujjaw.lumagallery.work.IndexScheduler.regroup(context) }
                )
            }

            item { SectionHeader("On-device data") }
            item {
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
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF82B1FF))
                }
            }
            item {
                DataRow(
                    title = "People data",
                    subtitle = if (persons.isEmpty()) "No people found" else "${persons.size} people · faces grouped on-device",
                    action = if (persons.isEmpty()) null else "Clear",
                    onAction = {
                        scope.launch {
                            AppDb.db.faceDao().deleteAll()
                            AppDb.db.personDao().deleteAll()
                            AppDb.db.scannedDao().clear()
                        }
                    }
                )
            }

            item {
                NavRow(
                    title = "Find duplicates",
                    subtitle = "Photos that look the same, grouped on-device"
                ) { nav.navigate("duplicates") }
            }

            item { SectionHeader("About") }
            item {
                Text(
                    "Luma Gallery v1.0\nEverything runs on your phone — no cloud, no tracking, no internet needed.",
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
private fun SectionHeader(text: String) {
    Text(
        text,
        color = Color(0xFF82B1FF),
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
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
                    color = if (sel) Color.Black else Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color(0xFF82B1FF) else Color(0xFF1B1B24))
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
                checkedTrackColor = Color(0xFF82B1FF),
                uncheckedThumbColor = Color(0xFF8A8FA3),
                uncheckedTrackColor = Color(0xFF23232E)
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
            TextButton(onClick = onAction) { Text(action, color = Color(0xFF82B1FF)) }
        }
        Spacer(Modifier.size(4.dp))
    }
}
