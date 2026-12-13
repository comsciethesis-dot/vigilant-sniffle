package com.vedit.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import kotlin.math.hypot

/** Diamond icons for the keyframe button (KF-06): an outline with a plus to add, filled when on a keyframe. */
object KeyframeIcons {
    val Add: ImageVector = ImageVector.Builder("KeyframeAdd", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 2.5f); lineTo(21.5f, 12f); lineTo(12f, 21.5f); lineTo(2.5f, 12f); close()
        }
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 8f); lineTo(12f, 16f); moveTo(8f, 12f); lineTo(16f, 12f)
        }
    }.build()

    val On: ImageVector = ImageVector.Builder("KeyframeOn", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.NonZero) {
            moveTo(12f, 2.5f); lineTo(21.5f, 12f); lineTo(12f, 21.5f); lineTo(2.5f, 12f); close()
        }
    }.build()
}

const val CURVE_EDITOR_TAG = "curve-editor"

/** The keyframe tools' choice of every property (KF-11). */
const val ALL_PROPERTIES = "All properties"

/** The toolbar level of a selected keyframe (KF-06, KF-07, KF-08): easing, curve, delete, copy and paste. */
@Composable
internal fun KeyframeTools(vm: EditorViewModel, view: EditorView, timeline: Timeline) {
    // view and timeline are parameters so a picked property or a changed keyframe recomposes these tools;
    // with only vm (which never changes) Compose would skip them and keep stale labels.
    val k = vm.keyframes
    val ref = view.selectedKeyframe ?: return
    val kf = timeline.clip(ref.clipId)?.keyframes?.firstOrNull { it.offsetUs == ref.offsetUs } ?: return
    // KF-11: a keyframe keying several properties lets its tools work on one of them (Alight Motion-style).
    val channels = k.selectedChannels()
    val picked = view.keyframeChannel?.takeIf { it in channels && channels.size > 1 }
    if (channels.size > 1) {
        Tool(KeyframeIcons.On, ALL_PROPERTIES, selected = picked == null) { k.pickChannel(null) }
        for (c in channels) Tool(KeyframeIcons.On, c.label, selected = picked == c) { k.pickChannel(c) }
    }
    val shown = k.shownEasing(kf)
    for (e in Easing.PRESETS) {
        Tool(Icons.Outlined.ShowChart, e.label, selected = shown == e) { k.setEasing(e) }
    }
    Tool(Icons.Outlined.ShowChart, "Custom curve", selected = shown == Easing.CUSTOM, onClick = k::openCurve)
    Tool(Icons.Outlined.Delete, picked?.let { "Delete ${it.label.lowercase()} key" } ?: "Delete keyframe", onClick = k::deleteSelected)
    KeyframeClipTools(vm)
}

/** Copy keyframes and Paste keyframes on the clip level (KF-08), when there is something to copy or paste. */
@Composable
internal fun KeyframeClipTools(vm: EditorViewModel) {
    val k = vm.keyframes
    val clip = k.animatableClip() ?: return
    val copied by k.clipboard.collectAsState()
    if (clip.keyframes.isNotEmpty()) Tool(Icons.Outlined.ContentCopy, "Copy keyframes", onClick = k::copy)
    if (copied.isNotEmpty()) Tool(Icons.Outlined.ContentPaste, "Paste keyframes", onClick = k::paste)
}

/**
 * The curve editor (KF-07, KF-10), in place of the toolbar: the timing curve of the selected keyframe's segment (from it
 * to the next keyframe) with its two control points to drag, preset chips, and ✓ to close. Time runs left to right and
 * stays in 0..1; progress runs bottom to top and may leave the square (the shaded band) by [CURVE_VIEW_MIN] below and up
 * to [CURVE_VIEW_MAX] above, for overshoot and anticipation. A drag shows live and is one undo step.
 */
