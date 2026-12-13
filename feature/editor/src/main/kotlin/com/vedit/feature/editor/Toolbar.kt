package com.vedit.feature.editor

import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.Tonality
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.AutoAwesome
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
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.material.icons.outlined.Palette

/** The bar's height at the normal font size; it grows with the phone's font size ([toolbarHeight]). */
val BOTTOM_TOOLBAR_HEIGHT: Dp = 60.dp
/** About six buttons show on a 403 dp wide phone (the GT 50 Pro); the rest are reached by swiping the bar. */
val TOOL_BUTTON_WIDTH: Dp = 64.dp
/** Tool labels: 12 sp, up to two lines, never cut short (owner request, Part B). */
private val TOOL_LABEL_SIZE = 12.sp
private val TOOL_LABEL_LINE = 14.sp
private val TOOL_ICON = 24.dp
/** Space above every icon: icons sit on one line across the bar, whatever their label (owner request, Part B2). */
private val TOOL_ICON_TOP = 6.dp
const val BOTTOM_TOOLBAR_TAG = "bottom-toolbar"
const val TOOLBAR_BACK = "Back"
const val TOOL_LABEL_TAG = "tool-label"
const val TOOL_ICON_TAG = "tool-icon"

/** The bar's levels (UI-05). A group button opens its level in place; the back arrow returns to MAIN. */
enum class ToolLevel { MAIN, ADD_TRACK, ASPECT, PLAYHEAD, MARKERS, IN_OUT, EDIT_OPTIONS, SUBTITLES, AUDIO }

/** What the bar shows: the main level or a group, or tools for the selected clips or marker. */
sealed interface ToolbarMode {
    data class Level(val level: ToolLevel) : ToolbarMode
    data object Clips : ToolbarMode
    data object Marker : ToolbarMode
    /** A keyframe diamond is selected (KF-06): its easing and tools. */
    data object Keyframe : ToolbarMode
}

