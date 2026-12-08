package com.vedit.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.vedit.core.model.visual.RotationText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.PivotGesture
import com.vedit.core.model.visual.PreviewHitTest
import com.vedit.core.model.visual.CropCorner
import com.vedit.core.model.visual.CropDrag
import com.vedit.core.model.visual.CropRect
import com.vedit.core.model.visual.Guide
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.Pt
import com.vedit.core.model.visual.Snapping2D
import com.vedit.engine.render.plan.PixelRect

/** Test tags / descriptions of what the overlay draws. */
const val CLIP_BOUNDS_DESCRIPTION = "Selected clip bounds"
const val CROP_FRAME_DESCRIPTION = "Crop frame"
const val SAFE_AREA_DESCRIPTION = "Safe area guides"
/** The angle readout shown on the preview while twisting (M3 Part C2). */
const val TWIST_ANGLE_TAG = "twist-angle"

/**
 * On-preview editing (VID-02, VID-03, TXT-01): tap a clip to select the topmost one under the finger,
 * text included, or empty canvas to deselect. With a clip selected, a drag, pinch or two-finger turn
 * anywhere on the preview transforms it (pinch and turn pivot about the fingers' midpoint; M3 Part B2),
 * with snapping guides and a light vibration; or crop handles in the Crop level. Each gesture shows live
 * and commits as one undo step when the last finger lifts.
 * Safe-area guides (PRV-06) are drawn when switched on. [rect] is where the canvas sits in this box.
 */
