package com.vedit.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.RampEdits
import com.vedit.core.model.timeline.Speed
import com.vedit.core.model.timeline.SpeedCurves
import com.vedit.core.model.timeline.SpeedEdits
import kotlin.math.roundToInt

const val CURVE_TOOL = "Curve"

/**
 * The Speed › Curve level (VID-14): with a ramp, its graph (the point nearest the playhead marked), that point's
 * speed, Add point (at the playhead) and Delete point; then None and the ramp shapes. Every change is one undo step
 * and keeps the source the clip shows, so the clip's length changes (as with a constant speed).
 */
@Composable
internal fun RampLevelTools(vm: EditorViewModel, clip: Clip, playheadUs: Long) {
    val curve = clip.speedCurve
    if (curve != null) {
        val index = RampEdits.nearestPoint(clip, playheadUs)
        RampGraph(clip, playheadUs, index)
        if (index != null) {
            val point = SpeedCurves.cutAt(curve, clip.durationUs).points[index]
            LiveSlider("Point speed", point.percent.toFloat(), Speed.MIN_PERCENT.toFloat()..Speed.MAX_PERCENT.toFloat(),
                steps = (Speed.MAX_PERCENT - Speed.MIN_PERCENT) / 5 - 1, format = { Speed.label(snapPercent(it)) },
                onChange = {}, onDone = { p -> vm.edit { t, fm -> RampEdits.setPoint(t, fm, clip.id, index, snapPercent(p)) } })
        }
        Tool(Icons.Outlined.AddCircleOutline, "Add point") { vm.edit { t, fm -> RampEdits.addPoint(t, fm, clip.id, playheadUs) } }
        if (index != null && index > 0) Tool(Icons.Outlined.RemoveCircleOutline, "Delete point") { vm.edit { t, fm -> RampEdits.removePoint(t, fm, clip.id, index) } }
    }
    Tool(Icons.Outlined.Block, "None", selected = curve == null) {
        if (curve != null) vm.edit { t, fm -> SpeedEdits.setSpeed(t, fm, clip.id, Speed.NORMAL, clip.keepPitch) }
    }
    for (r in SpeedCurves.ramps) Tool(Icons.Outlined.ShowChart, r.label, selected = curve?.ramp == r) {
        vm.edit { t, fm -> RampEdits.setRamp(t, fm, clip.id, r) }
    }
}

/** The ramp over the clip's length: speed up, 0 to 4x; the playhead as a line, the point it edits as a dot. */
@Composable
private fun RampGraph(clip: Clip, playheadUs: Long, selected: Int?) {
    val curve = SpeedCurves.cutAt(clip.speedCurve ?: return, clip.durationUs)
    val line = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val mark = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.width(140.dp).height(toolbarHeight()).padding(8.dp).semantics { contentDescription = "Speed curve" }) {
        val d = clip.durationUs.coerceAtLeast(1).toFloat()
        fun x(us: Long) = size.width * (us.coerceIn(0, clip.durationUs) / d)
        fun y(p: Double) = size.height * (1f - (p / Speed.MAX_PERCENT).toFloat())
        drawLine(dim, Offset(0f, y(100.0)), Offset(size.width, y(100.0)), strokeWidth = 1f)
        val path = Path()
        val pts = curve.points + listOfNotNull(curve.points.last().takeIf { it.offsetUs < clip.durationUs }?.copy(offsetUs = clip.durationUs))
        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.offsetUs), y(p.percent.toDouble())) else path.lineTo(x(p.offsetUs), y(p.percent.toDouble())) }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
        curve.points.forEachIndexed { i, p ->
            drawCircle(if (i == selected) mark else line, radius = (if (i == selected) 4f else 2.5f).dp.toPx(), center = Offset(x(p.offsetUs), y(p.percent.toDouble())))
        }
        val px = x(playheadUs - clip.startUs)
        drawLine(mark, Offset(px, 0f), Offset(px, size.height), strokeWidth = 1.5f)
    }
}

/** Speeds in steps of 5%, inside the range. */
internal fun snapPercent(f: Float): Int = ((f / 5f).roundToInt() * 5).coerceIn(Speed.MIN_PERCENT, Speed.MAX_PERCENT)
