package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.material3.Button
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
import com.vedit.core.model.TimeFormat
import com.vedit.core.project.AutosaveState

/** Slim top bar: back, project name (tap to rename), save state, Export (EXP-01) and the project menu. */
@Composable
fun EditorTopBar(
    name: String,
    saveState: AutosaveState,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    /** More project-menu items (label, action), shown only when they can be used. */
    moreItems: List<Pair<String, () -> Unit>> = emptyList(),
    onProjectWorkspace: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surfaceContainerLow), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to projects") }
        // Tapping the name renames the project (PRJ-05, Part D).
        Box(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = "Rename project", onClick = onRename), contentAlignment = Alignment.CenterStart) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        }
        // The save state gives way first when space is short (a large font size): Export keeps its width (UI-09).
        Text(
            saveLabel(saveState), Modifier.padding(horizontal = 4.dp).weight(0.6f, fill = false).widthIn(max = 96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = if (saveState is AutosaveState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // No fixed height: Material keeps a 48 dp touch target around the 40 dp button (UI-09).
        Button(onClick = onExport, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Export", maxLines = 1) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Project menu") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Project media, settings and backups") }, onClick = { menu = false; onProjectWorkspace() })
                moreItems.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() }) }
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
    showFrames: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    keyframe: KeyframeButton?,
    onKeyframe: () -> Unit,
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
            // At a large font size the time shrinks to fit its space rather than being cut off (UI-09).
            val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, color = LocalContentColor.current)
            BasicText(
                TimeFormat.playheadAndTotal(playheadUs, durationUs, fm, showFrames),
                Modifier.weight(1f).semantics { contentDescription = "Time ${fm.timecode(playheadUs)} of ${fm.timecode(durationUs)}" },
                style = timeStyle, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = timeStyle.fontSize),
            )
            // The keyframe diamond (KF-06), shown while a video, photo or text clip is selected.
            if (keyframe != null) IconButton(onClick = onKeyframe) {
                Icon(
                    if (keyframe.onKeyframe) KeyframeIcons.On else KeyframeIcons.Add,
                    contentDescription = if (keyframe.onKeyframe) "Remove keyframe" else "Add keyframe",
                    tint = if (keyframe.onKeyframe) KEYFRAME_COLOR else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo") }
            IconButton(onClick = onRedo, enabled = canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo") }
            IconButton(onClick = onFullScreen) { Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen") }
        }
    }
}

val CONTROL_ROW_HEIGHT: Dp = 48.dp

/** The control row's keyframe button: [onKeyframe] when the playhead is on a keyframe of the selected clip. */
data class KeyframeButton(val onKeyframe: Boolean)

/** Keyframe diamonds: the button when on a keyframe, and the diamonds on the timeline. */
val KEYFRAME_COLOR = androidx.compose.ui.graphics.Color(0xFFFFC107)
