package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.ujjaw.lumagallery.data.Album
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.HiddenFolderEntity
import com.ujjaw.lumagallery.data.db.LockedFolderEntity
import com.ujjaw.lumagallery.data.db.UserAlbumEntity
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.ui.components.requireUnlock
import com.ujjaw.lumagallery.ui.components.pinchToZoomSteps
import kotlinx.coroutines.launch

private val AlbumAccent = Color(0xFF9DB8FF)

@Composable
fun AlbumsScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val albums = remember(MediaLib.items) { MediaLib.albumsOf(MediaLib.items) }
    val favs by AppDb.db.favoriteDao().all().collectAsState(initial = emptyList())
    val hidden by AppDb.db.hiddenDao().all().collectAsState(initial = emptyList())
    val customAlbums by AppDb.db.userAlbumDao().all().collectAsState(initial = emptyList())
    val customItems by AppDb.db.userAlbumDao().allItems().collectAsState(initial = emptyList())
    val customCovers = remember(customItems) {
        customItems.groupBy { it.albumId }.mapValues { it.value.firstOrNull { row -> MediaLib.find(row.uri) != null }?.uri }
    }
    val customCounts = remember(customItems) {
        customItems.groupBy { it.albumId }.mapValues { (_, rows) -> rows.count { MediaLib.find(it.uri) != null } }
    }

    val lockedFolders by AppDb.db.lockedFolderDao().all().collectAsState(initial = emptyList())
    val lockedFolderIds = remember(lockedFolders) { lockedFolders.map { it.bucketId }.toSet() }
    var folderMenuFor by remember { mutableStateOf<Album?>(null) }
    var newAlbumDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var renamingAlbum by remember { mutableStateOf<UserAlbumEntity?>(null) }
    var deletingAlbum by remember { mutableStateOf<UserAlbumEntity?>(null) }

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
            Text(
                "Albums",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = {
                newAlbumName = ""
                newAlbumDialog = true
            }) {
                Icon(Icons.Filled.Add, "Create album", tint = Color.White)
            }
            IconButton(onClick = { nav.navigate("search") }) {
                Icon(Icons.Filled.Search, "Search", tint = Color.White)
            }
            IconButton(onClick = { nav.navigate("settings") }) {
                Icon(Icons.Filled.Settings, "Settings", tint = Color.White)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            PinCard("Favorites", favs.size, Icons.Filled.Favorite, Modifier.weight(1f)) { nav.navigate("favorites") }
        }
        if (albums.isEmpty() && customAlbums.isEmpty()) {
            EmptyView("No albums", "Create an album or pick photos from your folders.")
        } else {
            val pinchAcc = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
            LazyVerticalGrid(
                columns = GridCells.Fixed((SettingsStore.gridColumns - 1).coerceIn(2, 4)),
                modifier = Modifier
                    .weight(1f)
                    .pinchToZoomSteps { z ->
                        pinchAcc.floatValue *= z
                        if (pinchAcc.floatValue > 1.18f) {
                            pinchAcc.floatValue = 1f
                            SettingsStore.updateGridColumns((SettingsStore.gridColumns - 1).coerceIn(2, 6))
                        } else if (pinchAcc.floatValue < 0.85f) {
                            pinchAcc.floatValue = 1f
                            SettingsStore.updateGridColumns((SettingsStore.gridColumns + 1).coerceIn(2, 6))
                        }
                    },
                contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 128.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (customAlbums.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "My albums",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    items(customAlbums, key = { "u_${it.id}" }) { album ->
                        UserAlbumCard(
                            album = album,
                            coverUri = customCovers[album.id],
                            count = customCounts[album.id] ?: 0,
                            locked = album.locked,
                            onClick = { nav.navigate("ualbum/${album.id}") },
                            onLongClick = { renamingAlbum = album }
                        )
                    }
                }
                if (albums.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Folders",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    items(albums, key = { "f_${it.bucketId}" }) { album ->
                        AlbumCard(
                            album = album,
                            locked = album.bucketId in lockedFolderIds,
                            onClick = { nav.navigate("album/${album.bucketId}") },
                            onLongClick = { folderMenuFor = album }
                        )
                    }
                }
            }
        }
    }

    if (newAlbumDialog) {
        AlbumNameDialog(
            title = "New album",
            initial = newAlbumName,
            confirm = "Create",
            onDismiss = { newAlbumDialog = false }
        ) { name ->
            scope.launch {
                AppDb.db.userAlbumDao().insert(UserAlbumEntity(name = name))
            }
            newAlbumDialog = false
        }
    }

    folderMenuFor?.let { album ->
        val isLocked = album.bucketId in lockedFolderIds
        AlertDialog(
            onDismissRequest = { folderMenuFor = null },
            containerColor = Color(0xFF15151B),
            title = { Text(album.name, color = Color.White, maxLines = 1) },
            text = {
                Column {
                    TextButton(onClick = {
                        folderMenuFor = null
                        nav.navigate("album/${album.bucketId}")
                    }) { Text("Open", color = Color.White) }
                    TextButton(onClick = {
                        folderMenuFor = null
                        scope.launch {
                            if (isLocked) AppDb.db.lockedFolderDao().unlock(album.bucketId)
                            else AppDb.db.lockedFolderDao().lock(LockedFolderEntity(album.bucketId, album.name))
                        }
                    }) { Text(if (isLocked) "Remove lock" else "Lock folder", color = Color.White) }
                    TextButton(onClick = {
                        folderMenuFor = null
                        scope.launch {
                            AppDb.db.hiddenDao().hide(HiddenFolderEntity(album.bucketId, album.name))
                            MediaLib.refresh(context)
                        }
                    }) { Text("Hide folder", color = Color.White) }
                    TextButton(onClick = { folderMenuFor = null }) { Text("Cancel", color = Color.Gray) }
                }
            },
            confirmButton = {}
        )
    }

    renamingAlbum?.let { album ->
        AlbumNameDialog(
            title = "Rename album",
            initial = album.name,
            confirm = "Save",
            onDismiss = { renamingAlbum = null }
        ) { name ->
            scope.launch { AppDb.db.userAlbumDao().rename(album.id, name) }
            renamingAlbum = null
        }
    }

    deletingAlbum?.let { album ->
        AlertDialog(
            onDismissRequest = { deletingAlbum = null },
            containerColor = Color(0xFF15151B),
            title = { Text("Delete album?", color = Color.White) },
            text = {
                Text(
                    "\"${album.name}\" will be removed. The photos themselves stay on your phone.",
                    color = Color.Gray,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { AppDb.db.userAlbumDao().delete(album.id) }
                    deletingAlbum = null
                }) { Text("Delete", color = Color(0xFFFF5252)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingAlbum = null }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}

@Composable
private fun AlbumNameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF15151B),
        title = { Text(title, color = Color.White) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text("Album name", color = Color(0xFF6E7385)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = AlbumAccent,
                    focusedBorderColor = AlbumAccent,
                    unfocusedBorderColor = Color(0xFF2A2A33)
                )
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val name = text.trim()
                if (name.isNotEmpty()) onConfirm(name)
            }) { Text(confirm, color = AlbumAccent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color.Gray) }
        }
    )
}

