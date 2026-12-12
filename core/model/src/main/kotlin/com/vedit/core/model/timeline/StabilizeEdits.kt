package com.vedit.core.model.timeline

import com.vedit.core.model.visual.Stabilization

/** Stabilization (VID-16) on and off, one undo step each. Pure. */
object StabilizeEdits {
    fun set(t: Timeline, clipId: String, s: Stabilization): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || !clip.isMoving) return rejected("Only a playing video clip can be stabilized.")
        if (!s.isValid) return rejected("The stabilization data is not usable.")
        t.lockedReason(setOf(t.trackOf(clipId)!!.id))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(stabilization = s) })
    }

    fun remove(t: Timeline, clipId: String): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.stabilization == null) return rejected("This clip is not stabilized.")
        t.lockedReason(setOf(t.trackOf(clipId)!!.id))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(stabilization = null) })
    }
}
