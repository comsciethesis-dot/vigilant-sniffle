package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** The fixed centre line of the tick rulers (owner's CapCut screenshots). */
val RULER_TEAL = Color(0xFF1DE9B6)

/** How one tick ruler measures its value (M3 Part C2). */
data class RulerScale(
    /** Value between two small ticks. */
    val step: Double,
    /** Small ticks per large tick. */
    val majorEvery: Int,
    /** Screen distance between two small ticks. */
    val spacing: Dp,
    /** The default value (0, or 100% for Zoom): marked and felt like a large tick. */
    val default: Double,
    /** Allowed values; null for unbounded (Rotate). */
    val range: ClosedFloatingPointRange<Double>?,
    /** Values move in steps of this (a tenth), so readouts stay short. */
    val quantum: Double = 0.1,
)

/** Test tags: `ruler-<label>` for the ruler, `ruler-value-<label>` for its value. */
fun rulerTag(label: String) = "ruler-$label"
fun rulerValueTag(label: String) = "ruler-value-$label"

/**
 * A horizontal tick ruler (M3 Part C2), CapCut-style: the ticks scroll under a fixed teal centre line as the
 * finger drags, and the value is shown on the right; tapping the value types an exact number. A light
 * vibration marks each large tick and the default. [onDrag] gets every new value while dragging (shown live)
 * and [onRelease] fires once when the finger lifts (one undo step).
 */
@Composable
internal fun TickRuler(
    label: String,
    value: Double,
    readout: String,
    scale: RulerScale,
    onDrag: (Double) -> Unit,
    onRelease: () -> Unit,
    onType: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(value)
    val onDragNow by rememberUpdatedState(onDrag)
    val onReleaseNow by rememberUpdatedState(onRelease)
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth().height(RULER_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        // The name's column widens with the phone's font size (up to 96 dp at 200%), and the name shrinks
        // only as far as it must to keep its words whole (UI-09).
        val nameWidth = 64.dp + 32.dp * (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)
        FitText(label, Modifier.width(nameWidth).padding(start = 12.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, minFontSize = 6.sp)
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .testTag(rulerTag(label))
                .semantics { contentDescription = "$label ruler"; stateDescription = readout }
                .pointerInput(scale) {
                    val spacingPx = scale.spacing.toPx()
                    var raw = 0.0
                    var shown = 0.0
                    detectHorizontalDragGestures(
                        onDragStart = { raw = current; shown = current },
                        onDragEnd = { onReleaseNow() },
                        onDragCancel = { onReleaseNow() },
                    ) { change, dx ->
                        change.consume()
                        // Dragging left moves the ticks left: larger values come in from the right.
                        raw -= dx / spacingPx * scale.step
                        scale.range?.let { raw = raw.coerceIn(it.start, it.endInclusive) }
                        val next = (raw / scale.quantum).roundToLong() * scale.quantum
                        if (next != shown) {
                            if (crossedMark(shown, next, scale)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            shown = next
                            onDragNow(next)
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                val spacingPx = scale.spacing.toPx()
                val cx = size.width / 2
                val half = size.width / 2 / spacingPx
                val first = ceil(value / scale.step - half).toLong()
                val last = floor(value / scale.step + half).toLong()
                for (i in first..last) {
                    val v = i * scale.step
                    if (scale.range != null && (v < scale.range.start - 1e-9 || v > scale.range.endInclusive + 1e-9)) continue
                    val x = cx + ((v - value) / scale.step * spacingPx).toFloat()
                    val major = i % scale.majorEvery == 0L
                    val isDefault = abs(v - scale.default) < scale.step / 2
                    val h = size.height * when { isDefault -> 0.62f; major -> 0.5f; else -> 0.28f }
                    val top = (size.height - h) / 2
                    drawLine(
                        if (isDefault) Color.White else outline.copy(alpha = if (major) 0.95f else 0.55f),
                        Offset(x, top), Offset(x, top + h), strokeWidth = (if (major || isDefault) 1.5f else 1f).dp.toPx(),
                    )
                }
                drawLine(RULER_TEAL, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.5.dp.toPx())
            }
        }
        // The value: a 48 dp target; tapping it types an exact number.
        Box(Modifier.width(84.dp).height(48.dp).clickable(onClickLabel = "Type $label", role = Role.Button, onClick = onType).testTag(rulerValueTag(label)), contentAlignment = Alignment.Center) {
            Text(
                readout,
                fontSize = 14.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
            )
        }
    }
}

/** True when going from [a] to [b] passes a large tick or the default (or lands on one). */
internal fun crossedMark(a: Double, b: Double, scale: RulerScale): Boolean {
    val major = scale.step * scale.majorEvery
    if (floor(a / major) != floor(b / major)) return true
    return (a - scale.default) * (b - scale.default) <= 0.0 && a != scale.default
}

val RULER_HEIGHT: Dp = 52.dp
