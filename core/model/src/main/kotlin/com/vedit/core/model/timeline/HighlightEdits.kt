package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.ai.Silences

/** Highlight detection's choice (AI-13), applied: keep only the highlights of a clip, or mark where they start. Pure. */
object HighlightEdits {
    const val HIGHLIGHT_LABEL = "Highlight"

    /** The timeline ranges of clip [clip] that show source ranges [partsSourceUs], snapped to frames, in order. */
    fun keptRanges(fm: FrameMath, clip: Clip, partsSourceUs: List<Pair<Long, Long>>): List<LongRange> = partsSourceUs.mapNotNull { (a, b) ->
        val from = fm.snap(Silences.toTimeline(clip, a)).coerceIn(clip.startUs, clip.endUs)
        val until = fm.snap(Silences.toTimeline(clip, b)).coerceIn(clip.startUs, clip.endUs)
        if (until > from) from until until else null
    }.sortedBy { it.first }

    /**
     * Keeps only the parts of clip [clipId] (and its linked sound) that show [partsSourceUs]: it is split at their edges
     * and the rest is ripple-deleted, so the highlights play back to back. One edit.
     */
    fun keep(t: Timeline, fm: FrameMath, clipId: String, partsSourceUs: List<Pair<Long, Long>>): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || !clip.isMoving) return rejected("Highlights can only be kept in a playing video clip.")
        val kept = keptRanges(fm, clip, partsSourceUs)
        if (kept.isEmpty()) return rejected("No highlights inside this clip.")
        val track = t.trackOf(clipId) ?: return rejected("That clip no longer exists.")
        val cuts = kept.flatMap { listOf(it.first, it.last + 1) }.filter { it > clip.startUs && it < clip.endUs }.distinct().sorted()
        var out = t
        for (at in cuts.asReversed()) {
            out = when (val r = ClipEdits.split(out, fm, at, listOf(clipId))) {
                is EditResult.Applied -> r.timeline
                is EditResult.Rejected -> return r
            }
        }
        val pieces = out.tracks.first { it.id == track.id }.clips.filter { it.startUs >= clip.startUs && it.endUs <= clip.endUs }
        val drop = pieces.filter { p -> val mid = (p.startUs + p.endUs) / 2; kept.none { mid in it } }.map { it.id }
        if (drop.isEmpty()) return rejected("The highlights are the whole clip.")
        return ClipEdits.rippleDelete(out, fm, drop)
    }

    /** A "Highlight" marker where each part of [partsSourceUs] starts in clip [clipId]. One edit. */
    fun mark(t: Timeline, fm: FrameMath, clipId: String, partsSourceUs: List<Pair<Long, Long>>): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        return SoundSyncEdits.markSourceTimes(t, fm, clip, partsSourceUs.map { it.first }, HIGHLIGHT_LABEL, "No highlights inside this clip.", "Every highlight already has a marker.")
    }
}
