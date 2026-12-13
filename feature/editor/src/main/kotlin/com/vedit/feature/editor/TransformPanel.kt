package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.RotationText
import com.vedit.core.ui.TextInputDialog
import kotlin.math.abs
import kotlin.math.roundToLong

/** The tabs of Transform › Advanced (M3 Part C2). */
enum class TransformTab(val label: String, val channel: com.vedit.core.model.keyframe.KeyChannel) {
    POSITION("Position", com.vedit.core.model.keyframe.KeyChannel.POSITION),
    ZOOM("Zoom", com.vedit.core.model.keyframe.KeyChannel.SCALE),
    ROTATE("Rotate", com.vedit.core.model.keyframe.KeyChannel.ROTATION),
}

const val TRANSFORM_PANEL_TAG = "transform-panel"
const val ADVANCED_DONE = "Close Advanced"
const val ADVANCED_RESET = "Reset"

/** The rulers' labels, also their test tags (`ruler-X axis`…). */
const val RULER_X = "X axis"
const val RULER_Y = "Y axis"
const val RULER_ZOOM = "Zoom"
const val RULER_ROTATE = "Rotate"

/** Position in percent of the canvas from its centre (the clip may go two canvases out). */
val POSITION_SCALE = RulerScale(step = 1.0, majorEvery = 10, spacing = 8.dp, default = 0.0, range = -200.0..200.0) // ClipVisual.MAX_OFFSET
/** Zoom in percent; 100% is the original size. */
val ZOOM_SCALE = RulerScale(step = 1.0, majorEvery = 10, spacing = 6.dp, default = 100.0, range = 5.0..2000.0) // ClipVisual.MIN_SCALE..MAX_SCALE
/** Rotation in degrees, unbounded: dragging keeps counting past 360 both ways. */
val ROTATE_SCALE = RulerScale(step = 1.0, majorEvery = 15, spacing = 5.dp, default = 0.0, range = null)

/**
 * Transform › Advanced (M3 Part C2), in place of the toolbar under the timeline, CapCut-style: Position, Zoom
 * and Rotate tabs with tick rulers, then Reset, the title and a check mark. Every ruler drag shows live and is
 * one undo step when the finger lifts; a typed value and Reset are one step each. Each goes through
 * [VisualActions], so on an animated clip it lands in the keyframe at the playhead (KF-06). The control row,
 * with the keyframe diamond, stays above the panel. The check mark and the system back gesture close it,
 * keeping the changes.
 */
