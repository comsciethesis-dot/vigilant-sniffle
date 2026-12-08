package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Crop169
import androidx.compose.material.icons.outlined.Crop54
import androidx.compose.material.icons.outlined.Crop75
import androidx.compose.material.icons.outlined.CropLandscape
import androidx.compose.material.icons.outlined.CropOriginal
import androidx.compose.material.icons.outlined.CropPortrait
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

val BOTTOM_TOOLBAR_HEIGHT: Dp = 60.dp
/** About five buttons show on a 403 dp wide phone; the rest are reached by swiping the bar. */
val TOOL_BUTTON_WIDTH: Dp = 72.dp
const val BOTTOM_TOOLBAR_TAG = "bottom-toolbar"
const val TOOLBAR_BACK = "Back"

/** The bar's levels (UI-05). A group button opens its level in place; the back arrow returns to MAIN. */
enum class ToolLevel { MAIN, ADD_TRACK, ASPECT, PLAYHEAD, MARKERS, IN_OUT, EDIT_OPTIONS }

/** What the bar shows: the main level or a group, or tools for the selected clips or marker. */
sealed interface ToolbarMode {
    data class Level(val level: ToolLevel) : ToolbarMode
    data object Clips : ToolbarMode
    data object Marker : ToolbarMode
}

fun toolbarMode(view: EditorView): ToolbarMode = when {
    view.selectedMarkerId != null -> ToolbarMode.Marker
    view.selection.isNotEmpty() -> ToolbarMode.Clips
    else -> ToolbarMode.Level(view.toolLevel)
}

/** Callbacks of the bottom toolbar that open something on screen. */
class ToolbarHandlers(
    val onAddMedia: () -> Unit,
    /** VID-07: the photo picker, placing the picks as overlays. */
    val onOverlay: () -> Unit = {},
    /** TL-14: the photo picker, replacing the given clip's media. */
    val onReplace: (String) -> Unit = {},
    val onAddAudio: () -> Unit,
    val onPhotoDuration: (String) -> Unit,
    val onRenameMarker: (String) -> Unit,
)

/** The aspect ratios offered by the Aspect ratio tool, null meaning Original. */
val ASPECT_CHOICES: List<Pair<AspectRatio?, String>> = listOf(
    null to "Original", AspectRatio.PORTRAIT_9_16 to "9:16", AspectRatio.LANDSCAPE_16_9 to "16:9", AspectRatio.SQUARE_1_1 to "1:1",
    AspectRatio.PORTRAIT_4_5 to "4:5", AspectRatio.STANDARD_4_3 to "4:3", AspectRatio.CINEMA_21_9 to "21:9",
)

/**
 * The bottom toolbar (UI-05), CapCut-style: one horizontally scrollable row of icon-and-label buttons.
 * A group button swaps the same bar to its actions, with a back arrow fixed at the left that returns one
 * level. Selecting a clip or marker swaps the bar to its tools; there the back arrow deselects. No pop-up
 * sheets: every action is at most two taps from the main level.
 */
