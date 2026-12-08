package com.vedit.feature.editor.timeline

import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import com.vedit.core.model.timeline.KeyframeEdits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** KF-06: a selected clip's diamond dragged along the timeline; it lands on the nearest frame inside the clip. */
internal suspend fun AwaitPointerEventScope.keyframeDrag(down: PointerInputChange, e: GestureEnv, hit: Hit.OnKeyframe, input: TimelineInput) {
    val clip = e.timeline.clip(hit.clipId) ?: return waitForRelease()
    var last: ActiveDrag? = null
    val completed = drag(down.id) { change ->
        change.consume()
        val toUs = clip.startUs + hit.offsetUs + e.axis.durationOf(change.position.x - down.position.x)
        val outcome = DragOutcome(KeyframeEdits.move(e.timeline, e.fm, hit.clipId, hit.offsetUs, toUs), null)
        last = ActiveDrag.Keyframe(hit.clipId, hit.offsetUs, toUs, outcome).also(input::preview)
    }
    input.preview(null)
    if (completed) last?.let(input::commit)
}

/**
 * Long-press drag-and-drop (owner request, M3 Part C). The clip lifts and follows the finger; [DropPlanner]
 * says where it would land, and the timeline shows that drop live: rows open a gap, main-track clips step
 * aside. A tick marks every change of drop place. Near an edge the timeline scrolls by itself. Released
 * where it started, nothing changes; released without moving at all, it toggles the clip's selection
 * (multi-select, TL-16). The drop is one edit, so one undo step.
 */
internal suspend fun AwaitPointerEventScope.liftDrag(down: PointerInputChange, env: () -> GestureEnv, clipId: String, input: TimelineInput, scope: CoroutineScope) {
    val start = env()
    val clip = start.timeline.clip(clipId)
    val track = start.timeline.trackOf(clipId)
    val row = track?.let { start.rows.row(it.id) }
    if (clip == null || track == null || row == null) return waitForRelease()
    input.longPressFeedback()
    val grabUs = start.axis.time(down.position.x) - clip.startUs
    val grabX = down.position.x - start.axis.x(clip.startUs)
    val grabY = down.position.y - start.rulerHeight + start.scrollY - row.top
    var finger = down.position
    var moved = false
    var lift = ActiveDrag.Lift(clipId, track.id, finger.x, finger.y, grabX, grabY, null)
    fun update() {
        val e = env()
        val plan = if (!moved) null else DropPlanner.plan(
            start.timeline, e.fm, start.rows, clipId, finger.y - e.rulerHeight + e.scrollY, e.axis.time(finger.x) - grabUs, e.snap,
        )
        if (plan?.target != lift.plan?.target) input.dropTick()
        lift = lift.copy(fingerX = finger.x, fingerY = finger.y, plan = plan)
        input.preview(lift)
    }
    update()
    var scrolled = false
    // Each direction scrolls only once the finger has been out of its edge zones, so a clip lifted near an
    // edge doesn't start the timeline moving by itself.
    var armedX = false
    var armedY = false
    val scroller = scope.launch {
        while (isActive) {
            withFrameNanos { }
            if (!moved) continue
            val e = env()
            val edge = EDGE_DP * e.dp
            val step = STEP_DP * e.dp
            val sx = edgeSpeed(finger.x, 0f, e.width, edge)
            val sy = edgeSpeed(finger.y, e.rulerHeight, e.height, edge)
            if (sx == 0f) armedX = true
            if (sy == 0f) armedY = true
            val dx = if (armedX) sx * step else 0f
            val dy = if (armedY) sy * step else 0f
            if (dx != 0f) input.scrub(e.axis.playheadUs + e.axis.durationOf(dx))
            val y = (e.scrollY + dy).coerceIn(0f, e.maxScrollY)
            if (y != e.scrollY) input.scrollTo(y)
            if (dx != 0f || y != e.scrollY) { scrolled = true; update() }
        }
    }
    val completed = try {
        drag(down.id) { change ->
            change.consume()
            finger = change.position
            if (!moved && (finger - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
            update()
        }
    } finally {
        scroller.cancel()
    }
    val plan = lift.plan
    // Commit before clearing the preview, so the timeline goes straight from the preview to the result.
    if (completed && moved && !DropPlanner.cancels(start.timeline, plan)) input.commit(lift)
    input.preview(null)
    if (!moved) input.toggleClip(clipId)
    if (scrolled) input.settle()
}

/** -1..1: how far into the edge zone [v] is, toward [min] (negative) or [max] (positive); 0 outside it. */
private fun edgeSpeed(v: Float, min: Float, max: Float, edge: Float): Float = when {
    max - min < edge * 3 -> 0f
    v < min + edge -> -((min + edge - v) / edge).coerceIn(0f, 1f)
    v > max - edge -> ((v - (max - edge)) / edge).coerceIn(0f, 1f)
    else -> 0f
}

private const val EDGE_DP = 32f
private const val STEP_DP = 10f
