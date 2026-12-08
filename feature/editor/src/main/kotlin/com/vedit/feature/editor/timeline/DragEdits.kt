package com.vedit.feature.editor.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.ClipEdge
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Snapping
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrimEdits
import com.vedit.feature.editor.EditorViewModel

/** A drag's would-be result while the finger is down, and what it snapped to. */
data class DragOutcome(val result: EditResult, val snappedTo: Snapping.Target?)

/** How far, in microseconds, snapping reaches at the current zoom. */
data class SnapSettings(val enabled: Boolean, val thresholdUs: Long, val playheadUs: Long)

/**
 * Turns a drag on the timeline into one of the model's pure edits (TL-09 move, TL-11 trim) with
 * snapping (TL-19). The same function previews the drag on every move and commits it on release, so
 * what is shown while dragging is exactly what is applied.
 */
object DragEdits {

    /**
     * Moves [selection] (plus [anchorId] and linked clips) by [deltaUs], anchored on [anchorId], onto
     * [targetTrackId] (null keeps the track). The anchor's nearer edge snaps.
     */
    fun move(
        t: Timeline,
        fm: FrameMath,
        selection: Set<String>,
        anchorId: String,
        deltaUs: Long,
        targetTrackId: String?,
        snap: SnapSettings,
    ): DragOutcome {
        val anchor = t.clip(anchorId) ?: return DragOutcome(EditResult.Rejected("That clip no longer exists."), null)
        val moving = t.withLinked(selection + anchorId)
        val targets = Snapping.targets(t, snap.playheadUs, moving)
        val snapped = Snapping.snapRange(anchor.startUs + deltaUs, anchor.durationUs, targets, snap.thresholdUs, snap.enabled)
        val track = t.trackOf(anchorId)
        val target = targetTrackId?.let { t.track(it) }?.takeIf { it.kind == track?.kind }?.id
        return DragOutcome(ClipEdits.move(t, fm, selection + anchorId, anchorId, snapped.timeUs, target), snapped.target)
    }

    /** Moves [edge] of [clipId] (and linked clips) by [deltaUs]; the moving edge snaps. */
    fun trim(
        t: Timeline,
        fm: FrameMath,
        clipId: String,
        edge: ClipEdge,
        deltaUs: Long,
        ripple: Boolean,
        snap: SnapSettings,
    ): DragOutcome {
        val clip = t.clip(clipId) ?: return DragOutcome(EditResult.Rejected("That clip no longer exists."), null)
        val targets = Snapping.targets(t, snap.playheadUs, t.withLinked(listOf(clipId)))
        val from = if (edge == ClipEdge.HEAD) clip.startUs else clip.endUs
        val snapped = Snapping.snapPoint(from + deltaUs, targets, snap.thresholdUs, snap.enabled)
        return DragOutcome(TrimEdits.trim(t, fm, clipId, edge, snapped.timeUs, ripple), snapped.target)
    }
}

/** Applies a finished drag as one edit (one undo step), recomputed from the current timeline. */
fun EditorViewModel.commitDrag(drag: ActiveDrag) = edit { t, fm ->
    when (drag) {
        is ActiveDrag.Move -> DragEdits.move(t, fm, drag.selection, drag.anchorId, drag.deltaUs, drag.targetTrackId, drag.snap).result
        is ActiveDrag.Trim -> DragEdits.trim(t, fm, drag.clipId, drag.edge, drag.deltaUs, drag.ripple, drag.snap).result
        is ActiveDrag.Keyframe -> KeyframeEdits.move(t, fm, drag.clipId, drag.offsetUs, drag.toUs)
        is ActiveDrag.Lift -> drag.plan?.let { DropEdits.drop(t, fm, drag.clipId, it.target, it.startUs) } ?: EditResult.Applied(t)
    }
}