@Composable
private fun PinCard(label: String, count: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1A1A20))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = AlbumAccent, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            Text("$label ($count)", color = Color.White, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserAlbumCard(
    album: UserAlbumEntity,
    coverUri: String?,
    count: Int,
    locked: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val isVideo = remember(coverUri) { coverUri?.let { MediaLib.find(it)?.isVideo } ?: false }
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        if (locked) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = "Locked album",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(16.dp)
            )
        }
        if (coverUri == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF1A1A20)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.PhotoLibrary, null, tint = Color(0xFF4A4A5A), modifier = Modifier.size(40.dp))
            }

        } else {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(coverUri)
                    .apply { if (isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                    .build(),
                contentDescription = album.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)),
                        startY = 120f
                    )
                )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(album.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            Text("$count items", color = Color(0xFFCCCCCC), fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    album: Album,
    locked: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        if (locked) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = "Locked folder",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(16.dp)
            )
        }
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(album.coverUri)
                .apply { if (album.coverIsVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                .build(),
            contentDescription = album.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)),
                        startY = 120f
                    )
                )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(album.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            Text("${album.count} items", color = Color(0xFFCCCCCC), fontSize = 12.sp)
        }
    }
}

@Composable
fun AlbumDetailScreen(nav: NavHostController, bucketId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = MediaLib.items.filter { it.bucketId == bucketId }
    val name = items.firstOrNull()?.bucketName ?: "Album"
    val lockedFolders by AppDb.db.lockedFolderDao().all().collectAsState(initial = emptyList())
    val isLocked = lockedFolders.any { it.bucketId == bucketId }
    var menuOpen by remember { mutableStateOf(false) }
    var unlocked by remember { mutableStateOf(false) }
    LaunchedEffect(bucketId, isLocked) {
        if (isLocked && !unlocked) {
            requireUnlock(context, "Verify to open this folder") { unlocked = true }
        }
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
            Text(
                "$name · ${items.size}",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, "Folder options", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isLocked) "Remove lock" else "Lock folder") },
                        onClick = {
                            menuOpen = false
                            scope.launch {
                                if (isLocked) AppDb.db.lockedFolderDao().unlock(bucketId)
                                else AppDb.db.lockedFolderDao().lock(LockedFolderEntity(bucketId, name))
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Hide folder") },
                        onClick = {
                            menuOpen = false
                            scope.launch {
                                AppDb.db.hiddenDao().hide(HiddenFolderEntity(bucketId, name))
                                MediaLib.refresh(context)
                                nav.popBackStack()
                            }
                        }
                    )
                }
            }
        }
        if (isLocked && !unlocked) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.Lock, null, tint = Color.White)
                Text(
                    "Folder is locked",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Text(
                    "Verify your screen lock to see this folder.",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                TextButton(onClick = {
                    requireUnlock(context, "Verify to open this folder") { unlocked = true }
                }) { Text("Unlock", color = AlbumAccent, fontSize = 14.sp) }
            }
        } else if (items.isEmpty()) {
            EmptyView("Empty album")
        } else {
            MediaGrid(
                items = items,
                onOpen = { idx ->
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(items)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** A user-created album: an explicit set of photos, not a device folder. */
@Composable
fun UserAlbumScreen(nav: NavHostController, albumId: Long) {
    val scope = rememberCoroutineScope()
    val albums by AppDb.db.userAlbumDao().all().collectAsState(initial = emptyList())
    val rows by AppDb.db.userAlbumDao().items(albumId).collectAsState(initial = emptyList())
    val album = albums.firstOrNull { it.id == albumId }
    val items = remember(rows, MediaLib.items) {
        val byUri = MediaLib.items.associateBy { MediaLib.norm(it.uri) }
        rows.mapNotNull { byUri[MediaLib.norm(it.uri)] }.distinctBy { it.uri }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    val context = LocalContext.current
    var unlocked by remember { mutableStateOf(false) }

    LaunchedEffect(album?.id, album?.locked) {
        if (album?.locked == true) {
            requireUnlock(context, "Verify to open this album") { unlocked = true }
        }
    }

    // Export copies the album into a ZIP file the user picks, all on-device.
    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        java.util.zip.ZipOutputStream(out).use { zip ->
                            items.forEachIndexed { i, item ->
                                context.contentResolver.openInputStream(android.net.Uri.parse(item.uri))?.use { input ->
                                    zip.putNextEntry(
                                        java.util.zip.ZipEntry(
                                            i.toString().padStart(3, '0') + "_" + item.name
                                        )
                                    )
                                    input.copyTo(zip)
                                    zip.closeEntry()
                                }
                            }
                        }
                    }
                    true
                }.getOrDefault(false)
            }
            android.widget.Toast.makeText(
                context,
                if (ok) "Album exported" else "Export failed",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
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
            Text(
                "${album?.name ?: "Album"} · ${items.size}",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, "Album options", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Rename album") },
                        onClick = { menuOpen = false; renaming = true }
                    )
                    DropdownMenuItem(
                        text = { Text(if (newestFirst) "Oldest first" else "Newest first") },
                        onClick = { menuOpen = false; newestFirst = !newestFirst }
                    )
                    DropdownMenuItem(
                        text = { Text(if (album?.locked == true) "Remove lock" else "Lock album") },
                        onClick = {
                            menuOpen = false
                            val next = album?.locked != true
                            scope.launch { AppDb.db.userAlbumDao().setLocked(albumId, next) }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Export as ZIP") },
                        onClick = {
                            menuOpen = false
                            zipLauncher.launch("${album?.name ?: "album"}.zip")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete album") },
                        onClick = { menuOpen = false; deleting = true }
                    )
                }
            }
        }
        if (album?.locked == true && !unlocked) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.Lock, null, tint = Color.White)
                Text(
                    "Album is locked",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Text(
                    "Verify your screen lock to see this album.",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                TextButton(onClick = {
                    requireUnlock(context, "Verify to open this album") { unlocked = true }
                }) { Text("Unlock", color = AlbumAccent, fontSize = 14.sp) }
            }
        } else if (items.isEmpty()) {
            EmptyView(
                "Album is empty",
                "Long-press photos anywhere in the gallery and choose Add to album."
            )
        } else {
            val shown = remember(items, newestFirst) {
                if (newestFirst) items.sortedByDescending { it.dateTaken }
                else items.sortedBy { it.dateTaken }
            }
            MediaGrid(
                items = shown,
                onOpen = { idx ->
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(shown)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (renaming && album != null) {
        AlbumNameDialog(
            title = "Rename album",
            initial = album.name,
            confirm = "Save",
            onDismiss = { renaming = false }
        ) { name ->
            scope.launch { AppDb.db.userAlbumDao().rename(album.id, name) }
            renaming = false
        }
    }

    if (deleting && album != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = Color(0xFF15151B),
            title = { Text("Delete album?", color = Color.White) },
            text = {
                Text(
                    "The photos stay on your phone — only the album is removed.",
                    color = Color.Gray,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { AppDb.db.userAlbumDao().delete(album.id) }
                    deleting = false
                    nav.popBackStack()
                }) { Text("Delete", color = Color(0xFFFF5252)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}
