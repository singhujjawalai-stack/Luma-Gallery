package com.ujjaw.lumagallery.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.navigation.NavHostController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.ui.components.VideoPlayer
import com.ujjaw.lumagallery.util.formatDuration
import com.ujjaw.lumagallery.util.trimVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Trim a video into a new clip. Frames are copied, not re-encoded, so saving is
 * quick and the original file is never touched.
 */
@Composable
fun TrimVideoScreen(nav: NavHostController, mediaId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = remember(mediaId) { MediaLib.items.firstOrNull { it.id == mediaId && it.isVideo } }

    val durationSec = remember(item) {
        ((item?.durationMs ?: 0L).coerceAtLeast(1000L) / 1000f)
    }
    var range by remember(item) { mutableStateOf(0f..durationSec) }
    var saving by remember { mutableStateOf(false) }

    if (item == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Video not found", color = Color.White)
        }
        return
    }

    fun saveTrim() {
        if (saving) return
        val start = (range.start * 1000).toLong()
        val end = (range.endInclusive * 1000).toLong()
        if (end - start < 500) {
            Toast.makeText(context, "Pick a longer range", Toast.LENGTH_SHORT).show()
            return
        }
        saving = true
        scope.launch {
            val temp = File(context.cacheDir, "luma_trim_${System.currentTimeMillis()}.mp4")
            val ok = trimVideo(
                context,
                android.net.Uri.parse(item.uri),
                start,
                end,
                temp
            )
            val uri = if (ok) {
                MediaLib.saveVideoCopy(
                    context,
                    temp,
                    item.name.substringBeforeLast('.').take(40).ifBlank { "Luma" } + "_trim.mp4"
                )
            } else null
            withContext(Dispatchers.Main) {
                saving = false
                if (uri != null) {
                    Toast.makeText(context, "Saved trimmed copy", Toast.LENGTH_SHORT).show()
                    MediaLib.refresh(context)
                    nav.popBackStack()
                } else {
                    Toast.makeText(context, "Could not trim this video", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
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
                "Trim video",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            if (saving) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xFF82B1FF))
            }
            TextButton(onClick = { saveTrim() }, enabled = !saving) {
                Text("Save copy", color = if (saving) Color.Gray else Color(0xFF82B1FF))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            VideoPlayer(
                uri = item.uri,
                active = true,
                speed = 1f
            )
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Start ${formatDuration((range.start * 1000).toLong())}",
                    color = Color.White,
                    fontSize = 12.sp
                )
                Text(
                    "End ${formatDuration((range.endInclusive * 1000).toLong())}",
                    color = Color.White,
                    fontSize = 12.sp
                )
            }
            RangeSlider(
                value = range,
                onValueChange = { range = it },
                valueRange = 0f..durationSec,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Keeping ${formatDuration(((range.endInclusive - range.start) * 1000).toLong())} · original stays untouched",
                color = Color(0xFF8A8FA3),
                fontSize = 11.sp
            )
            Button(
                onClick = { saveTrim() },
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Text(if (saving) "Saving…" else "Save trimmed copy")
            }
        }
    }
}
