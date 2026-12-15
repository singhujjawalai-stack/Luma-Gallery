package com.ujjaw.lumagallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.util.BlurDetect
import com.ujjaw.lumagallery.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class CleanupTab(val label: String) {
    BLURRY("Blurry"),
    LARGE("Large files"),
    SCREENSHOTS("Screenshots")
}

/**
 * Finds photos worth deleting: soft focus, big files and screenshots.
 * Everything is scored on this phone, and deleting goes through the normal
 * Android trash dialog, so a mistake can be undone in Trash.
 */
@Composable
fun CleanupScreen(nav: NavHostController) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var blurry by remember { mutableStateOf(emptyList<com.ujjaw.lumagallery.data.MediaItem>()) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        scanning = true
        total = MediaLib.items.count { !it.isVideo }
        val found = withContext(Dispatchers.Default) {
            // Report progress so the header counts up; a first scan of a big
            // library takes a while and a frozen "0" looks like a hang.
            BlurDetect.find(context, MediaLib.items) { d, _ -> done = d }
        }
        blurry = found
        done = total
        scanning = false
    }

    val large = remember(MediaLib.items) {
        MediaLib.items.sortedByDescending { it.size }.take(120)
    }
    val screenshots = remember(MediaLib.items) {
        MediaLib.items.filter {
            it.bucketName.contains("screenshot", ignoreCase = true) ||
                it.name.startsWith("Screenshot", ignoreCase = true) ||
                it.name.startsWith("Screen_", ignoreCase = true)
        }.sortedByDescending { it.dateTaken }
    }

    val shown = when (CleanupTab.entries[tab]) {
        CleanupTab.BLURRY -> blurry
        CleanupTab.LARGE -> large
        CleanupTab.SCREENSHOTS -> screenshots
    }

    val totalLarge = remember(MediaLib.items) { MediaLib.items.sumOf { it.size } }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "Photo cleanup",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp
                )
                Text(
                    if (scanning) "Checking ${done.coerceAtMost(total)} of $total photos…"
                    else "${blurry.size} soft photos · ${MediaLib.items.size} photos · ${formatSize(totalLarge)}",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            }
            if (scanning) {
                CircularProgressIndicator(
                    Modifier.padding(end = 14.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF9DB8FF)
                )
            }
        }

        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CleanupTab.entries.forEachIndexed { index, t ->
                val sel = tab == index
                Text(
                    t.label,
                    color = if (sel) Color.Black else Color(0xFF9A9FAE),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color(0xFF9DB8FF) else Color.Transparent)
                        .clickable { tab = index }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        if (shown.isEmpty()) {
            EmptyView(
                when (CleanupTab.entries[tab]) {
                    CleanupTab.BLURRY -> if (scanning) "Looking for soft photos…" else "No blurry photos"
                    CleanupTab.LARGE -> "No photos yet"
                    CleanupTab.SCREENSHOTS -> "No screenshots"
                },
                when (CleanupTab.entries[tab]) {
                    CleanupTab.BLURRY -> "Photos with soft focus show up here, worst first."
                    CleanupTab.LARGE -> "The biggest photos and videos sit at the top of this tab."
                    CleanupTab.SCREENSHOTS -> "Screenshots are found by their folder and file name."
                }
            )
        } else {
            MediaGrid(
                items = shown,
                onOpen = { idx ->
                    ViewerSession.items.clear()
                    ViewerSession.items.addAll(shown)
                    nav.navigate("viewer/$idx")
                },
                onEdit = { item -> nav.navigate("editor/${item.id}") },
                modifier = Modifier.weight(1f),
                bottomPad = 24.dp
            )
        }
    }
}
