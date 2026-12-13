package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Lasting text (TXT-14): a text clip marked [Clip.lasting] is shown for the whole video. It starts at 0 and ends where
 * the last other clip ends, and stays so when the video gets longer or shorter. It is still a normal clip in the
 * timeline, so preview and export draw it, its In, Out and Loop animations and its keyframes exactly as before.
 *
 * Every edit passes through [settle] (in the project session), which keeps lasting clips fitted to the video.
 * Editing a lasting clip's own times (trim, move, split, retime) turns lasting off for it, so that edit stands.
 */
object LastingText {

    /**
     * Turns lasting on or off for text clip [clipId]. Turning it on stretches the clip over the whole video; if other
     * clips share its track, it moves to a new track of its own just above, so it keeps its place among the layers.
     * Turning it off keeps the clip where it is now, as normal timed text.
     */
    fun setLasting(t: Timeline, fm: FrameMath, clipId: String, on: Boolean): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.TEXT) return rejected("Only text clips can last the whole video.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        if (clip.lasting == on) return applied(t, setOf(clipId))
        val track = t.trackOf(clipId)!!
        if (!on) return applied(t.replaceTracks(mapOf(track.id to track.copy(clips = track.clips.map { if (it.id == clipId) it.copy(lasting = false) else it }))), setOf(clipId))
        val marked = clip.copy(lasting = true)
        val placed = if (track.clips.size == 1) {
            t.replaceTracks(mapOf(track.id to track.copy(clips = listOf(marked))))
        } else {
            val gen = t.ids()
            val without = t.replaceTracks(mapOf(track.id to track.copy(clips = track.clips.filter { it.id != clipId })))
            val (withTrack, own) = without.withNewTrackAt(TrackKind.TEXT, without.tracks.indexOfFirst { it.id == track.id }, gen)
            gen.commit(withTrack.replaceTracks(mapOf(own.id to own.copy(clips = listOf(marked)))))
        }
        return applied(fit(placed, fm), setOf(clipId))
    }

    /** End of the video for lasting text: where the last clip that is not lasting text ends; 0 when there is none. */
    fun videoEndUs(t: Timeline): Long = t.allClips().filter { !it.second.lasting }.maxOfOrNull { it.second.endUs } ?: 0L

    /**
     * [after], the result of an edit of [before], with lasting text kept over the whole video. A lasting clip whose
     * times the edit changed, or that the edit made (paste, the second half of a split), is no longer lasting.
     * With [before] null (a frame-rate change, a project opening) the clips are only fitted.
     */
    fun settle(before: Timeline?, after: Timeline, fm: FrameMath): Timeline {
        if (after.allClips().none { it.second.lasting }) return after
        var t = after
        if (before != null) {
            val ended = after.allClips().map { it.second }.filter { c ->
                c.lasting && before.clip(c.id).let { b -> b == null || (b.lasting && (b.startUs != c.startUs || b.endUs != c.endUs)) }
            }.map { it.id }.toSet()
            if (ended.isNotEmpty()) t = t.copy(tracks = t.tracks.map { tr ->
                if (tr.clips.none { it.id in ended }) tr else tr.copy(clips = tr.clips.map { if (it.id in ended) it.copy(lasting = false) else it })
            })
        }
        return fit(t, fm)
    }

    /**
     * Every lasting clip from 0 to [videoEndUs] (kept as it is while there is nothing else). Keyframes stay where they
     * are on the timeline. Other clips that would then overlap a lasting clip on its track move to another text track.
     */
    fun fit(t: Timeline, fm: FrameMath): Timeline {
        val end = videoEndUs(t)
        if (end <= 0L || t.allClips().none { it.second.lasting }) return t
        val fitted = t.copy(tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.lasting && (it.startUs != 0L || it.endUs != end) }) tr
            else tr.copy(clips = tr.clips.map { c ->
                if (!c.lasting || (c.startUs == 0L && c.endUs == end)) c
                else fm.keyframesShifted(c.copy(startUs = 0L, endUs = end), -c.startUs)
            }).sorted()
        })
        return moveCrowded(fitted)
    }

    /** Clips sharing a track with a lasting clip that they overlap go to another text track where they fit. */
    private fun moveCrowded(t: Timeline): Timeline {
        var result = t
        val gen = t.ids()
        for (track in t.tracks) {
            val keeper = track.clips.firstOrNull { it.lasting } ?: continue
            val crowded = track.clips.filter { it.id != keeper.id && it.startUs < keeper.endUs && keeper.startUs < it.endUs }
            if (crowded.isEmpty()) continue
            val ids = crowded.map { it.id }.toSet()
            result = result.replaceTracks(mapOf(track.id to result.track(track.id)!!.copy(clips = result.track(track.id)!!.clips.filter { it.id !in ids })))
            for (c in crowded) {
                val target = result.placementOrder(TrackKind.TEXT)
                    .firstOrNull { it.id != track.id && !it.locked && it.overlapping(c.startUs, c.endUs) == null }
                result = if (target != null) {
                    result.replaceTracks(mapOf(target.id to target.copy(clips = target.clips + c).sorted()))
                } else {
                    val (withTrack, own) = result.withNewTrackAt(TrackKind.TEXT, result.tracks.indexOfFirst { it.id == track.id }, gen)
                    withTrack.replaceTracks(mapOf(own.id to own.copy(clips = listOf(c))))
                }
            }
        }
        return if (result === t) t else gen.commit(result)
    }
}
