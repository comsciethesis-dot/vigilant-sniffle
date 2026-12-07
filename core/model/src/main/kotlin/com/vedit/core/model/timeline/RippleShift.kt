package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Moving later clips in ripple edits (ripple delete, TL-12; ripple trim, TL-20) without breaking links
 * (TL-25). Later clips on the edited tracks move; any clip linked to a moving clip moves by the same
 * number of frames, even on a track the edit did not touch, so picture and sound never drift apart.
 * Other clips on such a track stay where they are. If that would make clips overlap, start a clip before
 * 0 or move a clip on a locked track, the edit is refused with the reason instead.
 */
internal object RippleShift {

    /**
     * [shifts] (frames by clip id) plus the linked partners of every moving clip, which move by the same
     * frames. Null if two clips of one link would have to move by different amounts.
     */
    fun withLinkedPartners(t: Timeline, shifts: Map<String, Long>): Map<String, Long>? {
        val result = shifts.filterValues { it != 0L }.toMutableMap()
        val links = t.allClips().map { it.second }.filter { it.linkId != null }.groupBy { it.linkId }
        for (members in links.values) {
            val amounts = members.mapNotNull { result[it.id] }.toSet()
            if (amounts.size > 1) return null
            val amount = amounts.singleOrNull() ?: continue
            members.forEach { result[it.id] = amount }
        }
        return result
    }

    /** [t] with every clip in [shifts] moved by its frames, or the reason that is not possible. */
    fun apply(t: Timeline, fm: FrameMath, shifts: Map<String, Long>, selection: Set<String>? = null): EditResult {
        val moving = shifts.filterValues { it != 0L }
        if (moving.isEmpty()) return applied(t, selection)
        t.lockedReason(t.trackIdsOf(moving.keys))?.let { return rejected(it) }
        val tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.id in moving }) tr
            else tr.copy(clips = tr.clips.map { c -> moving[c.id]?.let { fm.shift(c, it) } ?: c }).sorted()
        }
        for (tr in tracks) {
            if (tr.clips.none { it.id in moving }) continue
            if (tr.clips.first().startUs < 0) return rejected(BEFORE_ZERO.format(tr.name))
            if (tr.clips.zipWithNext().any { (a, b) -> b.startUs < a.endUs }) return rejected(OVERLAP.format(tr.name))
        }
        return applied(t.copy(tracks = tracks), selection)
    }

    const val UNEVEN = "Ripple would move linked clips by different amounts. Unlink them, or edit without ripple."
    private const val OVERLAP = "Ripple can't keep linked clips together: they would overlap other clips on \"%s\". Unlink them, or edit without ripple."
    private const val BEFORE_ZERO = "Ripple can't keep linked clips together: a clip on \"%s\" would start before 0:00. Unlink them, or edit without ripple."
}
