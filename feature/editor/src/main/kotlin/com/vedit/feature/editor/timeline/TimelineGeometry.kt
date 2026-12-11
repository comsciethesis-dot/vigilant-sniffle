package com.vedit.feature.editor.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.transition.Transitions
import kotlin.math.roundToLong

/**
 * Converts between timeline time and screen x. The playhead is fixed at [centerX]: scrolling the
 * timeline moves the playhead (TL-17, TL-18). Pure arithmetic; positions are never stored as floats.
 */
data class TimeAxis(val playheadUs: Long, val pxPerSecond: Double, val centerX: Float) {
    private val pxPerUs: Double get() = pxPerSecond / 1_000_000.0

    fun x(timeUs: Long): Float = (centerX + (timeUs - playheadUs) * pxPerUs).toFloat()
    fun time(x: Float): Long = playheadUs + ((x - centerX) / pxPerUs).roundToLong()
    fun durationOf(px: Float): Long = (px / pxPerUs).roundToLong()
    fun widthOf(us: Long): Float = (us * pxPerUs).toFloat()

    /** Times visible across a view [width] pixels wide. */
    fun visible(width: Float): LongRange = time(0f)..time(width)
}

/** Zoom range: from a whole ten-hour timeline in a few hundred dp up to one frame per [MAX_DP_PER_FRAME] dp. */
object Zoom {
    const val MIN_DP_PER_SECOND = 0.02
    const val MAX_DP_PER_FRAME = 80.0
    const val DEFAULT_DP_PER_SECOND = 60.0

    fun clamp(dpPerSecond: Double, fm: FrameMath): Double =
        dpPerSecond.coerceIn(MIN_DP_PER_SECOND, fm.rate.approximateFps * MAX_DP_PER_FRAME)
}

/** One track's band in the scrolling track area, in content coordinates (before vertical scroll). */
data class TrackRow(val trackId: String, val kind: TrackKind, val top: Float, val height: Float) {
    val bottom: Float get() = top + height
}

/** Vertical layout: video tracks first (top track drawn over the others), then audio tracks. */
class TrackRows(timeline: Timeline, videoHeight: Float, audioHeight: Float) {
    val rows: List<TrackRow>
    val contentHeight: Float

    init {
        var y = 0f
        rows = timeline.tracks.map { t ->
            val h = if (t.kind == TrackKind.VIDEO) videoHeight else audioHeight
            TrackRow(t.id, t.kind, y, h).also { y += h }
        }
        contentHeight = y
    }

    fun row(trackId: String): TrackRow? = rows.firstOrNull { it.trackId == trackId }
    fun rowAt(contentY: Float): TrackRow? = rows.firstOrNull { contentY >= it.top && contentY < it.bottom }
}

enum class ClipZone { BODY, HEAD, TAIL }

/** What a touch landed on. */
sealed interface Hit {
    data class OnMarker(val markerId: String) : Hit
    data object OnRuler : Hit
    data class OnClip(val trackId: String, val clipId: String, val zone: ClipZone) : Hit
    data class OnKeyframe(val trackId: String, val clipId: String, val offsetUs: Long) : Hit
    data class OnTrack(val trackId: String) : Hit
    /** The transition button on the cut after [fromClipId] (FX-08): opens the Transitions panel for that cut. */
    data class OnCut(val trackId: String, val fromClipId: String) : Hit
    data object Nothing : Hit
}

/**
 * Hit testing in screen coordinates. The ruler is the top [rulerHeight] pixels and does not scroll
 * vertically; the track area below it is scrolled by [scrollY]. Trim handles belong only to clips in
 * [selection]; they reach [handleWidth] into the clip and half that outside it, so short clips stay
 * trimmable. Keyframe diamonds of selected clips sit in the lower half of the row and win over handles
 * there (KF-06); the upper half keeps the handles.
 */
