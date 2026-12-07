package com.vedit.core.model.timeline

/** Track edits (TL-02, TL-03, TL-04). All are pure and undoable. */
object TrackEdits {
    const val MAX_NAME_LENGTH = 40

    fun add(t: Timeline, kind: TrackKind): EditResult {
        val gen = t.ids()
        val (withTrack, _) = t.withNewTrack(kind, gen)
        return applied(gen.commit(withTrack))
    }

    /** Deletes a track and its clips. Clips linked to them on other tracks become unlinked. */
    fun delete(t: Timeline, trackId: String): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it before deleting it.")
        return applied(t.copy(tracks = t.tracks.filterNot { it.id == trackId }).normalizeLinks())
    }

    fun rename(t: Timeline, trackId: String, name: String): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return rejected("Enter a track name.")
        if (clean.length > MAX_NAME_LENGTH) return rejected("Track names can be at most $MAX_NAME_LENGTH characters.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(name = clean))))
    }

    /** Moves a track one place up or down among tracks of the same kind. */
    fun move(t: Timeline, trackId: String, up: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val index = t.tracks.indexOf(track)
        val neighbourIndex = if (up) index - 1 else index + 1
        val neighbour = t.tracks.getOrNull(neighbourIndex)
        if (neighbour == null || neighbour.kind != track.kind) {
            val kind = if (track.kind == TrackKind.VIDEO) "video" else "audio"
            return rejected(if (up) "\"${track.name}\" is already the top $kind track." else "\"${track.name}\" is already the bottom $kind track.")
        }
        val list = t.tracks.toMutableList()
        list[index] = neighbour
        list[neighbourIndex] = track
        return applied(t.copy(tracks = list))
    }

    fun setLocked(t: Timeline, trackId: String, locked: Boolean): EditResult = setFlag(t, trackId) { it.copy(locked = locked) }

    fun setHidden(t: Timeline, trackId: String, hidden: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind != TrackKind.VIDEO) return rejected("Only video tracks can be hidden; mute audio tracks instead.")
        return setFlag(t, trackId) { it.copy(hidden = hidden) }
    }

    fun setMuted(t: Timeline, trackId: String, muted: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind != TrackKind.AUDIO) return rejected("Only audio tracks can be muted; hide video tracks instead.")
        return setFlag(t, trackId) { it.copy(muted = muted) }
    }

    private fun setFlag(t: Timeline, trackId: String, change: (Track) -> Track): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        return applied(t.replaceTracks(mapOf(trackId to change(track))))
    }
}