@Composable
internal fun PreviewGestureLayer(vm: EditorViewModel, canvas: Resolution, rect: PixelRect) {
    val view by vm.view.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val session = vm.session ?: return
    val manifest by session.manifest.collectAsStateWithLifecycle()
    val timeline = manifest.timeline
    val clip = vm.visual.selectedVisual()?.takeIf { view.playheadUs >= it.startUs && view.playheadUs < it.endUs }
    val k = if (canvas.width > 0) rect.width.toDouble() / canvas.width else 0.0
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var guides by remember { mutableStateOf<List<Guide>>(emptyList()) }
    // The angle while two fingers twist the clip (M3 Part C2), shown on the preview CapCut-style; null otherwise.
    var twistAngle by remember { mutableStateOf<Double?>(null) }
    val cropping = view.clipLevel == ClipLevel.CROP && clip?.isText == false
    val look: ClipVisual? = clip?.let { c -> live?.takeIf { it.clipId == c.id }?.look ?: vm.visual.lookOf(c.id) }
    val place = clip?.let { vm.layers.geometryOf(timeline, it, canvas) }
    // While cropping the preview shows the whole picture; the frame shows the crop on it.
    val geometry: LayerGeometry? = if (place != null && look != null && k > 0) place(if (cropping) look.copy(crop = CropRect.FULL) else look) else null
    val current by rememberUpdatedState(Triple(clip?.id, look, geometry))
    val state by rememberUpdatedState(timeline to view)
    val picture = clip?.takeIf { !it.isText }?.let { vm.visual.pictureSize(it) }
    val pictureNow by rememberUpdatedState(picture)
    val aspect by rememberUpdatedState(view.cropAspect)
    val slopPx = with(density) { TOUCH_SLOP.toPx() }.toDouble()
    val snapPx = with(density) { SNAP_DISTANCE.toPx() }.toDouble()

    fun toCanvas(o: Offset) = Pt((o.x - rect.left) / k, (o.y - rect.top) / k)
    fun toScreen(p: Pt) = Offset((rect.left + p.x * k).toFloat(), (rect.top + p.y * k).toFloat())

    val gestures = Modifier.pointerInput(cropping, rect, canvas) {
        if (k <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val (selectedId, selectedLook, selectedGeometry) = current
            val p = toCanvas(down.position)
            if (cropping) {
                val id = selectedId ?: return@awaitEachGesture
                val startLook = selectedLook ?: return@awaitEachGesture
                val g = selectedGeometry ?: return@awaitEachGesture
                val pictureSize = pictureNow ?: return@awaitEachGesture
                val q = g.toQuad(p)
                val pic = g.toPicture(q.x, q.y)
                val crop = startLook.crop
                val corner = CropDrag.cornerAt(crop, pic, slopPx / g.width * 1.5, slopPx / g.height * 1.5)
                if (corner == null && !(pic.x in crop.left..crop.right && pic.y in crop.top..crop.bottom)) return@awaitEachGesture
                down.consume()
                cropGesture(vm, id, startLook, g, corner, pic, pictureSize, aspect, ::toCanvas)
                return@awaitEachGesture
            }
            val (t, v) = state
            val hit = PreviewHitTest.topmost(vm.layers.at(t, v.playheadUs, canvas), p)
            // Gestures anywhere (M3 Part B2): with a picture or text clip selected and on screen, a drag,
            // pinch or turn anywhere on the preview transforms it; only a tap picks another clip or none.
            // With nothing selected, a drag on a clip selects and moves it.
            val selectedMovable = selectedId != null && selectedGeometry != null && v.selection.size == 1 &&
                t.clip(selectedId)?.kind != ClipKind.SUBTITLE
            val targetId = if (selectedMovable) selectedId else hit
            down.consume()
            // Wait until the finger moves past the touch slop or a second finger lands; until then it may be a tap.
            var pending = Offset.Zero
            var decided = false
            while (!decided) {
                val event = awaitPointerEvent()
                if (event.changes.none { it.pressed }) {
                    // A tap: select what is under the finger, or deselect on empty canvas.
                    when {
                        hit == null -> if (v.selection.isNotEmpty() || v.selectedMarkerId != null) vm.actions.clearSelection()
                        hit != selectedId || v.selection.size != 1 -> vm.actions.select(hit)
                    }
                    return@awaitEachGesture
                }
                pending += event.calculatePan()
                event.changes.forEach { if (it.positionChanged()) it.consume() }
                decided = event.changes.count { it.pressed } > 1 || pending.getDistance() > viewConfiguration.touchSlop
            }
            if (targetId == null) {
                // A drag on empty canvas with nothing selected does nothing.
                do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                return@awaitEachGesture
            }
            if (!selectedMovable) vm.actions.select(targetId)
            val target = t.clip(targetId) ?: return@awaitEachGesture
            val place = vm.layers.geometryOf(t, target, canvas)
            if (target.kind == ClipKind.SUBTITLE || place == null) {
                // Cues sit at their track's height (Style › Position); they are only selected.
                do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                return@awaitEachGesture
            }
            val startLook = vm.layers.lookOf(t, target)
            // The movement made while deciding counts too, so the clip doesn't lag behind the finger.
            var raw = PivotGesture.apply(startLook, canvas.width, canvas.height, p, Pt(pending.x / k, pending.y / k), 1.0, 0.0).clamped()
            var wasSnapped = Snapping2D.snap(startLook, place, canvas.width, canvas.height, snapPx / k).let { it.guides.isNotEmpty() || it.rotationSnapped }
            vm.visual.preview(targetId, Snapping2D.snap(raw, place, canvas.width, canvas.height, snapPx / k).visual)
            do {
                val event = awaitPointerEvent()
                if (event.changes.none { it.pressed }) break
                val pan = event.calculatePan()
                val twoFingers = event.calculateCentroidSize() > 0f
                val zoom = if (twoFingers) event.calculateZoom() else 1f
                val turn = if (twoFingers) event.calculateRotation() else 0f
                // Zoom and turn about where the fingers were (anywhere on the preview), then follow their midpoint.
                val pivot = toCanvas(event.calculateCentroid(useCurrent = false))
                raw = PivotGesture.apply(raw, canvas.width, canvas.height, pivot, Pt(pan.x / k, pan.y / k), zoom.toDouble(), turn.toDouble()).clamped()
                val snapped = Snapping2D.snap(raw, place, canvas.width, canvas.height, snapPx / k)
                val nowSnapped = snapped.guides.isNotEmpty() || (snapped.rotationSnapped && turn != 0f)
                if (nowSnapped && !wasSnapped) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                wasSnapped = nowSnapped
                guides = snapped.guides
                if (event.changes.count { it.pressed } >= 2) twistAngle = snapped.visual.rotation
                vm.visual.preview(targetId, snapped.visual)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            } while (true)
            guides = emptyList()
            twistAngle = null
            vm.visual.commitLive()
        }
    }

    Canvas(Modifier.fillMaxSize().then(gestures).then(
        if (geometry != null) Modifier.semantics { contentDescription = if (cropping) CROP_FRAME_DESCRIPTION else CLIP_BOUNDS_DESCRIPTION } else Modifier,
    )) {
        val canvasTopLeft = Offset(rect.left.toFloat(), rect.top.toFloat())
        if (view.safeArea) drawSafeArea(canvasTopLeft, rect.width.toFloat(), rect.height.toFloat())
        for (guide in guides) {
            val a = if (guide.vertical) toScreen(Pt(guide.position, 0.0)) else toScreen(Pt(0.0, guide.position))
            val b = if (guide.vertical) toScreen(Pt(guide.position, canvas.height.toDouble())) else toScreen(Pt(canvas.width.toDouble(), guide.position))
            drawLine(GUIDE, a, b, strokeWidth = 1.5.dp.toPx())
        }
        if (geometry == null || look == null) return@Canvas
        drawQuad(geometry.corners.map(::toScreen), Color.White, 1.5.dp.toPx())
        if (cropping) {
            val c = look.crop
            fun at(x: Double, y: Double): Offset {
                val u = if (geometry.flipH) 1 - x else x
                val v = if (geometry.flipV) 1 - y else y
                return toScreen(geometry.toCanvas(u, v))
            }
            val pts = listOf(at(c.left, c.top), at(c.right, c.top), at(c.right, c.bottom), at(c.left, c.bottom))
            drawQuad(pts, CROP, 2.dp.toPx())
            for (pt in pts) drawCircle(CROP, radius = 7.dp.toPx(), center = pt)
        }
    }
    // The twist's angle (M3 Part C2), unbounded like the value it stores: "450.0°". Gone when the fingers lift.
    twistAngle?.let { angle ->
        Box(Modifier.fillMaxSize().padding(top = with(density) { rect.top.toDp() } + 12.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                RotationText.live(angle),
                Modifier.testTag(TWIST_ANGLE_TAG).background(Color(0xCC000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color.White, fontSize = 15.sp,
            )
        }
    }
}

/** Corner or move drag of the crop frame; one undo step on release. */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.cropGesture(
    vm: EditorViewModel, id: String, startLook: ClipVisual, g: LayerGeometry, corner: CropCorner?, startPic: Pt,
    picture: Pair<Int, Int>, aspect: CropAspect, toCanvas: (Offset) -> Pt,
) {
    var lastPic = startPic
    var crop = startLook.crop
    do {
        val event = awaitPointerEvent()
        val change: PointerInputChange = event.changes.firstOrNull { it.pressed } ?: break
        val q = g.toQuad(toCanvas(change.position))
        val pic = g.toPicture(q.x, q.y)
        crop = if (corner != null) {
            CropDrag.dragCorner(crop, corner, pic, picture.first, picture.second, aspect.w, aspect.h)
        } else {
            CropDrag.move(crop, pic.x - lastPic.x, pic.y - lastPic.y)
        }
        lastPic = pic
        vm.visual.preview(id, startLook.copy(crop = crop))
        if (change.positionChanged()) change.consume()
    } while (true)
    vm.visual.commitLive()
}

private fun DrawScope.drawQuad(pts: List<Offset>, color: Color, width: Float) {
    val path = Path().apply { moveTo(pts[0].x, pts[0].y); for (p in pts.drop(1)) lineTo(p.x, p.y); close() }
    drawPath(path, color, style = Stroke(width))
}

/** Action-safe (93%) and title-safe (90%) frames and a centre cross (PRV-06). */
private fun DrawScope.drawSafeArea(topLeft: Offset, w: Float, h: Float) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
    for (fraction in listOf(0.93f, 0.90f)) {
        val sw = w * fraction
        val sh = h * fraction
        drawRect(SAFE, topLeft + Offset((w - sw) / 2, (h - sh) / 2), androidx.compose.ui.geometry.Size(sw, sh), style = Stroke(1.dp.toPx(), pathEffect = dash))
    }
    val c = topLeft + Offset(w / 2, h / 2)
    val arm = 12.dp.toPx()
    drawLine(SAFE, c - Offset(arm, 0f), c + Offset(arm, 0f), 1.dp.toPx())
    drawLine(SAFE, c - Offset(0f, arm), c + Offset(0f, arm), 1.dp.toPx())
}

private val GUIDE = Color(0xFFFF4081)
private val CROP = Color(0xFFFFFFFF)
private val SAFE = Color(0x99FFFFFF)
private val TOUCH_SLOP = 24.dp
private val SNAP_DISTANCE = 8.dp
