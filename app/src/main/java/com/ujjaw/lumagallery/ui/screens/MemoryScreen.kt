package com.ujjaw.lumagallery.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.ui.MemorySession
import com.ujjaw.lumagallery.ui.ViewerSession
import com.ujjaw.lumagallery.ui.components.MediaGrid
import com.ujjaw.lumagallery.util.buildCollage
import kotlinx.coroutines.launch

/**
 * Everything inside a memory, shown as a grid first. Tapping a tile opens the
 * normal swipeable viewer, so a memory never drops you straight onto one photo.
 * "Play" starts a slideshow of the whole memory; "Collage" saves one shareable
 * image made from up to six of its photos.
 */
@Composable
fun MemoryScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = MemorySession.items
    var collaging by remember { mutableStateOf(false) }

    fun shareCollage(uri: android.net.Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share collage"))
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 6.dp)
            ) {
                Text(
                    MemorySession.title,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    MemorySession.subtitle.ifBlank { "${items.size} items" },
                    color = Color(0xFF8A8FA3),
                    fontSize = 12.sp
                )
            }
            IconButton(
                enabled = items.isNotEmpty(),
                onClick = {
                    if (items.isNotEmpty()) {
                        ViewerSession.items.clear()
                        ViewerSession.items.addAll(items)
                        ViewerSession.startSlideshow = true
                        nav.navigate("viewer/0")
                    }
                }
            ) {
                Icon(Icons.Filled.PlayArrow, "Play memory", tint = Color.White)
            }
            IconButton(
                enabled = !collaging && items.any { !it.isVideo },
                onClick = {
                    if (collaging) return@IconButton
                    collaging = true
                    scope.launch {
                        val bitmap = buildCollage(context, items)
                        val uri = bitmap?.let {
                            MediaLib.saveImageAsCopy(
                                context,
                                it,
                                System.currentTimeMillis(),
                                "Luma_collage"
                            )
                        }
                        bitmap?.recycle()
                        collaging = false
                        if (uri != null) {
                            MediaLib.refresh(context)
                            shareCollage(uri)
                        } else {
                            Toast.makeText(context, "Could not make a collage", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            ) {
                if (collaging) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF82B1FF)
                    )
                } else {
                    Icon(Icons.Filled.PhotoLibrary, "Make collage", tint = Color.White)
                }
            }
        }

        if (items.isEmpty()) {
            EmptyView("Nothing here", "These memories are no longer available on this device.")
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
