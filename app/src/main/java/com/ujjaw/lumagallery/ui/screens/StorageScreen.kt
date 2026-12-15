package com.ujjaw.lumagallery.ui.screens

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.util.formatSize

private val StoreBg = Color(0xFF000000)
private val StoreCard = Color(0xFF15151B)
private val StoreMuted = Color(0xFF8A8FA3)
private val StoreAccent = Color(0xFF9DB8FF)

/** Storage overview computed from the MediaStore rows the gallery already has. */
@Composable
fun StorageScreen(nav: NavHostController) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MediaLib.refresh(context) }

    val all = MediaLib.allItems
    val photos = remember(all) { all.filter { !it.isVideo } }
    val videos = remember(all) { all.filter { it.isVideo } }
    val trashed = MediaLib.trashed
    val thumbs = remember(all) {
        all.filter { it.name.contains("screenshot", ignoreCase = true) || it.bucketName.contains("Screenshot", ignoreCase = true) }
    }
    val free = remember {
        runCatching {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            stat.availableBytes
        }.getOrDefault(0L)
    }
    val biggest = remember(all) { all.sortedByDescending { it.size }.take(8) }
    val folders = remember(all) {
        all.groupBy { it.bucketName.ifBlank { "Other" } }
            .map { (name, list) -> Triple(name, list.size, list.sumOf { it.size }) }
            .sortedByDescending { it.third }
            .take(8)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(StoreBg)
            .statusBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text("Storage", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text(
                    if (free > 0) "${formatSize(free)} free on this phone" else "On-device library",
                    color = StoreMuted,
                    fontSize = 12.sp
                )
            }
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StoreStat("Photos", "${photos.size}", formatSize(photos.sumOf { it.size }), Modifier.weight(1f))
                    StoreStat("Videos", "${videos.size}", formatSize(videos.sumOf { it.size }), Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StoreStat("Trash", "${trashed.size}", formatSize(trashed.sumOf { it.size }), Modifier.weight(1f))
                    StoreStat("Screenshots", "${thumbs.size}", formatSize(thumbs.sumOf { it.size }), Modifier.weight(1f))
                }
            }
            item {
                StoreAction("Find duplicates", "Groups of similar shots, best one picked") {
                    nav.navigate("duplicates")
                }
            }
            item {
                StoreAction("Open Trash", "Restore or remove deleted items") { nav.navigate("trash") }
            }
            item {
                Text("Folders", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            items(folders, key = { it.first }) { (name, count, size) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StoreCard)
                        .clickable { }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        name,
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("$count · ${formatSize(size)}", color = StoreMuted, fontSize = 12.sp)
                }
            }
            item {
                Text(
                    "Largest files",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(biggest, key = { it.uri }) { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StoreCard)
                        .clickable {
                            com.ujjaw.lumagallery.ui.ViewerSession.items.clear()
                            com.ujjaw.lumagallery.ui.ViewerSession.items.add(item)
                            nav.navigate("viewer/0")
                        }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Text(
                        item.name,
                        color = Color.White,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp)
                    )
                    Text(formatSize(item.size), color = StoreMuted, fontSize = 12.sp)
                }
            }
            item {
                Text(
                    "Everything is measured on this phone. No file is uploaded.",
                    color = StoreMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun StoreStat(label: String, count: String, size: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(StoreCard)
            .padding(12.dp)
    ) {
        Text(label, color = StoreMuted, fontSize = 12.sp)
        Text(count, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(size, color = StoreAccent, fontSize = 12.sp)
    }
}

@Composable
private fun StoreAction(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(StoreCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = StoreMuted, fontSize = 12.sp)
    }
}
