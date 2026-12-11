package com.vedit.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.CurveChannel
import com.vedit.core.model.color.CurvePoint
import com.vedit.core.model.color.ToneCurve
import com.vedit.core.model.color.Wheel
import kotlin.math.hypot
import kotlin.math.roundToInt

const val COLOR_CURVE_TAG = "color-curve"
fun colorWheelTag(w: Wheel) = "color-wheel-${w.key}"

/** The points of curve [c] in [values] (0..100 units), sorted by x. */
internal fun curvePoints(values: Map<String, Double>, c: CurveChannel): List<CurvePoint> = (0 until ColorKeys.CURVE_POINTS).map { i ->
    val x = when (i) { 0 -> 0.0; ColorKeys.CURVE_POINTS - 1 -> 100.0; else -> values[ColorKeys.curveX(c, i)] ?: ColorKeys.curveRest(i) }
    CurvePoint(x / 100, (values[ColorKeys.curveY(c, i)] ?: ColorKeys.curveRest(i)) / 100)
}.sortedBy { it.x }

internal fun curveColour(c: CurveChannel): Color = when (c) {
    CurveChannel.MASTER -> Color.White
    CurveChannel.RED -> Color(0xFFFF5252)
    CurveChannel.GREEN -> Color(0xFF69F0AE)
    CurveChannel.BLUE -> Color(0xFF448AFF)
}

/**
 * The curve editor (COL-04): the curve of [channel] over a grid, with its five points. Dragging moves the nearest point:
 * the ends up and down, the three middle points anywhere between their neighbours. [onDrag] shows the change live;
 * [onRelease] makes it one undo step.
 */
