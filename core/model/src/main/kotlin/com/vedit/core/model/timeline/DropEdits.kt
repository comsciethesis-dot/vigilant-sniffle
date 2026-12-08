package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/** Where a clip lifted on the timeline (long-press drag, M3 Part C) is dropped. */
sealed interface DropTarget {
    /** Into a gap between tracks: a new track of the clip's kind becomes track number [index] (0 = top). */
    data class NewTrack(val index: Int) : DropTarget

    /** Onto the existing track [trackId], free in time, as a move. */
    data class Row(val trackId: String) : DropTarget

    /** Into the main video track's sequence, before the clip now at place [index] (magnetic insert). */
    data class MainInsert(val index: Int) : DropTarget
}

/**
 * Drag-and-drop on the timeline (owner request, M3 Part C), each one pure edit and so one undo step. The
 * clip's linked clips (its sound) move by the same time and stay on their tracks. Dropping a clip where it
 * already is returns the timeline unchanged, which the editor treats as a cancelled drop.
 */
object DropEdits {
    /** The main track: the lowest video track, which is magnetic. */
    fun mainTrack(t: Timeline): Track? = t.tracks.lastOrNull { it.kind == TrackKind.VIDEO }

    fun drop(t: Timeline, fm: FrameMath, clipId: String, target: DropTarget, startUs: Long): EditResult = when (target) {
        is DropTarget.NewTrack -> toNewTrack(t, fm, clipId, target.index, startUs)
        is DropTarget.Row -> ClipEdits.move(t, fm, listOf(clipId), clipId, startUs, target.trackId).let {
            if (it is EditResult.Applied) EditResult.Applied(it.timeline, setOf(clipId)) else it
        }
        is DropTarget.MainInsert -> insertOnMain(t, fm, clipId, target.index)
    }

    /**
     * Puts [clipId] on a new track of its kind at track place [index] (kept inside its group: layers above,
     * audio below), starting at [startUs]. A clip alone on its track takes its track along instead, so no
     * empty track is left behind. The other tracks shift by one, and so do the layer numbers.
     */
    fun toNewTrack(t: Timeline, fm: FrameMath, clipId: String, index: Int, startUs: Long): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind == ClipKind.SUBTITLE) return rejected("Subtitle cues stay on their subtitle track. Drag the track's header to move it.")
        val track = t.trackOf(clipId)!!
        t.lockedReason(listOf(track.id))?.let { return rejected(it) }
        val groupStart = t.tracks.indexOfFirst { it.kind.isVisual == track.kind.isVisual }
        val groupEnd = t.tracks.indexOfLast { it.kind.isVisual == track.kind.isVisual } + 1
        val at = index.coerceIn(groupStart, groupEnd)
        val gen = t.ids()
        val alone = track.clips.size == 1
        val (newTrack, rest) = if (alone) {
            track to t.tracks.filterNot { it.id == track.id }
        } else {
            val (withNew, fresh) = t.withNewTrack(track.kind, gen)
            fresh to withNew.tracks.filterNot { it.id == fresh.id }.map { if (it.id == track.id) it.copy(clips = it.clips.filterNot { c -> c.id == clipId }) else it }
        }
        val removedAbove = if (alone && t.tracks.indexOf(track) < at) 1 else 0
        val list = rest.toMutableList().apply { add(at - removedAbove, if (alone) newTrack else newTrack.copy(clips = listOf(clip))) }
        val reordered = gen.commit(t.copy(tracks = list))
        return when (val moved = ClipEdits.move(reordered, fm, listOf(clipId), clipId, startUs)) {
            is EditResult.Applied -> EditResult.Applied(if (moved.timeline.tracks == t.tracks) t else moved.timeline, setOf(clipId))
            is EditResult.Rejected -> moved
        }
    }

    /**
     * Magnetic insert on the main track: [clipId] (from the main track or another video track) goes before the
     * clip at place [index] of the main track's other clips, and the main track is laid end to end from its
     * first clip's start, so there are no overlaps and no holes. Every clip that moves takes its linked
     * clips with it. Dropping a main-track clip back at its own place changes nothing.
     */
    fun insertOnMain(t: Timeline, fm: FrameMath, clipId: String, index: Int): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind.trackKind != TrackKind.VIDEO) return rejected("Only video and photo clips go on the main track.")
        val main = mainTrack(t) ?: return rejected("There is no video track.")
        val from = t.trackOf(clipId)!!
        t.lockedReason(setOf(main.id, from.id))?.let { return rejected(it) }
        val onMain = from.id == main.id
        val others = main.clips.filterNot { it.id == clipId }
        val place = index.coerceIn(0, others.size)
        if (onMain && main.clips.indexOfFirst { it.id == clipId } == place) return EditResult.Applied(t, setOf(clipId))
        val order = others.toMutableList().apply { add(place, clip) }
        var pos = (if (onMain) main.clips else others).minOfOrNull { fm.startFrame(it) } ?: fm.startFrame(clip)
        val shifts = HashMap<String, Long>()
        for (c in order) {
            shifts[c.id] = pos - fm.startFrame(c)
            pos += fm.frames(c)
        }
        // The clip joins the main track where it is now; the shifts then lay the track out.
        val joined = if (onMain) t else t.copy(tracks = t.tracks.map {
            when (it.id) {
                from.id -> it.copy(clips = it.clips.filterNot { c -> c.id == clipId })
                main.id -> it.copy(clips = it.clips + clip).sorted()
                else -> it
            }
        })
        val all = RippleShift.withLinkedPartners(joined, shifts) ?: return rejected(LINKED)
        return when (val r = RippleShift.apply(joined, fm, all, setOf(clipId))) {
            is EditResult.Applied -> r
            is EditResult.Rejected -> rejected(if (r.reason.startsWith("Track \"")) r.reason else LINKED)
        }
    }

    private const val LINKED = "Can't insert there: the clips' linked sound would overlap other clips. Unlink the sound first."
}
