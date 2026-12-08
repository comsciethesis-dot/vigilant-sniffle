package com.vedit.feature.editor.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.TextInputDialog
import com.vedit.feature.editor.EditorActions
import kotlin.math.roundToInt

val HEADER_WIDTH = 52.dp

/** Compact track headers (TL-03, TL-04): an icon per track showing its state; a tap opens its options. */
@Composable
fun TrackHeaders(timeline: Timeline, rows: TrackRows, scrollY: Float, actions: EditorActions, modifier: Modifier = Modifier) {
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier.width(HEADER_WIDTH).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().height(RULER_HEIGHT), contentAlignment = Alignment.CenterStart) {
            Text("Tracks", Modifier.padding(start = 6.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            Column(Modifier.offset { IntOffset(0, -scrollY.roundToInt()) }) {
                val kinds = timeline.tracks.groupBy { it.kind }
                for (track in timeline.tracks) {
                    val sameKind = kinds[track.kind].orEmpty()
                    HeaderRow(
                        track,
                        heightDp = if (track.kind == TrackKind.VIDEO) VIDEO_ROW_HEIGHT.value else AUDIO_ROW_HEIGHT.value,
                        canMoveUp = sameKind.firstOrNull() != track,
                        canMoveDown = sameKind.lastOrNull() != track,
                        actions = actions,
                        onRename = { renaming = track.id },
                        onDelete = { if (track.clips.isEmpty()) actions.deleteTrack(track.id) else deleting = track.id },
                    )
                }
                if (timeline.tracks.isEmpty()) {
                    Text("No tracks", Modifier.padding(4.dp), fontSize = 10.sp)
                }
            }
        }
    }
    renaming?.let { id ->
        val track = timeline.track(id)
        if (track == null) renaming = null else TextInputDialog("Rename track", "Track name", track.name, "Rename",
            onConfirm = { renaming = null; actions.renameTrack(id, it) }, onDismiss = { renaming = null })
    }
    deleting?.let { id ->
        val track = timeline.track(id)
        if (track == null) deleting = null else ConfirmDialog(
            "Delete \"${track.name}\"?",
            "Its ${track.clips.size} clip(s) are removed from the timeline. Your media files are not touched, and Undo brings the track back.",
            "Delete track", onConfirm = { deleting = null; actions.deleteTrack(id) }, onDismiss = { deleting = null }, destructive = true,
        )
    }
}

@Composable
private fun HeaderRow(
    track: Track,
    heightDp: Float,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actions: EditorActions,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Video, text and subtitle tracks can be hidden; audio tracks muted.
    val video = track.kind.isVisual
    val off = if (video) track.hidden else track.muted
    val state = listOfNotNull("locked".takeIf { track.locked }, (if (video) "hidden" else "muted").takeIf { off }).joinToString()
    Box(Modifier.fillMaxWidth().height(heightDp.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxSize().clickable(onClickLabel = "Track options") { menu = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${track.name} options"
                    if (state.isNotEmpty()) stateDescription = state
                },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Box {
                Icon(
                    when {
                        video && track.hidden -> Icons.Outlined.VisibilityOff
                        track.kind == TrackKind.TEXT -> Icons.Outlined.TextFields
                        track.kind == TrackKind.SUBTITLE -> Icons.Outlined.Subtitles
                        video -> Icons.Outlined.Movie
                        track.muted -> Icons.AutoMirrored.Outlined.VolumeOff
                        else -> Icons.Outlined.MusicNote
                    },
                    contentDescription = null, Modifier.size(20.dp),
                    tint = if (off) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (track.locked) Icon(Icons.Outlined.Lock, contentDescription = null, Modifier.size(11.dp).align(Alignment.BottomEnd).offset(4.dp, 2.dp),
                    tint = MaterialTheme.colorScheme.tertiary)
            }
            Text(track.name, Modifier.padding(horizontal = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text(if (track.locked) "Unlock" else "Lock") }, onClick = { menu = false; actions.setLocked(track.id, !track.locked) })
            if (video) DropdownMenuItem(text = { Text(if (track.hidden) "Show" else "Hide") }, onClick = { menu = false; actions.setHidden(track.id, !track.hidden) })
            else DropdownMenuItem(text = { Text(if (track.muted) "Unmute" else "Mute") }, onClick = { menu = false; actions.setMuted(track.id, !track.muted) })
            if (canMoveUp) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; actions.moveTrack(track.id, up = true) })
            if (canMoveDown) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; actions.moveTrack(track.id, up = false) })
            DropdownMenuItem(text = { Text("Delete track") }, onClick = { menu = false; onDelete() })
        }
    }
}
