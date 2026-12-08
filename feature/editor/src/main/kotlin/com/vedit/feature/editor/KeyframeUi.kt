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

/** The toolbar level of a selected keyframe (KF-06, KF-07, KF-08): easing, curve, delete, copy and paste. */
@Composable
internal fun KeyframeTools(vm: EditorViewModel) {
    val k = vm.keyframes
    val kf = k.selected() ?: return
    for (e in listOf(Easing.LINEAR, Easing.EASE_IN, Easing.EASE_OUT, Easing.EASE_IN_OUT)) {
        Tool(Icons.Outlined.ShowChart, e.label, selected = kf.easing == e) { k.setEasing(e) }
    }
    Tool(Icons.Outlined.ShowChart, "Custom curve", selected = kf.easing == Easing.CUSTOM, onClick = k::openCurve)
    Tool(Icons.Outlined.Delete, "Delete keyframe", onClick = k::deleteSelected)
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
 * The curve editor (KF-07), in place of the toolbar: the selected keyframe's timing curve from (0, 0) to (1, 1)
 * with its two control points to drag, preset chips, and ✓ to close. Time runs left to right, progress bottom to
 * top; both stay in the square, so the motion never overshoots. A drag shows live and is one undo step.
 */
@Composable
internal fun CurveEditorPanel(vm: EditorViewModel) {
    val k = vm.keyframes
    val kf = k.selected() ?: return
    val stored = kf.timing
    var dragging by remember(kf) { mutableStateOf<BezierCurve?>(null) }
    val curve = dragging ?: stored
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.testTag(CURVE_EDITOR_TAG).fillMaxWidth().height(CURVE_PANEL_HEIGHT).background(colors.surfaceContainerLow).padding(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Custom curve", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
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
                                val c = dragging ?: stored
                                val d1 = hypot(p.x - c.x1.toFloat() * size.width, p.y - (1 - c.y1.toFloat()) * size.height)
                                val d2 = hypot(p.x - c.x2.toFloat() * size.width, p.y - (1 - c.y2.toFloat()) * size.height)
                                which = if (d1 <= d2) 1 else 2
                                dragging = c
                            },
                            onDragEnd = { dragging?.let { k.setEasing(Easing.CUSTOM, it) }; dragging = null },
                            onDragCancel = { dragging = null },
                        ) { change, _ ->
                            change.consume()
                            val x = (change.position.x / size.width).toDouble().coerceIn(0.0, 1.0)
                            val y = (1 - change.position.y / size.height).toDouble().coerceIn(0.0, 1.0)
                            val c = dragging ?: stored
                            dragging = if (which == 1) c.copy(x1 = x, y1 = y) else c.copy(x2 = x, y2 = y)
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                    val w = size.width
                    val h = size.height
                    fun pt(x: Double, y: Double) = Offset((x * w).toFloat(), ((1 - y) * h).toFloat())
                    drawRect(colors.surfaceContainerHighest)
                    for (i in 1..3) {
                        drawLine(colors.outlineVariant, Offset(w * i / 4, 0f), Offset(w * i / 4, h), 1f)
                        drawLine(colors.outlineVariant, Offset(0f, h * i / 4), Offset(w, h * i / 4), 1f)
                    }
                    val path = Path()
                    for (i in 0..48) {
                        val x = i / 48.0
                        val p = pt(x, curve.progress(x))
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    drawLine(colors.outline, pt(0.0, 0.0), pt(curve.x1, curve.y1), 2f)
                    drawLine(colors.outline, pt(1.0, 1.0), pt(curve.x2, curve.y2), 2f)
                    drawPath(path, colors.primary, style = Stroke(3.dp.toPx()))
                    drawCircle(colors.tertiary, 9.dp.toPx(), pt(curve.x1, curve.y1))
                    drawCircle(colors.tertiary, 9.dp.toPx(), pt(curve.x2, curve.y2))
                }
            }
            // Scrolls: five chips are taller than the panel.
            Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((label, preset) in CURVE_PRESETS) {
                    FilterChip(selected = curve == preset, onClick = { k.setEasing(Easing.CUSTOM, preset) }, label = { Text(label) })
                }
            }
        }
    }
}

private val CURVE_PRESETS = listOf(
    "Linear" to BezierCurve.LINEAR, "Ease in" to BezierCurve.EASE_IN, "Ease out" to BezierCurve.EASE_OUT,
    "Ease in-out" to BezierCurve.EASE_IN_OUT, "Smooth" to BezierCurve(0.25, 0.1, 0.25, 1.0),
)

private fun curveDescription(c: BezierCurve): String = "Control points %.2f, %.2f and %.2f, %.2f".format(java.util.Locale.ROOT, c.x1, c.y1, c.x2, c.y2)

val CURVE_PANEL_HEIGHT = 220.dp
