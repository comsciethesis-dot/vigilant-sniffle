package com.vedit.feature.editor.timeline

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.ClipEdge
import com.vedit.core.model.timeline.Timeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A move or trim in progress, with its would-be result. */
sealed interface ActiveDrag {
    val outcome: DragOutcome

    data class Move(
        val anchorId: String,
        val selection: Set<String>,
        val deltaUs: Long,
        val targetTrackId: String?,
        val snap: SnapSettings,
        override val outcome: DragOutcome,
    ) : ActiveDrag

    data class Trim(
        val clipId: String,
        val edge: ClipEdge,
        val deltaUs: Long,
        val ripple: Boolean,
        val snap: SnapSettings,
        override val outcome: DragOutcome,
    ) : ActiveDrag
}

/** What the gestures need to know at the moment a touch starts. Pixels throughout. */
data class GestureEnv(
    val timeline: Timeline,
    val fm: FrameMath,
    val axis: TimeAxis,
    val rows: TrackRows,
    val rulerHeight: Float,
    val scrollY: Float,
    val maxScrollY: Float,
    val selection: Set<String>,
    val snapping: Boolean,
    val ripple: Boolean,
    val dpPerSecond: Double,
    val dp: Float,
) {
    val snap: SnapSettings get() = SnapSettings(snapping, axis.durationOf(SNAP_DP * dp), axis.playheadUs)

    fun hitTester() = TimelineHitTester(timeline, axis, rows, rulerHeight, scrollY, HANDLE_DP * dp, MARKER_SLOP_DP * dp)

    private companion object {
        const val SNAP_DP = 12f
        const val HANDLE_DP = 24f
        const val MARKER_SLOP_DP = 20f
    }
}

/** What the timeline does in response to touches. */
interface TimelineInput {
    fun tapClip(clipId: String)
    fun toggleClip(clipId: String)
    fun tapEmpty()
    fun tapMarker(markerId: String)
    fun tapRuler(timeUs: Long)
    fun scrub(playheadUs: Long)
    fun settle()
    fun zoom(dpPerSecond: Double)
    fun scrollTo(scrollY: Float)
    fun preview(drag: ActiveDrag?)
    fun commit(drag: ActiveDrag)
    fun longPressFeedback()
}

private enum class Gesture { TAP, LONG_PRESS, DRAG, PINCH }

/**
 * Timeline touch handling (TL-16, TL-17, TL-18, TL-09, TL-11): tap selects, long-press adds to the
 * selection, dragging a selected clip moves it, dragging a handle trims, dragging anywhere else scrolls
 * (and flings) the timeline under the fixed playhead, and pinching zooms.
 */
fun Modifier.timelineGestures(env: () -> GestureEnv, input: TimelineInput, scope: CoroutineScope, decay: DecayAnimationSpec<Float>): Modifier =
    pointerInput(input) {
        var fling: Job? = null
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            fling?.cancel()
            val e = env()
            val hit = e.hitTester().hit(down.position.x, down.position.y, e.selection)
            when (classify(down)) {
                Gesture.TAP -> when (hit) {
                    is Hit.OnClip -> input.tapClip(hit.clipId)
                    is Hit.OnMarker -> input.tapMarker(hit.markerId)
                    Hit.OnRuler -> input.tapRuler(e.axis.time(down.position.x))
                    is Hit.OnTrack, Hit.Nothing -> input.tapEmpty()
                }
                Gesture.LONG_PRESS -> {
                    if (hit is Hit.OnClip) {
                        input.longPressFeedback()
                        input.toggleClip(hit.clipId)
                        val nowSelected = hit.clipId !in e.selection
                        if (nowSelected) moveDrag(down, e, hit.clipId, e.selection + hit.clipId, input) else waitForRelease()
                    } else {
                        waitForRelease()
                    }
                }
                Gesture.DRAG -> when {
                    hit is Hit.OnClip && hit.zone != ClipZone.BODY ->
                        trimDrag(down, e, hit.clipId, if (hit.zone == ClipZone.HEAD) ClipEdge.HEAD else ClipEdge.TAIL, input)
                    hit is Hit.OnClip && hit.clipId in e.selection -> moveDrag(down, e, hit.clipId, e.selection, input)
                    else -> {
                        val (endPlayhead, velocity) = scrollDrag(down, e, input)
                        if (abs(velocity) > MIN_FLING_PX_PER_S) {
                            fling = scope.launch {
                                AnimationState(0f, velocity).animateDecay(decay) { input.scrub(endPlayhead - e.axis.durationOf(value)) }
                                input.settle()
                            }
                        } else {
                            input.settle()
                        }
                    }
                }
                Gesture.PINCH -> pinch(e, input)
            }
        }
    }

