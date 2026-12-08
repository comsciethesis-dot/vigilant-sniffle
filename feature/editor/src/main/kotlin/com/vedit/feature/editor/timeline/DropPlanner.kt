package com.vedit.feature.editor.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.DropTarget
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Snapping
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/** Where a lifted clip would land, and the timeline that drop would give. */
data class DropPlan(val target: DropTarget, val startUs: Long, val outcome: DragOutcome)

/**
 * Plans a long-press drag-and-drop (owner request, M3 Part C) from the finger's place. Rows are the tracks'
 * layout before the drag, so the plan doesn't flicker while rows slide apart on screen.
 *
 * - The top and bottom quarter of a row are the gaps above and below it: a drop there makes a new track.
 *   Picture tracks have no gap below the main track (that would make a new main track).
 * - Over the main track, a video or photo clip is inserted magnetically, before the first clip whose
 *   middle is right of the lifted clip's middle.
 * - Over any other row, the clip moves there freely in time, its nearer edge snapping.
 */
object DropPlanner {
    const val GAP_FRACTION = 0.25f

    fun plan(t: Timeline, fm: FrameMath, rows: TrackRows, clipId: String, contentY: Float, wantedStartUs: Long, snap: SnapSettings): DropPlan? {
        val clip = t.clip(clipId) ?: return null
        val moving = t.withLinked(listOf(clipId))
        val snapped = Snapping.snapRange(wantedStartUs.coerceAtLeast(0), clip.durationUs, Snapping.targets(t, snap.playheadUs, moving), snap.thresholdUs, snap.enabled)
        val target = target(t, rows, clipId, contentY, snapped.timeUs + clip.durationUs / 2) ?: return null
        val result = DropEdits.drop(t, fm, clipId, target, snapped.timeUs)
        return DropPlan(target, snapped.timeUs, DragOutcome(result, snapped.target.takeIf { target !is DropTarget.MainInsert }))
    }

    fun target(t: Timeline, rows: TrackRows, clipId: String, contentY: Float, centerUs: Long): DropTarget? {
        val clip = t.clip(clipId) ?: return null
        val from = t.trackOf(clipId) ?: return null
        val visual = from.kind.isVisual
        val group = t.tracks.indices.filter { t.tracks[it].kind.isVisual == visual }
        val main = DropEdits.mainTrack(t)
        val firstGap = group.first()
        val lastGap = if (visual && main != null) t.tracks.indexOf(main) else group.last() + 1
        val top = rows.row(t.tracks[group.first()].id) ?: return null
        val bottom = rows.row(t.tracks[group.last()].id) ?: return null
        if (contentY < top.top) return DropTarget.NewTrack(firstGap)
        if (contentY >= bottom.bottom && !visual) return DropTarget.NewTrack(lastGap)
        val y = contentY.coerceAtMost(bottom.bottom - 1f)
        val index = group.firstOrNull { i -> rows.row(t.tracks[i].id)!!.let { y >= it.top && y < it.bottom } } ?: return null
        val row = rows.row(t.tracks[index].id)!!
        val f = (y - row.top) / row.height
        if (f < GAP_FRACTION && index in firstGap..lastGap) return DropTarget.NewTrack(index)
        if (f > 1 - GAP_FRACTION && index + 1 <= lastGap) return DropTarget.NewTrack(index + 1)
        val track = t.tracks[index]
        if (track.id == main?.id && clip.kind.trackKind == TrackKind.VIDEO) {
            val others = track.clips.filterNot { it.id == clipId }
            return DropTarget.MainInsert(others.count { it.startUs + it.durationUs / 2 < centerUs })
        }
        return DropTarget.Row(track.id)
    }

    /** True when [plan] leaves the timeline as it was: the clip is back where it started, so the drop cancels. */
    fun cancels(t: Timeline, plan: DropPlan?): Boolean =
        plan == null || (plan.outcome.result as? EditResult.Applied)?.timeline?.tracks == t.tracks
}
