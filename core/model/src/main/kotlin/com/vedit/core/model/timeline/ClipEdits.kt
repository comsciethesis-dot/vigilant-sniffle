package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.Keyframes

/**
 * Clip edits: move (TL-09), split (TL-10), delete and ripple delete (TL-12), link and unlink (TL-25).
 * Every edit acts on the given clips plus the clips linked to them, and refuses to touch locked tracks.
 */
object ClipEdits {

    /**
     * Moves [clipIds] (and linked clips) so that [anchorId] starts at [newAnchorStartUs], snapped to a
     * frame. Clips of the anchor's kind also move by the same number of tracks as the anchor does to
     * [targetTrackId]. Nothing moves before 0. Refused if any clip would overlap another clip.
     */
    fun move(
        t: Timeline,
        fm: FrameMath,
        clipIds: Collection<String>,
        anchorId: String,
        newAnchorStartUs: Long,
        targetTrackId: String? = null,
    ): EditResult {
        val anchor = t.clip(anchorId) ?: return rejected("That clip no longer exists.")
        val anchorTrack = t.trackOf(anchorId)!!
        val moving = t.withLinked(clipIds + anchorId)
        val target = targetTrackId?.let { t.track(it) ?: return rejected("That track no longer exists.") } ?: anchorTrack
        if (target.kind != anchorTrack.kind) {
            return rejected(when (anchorTrack.kind) {
                TrackKind.VIDEO -> "Video and image clips can only go on video tracks."
                TrackKind.AUDIO -> "Audio clips can only go on audio tracks."
                TrackKind.TEXT -> "Text clips can only go on text tracks."
                TrackKind.SUBTITLE -> "Subtitle cues can only go on subtitle tracks."
                TrackKind.EFFECT -> "Effect clips can only go on effects tracks."
            })
        }
        val kindTracks = t.tracksOf(anchorTrack.kind)
        val trackShift = kindTracks.indexOf(target) - kindTracks.indexOf(anchorTrack)
        val movingClips = t.allClips().filter { it.second.id in moving }.toList()
        val minStart = movingClips.minOf { fm.startFrame(it.second) }
        val delta = (fm.nearestFrame(newAnchorStartUs) - fm.startFrame(anchor)).coerceAtLeast(-minStart)
        if (delta == 0L && trackShift == 0) return applied(t)

        // Where each moving clip ends up.
        val destinations = movingClips.map { (track, clip) ->
            val dest = if (track.kind == anchorTrack.kind && trackShift != 0) {
                kindTracks.getOrNull(kindTracks.indexOf(track) + trackShift)
                    ?: return rejected("There is no track there for every selected clip. Add a track first.")
            } else track
            Triple(track, dest, fm.shift(clip, delta))
        }
        t.lockedReason(destinations.flatMap { listOf(it.first.id, it.second.id) }.toSet())?.let { return rejected(it) }

        val remaining = t.tracks.associate { tr -> tr.id to tr.clips.filterNot { it.id in moving } }
        val added = destinations.groupBy({ it.second.id }, { it.third })
        for ((trackId, clips) in added) {
            val track = t.track(trackId)!!
            for (c in clips) {
                val clash = remaining[trackId]!!.firstOrNull { it.startUs < c.endUs && c.startUs < it.endUs }
                if (clash != null) return rejected("Can't move there: it would overlap another clip on \"${track.name}\".")
            }
        }
        val tracks = t.tracks.map { tr ->
            val clips = remaining[tr.id]!! + added[tr.id].orEmpty()
            if (clips == tr.clips) tr else tr.copy(clips = clips).sorted()
        }
        return applied(t.copy(tracks = tracks))
    }

