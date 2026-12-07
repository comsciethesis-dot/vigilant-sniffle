package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.UndoHistory

/** Always-available controls: undo/redo (TL-23), snapping (TL-19), ripple (TL-20), tracks (TL-01), frame step (TL-18), markers (TL-21). */
@Composable
fun ControlGrid(vm: EditorViewModel, view: EditorView, history: UndoHistory, modifier: Modifier = Modifier) {
    val a = vm.actions
    Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        Row {
            GridButton(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = history.canUndo, onClick = vm::undo)
            GridButton(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = history.canRedo, onClick = vm::redo)
            GridToggle(Icons.Outlined.Straighten, "Snap", "Magnetic snapping", view.snapping) { vm.updateView { it.copy(snapping = !it.snapping) } }
        }
        Row {
            GridToggle(Icons.Outlined.Waves, "Ripple", "Ripple editing", view.ripple) { vm.updateView { it.copy(ripple = !it.ripple) } }
            GridButton(Icons.Outlined.VideoLibrary, "+Video", description = "Add video track") { a.addTrack(TrackKind.VIDEO) }
            GridButton(Icons.Outlined.LibraryMusic, "+Audio", description = "Add audio track") { a.addTrack(TrackKind.AUDIO) }
        }
        Row {
            GridButton(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "−1 fr", description = "Back one frame") { vm.stepFrames(-1) }
            GridButton(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "+1 fr", description = "Forward one frame") { vm.stepFrames(1) }
            GridButton(Icons.Outlined.BookmarkAdd, "Marker", description = "Add marker at the playhead", onClick = a::addMarker)
        }
    }
}

@Composable
private fun GridButton(icon: ImageVector, label: String, description: String = label, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(width = 56.dp, height = 52.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        shape = RoundedCornerShape(8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = description, Modifier.size(22.dp))
            Text(label, fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun GridToggle(icon: ImageVector, label: String, description: String, on: Boolean, onClick: () -> Unit) {
    val bg = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    TextButton(
        onClick = onClick,
        modifier = Modifier.size(width = 56.dp, height = 52.dp).background(bg, RoundedCornerShape(8.dp))
            .semantics { role = Role.Switch; stateDescription = if (on) "On" else "Off" },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = description, Modifier.size(22.dp))
            Text(label, fontSize = 10.sp, maxLines = 1)
        }
    }
}

/** Actions for the playhead and the current selection (TL-10, TL-12, TL-13, TL-25, VID-01, TL-21, TL-22). */
@Composable
fun SelectionToolbar(
    vm: EditorViewModel,
    view: EditorView,
    timeline: Timeline,
    fm: FrameMath,
    hasClipboard: Boolean,
    onPhotoDuration: (String) -> Unit,
    onRenameMarker: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val a = vm.actions
    val marker = view.selectedMarkerId?.let { id -> timeline.markers.firstOrNull { it.id == id } }
    val summary = when {
        marker != null -> "Marker at ${fm.timecode(marker.timeUs)}" + if (marker.label.isNotBlank()) " · ${marker.label}" else ""
        view.selection.isNotEmpty() -> {
            val linked = timeline.withLinked(view.selection).size - view.selection.size
            "${view.selection.size} selected" + if (linked > 0) " (+$linked linked)" else ""
        }
        else -> "Nothing selected"
    }
    Row(modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Text(summary, Modifier.width(150.dp).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        VerticalDivider()
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(Icons.Outlined.ContentCut, "Split", onClick = a::split)
            if (view.selection.isNotEmpty()) {
                ToolButton(Icons.Outlined.Delete, "Delete", onClick = a::delete)
                ToolButton(Icons.Outlined.DeleteSweep, "Ripple delete", onClick = a::rippleDelete)
                ToolButton(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
                ToolButton(Icons.Outlined.ContentCopy, "Copy", onClick = a::copy)
                val linked = view.selection.any { timeline.clip(it)?.linkId != null }
                if (linked) ToolButton(Icons.Outlined.LinkOff, "Unlink", onClick = a::toggleLink)
                else if (view.selection.size >= 2) ToolButton(Icons.Outlined.Link, "Link", onClick = a::toggleLink)
                a.selectedPhoto()?.let { id -> ToolButton(Icons.Outlined.Timer, "Duration") { onPhotoDuration(id) } }
            }
            if (hasClipboard) ToolButton(Icons.Outlined.ContentPaste, "Paste", onClick = a::paste)
            if (marker != null) {
                ToolButton(Icons.Outlined.Edit, "Name marker") { onRenameMarker(marker.id) }
                ToolButton(Icons.Outlined.Delete, "Delete marker") { a.removeMarker(marker.id) }
            }
            VerticalDivider(Modifier.padding(vertical = 8.dp))
            ToolButton(Icons.Outlined.FirstPage, "Prev edit") { a.jumpToEdit(forward = false) }
            ToolButton(Icons.Outlined.LastPage, "Next edit") { a.jumpToEdit(forward = true) }
            TextButton(onClick = a::setIn, Modifier.height(48.dp)) { Text("Set in") }
            TextButton(onClick = a::setOut, Modifier.height(48.dp)) { Text("Set out") }
            if (timeline.inUs != null || timeline.outUs != null) TextButton(onClick = a::clearInOut, Modifier.height(48.dp)) { Text("Clear in/out") }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, Modifier.height(48.dp)) {
        Icon(icon, contentDescription = null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 6.dp), maxLines = 1)
    }
}
