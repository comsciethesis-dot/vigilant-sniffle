package com.vedit.core.model.timeline

/** The four layer moves (M3 Part B2, CapCut-style "Layer"). */
enum class LayerMove(val label: String) {
    FORWARD("Bring forward"), BACKWARD("Send backward"), TO_FRONT("Bring to front"), TO_BACK("Send to back"),
}

/**
 * Layer order for pictures and text (M3 Part B2). Video, text and subtitle tracks are stacked in track
 * order, top first, so a clip's layer is its track's place among the visual tracks. A layer move takes a
 * video, photo or text clip to the visual track above or below (or the top or bottom one):
 *
 * - onto that track if it is of the clip's kind, unlocked, and free for the clip's whole length;
 * - otherwise onto a new track of the clip's kind placed just beyond it, so the clip passes it;
 * - if the clip is alone on its track, the whole track moves instead, so no empty track is left behind.
 *
 * Clips never overlap, linked clips keep their link (their sound stays where it is), and every move is one
 * pure edit, so one undo step. Subtitle cues keep their track; their track is reordered by its header.
 */
object LayerEdits {
    fun move(t: Timeline, clipId: String, move: LayerMove): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind == ClipKind.AUDIO || clip.kind == ClipKind.SUBTITLE) {
            return rejected("Only video, photo and text clips have a layer. Move subtitle tracks by dragging their header.")
        }
        val track = t.trackOf(clipId)!!
        t.lockedReason(listOf(track.id))?.let { return rejected(it) }
        val visual = t.tracks.filter { it.kind.isVisual }
        val at = visual.indexOf(track)
        val towardsFront = move == LayerMove.FORWARD || move == LayerMove.TO_FRONT
        // The visual track the clip has to get past: the next one, or the last one in that direction.
        val pastIndex = when (move) {
            LayerMove.FORWARD -> at - 1
            LayerMove.BACKWARD -> at + 1
            LayerMove.TO_FRONT -> if (at == 0) -1 else 0
            LayerMove.TO_BACK -> if (at == visual.lastIndex) -1 else visual.lastIndex
        }
        val past = visual.getOrNull(pastIndex)
            ?: return rejected(if (towardsFront) "This clip is already in front of every other layer." else "This clip is already behind every other layer.")
        // Onto the neighbouring track only when it is adjacent and of the same kind; landing there is
        // one step, since the clips on it don't overlap this one in time.
        val adjacent = pastIndex == at - 1 || pastIndex == at + 1
        if (adjacent && past.kind == track.kind && !past.locked && past.overlapping(clip.startUs, clip.endUs) == null) {
            val single = t.tracks.map { tr ->
                when (tr.id) {
                    track.id -> tr.copy(clips = tr.clips.filterNot { it.id == clipId })
                    past.id -> tr.copy(clips = tr.clips + clip).sorted()
                    else -> tr
                }
            }
            return applied(t.copy(tracks = single), setOf(clipId))
        }
        val alone = track.clips.size == 1
        val gen = t.ids()
        val (withTrack, moved) = if (alone) {
            t.copy(tracks = t.tracks.filterNot { it.id == track.id }) to track
        } else {
            val (withNew, fresh) = t.withNewTrack(track.kind, gen)
            withNew.copy(tracks = withNew.tracks.filterNot { it.id == fresh.id }) to fresh
        }
        // Insert beyond [past]: before it when going to the front, after it when going to the back.
        val list = withTrack.tracks.toMutableList()
        val pastAt = list.indexOfFirst { it.id == past.id }
        val newTrack = if (alone) moved else moved.copy(clips = listOf(clip))
        list.add(if (towardsFront) pastAt else pastAt + 1, newTrack)
        val result = list.map { tr -> if (!alone && tr.id == track.id) tr.copy(clips = tr.clips.filterNot { it.id == clipId }) else tr }
        return applied(gen.commit(withTrack.copy(tracks = result)), setOf(clipId))
    }
}
