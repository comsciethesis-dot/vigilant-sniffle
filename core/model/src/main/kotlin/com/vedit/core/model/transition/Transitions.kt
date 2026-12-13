package com.vedit.core.model.transition

import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Speed
import com.vedit.core.model.timeline.SpeedCurves
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind

/** A transition whose two clips touch on its track, with those clips. */
data class PlacedTransition(val transition: Transition, val from: Clip, val to: Clip) {
    val cutUs: Long get() = from.endUs
    /** First moment both clips show: the cut minus half the length. */
    val startUs: Long get() = cutUs - transition.durationUs / 2
    /** End of the span (exclusive). */
    val endUs: Long get() = startUs + transition.durationUs
}

/** A transition under the playhead (FX-08): its clips and how far it has got. */
data class ActiveTransition(
    val placed: PlacedTransition,
    /** Time fraction through the transition, 0..1. */
    val linear: Double,
    /** [linear] after the transition's easing. */
    val progress: Double,
) {
    val transition: Transition get() = placed.transition
}

/**
 * Where transitions apply and when (FX-08). Pure; preview, export, the mixer and the editor all ask here.
 *
 * Rules: a transition sits on a video track, between two picture clips (video or photo) of that track that touch
 * (the first ends exactly where the second starts). Its span is centred on the cut. It is at least
 * [TransitionRegistry.MIN_DURATION_US] long and at most [maxDurationUs], which keeps it within half of each clip,
 * so the transitions at a clip's two ends never overlap.
 */
object Transitions {
    /** How far apart (µs of source) the two sides of a cut may be and still count as one continuous piece. */
    const val CONTINUOUS_TOLERANCE_US = 1_000L

    private fun isPicture(c: Clip) = c.kind == ClipKind.VIDEO || c.kind == ClipKind.IMAGE || c.kind == ClipKind.COLOR

    /** The longest transition between [a] and [b]: an even number of microseconds within half of each, at most 5 s. */
    fun maxDurationUs(a: Clip, b: Clip): Long =
        minOf(TransitionRegistry.MAX_DURATION_US, 2 * (a.durationUs / 2), 2 * (b.durationUs / 2))

    /** The clip right after [clipId] on its track, touching it, if both are pictures on a video track. */
    fun nextTouching(track: Track, clipId: String): Clip? {
        if (track.kind != TrackKind.VIDEO) return null
        val i = track.clips.indexOfFirst { it.id == clipId }
        if (i < 0 || i + 1 >= track.clips.size) return null
        val a = track.clips[i]
        val b = track.clips[i + 1]
        return b.takeIf { a.endUs == it.startUs && isPicture(a) && isPicture(it) }
    }

    /** [tr] with its clips, if it is valid on [track] as it stands. */
    fun place(track: Track, tr: Transition): PlacedTransition? {
        val next = nextTouching(track, tr.fromClipId) ?: return null
        if (next.id != tr.toClipId) return null
        val from = track.clips.first { it.id == tr.fromClipId }
        if (tr.durationUs < TransitionRegistry.MIN_DURATION_US || tr.durationUs > maxDurationUs(from, next)) return null
        return PlacedTransition(tr, from, next)
    }

    /** The valid transitions of [track], in time order. */
    fun placed(track: Track): List<PlacedTransition> =
        if (track.kind != TrackKind.VIDEO || track.transitions.isEmpty()) emptyList()
        else track.transitions.mapNotNull { place(track, it) }.sortedBy { it.cutUs }

    /** The transition at the cut after clip [fromClipId], if any. */
    fun after(track: Track, fromClipId: String): PlacedTransition? =
        track.transitions.firstOrNull { it.fromClipId == fromClipId }?.let { place(track, it) }

    /** The transition of [track] playing at [timeUs], if any. Unknown kinds are skipped (a plain cut). */
    fun active(track: Track, timeUs: Long): ActiveTransition? {
        if (track.kind != TrackKind.VIDEO || track.transitions.isEmpty()) return null
        for (p in placed(track)) {
            if (timeUs < p.startUs || timeUs >= p.endUs) continue
            if (p.transition.def == null) return null
            val x = (timeUs - p.startUs).toDouble() / p.transition.durationUs
            return ActiveTransition(p, x, p.transition.eased(x))
        }
        return null
    }

    /**
     * The first moment [clip] shows on [track]: its start, or earlier when a transition into it begins before its
     * start (so the preview can open its decoder in time).
     */
    fun visibleFromUs(track: Track, clip: Clip): Long =
        placed(track).firstOrNull { it.to.id == clip.id }?.startUs ?: clip.startUs

