package com.vedit.core.model.timeline

import com.vedit.core.model.text.anim.TextAnimation

/**
 * Text animations (TXT-07) as pure, undoable edits: a text clip's own animations, or a subtitle track's, which
 * apply to every cue. Nothing here touches keyframes or the look: animations are drawn on top of them.
 */
object TextAnimEdits {
    /** Changes the animations of the text clips [clipIds]. Everything None is stored as no animation. */
    fun setForClips(t: Timeline, clipIds: Collection<String>, change: (TextAnimation) -> TextAnimation): EditResult {
        val ids = clipIds.filter { t.clip(it)?.kind == ClipKind.TEXT }.toSet()
        if (ids.isEmpty()) return rejected("Select a text clip first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, ids) { it.copy(animation = TextAnimation.normalized(change(it.animation ?: TextAnimation()))) })
    }

    /** Changes subtitle track [trackId]'s animations, used by all its cues (TXT-09). */
    fun setForTrack(t: Timeline, trackId: String, change: (TextAnimation) -> TextAnimation): EditResult {
        val track = t.track(trackId) ?: return rejected("That track no longer exists.")
        if (track.kind != TrackKind.SUBTITLE) return rejected("Only subtitle tracks have track-wide animations.")
        if (track.locked) return rejected("Track \"${track.name}\" is locked. Unlock it to edit its clips.")
        return applied(t.replaceTracks(mapOf(trackId to track.copy(animation = TextAnimation.normalized(change(track.animation ?: TextAnimation()))))))
    }

    /**
     * The animations of the two halves of a split text: the first keeps the In, the second the Out, and both
     * keep Loop and Captions.
     */
    fun splitHalves(a: TextAnimation?): Pair<TextAnimation?, TextAnimation?> {
        if (a == null) return null to null
        return TextAnimation.normalized(a.copy(outId = null)) to TextAnimation.normalized(a.copy(inId = null))
    }
}
