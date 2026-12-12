package com.vedit.core.model.ai

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import kotlinx.serialization.Serializable

/** A stretch of the source media, in microseconds. */
@Serializable
data class SourceSpan(val startUs: Long, val endUs: Long) {
    val durationUs: Long get() = endUs - startUs
}

/**
 * Silence detection (AI-04): from the speech a voice activity model found in a clip's sound to the pauses that can
 * be cut, and the cut itself. A pause is kept [keepUs] next to speech on each side so words aren't clipped; only
 * pauses of at least [minUs] after that are suggested. Pure.
 */
object Silences {
    const val DEFAULT_MIN_US = 700_000L
    const val DEFAULT_KEEP_US = 150_000L

    /** The pauses between [speech] spans inside [fromUs]..[toUs] of the source. */
    fun gaps(speech: List<SourceSpan>, fromUs: Long, toUs: Long, minUs: Long = DEFAULT_MIN_US, keepUs: Long = DEFAULT_KEEP_US): List<SourceSpan> {
        val sorted = speech.map { SourceSpan(it.startUs.coerceIn(fromUs, toUs), it.endUs.coerceIn(fromUs, toUs)) }
            .filter { it.endUs > it.startUs }.sortedBy { it.startUs }
        // Merge overlapping speech first.
        val merged = ArrayList<SourceSpan>()
        for (s in sorted) {
            val last = merged.lastOrNull()
            if (last != null && s.startUs <= last.endUs) merged[merged.lastIndex] = SourceSpan(last.startUs, maxOf(last.endUs, s.endUs)) else merged += s
        }
        val out = ArrayList<SourceSpan>()
        var cursor = fromUs
        var afterSpeech = false
        for (s in merged) {
            val a = if (afterSpeech) cursor + keepUs else cursor
            val b = s.startUs - keepUs
            if (b - a >= minUs) out += SourceSpan(a, b)
            cursor = s.endUs
            afterSpeech = true
        }
        val a = if (afterSpeech) cursor + keepUs else cursor
        if (toUs - a >= minUs) out += SourceSpan(a, toUs)
        return out
    }

    /** Source time [sourceUs] of [clip] on the timeline. */
    fun toTimeline(clip: Clip, sourceUs: Long): Long = clip.startUs + (sourceUs - clip.sourceInUs) * 100 / clip.speedPercent

    /** Timeline time [timelineUs] inside [clip] as source time. */
    fun toSource(clip: Clip, timelineUs: Long): Long = clip.sourceInUs + (timelineUs - clip.startUs) * clip.speedPercent / 100

    /**
     * Cuts [gaps] (source time of clip [clipId]) out of the timeline and closes them up, with the clips linked to it
     * (its video or sound), one edit. Each gap is snapped to whole frames; gaps shorter than a frame after that, or
     * outside the clip, are skipped.
     */
    fun cut(t: Timeline, fm: FrameMath, clipId: String, gaps: List<SourceSpan>): EditResult {
        val clip = t.clip(clipId) ?: return EditResult.Rejected("The clip is no longer there.")
        val spans = gaps.map { g -> fm.snap(toTimeline(clip, g.startUs)).coerceAtLeast(clip.startUs) to fm.snap(toTimeline(clip, g.endUs)).coerceAtMost(clip.endUs) }
            .filter { (a, b) -> b > a }.sortedByDescending { it.first }
        if (spans.isEmpty()) return EditResult.Rejected("There are no pauses long enough to cut in this clip.")
        if (spans.any { (a, b) -> a <= clip.startUs && b >= clip.endUs }) return EditResult.Rejected("The whole clip is silent; delete it instead.")
        var cur = t
        for ((a, b) in spans) {
            val c = cur.clip(clipId) ?: break
            // Later pauses come first, so the piece before [a] always keeps the clip's id: cut at b, then at a, remove [a, b).
            if (b < c.endUs) cur = (ClipEdits.split(cur, fm, b, setOf(clipId)) as? EditResult.Applied)?.timeline ?: return EditResult.Rejected("A pause could not be cut at ${b / 1000} ms.")
            val middleId = if (a > c.startUs) {
                cur = (ClipEdits.split(cur, fm, a, setOf(clipId)) as? EditResult.Applied)?.timeline ?: return EditResult.Rejected("A pause could not be cut at ${a / 1000} ms.")
                val track = cur.tracks.first { tr -> tr.clips.any { it.id == clipId } }
                track.clips.firstOrNull { it.startUs == a }?.id ?: return EditResult.Rejected("A pause could not be cut.")
            } else clipId
            cur = (ClipEdits.rippleDelete(cur, fm, setOf(middleId)) as? EditResult.Applied)?.timeline ?: return EditResult.Rejected("A pause could not be removed.")
            // A silent start removes the clip's first piece; it was the earliest pause, so the work is done.
            if (middleId == clipId) break
        }
        return EditResult.Applied(cur, setOf(clipId).filter { cur.clip(it) != null }.toSet())
    }
}