@Composable
fun BottomToolbar(vm: EditorViewModel, view: EditorView, timeline: Timeline, settings: ProjectSettings, hasClipboard: Boolean, h: ToolbarHandlers) {
    val a = vm.actions
    val mode = toolbarMode(view)
    fun open(level: ToolLevel) = vm.updateView { it.copy(toolLevel = level) }
    Row(
        Modifier.testTag(BOTTOM_TOOLBAR_TAG).fillMaxWidth().height(BOTTOM_TOOLBAR_HEIGHT).background(MaterialTheme.colorScheme.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val back: (() -> Unit)? = when (mode) {
            ToolbarMode.Level(ToolLevel.MAIN) -> null
            is ToolbarMode.Level -> ({ open(ToolLevel.MAIN) })
            // In a clip sub-level the arrow returns to the clip tools; from the clip tools it deselects.
            ToolbarMode.Clips -> if (view.clipLevel != null) ({ vm.visual.open(null) }) else ({ a.clearSelection(); open(ToolLevel.MAIN) })
            ToolbarMode.Marker -> ({ a.clearSelection(); open(ToolLevel.MAIN) })
        }
        if (back != null) {
            IconButton(onClick = back, modifier = Modifier.width(52.dp)) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = TOOLBAR_BACK) }
            VerticalDivider(Modifier.fillMaxHeight(0.6f))
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            when (mode) {
                ToolbarMode.Level(ToolLevel.MAIN) -> {
                    Tool(Icons.Outlined.AddPhotoAlternate, "Add media", onClick = h.onAddMedia)
                    Tool(Icons.Outlined.LibraryMusic, "Add audio", onClick = h.onAddAudio)
                    Tool(Icons.Outlined.PictureInPicture, "Overlay", onClick = h.onOverlay)
                    Tool(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add track") { open(ToolLevel.ADD_TRACK) }
                    Tool(Icons.Outlined.AspectRatio, "Aspect ratio") { open(ToolLevel.ASPECT) }
                    Tool(Icons.Outlined.ContentCut, "Split all", onClick = a::split)
                    if (hasClipboard) Tool(Icons.Outlined.ContentPaste, "Paste", onClick = a::paste)
                    Tool(Icons.Outlined.MyLocation, "Playhead") { open(ToolLevel.PLAYHEAD) }
                    Tool(Icons.Outlined.Bookmarks, "Markers") { open(ToolLevel.MARKERS) }
                    Tool(Icons.AutoMirrored.Outlined.Login, "In/Out") { open(ToolLevel.IN_OUT) }
                    Tool(Icons.Outlined.Tune, "Edit options") { open(ToolLevel.EDIT_OPTIONS) }
                }
                ToolbarMode.Level(ToolLevel.ADD_TRACK) -> {
                    Tool(Icons.Outlined.VideoLibrary, "Video track") { a.addTrack(TrackKind.VIDEO) }
                    Tool(Icons.Outlined.Audiotrack, "Audio track") { a.addTrack(TrackKind.AUDIO) }
                }
                ToolbarMode.Level(ToolLevel.ASPECT) -> {
                    for ((aspect, label) in ASPECT_CHOICES) {
                        val selected = if (aspect == null) settings.originalAspect else !settings.originalAspect && settings.aspectRatio == aspect
                        Tool(aspectIcon(aspect), label, selected = selected) { vm.changeAspect(aspect) }
                    }
                }
                ToolbarMode.Level(ToolLevel.PLAYHEAD) -> {
                    Tool(Icons.Outlined.FirstPage, "Previous edit") { a.jumpToEdit(forward = false) }
                    Tool(Icons.Outlined.LastPage, "Next edit") { a.jumpToEdit(forward = true) }
                    Tool(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Back one frame") { vm.stepFrames(-1) }
                    Tool(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Forward one frame") { vm.stepFrames(1) }
                }
                ToolbarMode.Level(ToolLevel.MARKERS) -> {
                    Tool(Icons.Outlined.BookmarkAdd, "Add marker", onClick = a::addMarker)
                    if (timeline.markers.isNotEmpty()) {
                        Tool(Icons.Outlined.SkipPrevious, "Previous marker") { a.jumpToMarker(forward = false) }
                        Tool(Icons.Outlined.SkipNext, "Next marker") { a.jumpToMarker(forward = true) }
                    }
                }
                ToolbarMode.Level(ToolLevel.IN_OUT) -> {
                    Tool(Icons.AutoMirrored.Outlined.Login, "Set in", onClick = a::setIn)
                    Tool(Icons.AutoMirrored.Outlined.Logout, "Set out", onClick = a::setOut)
                    if (timeline.inUs != null || timeline.outUs != null) Tool(Icons.Outlined.LayersClear, "Clear in/out", onClick = a::clearInOut)
                }
                ToolbarMode.Level(ToolLevel.EDIT_OPTIONS) -> {
                    Toggle(Icons.Outlined.Straighten, "Snapping", view.snapping) { vm.updateView { it.copy(snapping = !it.snapping) } }
                    Toggle(Icons.Outlined.Timeline, "Ripple mode", view.ripple) { vm.updateView { it.copy(ripple = !it.ripple) } }
                    Toggle(Icons.Outlined.Repeat, "Loop playback", view.loop) { vm.updateView { it.copy(loop = !it.loop) } }
                    Toggle(Icons.Outlined.GridOn, "Safe area", view.safeArea) { vm.updateView { it.copy(safeArea = !it.safeArea) } }
                }
                ToolbarMode.Clips -> if (view.clipLevel != null) ClipLevelTools(vm, view, view.clipLevel) else {
                    Tool(Icons.Outlined.ContentCut, "Split", onClick = a::split)
                    Tool(Icons.Outlined.Delete, "Delete", onClick = a::delete)
                    Tool(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
                    VisualClipTools(vm, view, timeline, h)
                    val photo = a.selectedPhoto()
                    val linked = view.selection.any { timeline.clip(it)?.linkId != null }
                    when {
                        linked -> Tool(Icons.Outlined.LinkOff, "Unlink", onClick = a::toggleLink)
                        photo != null -> Tool(Icons.Outlined.Timer, "Duration") { h.onPhotoDuration(photo) }
                    }
                    Tool(Icons.Outlined.ContentCopy, "Copy", onClick = a::copy)
                    if (hasClipboard) Tool(Icons.Outlined.ContentPaste, "Paste", onClick = a::paste)
                    Tool(Icons.Outlined.DeleteSweep, "Ripple delete", onClick = a::rippleDelete)
                    if (!linked && view.selection.size >= 2) Tool(Icons.Outlined.Link, "Link", onClick = a::toggleLink)
                }
                ToolbarMode.Marker -> {
                    val id = view.selectedMarkerId!!
                    Tool(Icons.Outlined.Edit, "Name marker") { h.onRenameMarker(id) }
                    Tool(Icons.Outlined.Delete, "Delete marker") { a.removeMarker(id) }
                }
                is ToolbarMode.Level -> Unit
            }
        }
    }
}

private fun aspectIcon(a: AspectRatio?): ImageVector = when (a) {
    null -> Icons.Outlined.CropOriginal
    AspectRatio.PORTRAIT_9_16 -> Icons.Outlined.CropPortrait
    AspectRatio.LANDSCAPE_16_9 -> Icons.Outlined.Crop169
    AspectRatio.SQUARE_1_1 -> Icons.Outlined.CropSquare
    AspectRatio.PORTRAIT_4_5 -> Icons.Outlined.Crop54
    AspectRatio.STANDARD_4_3 -> Icons.Outlined.Crop75
    else -> Icons.Outlined.CropLandscape
}

@Composable
internal fun Tool(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    val highlight = if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)) else Modifier
    TextButton(
        onClick = onClick,
        modifier = Modifier.width(TOOL_BUTTON_WIDTH).height(BOTTOM_TOOLBAR_HEIGHT).then(highlight)
            .semantics { if (selected) stateDescription = "selected" },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(2.dp),
    ) { ToolFace(icon, label) }
}

/** A mode switch: the label stays, and the icon and "On"/"Off" show the state. */
@Composable
internal fun Toggle(icon: ImageVector, label: String, on: Boolean, onToggle: () -> Unit) {
    TextButton(
        onClick = onToggle,
        modifier = Modifier.width(TOOL_BUTTON_WIDTH).height(BOTTOM_TOOLBAR_HEIGHT)
            .semantics { role = Role.Switch; stateDescription = if (on) "on" else "off" },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(2.dp),
    ) {
        Box {
            ToolFace(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (on) "On" else "Off", Modifier.align(Alignment.TopEnd), fontSize = 8.sp,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToolFace(icon: ImageVector, label: String, tint: Color = Color.Unspecified) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint)
        Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
    }
}
