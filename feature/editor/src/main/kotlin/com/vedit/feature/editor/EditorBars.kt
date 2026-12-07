package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.UndoHistory
import com.vedit.core.project.AutosaveState

/** Slim top bar: back, project name, save state, and the project menu. */
@Composable
fun EditorTopBar(name: String, saveState: AutosaveState, onBack: () -> Unit, onProjectWorkspace: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surfaceContainerLow), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to projects") }
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(
            saveLabel(saveState), Modifier.padding(horizontal = 4.dp).width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = if (saveState is AutosaveState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Project menu") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Project media, settings and backups") }, onClick = { menu = false; onProjectWorkspace() })
            }
        }
    }
}

private fun saveLabel(s: AutosaveState): String = when (s) {
    AutosaveState.Idle -> "All changes saved"
    AutosaveState.Dirty -> "Unsaved changes…"
    AutosaveState.Saving -> "Saving…"
    is AutosaveState.Saved -> "Saved"
    is AutosaveState.Failed -> "Save failed: ${s.message}"
}

/** "0:00:06:00" without the hour when it is zero. */
fun shortTimecode(fm: FrameMath, us: Long): String = fm.timecode(us).removePrefix("0:")

/**
 * Play/pause, time, undo, redo and full screen (UI-05, PRV-02, PRV-05). The row is also the divider
 * between the preview and the timeline: dragging it up or down gives either more room.
 */
@Composable
fun ControlRow(
    playing: Boolean,
    playheadUs: Long,
    durationUs: Long,
    fm: FrameMath,
    history: UndoHistory,
    onPlay: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFullScreen: () -> Unit,
    onDividerDrag: (Float) -> Unit,
) {
    val drag = rememberDraggableState(onDividerDrag)
    Box(
        Modifier.fillMaxWidth().height(CONTROL_ROW_HEIGHT).background(MaterialTheme.colorScheme.surfaceContainer)
            .draggable(drag, Orientation.Vertical),
    ) {
        // The grip shows that the row can be dragged.
        Box(Modifier.align(Alignment.TopCenter).padding(top = 3.dp).size(width = 32.dp, height = 3.dp)
            .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
        Row(Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPlay) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (playing) "Pause" else "Play")
            }
            Text(
                "${shortTimecode(fm, playheadUs)} / ${shortTimecode(fm, durationUs)}",
                Modifier.weight(1f).semantics { contentDescription = "Time ${fm.timecode(playheadUs)} of ${fm.timecode(durationUs)}" },
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 1,
            )
            IconButton(onClick = onUndo, enabled = history.canUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo") }
            IconButton(onClick = onRedo, enabled = history.canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo") }
            IconButton(onClick = onFullScreen) { Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen") }
        }
    }
}

val CONTROL_ROW_HEIGHT: Dp = 48.dp
val BOTTOM_TOOLBAR_HEIGHT: Dp = 64.dp
const val BOTTOM_TOOLBAR_TAG = "bottom-toolbar"

/** What the bottom toolbar offers; at most 6 actions are ever visible. */
enum class ToolbarMode { NOTHING_SELECTED, CLIPS, MARKER }

fun toolbarMode(view: EditorView): ToolbarMode = when {
    view.selectedMarkerId != null -> ToolbarMode.MARKER
    view.selection.isNotEmpty() -> ToolbarMode.CLIPS
    else -> ToolbarMode.NOTHING_SELECTED
}

/** Callbacks of the bottom toolbar that open something on screen. */
class ToolbarHandlers(
    val onAddMedia: () -> Unit,
    val onAddAudio: () -> Unit,
    val onMore: () -> Unit,
    val onPhotoDuration: (String) -> Unit,
    val onRenameMarker: (String) -> Unit,
)

/** The contextual bottom toolbar (UI-05): icon-and-label actions for what is selected, plus More. */
@Composable
fun BottomToolbar(vm: EditorViewModel, view: EditorView, timeline: Timeline, h: ToolbarHandlers) {
    val a = vm.actions
    Row(
        Modifier.testTag(BOTTOM_TOOLBAR_TAG).fillMaxWidth().height(BOTTOM_TOOLBAR_HEIGHT).background(MaterialTheme.colorScheme.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (toolbarMode(view)) {
            ToolbarMode.NOTHING_SELECTED -> {
                ToolbarAction(Icons.Outlined.AddPhotoAlternate, "Add media", onClick = h.onAddMedia)
                ToolbarAction(Icons.Outlined.LibraryMusic, "Add audio", onClick = h.onAddAudio)
                AddTrackAction(a)
            }
            ToolbarMode.CLIPS -> {
                ToolbarAction(Icons.Outlined.ContentCut, "Split", onClick = a::split)
                ToolbarAction(Icons.Outlined.Delete, "Delete", onClick = a::delete)
                ToolbarAction(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
                val photo = a.selectedPhoto()
                when {
                    view.selection.any { timeline.clip(it)?.linkId != null } -> ToolbarAction(Icons.Outlined.LinkOff, "Unlink", onClick = a::toggleLink)
                    photo != null -> ToolbarAction(Icons.Outlined.Timer, "Duration") { h.onPhotoDuration(photo) }
                }
            }
            ToolbarMode.MARKER -> {
                val id = view.selectedMarkerId!!
                ToolbarAction(Icons.Outlined.Edit, "Name marker") { h.onRenameMarker(id) }
                ToolbarAction(Icons.Outlined.Delete, "Delete marker") { a.removeMarker(id) }
            }
        }
        ToolbarAction(Icons.Outlined.MoreHoriz, "More", onClick = h.onMore)
    }
}

@Composable
private fun RowScope.AddTrackAction(a: EditorActions) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        ToolbarButton(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add track") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Video track") }, onClick = { menu = false; a.addTrack(TrackKind.VIDEO) },
                modifier = Modifier.semantics { contentDescription = "Add video track" })
            DropdownMenuItem(text = { Text("Audio track") }, onClick = { menu = false; a.addTrack(TrackKind.AUDIO) },
                modifier = Modifier.semantics { contentDescription = "Add audio track" })
        }
    }
}

@Composable
private fun RowScope.ToolbarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.weight(1f)) { ToolbarButton(icon, label, onClick) }
}

@Composable
private fun ToolbarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, modifier = Modifier.fillMaxWidth().height(BOTTOM_TOOLBAR_HEIGHT),
        shape = RoundedCornerShape(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(2.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, Modifier.size(24.dp))
            Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
