package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/** Scene detection's suggestions (VID-13), applied: split a clip at its scene changes, or mark them. Pure. */
object SceneEdits {
    const val SCENE_LABEL = "Scene"

    /** Where clip [clipId] would be split, as timeline frames: the cuts it shows, not at its first frame. */
    fun splitPoints(t: Timeline, fm: FrameMath, clipId: String, cutsSourceUs: List<Long>): List<Long> {
        val clip = t.clip(clipId) ?: return emptyList()
        return SoundSyncEdits.timelineFrames(fm, clip, cutsSourceUs).filter { it > clip.startUs }
    }

    /** Splits clip [clipId] (and its linked sound) at every scene change it shows, one edit. */
    fun split(t: Timeline, fm: FrameMath, clipId: String, cutsSourceUs: List<Long>): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || !clip.isMoving) return rejected("Scenes can only be split in a playing video clip.")
        val points = splitPoints(t, fm, clipId, cutsSourceUs)
        if (points.isEmpty()) return rejected("No scene changes inside this clip.")
        // From the last cut back: the left part keeps the clip's id, so each split finds it again.
        var out = t
        for (at in points.asReversed()) {
            out = when (val r = ClipEdits.split(out, fm, at, listOf(clipId))) {
                is EditResult.Applied -> r.timeline
                is EditResult.Rejected -> return r
            }
        }
        return applied(out)
    }

    /** A "Scene" marker at every scene change clip [clipId] shows, one edit. */
    fun mark(t: Timeline, fm: FrameMath, clipId: String, cutsSourceUs: List<Long>): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        return SoundSyncEdits.markSourceTimes(t, fm, clip, cutsSourceUs, SCENE_LABEL, "No scene changes inside this clip.", "Every scene change already has a marker.")
    }
}
