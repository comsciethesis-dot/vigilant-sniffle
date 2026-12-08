package com.vedit.core.model.timeline

import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect

/**
 * Edits of how visual clips are drawn (VID-02..VID-08): transform, crop, flip, opacity, fit, background
 * and blend. They change only the selected video and photo clips (linked sound has no picture) and
 * refuse locked tracks. Each call is one undo step, so a whole on-preview gesture is committed once.
 */
object VisualEdits {
    /** Applies [change] to the visual properties of every video or photo clip in [clipIds]. */
    fun setVisual(t: Timeline, clipIds: Collection<String>, change: (ClipVisual) -> ClipVisual): EditResult {
        val ids = visualIds(t, clipIds)
        if (ids.isEmpty()) return rejected("Select a video, photo or text clip first.")
        t.lockedReason(t.trackIdsOf(ids))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, ids) { it.copy(visual = change(it.visual).clamped()) })
    }

    /** Sets the visual properties of one clip to exactly [visual] (an on-preview gesture's end result). */
    fun replaceVisual(t: Timeline, clipId: String, visual: ClipVisual): EditResult = setVisual(t, listOf(clipId)) { visual }

    /** Rotate 90° clockwise, keeping the rest of the transform. */
    fun rotate90(t: Timeline, clipIds: Collection<String>): EditResult =
        setVisual(t, clipIds) { it.copy(rotation = ClipVisual.normalizedRotation(Math.floor(it.rotation / 90.0 + 1e-9) * 90.0 + 90.0)) }

    /** Position, scale and rotation back to the defaults; crop, flip, opacity and the rest stay. */
    fun resetTransform(t: Timeline, clipIds: Collection<String>): EditResult =
        setVisual(t, clipIds) { it.copy(x = 0.0, y = 0.0, scale = 1.0, rotation = 0.0) }

    /** [clipId] shown uncropped, in its look and in every keyframe (the preview while the Crop level is open). */
    fun uncropped(t: Timeline, clipId: String): Timeline = ClipEdits.mapClips(t, setOf(clipId)) { c ->
        c.copy(visual = c.visual.copy(crop = CropRect.FULL), keyframes = c.keyframes.map { it.copy(values = it.values.copy(crop = CropRect.FULL)) })
    }

    /** The video, photo and text clips among [clipIds] (linked sound and subtitle cues are left out: cues are placed by their track). */
    fun visualIds(t: Timeline, clipIds: Collection<String>): Set<String> =
        clipIds.filter { t.clip(it)?.kind?.let { k -> k.trackKind == TrackKind.VIDEO || k == ClipKind.TEXT } == true }.toSet()
}
