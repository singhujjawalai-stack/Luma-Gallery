package com.ujjaw.lumagallery.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.data.db.MediaHashEntity
import com.ujjaw.lumagallery.util.averageHash
import com.ujjaw.lumagallery.util.decodeScaled
import com.ujjaw.lumagallery.util.hammingDistance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max

private val DupBg = Color(0xFF000000)
private val DupMuted = Color(0xFF8A8FA3)
private val DupCard = Color(0xFF15151B)
private val DupAccent = Color(0xFF9DB8FF)
private val DupDanger = Color(0xFFFF5252)

private data class DupGroup(
    val keeper: MediaItem,
    val extras: List<MediaItem>
)

/** Stable identity of a duplicate group, so "Not duplicates" stays dismissed. */
private fun groupSignature(group: DupGroup): String =
    (listOf(group.keeper) + group.extras)
        .map { MediaLib.norm(it.uri) }
        .sorted()
        .joinToString("|")

/**
 * Near-duplicate finder. Bursts, screenshots and re-saved copies produce photos
 * that look identical but differ by a few bytes, so file names and sizes are not
 * enough. Each photo gets a 64-bit average hash (cached in `media_hashes`) and
 * groups are formed by Hamming distance — a purely local, cheap comparison.
 */
@Composable
fun DuplicatesScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("luma", Context.MODE_PRIVATE) }

    // Groups the user told us are different shots. Persisted so the same
    // suggestion doesn't come back on every visit.
    var dismissed by remember {
        mutableStateOf(prefs.getStringSet("dup_dismissed", emptySet()).orEmpty())
    }

    // Photos the user chose to keep even though they look similar.
    var keepOverride by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groups by remember { mutableStateOf<List<DupGroup>>(emptyList()) }
    var progress by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var scanningGrouping by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<String>>(emptyList()) }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val gone = pendingDelete.toSet()
            groups = groups.mapNotNull { g ->
                val extra = g.extras.filterNot { MediaLib.norm(it.uri) in gone }
                if (extra.isEmpty()) null else g.copy(extras = extra)
            }
            MediaLib.refresh(context)
        }
        pendingDelete = emptyList()
    }

    LaunchedEffect(Unit) {
        scanning = true
        val photos = MediaLib.items.filter { !it.isVideo }
        total = photos.size
        progress = 0
        val hashes = withContext(Dispatchers.IO) {
            val db = AppDb.db
            val stored = db.mediaHashDao().allOnce().associate { MediaLib.norm(it.uri) to it.hash }
            val map = HashMap<String, Long>(stored)
            photos.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                val key = MediaLib.norm(item.uri)
                if ((map[key] ?: 0L) == 0L) {
                    val bmp = decodeScaled(context, Uri.parse(item.uri), 64)
                    val hash = bmp?.let { averageHash(it) } ?: 0L
                    bmp?.recycle()
                    if (hash != 0L) {
                        map[key] = hash
                        db.mediaHashDao().upsert(
                            MediaHashEntity(key, hash, item.size, item.dateTaken)
                        )
                    }
                }
                progress = index + 1
            }
            map
        }

        scanningGrouping = true
        val found = withContext(Dispatchers.Default) {
            val list = photos.filter { (hashes[MediaLib.norm(it.uri)] ?: 0L) != 0L }
            val parent = IntArray(list.size) { it }
            fun find(x: Int): Int {
                var i = x
                while (parent[i] != i) {
                    parent[i] = parent[parent[i]]
                    i = parent[i]
                }
                return i
            }
            fun union(a: Int, b: Int) {
                val ra = find(a)
                val rb = find(b)
                if (ra != rb) parent[rb] = ra
            }
            for (i in list.indices) {
                val a = list[i]
                val ha = hashes[MediaLib.norm(a.uri)] ?: continue
                for (j in i + 1 until list.size) {
                    val b = list[j]
                    // Keep the quadratic pass cheap: files with wildly different
                    // sizes are almost never the same shot.
                    val sizeGap = abs(a.size - b.size)
                    if (sizeGap > max(250_000L, a.size / 6)) continue
                    val hb = hashes[MediaLib.norm(b.uri)] ?: continue
                    if (hammingDistance(ha, hb) <= 5) union(i, j)
                }
            }
            val byRoot = HashMap<Int, MutableList<MediaItem>>()
            for (i in list.indices) {
                byRoot.getOrPut(find(i)) { mutableListOf() }.add(list[i])
            }
            byRoot.values
                .filter { it.size > 1 }
                .map { members ->
                    val keeper = members.maxWithOrNull(
                        compareBy<MediaItem> { it.width.toLong() * it.height }
                            .thenBy { it.size }
                            .thenBy { it.dateTaken }
                    ) ?: members.first()
                    DupGroup(keeper, members.filter { it.uri != keeper.uri })
                }
                .sortedByDescending { it.extras.size }
        }
        groups = found.filterNot { groupSignature(it) in dismissed }
        scanningGrouping = false
        scanning = false
    }

    fun deleteExtras(group: DupGroup) {
        val uris = group.extras.map { it.uri }
        if (uris.isEmpty()) return
        pendingDelete = uris
        val request = MediaLib.trashRequest(context, uris.map { Uri.parse(it) })
        if (request != null) {
            trashLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } else {
            pendingDelete = emptyList()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(DupBg)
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
            Column(Modifier.weight(1f)) {
                Text("Duplicates", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    when {
                        scanning -> "Fingerprinting ${progress.coerceAtMost(total)} of $total…"
                        scanningGrouping -> "Grouping similar shots…"
                        groups.isEmpty() -> "No near-duplicates found"
                        else -> "${groups.size} group${if (groups.size == 1) "" else "s"} · " +
                            "${groups.sumOf { it.extras.size }} extra shots"
                    },
                    color = DupMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (scanning) {
            LinearProgressIndicator(
                progress = if (total > 0) progress.toFloat() / total else 0f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .padding(horizontal = 16.dp),
                color = DupAccent,
                trackColor = Color(0xFF26262E)
            )
        }

        if (scanning) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = DupAccent, strokeWidth = 2.dp)
                Text(
                    "Comparing photos on-device. A large library takes a minute the first time; results are cached.",
                    color = DupMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp)
                )
            }
            return@Column
        }

        if (groups.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("All clear", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(
                    "No pairs of photos look the same. Anything you keep stays exactly where it is.",
                    color = DupMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Button(onClick = { nav.popBackStack() }, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Done")
                }
            }
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(groups, key = { it.keeper.uri }) { group ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(DupCard, RoundedCornerShape(16.dp))
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${group.extras.size + 1} similar photos",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Best shot picked · tap to change",
                            color = DupMuted,
                            fontSize = 11.sp
                        )
                    }
                    Row(
                        Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DupThumb(group.keeper, keep = true) { }
                        group.extras.take(5).forEach { extra ->
                            val keep = MediaLib.norm(extra.uri) in keepOverride
                            DupThumb(extra, keep = keep) {
                                val key = MediaLib.norm(extra.uri)
                                keepOverride = if (keep) keepOverride - key else keepOverride + key
                            }
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val toDelete = group.extras.filter { MediaLib.norm(it.uri) !in keepOverride }
                        Button(
                            onClick = { deleteExtras(group.copy(extras = toDelete)) },
                            enabled = toDelete.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (toDelete.isEmpty()) "All kept" else "Trash ${toDelete.size}",
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val key = groupSignature(group)
                                dismissed = dismissed + key
                                prefs.edit().putStringSet("dup_dismissed", dismissed).apply()
                                groups = groups - group
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Not duplicates", color = DupMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DupThumb(item: MediaItem, keep: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(66.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(
                if (keep) 2.dp else 1.dp,
                if (keep) DupAccent else Color(0xFF2A2A33),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.uri,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Text(
            if (keep) "Best" else "Trash",
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}