    /**
     * Splits clips at [atUs] (TL-10): the selected clips and their linked clips, or, with nothing
     * selected, every clip under that time on unlocked tracks. Right halves get new ids and stay linked
     * to each other.
     */
    fun split(t: Timeline, fm: FrameMath, atUs: Long, clipIds: Collection<String>): EditResult {
        val at = fm.snap(atUs)
        val candidates: List<Pair<Track, Clip>> = if (clipIds.isNotEmpty()) {
            val ids = t.withLinked(clipIds)
            if (ids.isEmpty()) return rejected("The selected clips no longer exist.")
            t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
            t.allClips().filter { it.second.id in ids }.toList()
        } else {
            t.allClips().filter { !it.first.locked }.toList()
        }
        val inside = candidates.filter { (_, c) -> c.startUs < at && at < c.endUs }
        if (inside.isEmpty()) {
            val atEdge = candidates.any { (_, c) -> c.startUs == at || c.endUs == at }
            return rejected(
                when {
                    atEdge -> "The playhead is exactly on a clip edge, so there is nothing to split there."
                    clipIds.isNotEmpty() -> "The playhead is not over the selected clip."
                    t.allClips().any { (tr, c) -> tr.locked && c.covers(at) } -> "Only clips on locked tracks are under the playhead."
                    else -> "There is no clip under the playhead to split."
                },
            )
        }
        val gen = t.ids()
        val newLinks = HashMap<String, String>()
        val replaced = HashMap<String, Pair<Clip, Clip>>()
        for ((_, c) in inside) {
            val leftFrames = fm.frameOf(at) - fm.startFrame(c)
            // Each half keeps the keyframes in its range plus one at the cut, so the motion carries on (KF-06).
            val (leftKeys, rightKeys) = Keyframes.cut(c.keyframes, at - c.startUs)
            // A split text keeps its In on the first half and its Out on the second (TXT-07).
            val (leftAnim, rightAnim) = TextAnimEdits.splitHalves(c.animation)
            // The fade in stays on the first half and the fade out on the second (AUD-03).
            // Each half of a split cue shows all its words again, so measured word times (AI-03) are dropped.
            // A speed ramp (VID-14): the first half keeps it whole (the rest lies past its end, unused), the second starts at the cut.
            val left = c.copy(endUs = at, keyframes = leftKeys, animation = leftAnim, fadeOutUs = 0, wordTimes = null)
            val right = fm.canonicalKeyframes(c.copy(
                fadeInUs = 0,
                wordTimes = null,
                animation = rightAnim,
                id = gen.clip(),
                startUs = at,
                sourceInUs = fm.advanceSource(c, leftFrames),
                linkId = c.linkId?.let { newLinks.getOrPut(it) { gen.link() } },
                keyframes = rightKeys,
                speedCurve = c.speedCurve?.let { SpeedCurves.shifted(it, at - c.startUs) },
                // An effect carries on where the left part stopped: same seed, its time continues (FX-01).
                videoEffect = c.videoEffect?.let { it.copy(timeOffsetUs = it.timeOffsetUs + (at - c.startUs)) },
            ))
            replaced[c.id] = left to right
        }
        val tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.id in replaced }) tr
            else tr.copy(clips = tr.clips.flatMap { c -> replaced[c.id]?.toList() ?: listOf(c) }).sorted()
        }
        return applied(gen.commit(t.copy(tracks = tracks).normalizeLinks()))
    }

    /** Deletes [clipIds] and their linked clips, leaving gaps (TL-12). */
    fun delete(t: Timeline, clipIds: Collection<String>): EditResult {
        val ids = t.withLinked(clipIds)
        if (ids.isEmpty()) return rejected("Select the clips to delete first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val tracks = t.tracks.map { tr -> if (tr.clips.none { it.id in ids }) tr else tr.copy(clips = tr.clips.filterNot { it.id in ids }) }
        return applied(t.copy(tracks = tracks).normalizeLinks(), emptySet())
    }

    /**
     * Deletes [clipIds] and their linked clips, then closes the gaps (TL-12): on each track that lost a
     * clip, later clips move earlier by the length removed before them. Clips linked to a moving clip move
     * with it ([RippleShift]); other tracks do not move.
     */
    fun rippleDelete(t: Timeline, fm: FrameMath, clipIds: Collection<String>): EditResult {
        val ids = t.withLinked(clipIds)
        if (ids.isEmpty()) return rejected("Select the clips to delete first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val shifts = HashMap<String, Long>()
        val tracks = t.tracks.map { tr ->
            val removed = tr.clips.filter { it.id in ids }
            if (removed.isEmpty()) return@map tr
            val gaps = removed.map { fm.startFrame(it) to fm.endFrame(it) }
            val kept = tr.clips.filterNot { it.id in ids }
            for (c in kept) {
                val start = fm.startFrame(c)
                shifts[c.id] = -gaps.filter { it.second <= start }.sumOf { it.second - it.first }
            }
            tr.copy(clips = kept)
        }
        val remaining = t.copy(tracks = tracks).normalizeLinks()
        val all = RippleShift.withLinkedPartners(remaining, shifts) ?: return rejected(RippleShift.UNEVEN)
        return RippleShift.apply(remaining, fm, all, selection = emptySet())
    }

    /** Unlinks [clipIds] from the clips they are linked to (TL-25), so they can be edited on their own. */
    fun unlink(t: Timeline, clipIds: Collection<String>): EditResult {
        val ids = t.withLinked(clipIds)
        if (ids.none { t.clip(it)?.linkId != null }) return rejected("The selected clips are not linked.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        return applied(mapClips(t, ids) { it.copy(linkId = null) })
    }

    /** Links [clipIds] (and anything already linked to them) into one group that edits together (TL-25). */
    fun link(t: Timeline, clipIds: Collection<String>): EditResult {
        val ids = t.withLinked(clipIds)
        if (ids.size < 2) return rejected("Select at least two clips to link.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        val gen = t.ids()
        val link = gen.link()
        return applied(gen.commit(mapClips(t, ids) { it.copy(linkId = link) }))
    }

    internal fun mapClips(t: Timeline, ids: Set<String>, change: (Clip) -> Clip): Timeline =
        t.copy(tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.id in ids }) tr else tr.copy(clips = tr.clips.map { if (it.id in ids) change(it) else it })
        })
}
