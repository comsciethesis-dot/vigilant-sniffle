package com.vedit.feature.editor.timeline

import com.vedit.core.ui.FitText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import com.vedit.core.model.timeline.TrackEdits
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
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.TextInputDialog
import com.vedit.feature.editor.EditorActions
import kotlin.math.roundToInt

val HEADER_WIDTH = 52.dp
const val MUTE_CLIP_AUDIO = "Mute clip audio"
const val UNMUTE_CLIP_AUDIO = "Unmute clip audio"

/** Test tag of a track's header row. */
fun trackHeaderTag(trackId: String) = "track-header-$trackId"

const val GROUP_WITH = "Group with…"

/** Track group colours (TL-07), in the order the groups appear. */
private val GROUP_COLOURS = listOf(Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFFAED581), Color(0xFFF06292), Color(0xFFBA68C8))
private val SOLO = Color(0xFFFFD54F)

/**
 * Compact track headers (TL-03, TL-04): an icon per track showing its state; a tap opens its options.
 * Video, text and subtitle tracks are the picture's layers, top track in front: each shows its layer
 * number (1 = front) so the order is clear (M3 Part B2). Long-press and drag a header to move its track
 * among the layers (or among the audio tracks); the drop is one undo step.
 *
 * The rows are laid out at their full height whatever the space left (M4 Part B fix: they used to be measured
 * inside the visible box, so rows below it were squeezed to nothing) and moved by [scrollY] with the timeline's
 * rows, each exactly as tall as its row ([TrackRows]). Swiping up or down on the column scrolls the tracks through
 * [scrollBy] (delta in px, finger down positive; returns what it used).
 */
