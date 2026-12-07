package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/** One clip that a relink had to change: shortened to [newEndUs], or removed when [newEndUs] is null. */
data class RelinkChange(
    val clipId: String,
    val trackName: String,
    val startUs: Long,
    val oldEndUs: Long,
    val newEndUs: Long?,
)

/** The edit a relink needs, and the clips it changed, for the owner's message. */
data class RelinkConform(val result: EditResult, val changes: List<RelinkChange>)

/**
 * Clips after their media was relinked to a file of another length (MED-10). The new file is what the
 * project now reads, so every clip made from it must stay inside it: a clip that would read past the
 * new end is shortened to the whole frames that still fit, and a clip that starts past the new end is
 * removed. Locked tracks are changed too, because the file itself changed. Clips that still fit only
 * record the new length, so they can later be trimmed out to it.
 *
 * The caller applies [RelinkConform.result] as one undoable timeline edit, so Undo restores the old
 * clip lengths.
 */
object RelinkEdits {
    fun conformToSource(t: Timeline, fm: FrameMath, mediaId: String, newDurationUs: Long?): RelinkConform {
        val changes = mutableListOf<RelinkChange>()
        val tracks = t.tracks.map { track ->
            if (track.clips.none { it.mediaId == mediaId && it.sourceDurationUs != null }) return@map track
            track.copy(clips = track.clips.mapNotNull { c ->
                if (c.mediaId != mediaId || c.sourceDurationUs == null || newDurationUs == null) return@mapNotNull c
                val updated = c.copy(sourceDurationUs = newDurationUs)
                val maxFrames = fm.maxFramesFrom(updated) ?: return@mapNotNull updated
                when {
                    fm.frames(c) <= maxFrames -> updated
                    maxFrames >= 1 -> {
                        val end = fm.timeOf(fm.startFrame(c) + maxFrames)
                        changes += RelinkChange(c.id, track.name, c.startUs, c.endUs, end)
                        updated.copy(endUs = end)
                    }
                    else -> {
                        changes += RelinkChange(c.id, track.name, c.startUs, c.endUs, null)
                        null
                    }
                }
            })
        }
        val next = t.copy(tracks = tracks).normalizeLinks()
        return RelinkConform(applied(next), changes.sortedWith(compareBy({ it.startUs }, { it.trackName })))
    }
}
