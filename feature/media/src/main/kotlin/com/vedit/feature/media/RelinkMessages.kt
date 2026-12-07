package com.vedit.feature.media

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.RelinkChange

/** Tells the owner which clips a relink to a shorter file changed (MED-10). */
object RelinkMessages {
    /** Empty when nothing changed; otherwise a sentence that starts with a space, naming each clip. */
    fun describe(changes: List<RelinkChange>, fm: FrameMath): String {
        if (changes.isEmpty()) return ""
        val shown = changes.take(MAX_LISTED).joinToString("; ") { c ->
            val where = "${c.trackName} at ${fm.timecode(c.startUs)}"
            val end = c.newEndUs
            if (end == null) "$where removed (it started after the new file ends)"
            else "$where now ends at ${fm.timecode(end)} instead of ${fm.timecode(c.oldEndUs)}"
        }
        val more = if (changes.size > MAX_LISTED) "; and ${changes.size - MAX_LISTED} more" else ""
        val count = if (changes.size == 1) "1 clip was" else "${changes.size} clips were"
        return " The new file is shorter, so $count changed to fit: $shown$more. Undo in the editor restores them."
    }

    private const val MAX_LISTED = 6
}