fun toolbarMode(view: EditorView): ToolbarMode = when {
    view.selectedMarkerId != null -> ToolbarMode.Marker
    view.selectedKeyframe != null && view.selection.isNotEmpty() -> ToolbarMode.Keyframe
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
    /** TXT-02: the file picker for a TTF or OTF font. */
    val onImportFont: () -> Unit = {},
    /** TXT-10: the file picker for an SRT file. */
    val onImportSrt: () -> Unit = {},
    /** TXT-10: create-document for a subtitle track's SRT (track id, track name). */
    val onExportSrt: (String, String) -> Unit = { _, _ -> },
    /** AUD-05: the photo picker for one video, adding only its sound. */
    val onExtractSound: () -> Unit = {},
    /** AUD-07: the voiceover panel; null where recording isn't offered. */
    val onRecord: (() -> Unit)? = null,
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
        Modifier.testTag(BOTTOM_TOOLBAR_TAG).fillMaxWidth().height(toolbarHeight()).background(MaterialTheme.colorScheme.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val back: (() -> Unit)? = when (mode) {
            ToolbarMode.Level(ToolLevel.MAIN) -> null
            is ToolbarMode.Level -> ({ open(ToolLevel.MAIN) })
            // In a clip sub-level the arrow returns to the clip tools; from the clip tools it deselects.
            ToolbarMode.Clips -> if (view.clipLevel == ClipLevel.PAUSES) ({ vm.ai.closePauses() }) else if (view.clipLevel == ClipLevel.SCENES) ({ vm.ai.closeScenes() }) else if (view.clipLevel == ClipLevel.HIGHLIGHTS) ({ vm.ai.closeHighlights() }) else if (view.clipLevel != null) ({ vm.visual.open(view.clipLevel.parent) }) else ({ a.clearSelection(); open(ToolLevel.MAIN) })
            ToolbarMode.Marker -> ({ a.clearSelection(); open(ToolLevel.MAIN) })
            // From a keyframe the arrow returns to its clip's tools.
            ToolbarMode.Keyframe -> ({ vm.keyframes.deselect() })
        }
        if (back != null) {
            BackArrow(back)
            VerticalDivider(Modifier.fillMaxHeight(0.6f))
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            when (mode) {
                ToolbarMode.Level(ToolLevel.MAIN) -> {
                    Tool(Icons.Outlined.AddPhotoAlternate, "Add media", onClick = h.onAddMedia)
                    Tool(Icons.Outlined.LibraryMusic, "Audio") { open(ToolLevel.AUDIO) }
                    Tool(Icons.Outlined.PictureInPicture, "Overlay", onClick = h.onOverlay)
                    // PRJ-23: a colour clip at the playhead, in the last colour chosen.
                    Tool(Icons.Outlined.Palette, COLOUR_CLIP_TOOL, onClick = vm.visual::addColourClip)
                    Tool(Icons.Outlined.TextFields, "Text", onClick = vm.text::addText)
                    Tool(Icons.Outlined.AutoAwesome, EFFECTS_TOOL) { vm.effects.open(EffectPanel.BROWSE) }
                    // COL-07, COL-01: an Adjust clip over everything below, on the Filters or Adjust tab.
                    Tool(Icons.Outlined.Gradient, FILTERS_TOOL) { vm.color.addAdjust(ColorTab.FILTERS) }
                    Tool(Icons.Outlined.Tonality, ADJUST_TOOL) { vm.color.addAdjust(ColorTab.ADJUST) }
                    Tool(Icons.Outlined.Subtitles, "Subtitles") { open(ToolLevel.SUBTITLES) }
                    Tool(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add track") { open(ToolLevel.ADD_TRACK) }
                    Tool(Icons.Outlined.AspectRatio, "Aspect ratio") { open(ToolLevel.ASPECT) }
                    Tool(Icons.Outlined.ContentCut, "Split all", onClick = a::split)
                    if (hasClipboard) Tool(Icons.Outlined.ContentPaste, "Paste", onClick = a::paste)
                    Tool(Icons.Outlined.MyLocation, "Playhead") { open(ToolLevel.PLAYHEAD) }
                    Tool(Icons.Outlined.Bookmarks, "Markers") { open(ToolLevel.MARKERS) }
                    Tool(Icons.AutoMirrored.Outlined.Login, "In/Out") { open(ToolLevel.IN_OUT) }
                    Tool(Icons.Outlined.Tune, "Edit options") { open(ToolLevel.EDIT_OPTIONS) }
                }
                ToolbarMode.Level(ToolLevel.AUDIO) -> AudioLevelTools(h)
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
                ToolbarMode.Level(ToolLevel.SUBTITLES) -> {
                    Tool(Icons.Outlined.UploadFile, "Import SRT", onClick = h.onImportSrt)
                    Tool(Icons.Outlined.AddComment, "Add cue", onClick = vm.text::addCue)
                    for (track in timeline.tracks.filter { it.kind == TrackKind.SUBTITLE }) {
                        Tool(Icons.Outlined.FileDownload, "Export ${track.name}") { h.onExportSrt(track.id, track.name) }
                    }
                }
                ToolbarMode.Level(ToolLevel.EDIT_OPTIONS) -> {
                    Toggle(Icons.Outlined.Straighten, "Snapping", view.snapping) { vm.updateView { it.copy(snapping = !it.snapping) } }
                    Toggle(Icons.Outlined.Timeline, "Ripple mode", view.ripple) { vm.updateView { it.copy(ripple = !it.ripple) } }
                    Toggle(Icons.Outlined.Repeat, "Loop playback", view.loop) { vm.updateView { it.copy(loop = !it.loop) } }
                    Toggle(Icons.Outlined.GridOn, "Safe area", view.safeArea) { vm.updateView { it.copy(safeArea = !it.safeArea) } }
                }
                ToolbarMode.Clips -> if (view.clipLevel != null) {
                    // The Mask level reads the clip from [timeline], so it redraws after each mask edit (VID-12).
                    // The Curve level does the same with the selected moving clip (VID-14).
                    if (view.clipLevel == ClipLevel.CURVE) vm.visual.selectedMoving()?.id?.let { timeline.clip(it) }?.let { RampLevelTools(vm, it, view.playheadUs) }
                    else if (view.clipLevel == ClipLevel.MASK) vm.visual.selectedVisual()?.id?.let { timeline.clip(it) }?.takeIf(::maskable)?.let { MaskLevelTools(vm, it) }
                    else if (!TextLevelTools(vm, view, view.clipLevel) && !AudioClipLevelTools(vm, view.clipLevel) && !AiLevelTools(vm, view.clipLevel) && !SceneLevelTools(vm, view.clipLevel) && !StabilizeLevelTools(vm, timeline, view.clipLevel) && !HighlightLevelTools(vm, view.clipLevel)) ClipLevelTools(vm, view, view.clipLevel)
                } else if (vm.color.selectedAdjust() != null || vm.color.selectedChroma() != null) {
                    ColorClipTools(vm)
                } else if (vm.effects.selectedEffect() != null) {
                    EffectClipTools(vm)
                } else {
                    val text = vm.text.selected() != null
                    if (text) { TextClipTools(vm, h); AiTextTools(vm) }
                    Tool(Icons.Outlined.ContentCut, "Split", onClick = a::split)
                    Tool(Icons.Outlined.Delete, "Delete", onClick = a::delete)
                    Tool(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
                    KeyframeClipTools(vm)
                    if (!text) VisualClipTools(vm, view, timeline, h)
                    AudioClipTools(vm, view, timeline)
                    AiSoundTools(vm, view, timeline)
                    val photo = a.selectedPhoto()
                    AiPhotoTools(vm, photo != null, vm.ai.selectedVideo() != null)
                    val linked = view.selection.any { timeline.clip(it)?.linkId != null }
                    when {
                        linked -> Tool(Icons.Outlined.LinkOff, "Unlink", onClick = a::toggleLink)
                        a.selectedStill() != null -> Tool(Icons.Outlined.Timer, "Duration") { h.onPhotoDuration(a.selectedStill()!!) }
                    }
                    Tool(Icons.Outlined.ContentCopy, "Copy", onClick = a::copy)
                    if (hasClipboard) Tool(Icons.Outlined.ContentPaste, "Paste", onClick = a::paste)
                    Tool(Icons.Outlined.DeleteSweep, "Ripple delete", onClick = a::rippleDelete)
                    if (!linked && view.selection.size >= 2) Tool(Icons.Outlined.Link, "Link", onClick = a::toggleLink)
                }
                ToolbarMode.Keyframe -> KeyframeTools(vm, view, timeline)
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

/**
 * The bar's height: the icon and two lines of label at the phone's font size, and at least
 * [BOTTOM_TOOLBAR_HEIGHT], so labels fit when the owner uses a larger font.
 */
@Composable
fun toolbarHeight(): Dp {
    val density = LocalDensity.current
    // Two lines, each converted on its own: large font sizes scale non-linearly (Android 14+).
    val content = TOOL_ICON_TOP + TOOL_ICON + 2.dp + with(density) { TOOL_LABEL_LINE.toDp() } * 2 + 6.dp
    return maxOf(BOTTOM_TOOLBAR_HEIGHT, content)
}

/**
 * A button's width: [TOOL_BUTTON_WIDTH], or wider if the label needs it to fit on two lines without
 * breaking a word ("Duplicate" stays whole; "Aspect ratio" wraps to two lines; at a large font size
 * "Back one frame" still takes two lines, not three).
 */
@Composable
internal fun toolWidth(label: String): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val needed = remember(label, density) {
        fun width(text: String) = measurer.measure(text, TextStyle(fontSize = TOOL_LABEL_SIZE), maxLines = 1, softWrap = false).size.width
        val words = label.split(' ')
        // The narrowest split into two lines (or one line, for a single word).
        (1 until words.size).minOfOrNull { cut ->
            maxOf(width(words.take(cut).joinToString(" ")), width(words.drop(cut).joinToString(" ")))
        } ?: width(label)
    }
    return maxOf(TOOL_BUTTON_WIDTH, with(density) { needed.toDp() } + 8.dp)
}

@Composable
internal fun Tool(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    val highlight = if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)) else Modifier
    TextButton(
        onClick = onClick,
        modifier = Modifier.width(toolWidth(label)).height(toolbarHeight()).then(highlight)
            .semantics { if (selected) stateDescription = "selected" },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 2.dp),
    ) { ToolFace(icon, label) }
}

/** The back arrow fixed at the bar's left, its icon on the same line as the tools' icons. */
@Composable
internal fun BackArrow(onClick: () -> Unit) {
    Box(
        Modifier.width(52.dp).fillMaxHeight().clickable(onClickLabel = TOOLBAR_BACK, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = TOOLBAR_BACK },
        contentAlignment = Alignment.TopCenter,
    ) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, Modifier.padding(top = TOOL_ICON_TOP).testTag(TOOL_ICON_TAG).size(TOOL_ICON), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** A mode switch: the label stays, and the icon and "On"/"Off" show the state. */
@Composable
internal fun Toggle(icon: ImageVector, label: String, on: Boolean, onToggle: () -> Unit) {
    TextButton(
        onClick = onToggle,
        modifier = Modifier.width(toolWidth(label)).height(toolbarHeight())
            .semantics { role = Role.Switch; stateDescription = if (on) "on" else "off" },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        Box(Modifier.fillMaxHeight()) {
            ToolFace(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (on) "On" else "Off", Modifier.align(Alignment.TopEnd), fontSize = 8.sp,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Icon and label, top-aligned in the full height of the bar: every icon sits [TOOL_ICON_TOP] below the
 * bar's top, so icons form one level line, and the label hangs below its icon on one or two lines
 * without moving it (owner request, Part B2; `ToolbarAlignmentTest`).
 */
@Composable
internal fun ToolFace(icon: ImageVector, label: String, tint: Color = Color.Unspecified) {
    Column(Modifier.fillMaxHeight().padding(top = TOOL_ICON_TOP), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Top) {
        Icon(icon, contentDescription = null, Modifier.testTag(TOOL_ICON_TAG).size(TOOL_ICON), tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint)
        Spacer(Modifier.height(2.dp))
        // Wraps at spaces onto a second centred line; never ellipsized (EditorLayoutTest checks every level).
        Text(
            label, Modifier.testTag(TOOL_LABEL_TAG), fontSize = TOOL_LABEL_SIZE, lineHeight = TOOL_LABEL_LINE, maxLines = 2,
            overflow = TextOverflow.Visible, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
