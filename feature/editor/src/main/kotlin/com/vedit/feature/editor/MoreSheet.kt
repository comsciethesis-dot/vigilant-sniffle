package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Timeline

/** What is selected, in words: "1 selected (+1 linked)", "Marker at 0:00:06:00 · Chorus" or "Nothing selected". */
fun selectionSummary(view: EditorView, timeline: Timeline, fm: FrameMath): String {
    val marker = view.selectedMarkerId?.let { id -> timeline.markers.firstOrNull { it.id == id } }
    return when {
        marker != null -> "Marker at ${fm.timecode(marker.timeUs)}" + if (marker.label.isNotBlank()) " · ${marker.label}" else ""
        view.selection.isNotEmpty() -> {
            val linked = timeline.withLinked(view.selection).size - view.selection.size
            "${view.selection.size} selected" + if (linked > 0) " (+$linked linked)" else ""
        }
        else -> "Nothing selected"
    }
}

/**
 * More (UI-05): every editor action that is not on the bottom toolbar, grouped. Actions that apply
 * only to a selection appear only when there is one. Frame steps and modes keep the sheet open.
 */
@Composable
fun MoreSheet(
    vm: EditorViewModel,
    view: EditorView,
    timeline: Timeline,
    fm: FrameMath,
    hasClipboard: Boolean,
    onPhotoDuration: (String) -> Unit,
    onRenameMarker: (String) -> Unit,
    onClose: () -> Unit,
) {
    val a = vm.actions
    fun once(action: () -> Unit): () -> Unit = { onClose(); action() }
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        // Scrim: a tap outside the sheet closes it.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
            .clickable(MutableInteractionSource(), null, onClickLabel = "Close More", onClick = onClose))
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.72f),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(selectionSummary(view, timeline, fm), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close More") }
                }
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                    Section("Clips")
                    if (view.selection.isEmpty()) Item(Icons.Outlined.ContentCut, "Split all at the playhead", once(a::split))
                    if (view.selection.isNotEmpty()) {
                        Item(Icons.Outlined.ContentCopy, "Copy", once(a::copy))
                        Item(Icons.Outlined.DeleteSweep, "Ripple delete", once(a::rippleDelete))
                        val linked = view.selection.any { timeline.clip(it)?.linkId != null }
                        if (linked) Item(Icons.Outlined.LinkOff, "Unlink", once(a::toggleLink))
                        else if (view.selection.size >= 2) Item(Icons.Outlined.Link, "Link", once(a::toggleLink))
                        a.selectedPhoto()?.let { id -> Item(Icons.Outlined.Timer, "Duration", once { onPhotoDuration(id) }) }
                    }
                    if (hasClipboard) Item(Icons.Outlined.ContentPaste, "Paste", once(a::paste))

                    Section("Playhead")
                    Item(Icons.Outlined.FirstPage, "Previous edit") { a.jumpToEdit(forward = false) }
                    Item(Icons.Outlined.LastPage, "Next edit") { a.jumpToEdit(forward = true) }
                    Item(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Back one frame") { vm.stepFrames(-1) }
                    Item(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Forward one frame") { vm.stepFrames(1) }

                    Section("Markers")
                    Item(Icons.Outlined.BookmarkAdd, "Add marker at the playhead", once(a::addMarker))
                    view.selectedMarkerId?.let { id ->
                        Item(Icons.Outlined.Edit, "Name marker", once { onRenameMarker(id) })
                        Item(Icons.Outlined.Delete, "Delete marker", once { a.removeMarker(id) })
                    }

                    Section("In and out points")
                    Item(Icons.AutoMirrored.Outlined.Login, "Set in", once(a::setIn))
                    Item(Icons.AutoMirrored.Outlined.Logout, "Set out", once(a::setOut))
                    if (timeline.inUs != null || timeline.outUs != null) Item(Icons.Outlined.LayersClear, "Clear in/out", once(a::clearInOut))

                    Section("Modes")
                    Toggle("Magnetic snapping", view.snapping) { vm.updateView { it.copy(snapping = !it.snapping) } }
                    Toggle("Ripple editing", view.ripple) { vm.updateView { it.copy(ripple = !it.ripple) } }
                    Toggle("Loop playback", view.loop) { vm.updateView { it.copy(loop = !it.loop) } }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Item(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(22.dp))
        Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch) { onToggle() }
            .semantics { contentDescription = label }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = on, onCheckedChange = null)
    }
}