private const val MIN_FLING_PX_PER_S = 300f

private suspend fun AwaitPointerEventScope.classify(down: PointerInputChange): Gesture =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        var result: Gesture? = null
        while (result == null) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) {
                result = Gesture.PINCH
            } else {
                val c = event.changes.firstOrNull { it.id == down.id }
                result = when {
                    c == null || !c.pressed -> Gesture.TAP
                    (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> Gesture.DRAG
                    else -> null
                }
            }
        }
        result
    } ?: Gesture.LONG_PRESS

private suspend fun AwaitPointerEventScope.waitForRelease() {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) return
    }
}

/** Scrolls horizontally (moving the playhead) and vertically. Returns the final playhead and x velocity. */
private suspend fun AwaitPointerEventScope.scrollDrag(down: PointerInputChange, e: GestureEnv, input: TimelineInput): Pair<Long, Float> {
    val tracker = VelocityTracker()
    tracker.addPosition(down.uptimeMillis, down.position)
    var playhead = e.axis.playheadUs
    drag(down.id) { change ->
        change.consume()
        tracker.addPosition(change.uptimeMillis, change.position)
        val d = change.position - down.position
        playhead = e.axis.playheadUs - e.axis.durationOf(d.x)
        input.scrub(playhead)
        input.scrollTo((e.scrollY - d.y).coerceIn(0f, e.maxScrollY))
    }
    return playhead to tracker.calculateVelocity().x
}

private suspend fun AwaitPointerEventScope.moveDrag(down: PointerInputChange, e: GestureEnv, anchorId: String, selection: Set<String>, input: TimelineInput) {
    var last: ActiveDrag? = null
    val completed = drag(down.id) { change ->
        change.consume()
        val delta = e.axis.durationOf(change.position.x - down.position.x)
        val row = e.rows.rowAt(change.position.y - e.rulerHeight + e.scrollY)
        val snap = e.snap
        val outcome = DragEdits.move(e.timeline, e.fm, selection, anchorId, delta, row?.trackId, snap)
        last = ActiveDrag.Move(anchorId, selection, delta, row?.trackId, snap, outcome).also(input::preview)
    }
    input.preview(null)
    if (completed) last?.let(input::commit)
}

private suspend fun AwaitPointerEventScope.trimDrag(down: PointerInputChange, e: GestureEnv, clipId: String, edge: ClipEdge, input: TimelineInput) {
    var last: ActiveDrag? = null
    val completed = drag(down.id) { change ->
        change.consume()
        val delta = e.axis.durationOf(change.position.x - down.position.x)
        val snap = e.snap
        val outcome = DragEdits.trim(e.timeline, e.fm, clipId, edge, delta, e.ripple, snap)
        last = ActiveDrag.Trim(clipId, edge, delta, e.ripple, snap, outcome).also(input::preview)
    }
    input.preview(null)
    if (completed) last?.let(input::commit)
}

/** TL-17: pinch zoom around the fixed playhead. */
private suspend fun AwaitPointerEventScope.pinch(e: GestureEnv, input: TimelineInput) {
    var zoom = e.dpPerSecond
    var previous = 0f
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.size < 2) break
        val distance = (pressed[0].position - pressed[1].position).getDistance()
        if (previous > 0f && distance > 0f) {
            zoom = Zoom.clamp(zoom * distance / previous, e.fm)
            input.zoom(zoom)
        }
        previous = distance
        event.changes.forEach { it.consume() }
    }
    waitForRelease()
}
