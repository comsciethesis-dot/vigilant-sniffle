package com.vedit.feature.editor.timeline

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.DropTarget
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.ThumbnailMemoryCache
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.engine.media.timeline.AssetState
import com.vedit.feature.editor.EditorViewModel
import com.vedit.feature.editor.LiveTake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

val RULER_HEIGHT = 24.dp
val VIDEO_ROW_HEIGHT = 48.dp
val AUDIO_ROW_HEIGHT = 48.dp

/**
 * The timeline (TL-17): track headers on the left, the drawn timeline on the right. The playhead is
 * fixed in the middle; the timeline scrolls under it. During a move or trim the would-be result is
 * drawn live; it is only applied, as one undoable edit, when the finger lifts.
 */
@Composable
fun TimelinePanel(vm: EditorViewModel, session: ProjectSession, modifier: Modifier = Modifier) {
    val manifest by session.manifest.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val waveStates by vm.assets.waveforms.collectAsStateWithLifecycle()
    // AUD-07: a voiceover being recorded grows on the timeline, drawn as stopping now would place it.
    val liveTake by vm.voiceover.live.collectAsStateWithLifecycle()
    val stripStates by vm.assets.filmstrips.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val dp = density.density
    val fm = remember(manifest.settings.frameRate) { FrameMath(manifest.settings.frameRate) }
    val media = remember(manifest.media, liveTake != null) {
        manifest.media.associateBy { it.id } + (if (liveTake != null) mapOf(LiveTake.LIVE_MEDIA_ID to liveTakeItem) else emptyMap())
    }
    val waveforms = remember(media, waveStates, liveTake) {
        media.mapNotNull { (id, item) -> (waveStates[vm.assets.key(item)] as? AssetState.Ready)?.value?.let { id to it } }.toMap() +
            (liveTake?.let { mapOf(LiveTake.LIVE_MEDIA_ID to it.waveform) } ?: emptyMap())
    }
    val strips = remember(media, stripStates) {
        media.mapNotNull { (id, item) ->
            (stripStates[vm.assets.key(item)] as? AssetState.Ready)?.value?.let { id to StripImage(it.layout, it.sprite.asImageBitmap()) }
        }.toMap()
    }
    val photoIds = remember(manifest.timeline, media) {
        manifest.timeline.allClips().map { it.second.mediaId }.filter { media[it]?.type == MediaType.IMAGE }.toSet()
    }
    val photos = rememberPhotoThumbs(photoIds, missing.keys, vm::thumbnailFile)

    var widthPx by remember { mutableFloatStateOf(0f) }
    var heightPx by remember { mutableFloatStateOf(0f) }
    val scrollState = remember { mutableFloatStateOf(0f) }
    var scrollY by scrollState
    val dragState = remember { mutableStateOf<ActiveDrag?>(null) }
    val drag by dragState

    val rulerPx = with(density) { RULER_HEIGHT.toPx() }
    // Read straight from the session: a drop is committed just before its preview is cleared, and the
    // timeline must go from the preview to the result without showing the old one for a frame.
    val base = session.manifest.value.timeline
    val dragged = (drag?.outcome?.result as? EditResult.Applied)?.timeline ?: base
    val shown = liveTake?.shownOn(dragged) ?: dragged
    val rows = remember(shown.tracks, dp) { TrackRows(shown, VIDEO_ROW_HEIGHT.value * dp, AUDIO_ROW_HEIGHT.value * dp) }
    val maxScroll = (rows.contentHeight - (heightPx - rulerPx)).coerceAtLeast(0f)
    if (scrollY > maxScroll) scrollY = maxScroll
    val maxScrollNow = rememberUpdatedState(maxScroll)
    val axis = TimeAxis(view.playheadUs, view.dpPerSecond * dp, widthPx / 2f)

    val env = rememberUpdatedState(
        GestureEnv(base, fm, axis, TrackRows(base, VIDEO_ROW_HEIGHT.value * dp, AUDIO_ROW_HEIGHT.value * dp),
            rulerPx, scrollY, maxScroll, view.selection, view.snapping, view.ripple, view.dpPerSecond, dp, widthPx, heightPx),
    )
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val input = remember(vm) {
        object : TimelineInput {
            override fun tapClip(clipId: String) = vm.actions.select(clipId)
            override fun toggleClip(clipId: String) = vm.actions.toggle(clipId)
            override fun tapEmpty() = vm.actions.clearSelection()
            override fun tapMarker(markerId: String) = vm.actions.selectMarker(markerId)
            override fun tapKeyframe(clipId: String, offsetUs: Long) = vm.keyframes.select(clipId, offsetUs)
            override fun tapCut(fromClipId: String) = vm.transitions.openAt(fromClipId)
            override fun tapRuler(timeUs: Long) { vm.setPlayhead(timeUs); vm.settlePlayhead() }
            override fun scrub(playheadUs: Long) = vm.setPlayhead(playheadUs)
            override fun settle() = vm.settlePlayhead()
            override fun zoom(dpPerSecond: Double) = vm.setZoom(dpPerSecond)
            override fun scrollTo(scrollY: Float) { scrollState.floatValue = scrollY }
            override fun preview(drag: ActiveDrag?) { dragState.value = drag }
            override fun commit(drag: ActiveDrag) {
                if (drag is ActiveDrag.Keyframe) vm.keyframes.move(drag.clipId, drag.offsetUs, drag.toUs) else vm.commitDrag(drag)
            }
            override fun longPressFeedback() = haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            override fun dropTick() = haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    val colors = timelineColors()
    val text = rememberTextMeasurer(cacheSize = 64)
    val ghost = ghostOf(drag, base)
    val silent = remember(shown) { AudioMixPlan.silentClips(shown) }
    val linked = remember(base, view.selection) { base.withLinked(view.selection) - view.selection }
    val lift = drag as? ActiveDrag.Lift
    val lifted = lift?.let { l ->
        val c = base.clip(l.clipId)
        val tr = base.track(l.trackId)
        if (c == null || tr == null) null else LiftedClip(c, tr, l.fingerX - l.grabX, l.fingerY - rulerPx + scrollY - l.grabY)
    }
    val keyframe = (drag as? ActiveDrag.Keyframe)?.let { d ->
        base.clip(d.clipId)?.let { c -> d.clipId to (if (d.outcome.result is EditResult.Applied) KeyframeEdits.targetOffset(fm, c, d.toUs) else d.offsetUs) }
    } ?: view.selectedKeyframe?.let { it.clipId to it.offsetUs }
    // Rows and clips slide to their new places while a clip is lifted, and back when the drop is cancelled.
    val rowSlides = remember { Slides(scope) }
    val clipSlides = remember { Slides(scope) }
    val wasLifting = remember { BooleanArray(1) }
    SideEffect {
        val animate = lift != null || wasLifting[0]
        wasLifting[0] = lift != null
        rowSlides.update(rows.rows.associate { it.trackId to it.top.toDouble() }, animate)
        clipSlides.update(shown.allClips().associate { (_, c) -> c.id to c.startUs.toDouble() }, animate)
    }
    val description = "Timeline, ${manifest.timeline.clipCount} clips on ${manifest.timeline.tracks.size} tracks. Playhead at ${fm.timecode(view.playheadUs)}."

    Row(modifier) {
        // Swiping the track icons scrolls the tracks too (M4 Part B): finger down shows the tracks above.
        TrackHeaders(shown, rows, scrollY, vm.actions, Modifier.fillMaxHeight(), rowShift = rowSlides::offset, scrollBy = { delta ->
            val old = scrollState.floatValue
            val new = (old - delta).coerceIn(0f, maxScrollNow.value)
            scrollState.floatValue = new
            old - new
        })
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            Canvas(
                // Clipped: markers, labels and clips past the left edge must not draw over the track headers.
                Modifier.fillMaxSize()
                    .onSizeChanged { widthPx = it.width.toFloat(); heightPx = it.height.toFloat() }
                    .semantics { contentDescription = description }
                    .timelineGestures({ env.value }, input, scope, decay),
            ) {
                if (size.width <= 0f) return@Canvas
                drawTimeline(
                    TimelineScene(
                        shown, fm, axis, rows, rulerPx, scrollY, view.selection, linked, view.selectedMarkerId, media, missing.keys,
                        waveforms, strips, photos, ghost, drag?.outcome?.snappedTo?.timeUs, colors, text, dp,
                        keyframe, lifted, rowSlides::offset, clipSlides::offset, silent,
                    ),
                )
            }
            MainTrackSpeaker(shown, rows, axis, rulerPx, scrollY, vm.audio::toggleMainSound)
        }
    }
}

/** How the take being recorded is named on the timeline. */
private val liveTakeItem = com.vedit.core.model.MediaItem(
    id = LiveTake.LIVE_MEDIA_ID, uri = "", displayName = "Recording…", type = MediaType.AUDIO,
    metadata = com.vedit.core.model.MediaMetadata(container = "WAV", sizeBytes = 0),
    fingerprint = com.vedit.core.model.Fingerprint(0, null, "", ""), importedAtMs = 0,
)

/** A refused move or drop, outlined in red where the owner tried to put the clip. */
private fun ghostOf(drag: ActiveDrag?, t: Timeline): Ghost? {
    if (drag == null || drag.outcome.result !is EditResult.Rejected) return null
    return when (drag) {
        is ActiveDrag.Move -> t.clip(drag.anchorId)?.let { c ->
            val start = (c.startUs + drag.deltaUs).coerceAtLeast(0)
            Ghost(drag.targetTrackId ?: t.trackOf(c.id)!!.id, start, start + c.durationUs)
        }
        is ActiveDrag.Lift -> {
            val p = drag.plan ?: return null
            val c = t.clip(drag.clipId) ?: return null
            Ghost((p.target as? DropTarget.Row)?.trackId ?: return null, p.startUs, p.startUs + c.durationUs)
        }
        is ActiveDrag.Trim, is ActiveDrag.Keyframe -> null
    }
}

@Composable
private fun timelineColors(): TimelineColors {
    val c = MaterialTheme.colorScheme
    return remember(c) {
        TimelineColors(
            background = c.surfaceContainerLowest, rowEven = c.surfaceContainerLow, rowOdd = c.surfaceContainer, ruler = c.surfaceContainerHigh,
            tick = c.onSurfaceVariant, text = Color.White, video = Color(0xFF2F5D8A), image = Color(0xFF2E6B5E), audio = Color(0xFF35603A),
            missing = Color(0xFF7A2E2E), wave = Color(0xFFB9F6CA), waveMuted = Color(0xFF8A8F8C), selection = Color(0xFFFFE082),
            linked = Color(0xFFFFE082), playhead = Color(0xFFFF5252), snap = Color(0xFFFFD54F), marker = c.tertiary,
            markerSelected = Color(0xFFFFE082), inOut = c.primary, error = c.error,
        )
    }
}

/** Photo thumbnails for image clips, decoded off the main thread from the project's thumbnail files. */
@Composable
private fun rememberPhotoThumbs(ids: Set<String>, missing: Set<String>, fileFor: (String) -> File?): Map<String, ImageBitmap> {
    val state by produceState(emptyMap<String, ImageBitmap>(), ids, missing) {
        value = withContext(Dispatchers.IO) {
            ids.filter { it !in missing }.mapNotNull { id ->
                val file = fileFor(id)?.takeIf { it.isFile } ?: return@mapNotNull null
                val bmp: Bitmap = ThumbnailMemoryCache.get(file)
                    ?: BitmapFactory.decodeFile(file.absolutePath)?.also { ThumbnailMemoryCache.put(file, it) }
                    ?: return@mapNotNull null
                id to bmp.asImageBitmap()
            }.toMap()
        }
    }
    return state
}
