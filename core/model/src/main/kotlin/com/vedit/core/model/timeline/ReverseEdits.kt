package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Reverse (VID-15). A reversed copy holds a part of a file, picture and sound, played backwards: its time r shows the
 * original's time `until − r`. A clip shows the copy by mapping what it shows: if it showed source [a, a + n) it now
 * shows copy time [until − a − n, until − a), so its first frame is what it ended on. The same formula takes a
 * reversed clip back to its original. The clip's linked sound on the same file is reversed with it; place, length,
 * look and keyframes stay; a speed ramp is mirrored so the speeds play back to front too.
 */
object ReverseEdits {
    /** A little more than the clip needs on each side, so rounded frames at the edges are never missing. */
    const val MARGIN_US = 100_000L

    /** The part of [c]'s source to reverse: what it shows, plus a margin each side, within the file. */
    fun sourceRange(c: Clip): Pair<Long, Long> {
        val from = maxOf(0L, c.sourceInUs - MARGIN_US)
        val until = c.sourceInUs + c.sourceNeedFor(c.durationUs) + MARGIN_US
        return from to (c.sourceDurationUs?.let { minOf(until, it) } ?: until)
    }

    /** True if [c] can be reversed: a moving video or audio clip. */
    fun reversible(c: Clip): Boolean = c.isMoving

    /**
     * [clipId], and its linked clips on the same file, switch to media [toMediaId], which is [fromUs]..[untilUs] of
     * their current file reversed (or, going back, the original that the current file reversed), [toDurationUs] long.
     * Refused, with the lengths, when the other file doesn't cover what the clips show.
     */
    fun swap(t: Timeline, fm: FrameMath, clipId: String, toMediaId: String, fromUs: Long, untilUs: Long, toDurationUs: Long?, toOriginal: Boolean = false, withSound: Boolean = true): EditResult {
        // What the current file covers, in its own time: the original's part, or all of the reversed copy.
        val (coverFrom, coverUntil) = if (toOriginal) 0L to untilUs - fromUs else fromUs to untilUs
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (!reversible(clip)) return rejected("Only moving video and audio clips can be reversed.")
        val ids = t.withLinked(listOf(clipId)).filter { id -> t.clip(id)?.let { it.mediaId == clip.mediaId && (withSound || id == clipId) } == true }.toSet()
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val changed = HashMap<String, Clip>()
        for (id in ids) {
            val c = t.clip(id)!!
            if (!c.isMoving) continue
            val need = c.sourceNeedFor(c.durationUs)
            if (c.sourceInUs < coverFrom || c.sourceInUs + need > coverUntil) {
                return rejected("The reversed part covers ${seconds(coverFrom)} to ${seconds(coverUntil)} of the file, the clip shows ${seconds(c.sourceInUs)} to ${seconds(c.sourceInUs + need)}.")
            }
            val newIn = untilUs - (c.sourceInUs + need)
            val swapped = c.copy(
                mediaId = toMediaId, sourceInUs = newIn, sourceDurationUs = toDurationUs,
                speedCurve = c.speedCurve?.let { mirrored(it, c.durationUs) },
                stabilization = null,
                // A tracked pose (FX-16) runs forwards in time; the reversed copy would need its own.
                pose = null,
            )
            fm.maxFramesFrom(swapped)?.let { max ->
                if (fm.frames(swapped) > max) return rejected("The other file is too short: the clip needs ${seconds(newIn + swapped.sourceNeedFor(c.durationUs))} of it, it has ${seconds(toDurationUs ?: 0)}.")
            }
            changed[id] = swapped
        }
        return applied(ClipEdits.mapClips(t, changed.keys) { changed.getValue(it.id) }, setOf(clipId))
    }

    /** [c] (over a clip [durationUs] long) played back to front: offset x becomes `duration − x`. */
    fun mirrored(c: SpeedCurve, durationUs: Long): SpeedCurve {
        val cut = SpeedCurves.cutAt(c, durationUs)
        val pts = cut.points.map { SpeedPoint(durationUs - it.offsetUs, it.percent) }.sortedBy { it.offsetUs }.toMutableList()
        // The ramp's last point may lie before the end: its speed holds to the end, which is the mirror's start.
        if (pts.first().offsetUs > 0) pts.add(0, SpeedPoint(0, pts.first().percent))
        return SpeedCurve(pts, SpeedRamp.CUSTOM)
    }

    private fun seconds(us: Long): String = String.format(java.util.Locale.ROOT, "%.2f s", us / 1e6)
}