    /**
     * The source time [clip] shows at timeline time [timeUs], also outside the clip during a transition: footage
     * past its edges where the source has some, otherwise the edge frame held.
     */
    fun sourceUs(clip: Clip, timeUs: Long): Long {
        if (clip.frozen) return clip.sourceInUs
        if (!clip.isMoving) return 0
        val raw = clip.sourceInUs + clip.sourceOffsetAt(timeUs - clip.startUs)
        val last = (clip.sourceDurationUs ?: Long.MAX_VALUE).let { if (it == Long.MAX_VALUE) it else maxOf(0L, it - 1) }
        return raw.coerceIn(0L, last)
    }

    /**
     * True when [p] is a cut inside one continuous piece of footage (typically a split): the same media, both
     * moving at the same speed, the second starting within a millisecond of where the first's source ends. Footage
     * past the edges would then show the same frame on both sides, so [sideSourceUs] plays each side's own frames.
     */
    fun continuous(p: PlacedTransition): Boolean {
        val a = p.from
        val b = p.to
        if (a.mediaId != b.mediaId || !a.isMoving || !b.isMoving || a.kind != ClipKind.VIDEO || b.kind != ClipKind.VIDEO) return false
        if (a.endPercent != b.startPercent) return false
        val aEnd = a.sourceInUs + a.sourceOffsetAt(a.durationUs)
        return kotlin.math.abs(b.sourceInUs - aEnd) <= CONTINUOUS_TOLERANCE_US
    }

    /**
     * The source time [clip] (one side of [p]) shows at [timeUs] inside the transition. Normally its own mapping,
     * with footage past its edges ([sourceUs]). On a [continuous] cut each side instead plays its own frames at half
     * speed across the span: the outgoing clip from the span's start up to its last frame, the incoming one from its
     * first frame on. There is no jump at either end, and the two pictures stay half the length apart.
     */
    fun sideSourceUs(p: PlacedTransition, clip: Clip, timeUs: Long): Long {
        if (!continuous(p)) return if (clip.covers(timeUs)) clip.sourceTimeAt(timeUs) else sourceUs(clip, timeUs)
        val half = (timeUs - p.startUs).coerceIn(0L, p.transition.durationUs) / 2
        val local = if (clip.id == p.from.id) minOf(p.startUs + half, p.cutUs - 1) else p.cutUs + half
        return sourceUs(clip, local)
    }

    /** Timeline time of footage [clip]'s source has after its end (unlimited for photos and freeze frames). */
    fun spareAfterUs(clip: Clip): Long {
        if (!clip.isMoving) return Long.MAX_VALUE
        val total = clip.sourceDurationUs ?: return 0
        val used = clip.sourceInUs + clip.sourceNeedFor(clip.durationUs)
        return Speed.timelineWithin(maxOf(0L, total - used), maxOf(clip.endPercent, clip.speedCurve?.let(SpeedCurves::maxPercent) ?: 0))
    }

    /** Timeline time of footage [clip]'s source has before its start (unlimited for photos and freeze frames). */
    fun spareBeforeUs(clip: Clip): Long =
        if (!clip.isMoving) Long.MAX_VALUE else Speed.timelineWithin(clip.sourceInUs, clip.startPercent)

    /**
     * How long each side holds its edge frame because its source has no more footage: (the outgoing clip after its
     * end, the incoming clip before its start), in timeline microseconds. The Transitions panel says so (no silent
     * substitution).
     */
    fun held(p: PlacedTransition): Pair<Long, Long> {
        if (continuous(p)) return 0L to 0L
        val after = p.endUs - p.cutUs
        val before = p.cutUs - p.startUs
        return maxOf(0L, after - spareAfterUs(p.from)) to maxOf(0L, before - spareBeforeUs(p.to))
    }

    /**
     * Drops transitions that no longer fit (their clips were split, moved, trimmed apart or deleted, or their track
     * isn't a video track), keeps one per cut, and shortens one whose clips got shorter than it, down to
     * [maxDurationUs] (or drops it when that is under the minimum). Returns [t] itself when nothing changed.
     */
    fun prune(t: Timeline): Timeline {
        var changed = false
        val tracks = t.tracks.map { track ->
            if (track.transitions.isEmpty()) return@map track
            val seen = HashSet<String>()
            val kept = track.transitions.mapNotNull { tr ->
                if (!seen.add(tr.fromClipId)) return@mapNotNull null
                val next = nextTouching(track, tr.fromClipId)?.takeIf { it.id == tr.toClipId } ?: return@mapNotNull null
                val from = track.clips.first { it.id == tr.fromClipId }
                val max = maxDurationUs(from, next)
                when {
                    max < TransitionRegistry.MIN_DURATION_US -> null
                    tr.durationUs > max -> tr.copy(durationUs = max)
                    tr.durationUs < TransitionRegistry.MIN_DURATION_US -> tr.copy(durationUs = TransitionRegistry.MIN_DURATION_US)
                    else -> tr
                }
            }
            if (kept == track.transitions) track else { changed = true; track.copy(transitions = kept) }
        }
        return if (changed) t.copy(tracks = tracks) else t
    }
}
