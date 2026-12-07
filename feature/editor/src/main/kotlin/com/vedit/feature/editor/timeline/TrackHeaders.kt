package com.vedit.feature.editor.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

val HEADER_WIDTH = 168.dp

/** Track headers (TL-03, TL-04): name with a menu, lock, and hide (video) or mute (audio). */
@Composable
fun TrackHeaders(timeline: Timeline, rows: TrackRows, scrollY: Float, actions: EditorActions, modifier: Modifier = Modifier) {
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier.width(HEADER_WIDTH).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().height(RULER_HEIGHT), contentAlignment = Alignment.CenterStart) {
            Text("Tracks", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Text("No tracks yet. Add media to create them.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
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
    Row(Modifier.fillMaxWidth().height(heightDp.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Track options for ${track.name}") { menu = true }, contentAlignment = Alignment.CenterStart) {
            Text(track.name, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                if (canMoveUp) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; actions.moveTrack(track.id, up = true) })
                if (canMoveDown) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; actions.moveTrack(track.id, up = false) })
                DropdownMenuItem(text = { Text("Delete track") }, onClick = { menu = false; onDelete() })
            }
        }
        IconButton(onClick = { actions.setLocked(track.id, !track.locked) }) {
            Icon(
                if (track.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = if (track.locked) "Unlock ${track.name}" else "Lock ${track.name}",
                tint = if (track.locked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (track.kind == TrackKind.VIDEO) {
            IconButton(onClick = { actions.setHidden(track.id, !track.hidden) }) {
                Icon(
                    if (track.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (track.hidden) "Show ${track.name}" else "Hide ${track.name}",
                    tint = if (track.hidden) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            IconButton(onClick = { actions.setMuted(track.id, !track.muted) }) {
                Icon(
                    if (track.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = if (track.muted) "Unmute ${track.name}" else "Mute ${track.name}",
                    tint = if (track.muted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
    }
}