@Composable
internal fun CurveEditorPanel(vm: EditorViewModel) {
    val k = vm.keyframes
    // Observed here, so a preset or a drag redraws the panel (it takes only the view model, so its caller skips it).
    val session = vm.session ?: return
    session.manifest.collectAsState().value
    val kf = k.selected() ?: return
    val next = k.nextAfterSelected()
    val stored = k.shownTiming(kf)
    // The gesture handler outlives recompositions: it reads the latest curve, not the one it started with.
    val latest by rememberUpdatedState(stored)
    var dragging by remember(kf) { mutableStateOf<BezierCurve?>(null) }
    val curve = dragging ?: stored
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.testTag(CURVE_EDITOR_TAG).fillMaxWidth().height(CURVE_PANEL_HEIGHT).background(colors.surfaceContainerLow).padding(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(k.channel?.let { "Custom curve · ${it.label}" } ?: "Custom curve", style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(
                    if (next == null) "Last keyframe: the curve shapes the motion to a keyframe added after it"
                    else "To the next keyframe, %.2f s later".format(java.util.Locale.ROOT, (next.offsetUs - kf.offsetUs) / 1_000_000.0),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = k::closeCurve) { Icon(Icons.Outlined.Check, contentDescription = "Done with the curve") }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(1f)
                    .semantics { contentDescription = "Curve"; stateDescription = curveDescription(curve) }
                    .pointerInput(kf) {
                        var which = 0
                        detectDragGestures(
                            onDragStart = { p ->
                                val c = dragging ?: latest
                                fun dist(x: Double, y: Double) = hypot(p.x - x.toFloat() * size.width, p.y - curveViewY(y) * size.height)
                                which = if (dist(c.x1, c.y1) <= dist(c.x2, c.y2)) 1 else 2
                                dragging = c
                            },
                            onDragEnd = { dragging?.let { k.setEasing(Easing.CUSTOM, it) }; dragging = null },
                            onDragCancel = { dragging = null },
                        ) { change, _ ->
                            change.consume()
                            val (x, y) = curvePointAt(change.position.x / size.width, change.position.y / size.height)
                            val c = dragging ?: latest
                            dragging = if (which == 1) c.copy(x1 = x, y1 = y) else c.copy(x2 = x, y2 = y)
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                    val w = size.width
                    val h = size.height
                    fun pt(x: Double, y: Double) = Offset((x * w).toFloat(), curveViewY(y) * h)
                    drawRect(colors.surfaceContainer)
                    // The unit square: progress from this keyframe's value (0) to the next one's (1).
                    drawRect(colors.surfaceContainerHighest, topLeft = pt(0.0, 1.0), size = androidx.compose.ui.geometry.Size(w, curveViewY(0.0) * h - curveViewY(1.0) * h))
                    for (i in 1..3) drawLine(colors.outlineVariant, Offset(w * i / 4, 0f), Offset(w * i / 4, h), 1f)
                    for (i in -2..6) {
                        val y = i / 4.0
                        if (y < CURVE_VIEW_MIN || y > CURVE_VIEW_MAX) continue
                        drawLine(if (i == 0 || i == 4) colors.outline else colors.outlineVariant, pt(0.0, y), pt(1.0, y), if (i == 0 || i == 4) 2f else 1f)
                    }
                    val path = Path()
                    for (i in 0..96) {
                        val x = i / 96.0
                        val p = pt(x, curve.progress(x).coerceIn(CURVE_VIEW_MIN, CURVE_VIEW_MAX))
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    drawLine(colors.outline, pt(0.0, 0.0), pt(curve.x1, curve.y1), 2f)
                    drawLine(colors.outline, pt(1.0, 1.0), pt(curve.x2, curve.y2), 2f)
                    drawPath(path, colors.primary, style = Stroke(3.dp.toPx()))
                    drawCircle(colors.tertiary, 9.dp.toPx(), pt(curve.x1, curve.y1))
                    drawCircle(colors.tertiary, 9.dp.toPx(), pt(curve.x2, curve.y2))
                }
            }
            // Scrolls: the chips are taller than the panel.
            Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((label, preset) in CURVE_PRESETS) {
                    FilterChip(selected = curve == preset, onClick = { k.setEasing(Easing.CUSTOM, preset) }, label = { Text(label) })
                }
            }
        }
    }
}

/** How far the curve editor shows (and lets a control point go) below 0 and above 1. */
const val CURVE_VIEW_MIN = -0.6
const val CURVE_VIEW_MAX = 1.6

/** Progress [y] as a fraction of the editor's height from the top. */
internal fun curveViewY(y: Double): Float = ((CURVE_VIEW_MAX - y) / (CURVE_VIEW_MAX - CURVE_VIEW_MIN)).toFloat()

/**
 * The control point under a touch at [fx], [fy] (fractions of the editor's width and height from the top-left): time
 * clamped to 0..1, progress to the visible range, so overshoot is allowed but time never runs backwards.
 */
internal fun curvePointAt(fx: Float, fy: Float): Pair<Double, Double> {
    val x = fx.toDouble().coerceIn(0.0, 1.0)
    val y = (CURVE_VIEW_MAX - fy * (CURVE_VIEW_MAX - CURVE_VIEW_MIN)).coerceIn(CURVE_VIEW_MIN, CURVE_VIEW_MAX)
    return x to y
}

private val CURVE_PRESETS = BezierCurve.PRESETS + ("Smooth" to BezierCurve(0.25, 0.1, 0.25, 1.0))

private fun curveDescription(c: BezierCurve): String = "Control points %.2f, %.2f and %.2f, %.2f".format(java.util.Locale.ROOT, c.x1, c.y1, c.x2, c.y2)

val CURVE_PANEL_HEIGHT = 220.dp