class TimelineHitTester(
    private val timeline: Timeline,
    private val axis: TimeAxis,
    private val rows: TrackRows,
    private val rulerHeight: Float,
    private val scrollY: Float,
    private val handleWidth: Float,
    private val markerSlop: Float,
    private val keyframeSlop: Float = 0f,
    /** Half the width of a cut's transition button; 0 turns cut buttons off. */
    private val cutSlop: Float = 0f,
) {
    fun hit(x: Float, y: Float, selection: Set<String>): Hit {
        if (y < rulerHeight) {
            val marker = timeline.markers.minByOrNull { kotlin.math.abs(axis.x(it.timeUs) - x) }
            if (marker != null && kotlin.math.abs(axis.x(marker.timeUs) - x) <= markerSlop) return Hit.OnMarker(marker.id)
            return Hit.OnRuler
        }
        val row = rows.rowAt(y - rulerHeight + scrollY) ?: return Hit.Nothing
        val track = timeline.track(row.trackId) ?: return Hit.Nothing
        val inRow = y - rulerHeight + scrollY - row.top
        if (inRow >= row.height / 2) keyframeAt(track.clips.filter { it.id in selection }, x)?.let { (c, k) -> return Hit.OnKeyframe(track.id, c, k) }
        // Handles of selected clips first, so a handle just outside a clip still wins.
        for (c in track.clips) {
            if (c.id !in selection) continue
            zoneOf(c, x, withHandles = true)?.takeIf { it != ClipZone.BODY }?.let { return Hit.OnClip(track.id, c.id, it) }
        }
        if (cutSlop > 0f) {
            CutButtons.of(track, selection).minByOrNull { kotlin.math.abs(axis.x(it.cutUs) - x) }
                ?.takeIf { kotlin.math.abs(axis.x(it.cutUs) - x) <= cutSlop }
                ?.let { return Hit.OnCut(track.id, it.fromClipId) }
        }
        val clip = track.clips.firstOrNull { x >= axis.x(it.startUs) && x < axis.x(it.endUs) }
            ?: return Hit.OnTrack(track.id)
        return Hit.OnClip(track.id, clip.id, zoneOf(clip, x, withHandles = clip.id in selection) ?: ClipZone.BODY)
    }

    private fun keyframeAt(clips: List<Clip>, x: Float): Pair<String, Long>? = clips
        .flatMap { c -> c.keyframes.map { Triple(c.id, it.offsetUs, kotlin.math.abs(axis.x(c.startUs + it.offsetUs) - x)) } }
        .filter { it.third <= keyframeSlop }
        .minByOrNull { it.third }
        ?.let { it.first to it.second }

    private fun zoneOf(c: Clip, x: Float, withHandles: Boolean): ClipZone? {
        val left = axis.x(c.startUs)
        val right = axis.x(c.endUs)
        if (!withHandles) return if (x >= left && x < right) ClipZone.BODY else null
        val inner = minOf(handleWidth, (right - left) / 3f)
        val outer = handleWidth / 2f
        return when {
            x >= left - outer && x < left + inner -> ClipZone.HEAD
            x > right - inner && x <= right + outer -> ClipZone.TAIL
            x >= left && x < right -> ClipZone.BODY
            else -> null
        }
    }
}

/** A cut that shows a transition button (FX-08): between touching pictures, where neither clip is selected. */
data class CutButton(val fromClipId: String, val cutUs: Long, val hasTransition: Boolean)

object CutButtons {
    /**
     * The cuts of [track] with a transition button. A cut next to a selected clip shows none, so that clip's trim
     * handle keeps the touch; the Transition tool is in its toolbar then.
     */
    fun of(track: Track, selection: Set<String>): List<CutButton> {
        if (track.kind != TrackKind.VIDEO) return emptyList()
        return track.clips.mapNotNull { c ->
            val next = Transitions.nextTouching(track, c.id) ?: return@mapNotNull null
            if (c.id in selection || next.id in selection) return@mapNotNull null
            CutButton(c.id, c.endUs, Transitions.after(track, c.id) != null)
        }
    }
}

/** Ruler ticks: either every [frames] frames or every [seconds] seconds, chosen so labels never crowd. */
data class RulerScale(val frames: Long?, val seconds: Long?) {
    /** Tick times in `[fromUs, toUs]`, on frame boundaries. */
    fun ticks(fm: FrameMath, fromUs: Long, toUs: Long): List<Long> {
        val start = fromUs.coerceAtLeast(0)
        if (toUs < start) return emptyList()
        return if (frames != null) {
            val first = (fm.frameOf(start) + frames - 1) / frames * frames
            generateSequence(first) { it + frames }.map { fm.timeOf(it) }.takeWhile { it <= toUs }.toList()
        } else {
            val step = seconds!! * 1_000_000
            val first = (start + step - 1) / step * step
            generateSequence(first) { it + step }.takeWhile { it <= toUs }.toList()
        }
    }

    fun label(fm: FrameMath, timeUs: Long): String {
        val tc = fm.timecode(timeUs) // H:MM:SS:FF
        val parts = tc.split(":")
        val hours = parts[0].toLong()
        val clock = if (hours > 0) "${parts[0]}:${parts[1]}:${parts[2]}" else "${parts[1].trimStart('0').ifEmpty { "0" }}:${parts[2]}"
        return if (frames != null) "$clock:${parts[3]}" else clock
    }

    companion object {
        private val FRAME_STEPS = listOf(1L, 2L, 5L, 10L)
        private val SECOND_STEPS = listOf(1L, 2L, 5L, 10L, 15L, 30L, 60L, 120L, 300L, 600L, 900L, 1800L, 3600L, 7200L)

        /** The finest scale whose ticks are at least [minSpacingPx] apart at [pxPerSecond]. */
        fun choose(fm: FrameMath, pxPerSecond: Double, minSpacingPx: Float): RulerScale {
            val pxPerFrame = pxPerSecond / fm.rate.approximateFps
            FRAME_STEPS.firstOrNull { it * pxPerFrame >= minSpacingPx && it < fm.rate.approximateFps / 2 }
                ?.let { return RulerScale(it, null) }
            val seconds = SECOND_STEPS.firstOrNull { it * pxPerSecond >= minSpacingPx } ?: SECOND_STEPS.last()
            return RulerScale(null, seconds)
        }
    }
}
