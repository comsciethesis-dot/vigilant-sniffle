package com.vedit.feature.editor.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.Timeline
import kotlin.math.roundToInt

const val MAIN_SPEAKER_TAG = "main-track-speaker"

/**
 * TL-05: the speaker at the start of the main track, like CapCut's "Mute clip audio". It sits just left of the
 * timeline's start on the main track's row and scrolls with the timeline. A tap mutes or unmutes the sound of
 * every clip on the main track, as one undo step; a muted main track shows a crossed-out speaker.
 */
@Composable
internal fun MainTrackSpeaker(t: Timeline, rows: TrackRows, axis: TimeAxis, rulerPx: Float, scrollY: Float, onToggle: () -> Unit) {
    val main = DropEdits.mainTrack(t) ?: return
    if (main.clips.isEmpty()) return
    val row = rows.row(main.id) ?: return
    val density = LocalDensity.current
    val sizePx = with(density) { SPEAKER_SIZE.toPx() }
    val x = axis.x(0) - sizePx - with(density) { 4.dp.toPx() }
    val y = rulerPx + row.top - scrollY + (row.height - sizePx) / 2
    // Off screen to the left once the timeline has scrolled past its start; hidden under the ruler when scrolled up.
    if (x + sizePx < 0f || y + sizePx / 2 < rulerPx) return
    val label = if (main.muted) UNMUTE_CLIP_AUDIO else MUTE_CLIP_AUDIO
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.requiredSize(SPEAKER_SIZE)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(
            onClick = onToggle,
            modifier = Modifier.testTag(MAIN_SPEAKER_TAG).requiredSize(SPEAKER_SIZE).semantics { stateDescription = if (main.muted) "muted" else "on" },
        ) {
            Icon(
                if (main.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = label,
                tint = if (main.muted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private val SPEAKER_SIZE = 48.dp
