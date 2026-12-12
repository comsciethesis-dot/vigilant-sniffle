package com.vedit.core.model.timeline

/** Track edits (TL-02, TL-03, TL-04, TL-07 groups). All are pure and undoable. */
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
        return applied(t.copy(tracks = t.tracks.filterNot { it.id == trackId }).normalizeLinks().normalizeGroups())
    }

    /**
     * Groups track [trackId] with [otherId] (TL-07): it joins the other's group, or both start a new one. Grouped
     * tracks lock, hide, mute and solo together (each as far as its kind allows); their clips are unchanged.
     */
    fun group(t: Timeline, trackId: String, otherId: String): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val other = t.track(otherId) ?: return rejected("That track no longer exists.")
        if (track.id == other.id) return rejected("Pick another track to group with.")
        if (track.groupId != null && track.groupId == other.groupId) return rejected("They are already in the same group.")
        val gen = t.ids()
        val id = other.groupId ?: track.groupId ?: gen.group()
        val joining = if (track.groupId != null && other.groupId == null) setOf(other.id) else setOf(track.id, other.id)
        val oldGroup = if (other.groupId != null) track.groupId else null
        // Joining another group brings the track's whole old group along.
        val moved = t.tracks.filter { it.id in joining || (oldGroup != null && it.groupId == oldGroup) }
        return applied(gen.commit(t.replaceTracks(moved.associate { it.id to it.copy(groupId = id) })))
    }

    /** Takes track [trackId] out of its group; a group left with one track ends. */
    fun ungroup(t: Timeline, trackId: String): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.groupId == null) return rejected("\"${track.name}\" is not in a group.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(groupId = null))).normalizeGroups())
    }

    /** The tracks in [track]'s group (just [track] when it has none), in timeline order. */
    fun groupOf(t: Timeline, track: Track): List<Track> =
        track.groupId?.let { g -> t.tracks.filter { it.groupId == g } } ?: listOf(track)

    /** Group names for the headers: "Group 1", "Group 2"… in the order the groups first appear. */
    fun groupNames(t: Timeline): Map<String, String> =
        t.tracks.mapNotNull { it.groupId }.distinct().mapIndexed { i, g -> g to "Group ${i + 1}" }.toMap()

    fun rename(t: Timeline, trackId: String, name: String): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return rejected("Enter a track name.")
        if (clean.length > MAX_NAME_LENGTH) return rejected("Track names can be at most $MAX_NAME_LENGTH characters.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(name = clean))))
    }

    /**
     * Moves a track one place up or down. Video, text and subtitle tracks move among each other (their
     * order is the layer order, M3 Part B2); audio tracks among audio tracks.
     */
    fun move(t: Timeline, trackId: String, up: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val index = t.tracks.indexOf(track)
        val neighbourIndex = if (up) index - 1 else index + 1
        val neighbour = t.tracks.getOrNull(neighbourIndex)
        if (neighbour == null || neighbour.kind.isVisual != track.kind.isVisual) {
            val what = if (track.kind.isVisual) "layer (video, photo or text track)" else "audio track"
            return rejected(if (up) "\"${track.name}\" is already the top $what." else "\"${track.name}\" is already the bottom $what.")
        }
        val list = t.tracks.toMutableList()
        list[index] = neighbour
        list[neighbourIndex] = track
        return applied(t.copy(tracks = list))
    }

    /**
     * Moves a track to place [groupIndex] within its group (video, text and subtitle tracks, which are the
     * layers, or audio tracks), as dragging its header does: one edit, so one undo step. A place past
     * either end of the group is clamped to it, so a drag never crosses into the other group.
     */
    fun moveTo(t: Timeline, trackId: String, groupIndex: Int): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val group = t.tracks.filter { it.kind.isVisual == track.kind.isVisual }
        val target = groupIndex.coerceIn(0, group.lastIndex)
        if (group.indexOf(track) == target) return rejected("\"${track.name}\" is already there.")
        val reordered = (group - track).toMutableList().apply { add(target, track) }
        // The groups keep their places: layers above, audio below.
        val first = t.tracks.indexOfFirst { it.kind.isVisual == track.kind.isVisual }
        val list = t.tracks.toMutableList()
        for (i in reordered.indices) list[first + i] = reordered[i]
        return applied(t.copy(tracks = list))
    }

    fun setLocked(t: Timeline, trackId: String, locked: Boolean): EditResult = setFlag(t, trackId, { true }) { it.copy(locked = locked) }

    fun setHidden(t: Timeline, trackId: String, hidden: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (!track.kind.isVisual) return rejected("Only video, text and subtitle tracks can be hidden; mute audio tracks instead.")
        return setFlag(t, trackId, { it.kind.isVisual }) { it.copy(hidden = hidden) }
    }

    /**
     * Mutes an audio track (TL-04), or a video track's clip sound (TL-05: the main track's speaker button,
     * CapCut's "Mute clip audio"): the sound linked to its clips is silent. Text and subtitle tracks have no sound.
     */
    fun setMuted(t: Timeline, trackId: String, muted: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind.isText) return rejected("Text and subtitle tracks have no sound to mute.")
        return setFlag(t, trackId, { !it.kind.isText }) { it.copy(muted = muted) }
    }

    /** Solo (TL-05): while any audio track is soloed, only soloed audio tracks are heard; a muted one stays silent. */
    fun setSolo(t: Timeline, trackId: String, solo: Boolean): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind != TrackKind.AUDIO) return rejected("Only audio tracks can be soloed.")
        return setFlag(t, trackId, { it.kind == TrackKind.AUDIO }) { it.copy(solo = solo) }
    }

    /** Changes [trackId], and the tracks of its group that [applies] to (TL-07). */
    private fun setFlag(t: Timeline, trackId: String, applies: (Track) -> Boolean, change: (Track) -> Track): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        val members = groupOf(t, track).filter { it.id == trackId || applies(it) }
        return applied(t.replaceTracks(members.associate { it.id to change(it) }))
    }
}
