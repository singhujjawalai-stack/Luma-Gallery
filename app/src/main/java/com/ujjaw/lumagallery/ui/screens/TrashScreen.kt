package com.ujjaw.lumagallery.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.BiometricGate
import com.ujjaw.lumagallery.ui.components.requireUnlock
import com.ujjaw.lumagallery.util.dayLabel
import com.ujjaw.lumagallery.util.formatSize

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(nav: NavHostController) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MediaLib.refresh(context) }

    // Trash is private: every visit asks for the screen lock, even if another
    // private screen was unlocked earlier in this session.
    var unlocked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        requireUnlock(context, "Verify to open Trash", force = true) { unlocked = true }
    }
    if (!unlocked) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White)
            Text(
                "Trash is locked",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.padding(top = 12.dp)
            )
            Text(
                "Verify your screen lock to see deleted items.",
                color = Color(0xFF8A8FA3),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
            TextButton(onClick = {
                requireUnlock(context, "Verify to open Trash", force = true) { unlocked = true }
            }) { Text("Unlock") }
        }
        return
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        MediaLib.refresh(context)
    }

    fun launch(pi: android.app.PendingIntent?) {
        if (pi != null) {
            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } else {
            MediaLib.refresh(context)
        }
    }

    val trashed = MediaLib.trashed
    var dialogItem by remember { mutableStateOf<MediaItem?>(null) }

    // Remember when each item first appeared in Trash, so the optional
    // "remove after 30 days" can tell old items from new ones.
    var oldItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var askedOld by remember { mutableStateOf(false) }
    val trashPrefs = remember { context.getSharedPreferences("luma", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(trashed.size) {
        if (trashed.isEmpty()) return@LaunchedEffect
        val raw = trashPrefs.getString("trash_first_seen", "").orEmpty()
        val seen = raw.split('\n')
            .filter { it.contains('\t') }
            .associate { it.substringBefore('\t') to (it.substringAfter('\t').toLongOrNull() ?: 0L) }
            .toMutableMap()
        val now = System.currentTimeMillis()
        trashed.forEach { if (MediaLib.norm(it.uri) !in seen) seen[MediaLib.norm(it.uri)] = now }
        trashPrefs.edit()
            .putString("trash_first_seen", seen.entries.joinToString("\n") { "${it.key}" + "\t" + "${it.value}" })
            .apply()
        if (com.ujjaw.lumagallery.data.SettingsStore.autoEmptyTrash) {
            val cutoff = now - 30L * 24 * 60 * 60 * 1000
            oldItems = trashed.filter { (seen[MediaLib.norm(it.uri)] ?: now) < cutoff }
        }
    }
    if (oldItems.isNotEmpty() && !askedOld) {
        AlertDialog(
            onDismissRequest = { askedOld = true },
            containerColor = Color(0xFF1B1B24),
            title = { Text("Remove old trash?", color = Color.White) },
            text = {
                Text(
                    "${oldItems.size} item${if (oldItems.size == 1) "" else "s"} " +
                        "have been in Trash for more than 30 days.",
                    color = Color.Gray
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askedOld = true
                    launch(MediaLib.deleteForeverRequest(context, oldItems.map { android.net.Uri.parse(it.uri) }))
                    oldItems = emptyList()
                }) { Text("Remove", color = Color(0xFFFF5252)) }
            },
            dismissButton = {
                TextButton(onClick = { askedOld = true }) { Text("Keep", color = Color(0xFF82B1FF)) }
            }
        )
    }

    fun openViewer(item: MediaItem) {
        val idx = trashed.indexOfFirst { it.uri == item.uri }
        if (idx < 0) return
        ViewerSession.items.clear()
        ViewerSession.items.addAll(trashed)
        nav.navigate("viewer/$idx")
    }

    dialogItem?.let { item ->
        AlertDialog(
            onDismissRequest = { dialogItem = null },
            containerColor = Color(0xFF1B1B24),
            title = { Text("Trashed item", color = Color.White) },
            text = { Text("${item.name}\n\nRestore it back to your library, or delete it forever.", color = Color.Gray) },
            confirmButton = {
                TextButton(onClick = {
                    dialogItem = null
                    launch(MediaLib.restoreRequest(context, listOf(android.net.Uri.parse(item.uri))))
                }) { Text("Restore", color = Color(0xFF82B1FF)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    dialogItem = null
                    launch(MediaLib.deleteForeverRequest(context, listOf(android.net.Uri.parse(item.uri))))
                }) { Text("Delete forever", color = Color(0xFFFF5252)) }
            }
        )
    }

    if (Build.VERSION.SDK_INT < 30) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Text(
                "Trash",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            EmptyView(
                "Trash needs Android 10+",
                "On this Android version, deleted items are removed permanently."
            )
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Trash", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text(
                    if (trashed.isEmpty()) "Empty — nothing to reclaim"
                    else "${trashed.size} item${if (trashed.size == 1) "" else "s"} · " +
                        "${formatSize(trashed.sumOf { it.size })} held",
                    color = Color(0xFF8A8FA3),
                    fontSize = 12.sp
                )
            }
            Row {
                TextButton(
                    enabled = trashed.isNotEmpty(),
                    onClick = {
                        launch(MediaLib.restoreRequest(context, trashed.map { android.net.Uri.parse(it.uri) }))
                    }
                ) { Text("Restore all", color = Color(0xFF82B1FF)) }
                TextButton(
                    enabled = trashed.isNotEmpty(),
                    onClick = {
                        launch(MediaLib.deleteForeverRequest(context, trashed.map { android.net.Uri.parse(it.uri) }))
                    }
                ) { Text("Empty", color = Color(0xFFFF5252)) }
            }
        }
        if (trashed.isEmpty()) {
            EmptyView("Trash is empty", "Items deleted on Android 10+ rest here for 30 days.")
        } else {
            Text(
                "Tap to view · Long-press for Restore / Delete forever",
                color = Color.Gray,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(1.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(trashed, key = { _, it -> it.uri }) { _, m ->
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(m.uri)
                            .apply { if (m.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                            .build(),
                        contentDescription = m.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .combinedClickable(
                                onClick = { openViewer(m) },
                                onLongClick = { dialogItem = m }
                            )
                    )
                }
            }
        }
    }
}