@Composable
internal fun TransformPanel(vm: EditorViewModel, view: EditorView) {
    val v = vm.visual
    // Subscribed here so the readouts follow a ruler drag (the live look) and Reset, undo or a typed value
    // (the timeline) even when the editor above doesn't recompose.
    val live by vm.live.collectAsStateWithLifecycle()
    val manifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val tab = view.transformTab ?: return
    val clip = v.selectedVisual() ?: return
    val look = live?.takeIf { it.clipId == clip.id }?.look ?: manifest?.let { v.lookOf(clip.id) } ?: clip.visual
    var typing by remember { mutableStateOf<String?>(null) }
    BackHandler { v.closeAdvanced() }
    Column(Modifier.testTag(TRANSFORM_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            for (t in TransformTab.entries) {
                val selected = t == tab
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(selected, role = Role.Tab) { v.showTab(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t.label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (selected) Box(Modifier.align(Alignment.BottomCenter).size(28.dp, 2.dp).background(RULER_TEAL))
                }
            }
            // KF-11: this property's own diamond (Alight Motion-style): keys it alone at the playhead, or removes that key.
            val channel = tab.channel
            val keyed = vm.keyframes.channelKeyed(clip, channel)
            IconButton(onClick = { vm.keyframes.toggleChannel(clip.id, channel) }, modifier = Modifier.size(48.dp)) {
                Icon(if (keyed) KeyframeIcons.On else KeyframeIcons.Add,
                    contentDescription = if (keyed) "Remove ${channel.label.lowercase()} keyframe" else "Add ${channel.label.lowercase()} keyframe",
                    tint = if (keyed) RULER_TEAL else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().height(RULER_HEIGHT * 2), verticalArrangement = Arrangement.Center) {
            when (tab) {
                TransformTab.POSITION -> {
                    TickRuler(RULER_X, look.x * 100, tenths(look.x * 100), POSITION_SCALE,
                        onDrag = { x -> v.previewLook(clip.id) { it.copy(x = x / 100) } }, onRelease = v::commitLive, onType = { typing = RULER_X })
                    // Y counts upwards, as on CapCut's ruler; the stored y grows downwards.
                    TickRuler(RULER_Y, -look.y * 100, tenths(-look.y * 100), POSITION_SCALE,
                        onDrag = { y -> v.previewLook(clip.id) { it.copy(y = -y / 100) } }, onRelease = v::commitLive, onType = { typing = RULER_Y })
                }
                TransformTab.ZOOM -> TickRuler(RULER_ZOOM, look.scale * 100, "${tenths(look.scale * 100)}%", ZOOM_SCALE,
                    onDrag = { s -> v.previewLook(clip.id) { it.copy(scale = s / 100) } }, onRelease = v::commitLive, onType = { typing = RULER_ZOOM })
                TransformTab.ROTATE -> TickRuler(RULER_ROTATE, look.rotation, RotationText.readout(look.rotation), ROTATE_SCALE,
                    onDrag = { r -> v.previewLook(clip.id) { it.copy(rotation = r) } }, onRelease = v::commitLive, onType = { typing = RULER_ROTATE })
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { v.resetAdvanced(tab) }, modifier = Modifier.width(104.dp).height(48.dp)) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                FitText(ADVANCED_RESET, fontSize = 13.sp)
            }
            Text("Advanced", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = v::closeAdvanced, modifier = Modifier.padding(end = 4.dp).width(104.dp)) {
                Icon(Icons.Outlined.Check, contentDescription = ADVANCED_DONE, tint = RULER_TEAL)
            }
        }
    }
    typing?.let { label -> TypeValueDialog(label, look, onDone = { typing = null }, v) }
}

/** Typing an exact value for one ruler: one undoable change. */
@Composable
private fun TypeValueDialog(label: String, look: ClipVisual, onDone: () -> Unit, v: VisualActions) {
    val (initial, hint) = when (label) {
        RULER_X -> tenths(look.x * 100) to "Percent of the width from the centre"
        RULER_Y -> tenths(-look.y * 100) to "Percent of the height from the centre (up is positive)"
        RULER_ZOOM -> tenths(look.scale * 100) to "Percent (100 is the original size)"
        else -> tenths(look.rotation) to "Degrees, any number (720 is two turns)"
    }
    TextInputDialog(
        title = label, label = hint, initial = initial, confirmLabel = "Set",
        onConfirm = { text ->
            onDone()
            val n = parse(label, text) ?: return@TextInputDialog
            when (label) {
                RULER_X -> v.setTransform(x = n / 100)
                RULER_Y -> v.setTransform(y = -n / 100)
                RULER_ZOOM -> v.setTransform(scale = n / 100)
                else -> v.setTransform(rotation = n)
            }
        },
        onDismiss = onDone,
        validate = { text ->
            val n = parse(label, text)
            val range = when (label) { RULER_ZOOM -> ZOOM_SCALE.range; RULER_X, RULER_Y -> POSITION_SCALE.range; else -> null }
            when {
                n == null -> if (label == RULER_ROTATE) "Enter degrees, like 2223 or 6x 63" else "Enter a number"
                range != null && n !in range -> "Between ${tenths(range.start)} and ${tenths(range.endInclusive)}"
                else -> null
            }
        },
    )
}

private fun parse(label: String, text: String): Double? =
    if (label == RULER_ROTATE) RotationText.parse(text) else text.trim().replace(',', '.').removeSuffix("%").trim().toDoubleOrNull()?.takeIf { it.isFinite() }

/** A value to a tenth, without a trailing ".0": "12", "-3.5". */
internal fun tenths(value: Double): String {
    val t = (value * 10).roundToLong()
    val sign = if (t < 0) "-" else ""
    val a = abs(t)
    return if (a % 10 == 0L) "$sign${a / 10}" else "$sign${a / 10}.${a % 10}"
}
