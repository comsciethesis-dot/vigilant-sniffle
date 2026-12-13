package com.vedit.core.model.timeline

/**
 * Pose effects (FX-16): a moving video clip gets its tracked body points ([Clip.pose]). Only the clip changes, not its
 * linked sound or its picture; undo takes the pose off again.
 */
object PoseEdits {
    fun attach(t: Timeline, clipId: String, pose: PoseRef): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return rejected("Arm and leg effects work on moving video clips.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { it.copy(pose = pose) }, setOf(clipId))
    }
}
