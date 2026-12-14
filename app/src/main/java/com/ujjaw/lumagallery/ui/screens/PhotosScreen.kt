package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import com.ujjaw.lumagallery.data.db.HiddenItemEntity
import kotlinx.coroutines.launch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.ui.MemorySession
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.util.MemoryGroup
import com.ujjaw.lumagallery.util.RecentStore
import com.ujjaw.lumagallery.util.formatSize
import com.ujjaw.lumagallery.util.monthMemories
import com.ujjaw.lumagallery.util.onThisDay

private val SORT_LABELS = listOf("Newest first", "Oldest first", "Largest first", "Smallest first")

@Composable
fun PhotosScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = MediaLib.items
    var actionItem by remember { mutableStateOf<com.ujjaw.lumagallery.data.MediaItem?>(null) }
    var memoryMenu by remember { mutableStateOf<MemoryGroup?>(null) }
    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { MediaLib.refresh(context) }
    var kind by remember { mutableIntStateOf(0) } // 0 = all, 1 = photos, 2 = videos, 3 = favorites
    var sortMenu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { RecentStore.load(context) }

    // Android 14+ can grant access to a hand-picked set of photos only. Without a
    // hint the rest of the library just looks missing.
    val partialOnly = android.os.Build.VERSION.SDK_INT >= 34 &&
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.READ_MEDIA_IMAGES
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    val morePhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { MediaLib.refresh(context) }

    val favs by AppDb.db.favoriteDao().all().collectAsState(initial = emptyList())
    val favSet = remember(favs) { favs.map { MediaLib.norm(it.uri) }.toSet() }
    val recent = remember(RecentStore.uris, items) {
        RecentStore.uris.mapNotNull { MediaLib.find(it) }.distinctBy { it.uri }.take(24)
    }

    val filtered = remember(items, kind, SettingsStore.sortOrder, favSet) {
        val base = when (kind) {
            1 -> items.filter { !it.isVideo }
            2 -> items.filter { it.isVideo }
            3 -> items.filter { MediaLib.norm(it.uri) in favSet }
            else -> items
        }
        SettingsStore.sortBy(base, { it.dateTaken }, { it.size })
    }

    val trashed = MediaLib.trashed

    val shownItem = actionItem
    if (shownItem != null) {
        val item = shownItem
        AlertDialog(
            onDismissRequest = { actionItem = null },
            containerColor = Color(0xFF16161E),
            title = { Text(item.name, color = Color.White, fontSize = 15.sp, maxLines = 1) },
            text = {
                Column {
                    TextButton(onClick = {
                        actionItem = null
                        val idx = filtered.indexOf(item)
                        if (idx >= 0) {
                            ViewerSession.items.clear()
                            ViewerSession.items.addAll(filtered)
                            nav.navigate("viewer/$idx")
                        }
                    }) { Text("Open", color = Color.White) }
                    TextButton(onClick = {
                        actionItem = null
                        com.ujjaw.lumagallery.util.shareMedia(context, item)
                    }) { Text("Share", color = Color.White) }
                    TextButton(onClick = {
                        actionItem = null
                        scope.launch { MediaLib.toggleFavorite(item.uri) }
                    }) {
                        Text(
                            if (MediaLib.norm(item.uri) in favSet) "Remove from favorites" else "Add to favorites",
                            color = Color.White
                        )
                    }
                    TextButton(onClick = {
                        actionItem = null
                        scope.launch {
                            AppDb.db.hiddenItemDao().hide(HiddenItemEntity(item.uri))
                            MediaLib.refresh(context)
                            Toast.makeText(context, "Hidden from gallery", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("Hide from gallery", color = Color.White) }
                    TextButton(onClick = {
                        actionItem = null
                        val pi = MediaLib.trashRequest(context, listOf(android.net.Uri.parse(item.uri)))
                        if (pi != null) {
                            trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        } else {
                            MediaLib.refresh(context)
                        }
                    }) { Text("Move to trash", color = Color(0xFFFF5252)) }
                    TextButton(onClick = { actionItem = null }) { Text("Cancel", color = Color.Gray) }
                }
            },
            confirmButton = {}
        )
    }

    val shownMemory = memoryMenu
    if (shownMemory != null) {
        val g = shownMemory
        AlertDialog(
            onDismissRequest = { memoryMenu = null },
            containerColor = Color(0xFF16161E),
            title = { Text(g.title, color = Color.White, fontSize = 15.sp) },
            text = {
                Column {
                    Text(g.subtitle, color = Color(0xFF8A8FA3), fontSize = 12.sp)
                    TextButton(onClick = {
                        memoryMenu = null
                        MemorySession.set(g.title, g.subtitle, g.items)
                        nav.navigate("memory")
                    }) { Text("Play slideshow", color = Color.White) }
                    TextButton(onClick = {
                        memoryMenu = null
                        if (g.items.isNotEmpty()) {
                            ViewerSession.items.clear()
                            ViewerSession.items.addAll(g.items)
                            nav.navigate("viewer/0")
                        }
                    }) { Text("Open first item", color = Color.White) }
                    TextButton(onClick = {
                        memoryMenu = null
                        val cover = g.items.firstOrNull { !it.isVideo } ?: g.items.firstOrNull()
                        if (cover != null) {
                            com.ujjaw.lumagallery.util.shareMedia(context, cover, "Share cover")
                        }
                    }) { Text("Share cover", color = Color.White) }
                    TextButton(onClick = { memoryMenu = null }) { Text("Cancel", color = Color.Gray) }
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
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Photos",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(Icons.Filled.Sort, "Sort photos", tint = Color.White)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SORT_LABELS.forEachIndexed { index, label ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (SettingsStore.sortOrder == index) "✓ " else "   ") + label
                                )
                            },
                            onClick = {
                                SettingsStore.updateSortOrder(index)
                                sortMenu = false
                            }
                        )
                    }
                }
            }
            IconButton(onClick = { nav.navigate("search") }) {
                Icon(Icons.Filled.Search, "Search", tint = Color.White)
            }
        }
        // Photo / video / favorites filter
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("All" to 0, "Photos" to 1, "Videos" to 2, "Favorites" to 3).forEach { (label, v) ->
                val sel = kind == v
                Text(
                    label,
                    color = if (sel) Color.Black else Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color(0xFF82B1FF) else Color(0xFF1B1B24))
                        .clickable { kind = v }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        if (partialOnly) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF2A2118))
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Only some photos are allowed",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Android gave Luma access to the photos you picked. Allow all to see the rest.",
                        color = Color(0xFFC9B899),
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = {
                    val perms = buildList {
                        add(android.Manifest.permission.READ_MEDIA_IMAGES)
                        add(android.Manifest.permission.READ_MEDIA_VIDEO)
                    }.toTypedArray()
                    morePhotos.launch(perms)
                }) { Text("Allow all", color = Color(0xFFFFB74D), fontSize = 12.sp) }
            }
        }

        val showTrashBanner = SettingsStore.trashReminder && trashed.isNotEmpty()
        if (showTrashBanner) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1B1B24))
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Trash holds ${formatSize(trashed.sumOf { it.size })}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${trashed.size} item${if (trashed.size == 1) "" else "s"} — empty it to free space",
                        color = Color(0xFF8A8FA3),
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = { nav.navigate("trash") }) {
                    Text("Open", color = Color(0xFF82B1FF), fontSize = 12.sp)
                }
                IconButton(onClick = {
                    // X == switch off. Settings can turn it back on at any time.
                    SettingsStore.updateTrashReminder(false)
                }) {
                    Icon(Icons.Filled.Close, "Remind me later", tint = Color.Gray)
                }
            }
        }

        if (filtered.isEmpty()) {
            EmptyView(
                "Nothing here yet",
                when (kind) {
                    1 -> "No photos on the device (videos may exist)."
                    2 -> "No videos on the device (photos may exist)."
                    3 -> "Tap the heart on a photo to find it here."
                    else -> "Photos and videos on your device will appear here."
                }
            )
        } else {
            val memories = remember(filtered) { onThisDay(filtered) }
            val months = remember(filtered) { monthMemories(filtered) }
            if (recent.isNotEmpty()) {
                RecentRow(
                    items = recent,
                    onOpen = { idx ->
                        ViewerSession.items.clear()
                        ViewerSession.items.addAll(recent)
                        nav.navigate("viewer/$idx")
                    },
                    onLongPress = { actionItem = it }
                )
            }
            if (!com.ujjaw.lumagallery.data.SettingsStore.hideMemories && memories.isNotEmpty()) {
                MemoryRow("On this day", memories, nav) { memoryMenu = it }
            }
            if (!com.ujjaw.lumagallery.data.SettingsStore.hideMemories && months.isNotEmpty()) {
                MemoryRow("Memories", months, nav) { memoryMenu = it }
            }
            MediaGrid(
                items = filtered,
                onOpen = { idx ->
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(filtered)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f),
                bottomPad = 96.dp
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentRow(
    items: List<com.ujjaw.lumagallery.data.MediaItem>,
    onOpen: (Int) -> Unit,
    onLongPress: (com.ujjaw.lumagallery.data.MediaItem) -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            text = "Recently viewed",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items, key = { it.uri }) { item ->
                Box(
                    Modifier
                        .width(84.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = { onOpen(items.indexOf(item)) },
                            onLongClick = { onLongPress(item) }
                        )
                ) {
                    // Videos need a frame decoder, else the tile stays blank.
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(item.uri)
                            .apply { if (item.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                            .build(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (item.isVideo) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoryRow(title: String, groups: List<MemoryGroup>, nav: NavHostController, onLongPress: (MemoryGroup) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(groups) { g ->
                // Videos have no still thumbnail, so prefer an image as the
                // memory cover; if the group is video-only (e.g. Videos filter)
                // ask Coil for a video frame instead of leaving the card blank.
                val cover = g.items.firstOrNull { !it.isVideo } ?: g.items.firstOrNull() ?: return@items
                Box(
                    Modifier
                        .width(150.dp)
                        .height(110.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = {
                                MemorySession.set(g.title, g.subtitle, g.items)
                                nav.navigate("memory")
                            },
                            onLongClick = { onLongPress(g) }
                        )
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(cover.uri)
                            .apply { if (cover.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                            .build(),
                        contentDescription = g.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                                    startY = 60f
                                )
                            )
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                        Text(g.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(g.subtitle, color = Color(0xFFCCCCCC), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyView(title: String, subtitle: String = "") {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                color = Color.Gray,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