@Composable
fun TrackHeaders(
    timeline: Timeline,
    rows: TrackRows,
    scrollY: Float,
    actions: EditorActions,
    modifier: Modifier = Modifier,
    scrollBy: (Float) -> Float = { 0f },
    rowShift: (String) -> Float = { 0f },
) {
    val scrollNow by rememberUpdatedState(scrollBy)
    val scrollable = rememberScrollableState { delta -> scrollNow(delta) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    Column(modifier.width(HEADER_WIDTH).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().height(RULER_HEIGHT), contentAlignment = Alignment.CenterStart) {
            FitText("Layers", Modifier.padding(start = 4.dp, end = 2.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, minFontSize = 5.sp)
        }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().scrollable(scrollable, Orientation.Vertical)) {
            // Unbounded: every row keeps its full height; the box clips what is out of view.
            Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -scrollY.roundToInt()) }) {
                val layers = timeline.tracks.filter { it.kind.isVisual }
                val mainId = DropEdits.mainTrack(timeline)?.id
                val groupNames = TrackEdits.groupNames(timeline)
                val heights = timeline.tracks.map { t -> rows.row(t.id)?.height ?: with(density) { rowHeight(t).dp.toPx() } }
                for ((index, track) in timeline.tracks.withIndex()) {
                    val group = timeline.tracks.filter { it.kind.isVisual == track.kind.isVisual }
                    val layer = layers.indexOf(track).takeIf { it >= 0 }?.let { it + 1 }
                    HeaderRow(
                        track,
                        main = track.id == mainId,
                        heightDp = with(density) { heights[index].toDp() }.value,
                        layer = layer, layerCount = layers.size,
                        canMoveUp = group.firstOrNull() != track,
                        canMoveDown = group.lastOrNull() != track,
                        dragOffset = if (dragging == track.id) dragDy else 0f,
                        slide = { rowShift(track.id) },
                        actions = actions,
                        groupName = track.groupId?.let { groupNames[it] },
                        groupColour = track.groupId?.let { GROUP_COLOURS[groupNames.keys.indexOf(it) % GROUP_COLOURS.size] },
                        others = timeline.tracks.filter { it.id != track.id && (track.groupId == null || it.groupId != track.groupId) },
                        onRename = { renaming = track.id },
                        onDelete = { if (track.clips.isEmpty()) actions.deleteTrack(track.id) else deleting = track.id },
                        onDragStart = { dragging = track.id; dragDy = 0f },
                        onDrag = { dragDy += it },
                        onDragEnd = {
                            val target = dropPlace(timeline.tracks, heights, index, dragDy)
                            dragging = null; dragDy = 0f
                            if (target != group.indexOf(track)) actions.moveTrackTo(track.id, target)
                        },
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

private fun rowHeight(track: Track): Float = if (track.kind == TrackKind.VIDEO) VIDEO_ROW_HEIGHT.value else AUDIO_ROW_HEIGHT.value

/**
 * Where a header dragged by [dy] px from row [from] lands, as a place within its group: the group's row
 * under the dragged row's centre, or the group's first or last place past either end.
 */
internal fun dropPlace(tracks: List<Track>, heights: List<Float>, from: Int, dy: Float): Int {
    val track = tracks[from]
    val tops = heights.runningFold(0f) { a, h -> a + h }
    val centre = tops[from] + heights[from] / 2 + dy
    val group = tracks.indices.filter { tracks[it].kind.isVisual == track.kind.isVisual }
    val over = group.firstOrNull { centre >= tops[it] && centre < tops[it + 1] }
    return when {
        over != null -> group.indexOf(over)
        centre < tops[group.first()] -> 0
        else -> group.lastIndex
    }
}

@Composable
private fun HeaderRow(
    track: Track,
    main: Boolean,
    heightDp: Float,
    layer: Int?,
    layerCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    dragOffset: Float,
    slide: () -> Float,
    actions: EditorActions,
    groupName: String?,
    groupColour: Color?,
    others: List<Track>,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // TL-07: the menu's second page, the tracks this one can be grouped with.
    var pickGroup by remember { mutableStateOf(false) }
    // Video, text and subtitle tracks can be hidden; audio tracks muted.
    val video = track.kind.isVisual
    val off = if (video) track.hidden else track.muted
    val state = listOfNotNull(
        "locked".takeIf { track.locked }, (if (video) "hidden" else "muted").takeIf { off },
        "solo".takeIf { track.solo }, "clip sound muted".takeIf { video && track.muted }, groupName?.let { "in $it" },
    ).joinToString()
    val lifted = dragOffset != 0f
    Box(
        Modifier.testTag(trackHeaderTag(track.id)).fillMaxWidth().height(heightDp.dp).zIndex(if (lifted) 1f else 0f)
            .graphicsLayer { translationY = dragOffset + slide() }
            .background(if (lifted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        // TL-07: a group's colour on the header's left edge.
        if (groupColour != null) Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(3.dp).background(groupColour))
        Column(
            Modifier.fillMaxSize()
                .pointerInput(track.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { onDragStart() },
                        onDrag = { change, amount -> change.consume(); onDrag(amount.y) },
                        onDragEnd = onDragEnd, onDragCancel = onDragEnd,
                    )
                }
                .clickable(onClickLabel = "Track options") { menu = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${track.name} options"
                    val where = layer?.let { "layer $it of $layerCount" + if (it == 1) ", in front" else "" }
                    val all = listOfNotNull(where, state.ifEmpty { null }).joinToString()
                    if (all.isNotEmpty()) stateDescription = all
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
                // TL-05: a soloed audio track shows an S; only soloed tracks are heard.
                if (track.solo) {
                    Text(
                        "S", Modifier.align(Alignment.TopEnd).wrapContentSize(unbounded = true).offset(10.dp, (-4).dp)
                            .background(SOLO, RoundedCornerShape(4.dp)).padding(horizontal = 3.dp),
                        fontSize = 9.sp, lineHeight = 10.sp, color = Color.Black,
                    )
                }
                if (video && track.muted) Icon(Icons.AutoMirrored.Outlined.VolumeOff, contentDescription = null,
                    Modifier.size(11.dp).align(Alignment.TopEnd).offset(6.dp, (-2).dp), tint = MaterialTheme.colorScheme.tertiary)
                if (layer != null) {
                    Text(
                        "$layer", Modifier.align(Alignment.TopStart).wrapContentSize(unbounded = true).offset((-12).dp, (-4).dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(4.dp)).padding(horizontal = 3.dp),
                        fontSize = 9.sp, lineHeight = 10.sp, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(track.name, Modifier.padding(horizontal = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = menu && pickGroup, onDismissRequest = { menu = false; pickGroup = false }) {
            for (o in others) {
                DropdownMenuItem(text = { Text("With ${o.name}") }, onClick = { menu = false; pickGroup = false; actions.groupTracks(track.id, o.id) })
            }
        }
        DropdownMenu(expanded = menu && !pickGroup, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text(if (track.locked) "Unlock" else "Lock") }, onClick = { menu = false; actions.setLocked(track.id, !track.locked) })
            if (video) DropdownMenuItem(text = { Text(if (track.hidden) "Show" else "Hide") }, onClick = { menu = false; actions.setHidden(track.id, !track.hidden) })
            else {
                DropdownMenuItem(text = { Text(if (track.muted) "Unmute" else "Mute") }, onClick = { menu = false; actions.setMuted(track.id, !track.muted) })
                DropdownMenuItem(text = { Text(if (track.solo) "Stop solo" else "Solo") }, onClick = { menu = false; actions.setSolo(track.id, !track.solo) })
            }
            // TL-05: the main track's clip sound, also on the speaker at the track's start.
            if (main) DropdownMenuItem(text = { Text(if (track.muted) UNMUTE_CLIP_AUDIO else MUTE_CLIP_AUDIO) }, onClick = { menu = false; actions.setMuted(track.id, !track.muted) })
            if (canMoveUp) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; actions.moveTrack(track.id, up = true) })
            if (canMoveDown) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; actions.moveTrack(track.id, up = false) })
            if (others.isNotEmpty()) DropdownMenuItem(text = { Text(GROUP_WITH) }, onClick = { pickGroup = true })
            if (groupName != null) DropdownMenuItem(text = { Text("Leave $groupName") }, onClick = { menu = false; actions.ungroupTrack(track.id) })
            DropdownMenuItem(text = { Text("Delete track") }, onClick = { menu = false; onDelete() })
        }
    }
}
