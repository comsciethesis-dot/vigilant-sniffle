package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

enum class ClipEdge { HEAD, TAIL }

/**
 * Trimming (TL-11) and image duration (VID-01). A trim moves one edge of a clip and of every clip linked
 * to it by the same number of frames. The change is clamped so that every clip keeps at least one frame,
 * stays inside its source, does not start before 0 and, outside ripple mode, does not overlap its
 * neighbours. In ripple mode (TL-20) later clips on the same tracks move to keep the gaps unchanged, and
 * clips linked to them move too ([RippleShift]).
 */
object TrimEdits {

    fun trim(t: Timeline, fm: FrameMath, clipId: String, edge: ClipEdge, newEdgeUs: Long, ripple: Boolean = false): EditResult {
        val anchor = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        val group = t.withLinked(listOf(clipId))
        t.lockedReason(t.trackIdsOf(group))?.let { return rejected(it) }
        val members = t.allClips().filter { it.second.id in group }.toList()
        if (ripple && members.groupBy { it.first.id }.any { it.value.size > 1 }) {
            return rejected("Ripple trim needs linked clips on separate tracks. Unlink them or turn ripple editing off.")
        }
        val anchorEdge = if (edge == ClipEdge.HEAD) fm.startFrame(anchor) else fm.endFrame(anchor)
        var delta = fm.nearestFrame(newEdgeUs) - anchorEdge
        if (delta == 0L) return applied(t)
        for ((track, c) in members) {
            val (lo, hi) = range(fm, track, c, edge, ripple)
            delta = delta.coerceIn(lo, hi)
        }
        if (delta == 0L) return applied(t)

        val changedTracks = HashMap<String, Track>()
        val shifts = HashMap<String, Long>()
        for ((track, c) in members) {
            val base = changedTracks[track.id] ?: track
            val trimmed = apply(fm, c, edge, delta, ripple)
            changedTracks[track.id] = base.copy(clips = base.clips.map { if (it.id == c.id) trimmed else it }).sorted()
            if (ripple) {
                // Later clips keep their distance to the trimmed clip's end; linked clips go with them.
                val shift = if (edge == ClipEdge.TAIL) delta else -delta
                track.clips.filter { it.id !in group && it.startUs >= c.endUs }.forEach { shifts[it.id] = shift }
            }
        }
        val trimmedTimeline = t.replaceTracks(changedTracks)
        if (!ripple) return applied(trimmedTimeline)
        val all = RippleShift.withLinkedPartners(trimmedTimeline, shifts) ?: return rejected(RippleShift.UNEVEN)
        return RippleShift.apply(trimmedTimeline, fm, all)
    }

    /** Sets the length of an image clip (VID-01), clamped like a tail trim. */
    fun setImageDuration(t: Timeline, fm: FrameMath, clipId: String, durationUs: Long, ripple: Boolean = false): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.IMAGE && clip.kind != ClipKind.COLOR) return rejected("Only photo and colour clips have a duration you can set; trim video and audio clips instead.")
        val frames = fm.nearestFrame(durationUs).coerceAtLeast(1)
        return trim(t, fm, clipId, ClipEdge.TAIL, fm.timeOf(fm.startFrame(clip) + frames), ripple)
    }

    /** Allowed range of the edge change in frames for one clip; always contains 0. */
    private fun range(fm: FrameMath, track: Track, c: Clip, edge: ClipEdge, ripple: Boolean): Pair<Long, Long> {
        val start = fm.startFrame(c)
        val end = fm.endFrame(c)
        val n = end - start
        var lo: Long
        var hi: Long
        // Linked clips on the same track are neighbours too: in a trim, their opposite edge does not move.
        val others = track.clips.filter { it.id != c.id }
        if (edge == ClipEdge.TAIL) {
            lo = 1 - n
            hi = Long.MAX_VALUE / 4
            fm.maxFramesFrom(c)?.let { hi = minOf(hi, it - n) }
            if (!ripple) others.filter { it.startUs >= c.endUs }.minOfOrNull { fm.startFrame(it) }?.let { hi = minOf(hi, it - end) }
        } else {
            hi = n - 1
            lo = if (ripple) Long.MIN_VALUE / 4 else -start
            fm.maxFramesBefore(c)?.let { lo = maxOf(lo, -it) }
            if (!ripple) others.filter { it.endUs <= c.startUs }.maxOfOrNull { fm.endFrame(it) }?.let { lo = maxOf(lo, it - start) }
        }
        return minOf(lo, 0) to maxOf(hi, 0)
    }

    private fun apply(fm: FrameMath, c: Clip, edge: ClipEdge, delta: Long, ripple: Boolean): Clip {
        val start = fm.startFrame(c)
        val end = fm.endFrame(c)
        return when {
            edge == ClipEdge.TAIL -> c.copy(endUs = fm.timeOf(end + delta))
            // Ripple head trim: the clip keeps its position; its content and length change. Keyframes stay with
            // the content (KF-06), so they move earlier by the frames trimmed off; ones that leave the visible
            // range are kept.
            ripple -> fm.keyframesShifted(
                c.copy(endUs = fm.timeOf(end - delta), sourceInUs = fm.advanceSource(c, delta)).effectTimeShifted(fm.timeOf(start + delta) - c.startUs),
                fm.timeOf(start + delta) - c.startUs,
            )
            else -> fm.keyframesShifted(
                c.copy(startUs = fm.timeOf(start + delta), sourceInUs = fm.advanceSource(c, delta)).effectTimeShifted(fm.timeOf(start + delta) - c.startUs),
                fm.timeOf(start + delta) - c.startUs,
            )
        }
    }
}

/** An effect clip whose head was trimmed by [deltaUs]: its effect time stays with the content, as its keyframes do. */
private fun Clip.effectTimeShifted(deltaUs: Long): Clip =
    (videoEffect?.let { copy(videoEffect = it.copy(timeOffsetUs = it.timeOffsetUs + deltaUs)) } ?: this)
        // A cue trimmed at its start no longer starts with its first word: measured word times no longer apply (AI-03).
        .let { if (deltaUs != 0L && it.wordTimes != null) it.copy(wordTimes = null) else it }