@Composable
internal fun CurveEditor(values: Map<String, Double>, channel: CurveChannel, size: Dp, onDrag: (Map<String, Double>) -> Unit, onRelease: (Map<String, Double>) -> Unit) {
    val now by rememberUpdatedState(values)
    var dragging by remember { mutableStateOf<Int?>(null) }
    var last by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    val points = curvePoints(values, channel)
    val colour = curveColour(channel)
    Canvas(
        Modifier.size(size).testTag(COLOR_CURVE_TAG)
            .semantics { contentDescription = "${channel.label} curve"; stateDescription = points.joinToString { "${(it.x * 100).roundToInt()},${(it.y * 100).roundToInt()}" } }
            .pointerInput(channel) {
                fun index(i: Int) = i // storage index of a point = its rest order
                detectDragGestures(
                    onDragStart = { pos ->
                        val w = this.size.width.toFloat(); val h = this.size.height.toFloat()
                        val raw = (0 until ColorKeys.CURVE_POINTS).map { i ->
                            val x = when (i) { 0 -> 0.0; ColorKeys.CURVE_POINTS - 1 -> 100.0; else -> now[ColorKeys.curveX(channel, i)] ?: ColorKeys.curveRest(i) }
                            val y = now[ColorKeys.curveY(channel, i)] ?: ColorKeys.curveRest(i)
                            Offset((x / 100 * w).toFloat(), ((1 - y / 100) * h).toFloat())
                        }
                        dragging = raw.indices.minByOrNull { (raw[it] - pos).getDistance() }?.let(::index)
                    },
                    onDrag = { change, _ ->
                        val i = dragging ?: return@detectDragGestures
                        change.consume()
                        val w = this.size.width.toFloat(); val h = this.size.height.toFloat()
                        val y = ((1 - change.position.y / h) * 100).coerceIn(0f, 100f).toDouble()
                        val m = HashMap<String, Double>()
                        m[ColorKeys.curveY(channel, i)] = Math.rint(y)
                        if (i in 1 until ColorKeys.CURVE_POINTS - 1) {
                            fun xOf(k: Int) = when (k) { 0 -> 0.0; ColorKeys.CURVE_POINTS - 1 -> 100.0; else -> now[ColorKeys.curveX(channel, k)] ?: ColorKeys.curveRest(k) }
                            val lo = xOf(i - 1) + 1
                            val hi = xOf(i + 1) - 1
                            m[ColorKeys.curveX(channel, i)] = Math.rint((change.position.x / w * 100).toDouble().coerceIn(minOf(lo, hi), maxOf(lo, hi)))
                        }
                        last = m
                        onDrag(m)
                    },
                    onDragEnd = { if (last.isNotEmpty()) onRelease(last); last = emptyMap(); dragging = null },
                    onDragCancel = { if (last.isNotEmpty()) onRelease(last); last = emptyMap(); dragging = null },
                )
            },
    ) {
        val w = this.size.width; val h = this.size.height
        val grid = Color(0x33FFFFFF)
        for (k in 0..4) {
            drawLine(grid, Offset(w * k / 4, 0f), Offset(w * k / 4, h))
            drawLine(grid, Offset(0f, h * k / 4), Offset(w, h * k / 4))
        }
        drawLine(Color(0x22FFFFFF), Offset(0f, h), Offset(w, 0f))
        val path = Path()
        for (s in 0..64) {
            val x = s / 64.0
            val y = ToneCurve.eval(points, x)
            val o = Offset((x * w).toFloat(), ((1 - y) * h).toFloat())
            if (s == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        drawPath(path, colour, style = Stroke(width = 3.dp.toPx()))
        for (p in points) drawCircle(colour, 7.dp.toPx(), Offset((p.x * w).toFloat(), ((1 - p.y) * h).toFloat()))
    }
}

/**
 * A colour wheel (COL-05): drag the dot towards a hue to tint [wheel]'s range; the distance from the centre is the amount.
 * Stored as x and y in the unit disc (y up), −100..100.
 */
@Composable
internal fun ColorWheel(values: Map<String, Double>, wheel: Wheel, size: Dp, onDrag: (Map<String, Double>) -> Unit, onRelease: (Map<String, Double>) -> Unit) {
    var last by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    val x = (values[ColorKeys.wheelX(wheel)] ?: 0.0) / 100
    val y = (values[ColorKeys.wheelY(wheel)] ?: 0.0) / 100
    fun at(o: Offset, w: Float, h: Float): Map<String, Double> {
        val r = minOf(w, h) / 2
        var dx = ((o.x - w / 2) / r).toDouble()
        var dy = (-(o.y - h / 2) / r).toDouble()
        val d = hypot(dx, dy)
        if (d > 1) { dx /= d; dy /= d }
        return mapOf(ColorKeys.wheelX(wheel) to Math.rint(dx * 100), ColorKeys.wheelY(wheel) to Math.rint(dy * 100))
    }
    Canvas(
        Modifier.size(size).testTag(colorWheelTag(wheel))
            .semantics { contentDescription = "${wheel.label} colour wheel"; stateDescription = "${(x * 100).roundToInt()}, ${(y * 100).roundToInt()}" }
            .pointerInput(wheel) {
                detectDragGestures(
                    onDragStart = { pos -> last = at(pos, this.size.width.toFloat(), this.size.height.toFloat()); onDrag(last) },
                    onDrag = { change, _ -> change.consume(); last = at(change.position, this.size.width.toFloat(), this.size.height.toFloat()); onDrag(last) },
                    onDragEnd = { if (last.isNotEmpty()) onRelease(last); last = emptyMap() },
                    onDragCancel = { if (last.isNotEmpty()) onRelease(last); last = emptyMap() },
                )
            },
    ) {
        val r = minOf(this.size.width, this.size.height) / 2
        val c = Offset(this.size.width / 2, this.size.height / 2)
        // Hue grows anticlockwise on screen (y up), as ColorMath reads the angle; the sweep runs clockwise.
        drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Magenta, Color.Blue, Color.Cyan, Color.Green, Color.Yellow, Color.Red), c), r, c)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF808080), Color(0x00808080)), c, r), r, c)
        drawCircle(Color(0x66FFFFFF), r, c, style = Stroke(1.dp.toPx()))
        val dot = Offset(c.x + (x * r).toFloat(), c.y - (y * r).toFloat())
        drawCircle(Color.White, 8.dp.toPx(), dot, style = Stroke(3.dp.toPx()))
    }
}
