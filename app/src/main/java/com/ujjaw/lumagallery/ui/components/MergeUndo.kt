package com.ujjaw.lumagallery.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ujjaw.lumagallery.data.db.AppDatabase
import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.refreshPersonRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a merge changed, so one tap can put it back. */
data class MergeSnapshot(
    val source: PersonEntity,
    val faceIds: List<Long>,
    val targetId: Long,
    val targetName: String
)

/**
 * Remembers the last "merge two people" action.
 *
 * Merging moves every face of one group into another and deletes the empty
 * group, which is the easiest way to lose a person by mistake. The state lives
 * here so the Undo bar can appear on any screen, not only on the one that ran
 * the merge.
 */
object MergeUndo {
    var snapshot by mutableStateOf<MergeSnapshot?>(null)
        private set

    private var token by mutableIntStateOf(0)

    /** Moves every face of [sourceId] into [targetId] and keeps an undo record. */
    suspend fun merge(db: AppDatabase, sourceId: Long, targetId: Long): Boolean {
        val source = db.personDao().byId(sourceId) ?: return false
        if (sourceId == targetId) return false
        val faces = db.faceDao().forPersonOnce(sourceId)
        if (faces.isEmpty()) return false
        db.faceDao().moveFaces(sourceId, targetId)
        db.personDao().delete(sourceId)
        refreshPersonRow(db, targetId)
        val targetName = db.personDao().byId(targetId)?.name.orEmpty()
        token += 1
        snapshot = MergeSnapshot(source, faces.map { it.id }, targetId, targetName)
        return true
    }

    /** Puts the merged group back with the same faces. */
    suspend fun undo(db: AppDatabase): Boolean {
        val snap = snapshot ?: return false
        snapshot = null
        token += 1
        // Find the faces by id only, never by the group they sit in now: a
        // background regroup can rebuild the merged group in these 8 seconds,
        // and the faces then belong to a new group. Loading only these rows
        // also keeps the big embedding column off the whole table.
        val stillThere = db.faceDao().byIds(snap.faceIds)
        if (stillThere.isEmpty()) return false
        val newId = db.personDao().insert(
            snap.source.copy(id = 0, count = 0, coverUri = stillThere.first().mediaUri)
        )
        stillThere.forEach { db.faceDao().reassign(it.id, newId) }
        refreshPersonRow(db, newId)
        refreshPersonRow(db, snap.targetId)
        return true
    }

    fun clear() {
        snapshot = null
        token += 1
    }
}

/** Bottom bar that offers Undo after a merge. Hidden when there is nothing to undo. */
@Composable
fun MergeUndoHost(modifier: Modifier = Modifier, accent: Color = Color(0xFF9DB8FF)) {
    val snap = MergeUndo.snapshot
    val scope = rememberCoroutineScope()
    // Keep the last snapshot so the bar can slide out with its text still shown.
    var last by remember { mutableStateOf<MergeSnapshot?>(null) }
    if (snap != null) last = snap
    LaunchedEffect(snap) {
        if (snap != null) {
            delay(8000)
            if (MergeUndo.snapshot === snap) MergeUndo.clear()
        }
    }
    AnimatedVisibility(
        visible = snap != null,
        modifier = modifier,
        enter = slideInVertically(tween(200)) { it / 2 } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(160)) { it / 2 } + fadeOut(tween(140))
    ) {
        val shown = last ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xF2262636), Color(0xF2181822))
                    )
                )
                .border(1.dp, Color(0x26FFFFFF), shape)
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Merged into ${personLabel(shown.targetName)}",
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = {
                scope.launch {
                    MergeUndo.undo(com.ujjaw.lumagallery.data.db.AppDb.db)
                }
            }) {
                Text("Undo", color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
