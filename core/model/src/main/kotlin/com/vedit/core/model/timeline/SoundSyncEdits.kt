package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.ai.Silences

/** Beats to markers (AUD-15) and lining up two recordings (AUD-16), from what the sound analysis found. Pure. */
object SoundSyncEdits {
    const val BEAT_LABEL = "Beat"
    const val MAX_MARKERS = 2000

    /**
     * A marker on every beat of clip [clipId] that it shows, [beatsSourceUs] being source times of its file. Beats are
     * snapped to frames; a frame that already has a marker is skipped. Refused when no beat falls inside the clip.
     */
    fun beatMarkers(t: Timeline, fm: FrameMath, clipId: String, beatsSourceUs: List<Long>): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (!clip.isMoving) return rejected("Beats can only be marked on a playing video or audio clip.")
        return markSourceTimes(t, fm, clip, beatsSourceUs, BEAT_LABEL, "No beats were found in the part of the sound this clip plays.", "Every beat already has a marker.")
    }

    /** Timeline frames where clip [clip] shows source times [sourceUs] (those inside it), in order, without repeats. */
    internal fun timelineFrames(fm: FrameMath, clip: Clip, sourceUs: List<Long>): List<Long> = sourceUs.asSequence()
        .filter { it >= clip.sourceInUs }
        .map { fm.snap(Silences.toTimeline(clip, it)) }
        .filter { it >= clip.startUs && it < clip.endUs }
        .distinct().sorted().toList()

    internal fun markSourceTimes(t: Timeline, fm: FrameMath, clip: Clip, sourceUs: List<Long>, label: String, none: String, allTaken: String): EditResult {
        val times = timelineFrames(fm, clip, sourceUs)
        if (times.isEmpty()) return rejected(none)
        val taken = t.markers.map { it.timeUs }.toHashSet()
        val fresh = times.filter { it !in taken }
        if (fresh.isEmpty()) return rejected(allTaken)
        if (t.markers.size + fresh.size > MAX_MARKERS) return rejected("That would make more than $MAX_MARKERS markers. Remove some first.")
        val gen = t.ids()
        val added = fresh.map { Marker(gen.marker(), it, label) }
        return applied(gen.commit(t.copy(markers = (t.markers + added).sortedBy { it.timeUs })))
    }

    /** Of two selected sound clips, which stays and which moves: an audio clip moves before a video's sound; else the later one. */
    fun mover(reference: Clip, other: Clip): Pair<Clip, Clip> = when {
        reference.linkId != null && other.linkId == null -> reference to other
        other.linkId != null && reference.linkId == null -> other to reference
        other.startUs >= reference.startUs -> reference to other
        else -> other to reference
    }

    /**
     * Moves sound clip [otherId] (and what is linked to it) so it plays in step with [referenceId], given that the
     * other file's sound at `otherFromUs + y` matches the reference file's at `referenceFromUs + y + lagUs` (the
     * analysed parts started at those source times).
     * Both must play at 1x without a ramp. Snapped to a frame like any move; refused if it would start before 0 or
     * overlap a clip.
     */
    fun align(t: Timeline, fm: FrameMath, referenceId: String, otherId: String, referenceFromUs: Long, otherFromUs: Long, lagUs: Long): EditResult {
        val ref = t.clip(referenceId) ?: return rejected("That clip no longer exists.")
        val other = t.clip(otherId) ?: return rejected("That clip no longer exists.")
        for (c in listOf(ref, other)) {
            if (!c.isMoving) return rejected("Both clips must play sound.")
            if (c.speedPercent != 100 || c.speedCurve != null) return rejected("Set both clips to 1x speed first; recordings are lined up at normal speed.")
        }
        val start = ref.startUs + (referenceFromUs - ref.sourceInUs) + lagUs - (otherFromUs - other.sourceInUs)
        if (start < 0) return rejected("To line up, the moved clip would start ${fm.snap(-start) / 1000} ms before the timeline's start. Move the other clip right first.")
        val anchor = t.withLinked(listOf(other.id)).mapNotNull { t.clip(it) }.minByOrNull { it.startUs } ?: other
        val anchorStart = start + (anchor.startUs - other.startUs)
        if (anchorStart < 0) return rejected("To line up, a linked clip would start before the timeline's start. Move the other clip right first.")
        return ClipEdits.move(t, fm, listOf(other.id), other.id, start)
    }
}
