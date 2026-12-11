package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.effect.EffectSetting
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.ui.TextInputDialog
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val EFFECT_ADJUST_TAG = "effect-adjust-panel"
const val EFFECT_APPLY_TAG = "effect-apply-panel"
const val EFFECT_ADJUST_DONE = "Close Adjust"
const val EFFECT_APPLY_DONE = "Close Apply to"
const val EFFECT_SAVE_PRESET = "Save preset"

fun effectTargetTag(t: EffectTarget) = "effect-target-${t.name}"
fun effectLayerTag(trackId: String) = "effect-layer-$trackId"
fun effectColourTag(settingId: String, argb: Int) = "effect-colour-$settingId-${Integer.toHexString(argb)}"

/** One ruler of Adjust: a storage key of a setting, how it reads, and its scale. */
private class EffectRuler(val label: String, val key: String, val scale: RulerScale, val value: Double, val format: (Double) -> String, val typeLabel: String)

/**
 * Adjust (FX-01, KF-05), in place of the toolbar: a tick ruler for each number and angle (tap the value to type),
 * colour swatches, option chips, and X and Y rulers for a place on the picture; Reset and the check mark. The
 * values are the ones at the playhead: with keyframes, a change goes into the keyframe there (or a new one), and
 * the diamond in the control row adds or removes one. A ruler drag shows live and is one undo step when released.
 */
@Composable
internal fun EffectAdjustPanel(vm: EditorViewModel) {
    val fx = vm.effects
    // Read as state, so the panel follows edits, undo, the playhead and the live drag.
    vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    vm.view.collectAsStateWithLifecycle().value
    fx.live.collectAsStateWithLifecycle().value
    val clip = fx.selectedEffect() ?: return
    val def = clip.videoEffect?.def ?: return
    val values = fx.values()
    var typing by remember { mutableStateOf<EffectRuler?>(null) }
    BackHandler { fx.close() }
    Column(Modifier.testTag(EFFECT_ADJUST_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().heightIn(max = ADJUST_MAX_HEIGHT).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            for (s in def.settings) when (s) {
                is EffectSetting.Number -> Ruler(fx, numberRuler(s, values), onType = { typing = it })
                is EffectSetting.Angle -> Ruler(fx, EffectRuler(s.label, s.id, ANGLE_SCALE.copy(default = s.default), values[s.id] ?: s.default, ::degrees, "Degrees, 0 to 360"), onType = { typing = it })
                is EffectSetting.Point -> {
                    Ruler(fx, EffectRuler("${s.label} X", "${s.id}.x", POINT_SCALE.copy(default = s.defaultX * 100), (values["${s.id}.x"] ?: s.defaultX) * 100, ::percent, "Percent from the left, 0 to 100"), onType = { typing = it }, factor = 0.01)
                    Ruler(fx, EffectRuler("${s.label} Y", "${s.id}.y", POINT_SCALE.copy(default = s.defaultY * 100), (values["${s.id}.y"] ?: s.defaultY) * 100, ::percent, "Percent from the top, 0 to 100"), onType = { typing = it }, factor = 0.01)
                }
                is EffectSetting.Colour -> Swatches(fx, s, values)
                is EffectSetting.Choice -> Options(s.label, s.options, (values[s.key] ?: s.default.toDouble()).roundToInt()) { i -> fx.set(mapOf(s.key to i.toDouble())) }
            }
        }
        // FX-11: keep these settings as a preset for any project.
        TextButton(onClick = fx::savePreset, modifier = Modifier.padding(start = 8.dp).heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, Modifier.size(20.dp))
            Text(EFFECT_SAVE_PRESET, Modifier.padding(start = 4.dp), fontSize = 13.sp)
        }
        HorizontalDivider()
        PanelFooter(def.name, EFFECT_ADJUST_DONE, onReset = fx::resetAll, onDone = fx::close)
    }
    typing?.let { r ->
        val range = r.scale.range!!
        val factor = if (r.key.endsWith(".x") || r.key.endsWith(".y")) 0.01 else 1.0
        TextInputDialog(
            title = r.label, label = r.typeLabel, initial = trimNumber(r.value), confirmLabel = "Set",
            onConfirm = { text -> typing = null; parseNumber(text)?.let { fx.set(mapOf(r.key to (it / r.scale.quantum).roundToLong() * r.scale.quantum * factor)) } },
            onDismiss = { typing = null },
            validate = { text ->
                val n = parseNumber(text)
                when {
                    n == null -> "Enter a number"
                    n < range.start - 1e-9 || n > range.endInclusive + 1e-9 -> "Between ${trimNumber(range.start)} and ${trimNumber(range.endInclusive)}"
                    else -> null
                }
            },
        )
    }
}

@Composable
private fun Ruler(fx: EffectActions, r: EffectRuler, onType: (EffectRuler) -> Unit, factor: Double = 1.0) {
    var drag by remember(r.key) { mutableStateOf<Double?>(null) }
    val v = drag ?: r.value
    TickRuler(
        r.label, v, r.format(v), r.scale,
        onDrag = { drag = it; fx.drag(mapOf(r.key to it * factor)) },
        onRelease = { drag?.let { fx.set(mapOf(r.key to it * factor)) }; drag = null },
        onType = { onType(r) },
    )
}

private fun numberRuler(s: EffectSetting.Number, values: Map<String, Double>): EffectRuler {
    val span = s.max - s.min
    val scale = when {
        s.whole && span <= 20 -> RulerScale(step = 1.0, majorEvery = 2, spacing = 24.dp, default = s.default, range = s.min..s.max, quantum = 1.0)
        span <= 100 -> RulerScale(step = 1.0, majorEvery = if (span <= 50) 5 else 10, spacing = 6.dp, default = s.default, range = s.min..s.max, quantum = 1.0)
        else -> RulerScale(step = 2.0, majorEvery = 10, spacing = 6.dp, default = s.default, range = s.min..s.max, quantum = 1.0)
    }
    val format: (Double) -> String = { v -> "${signed(v, s.min < 0)}${s.unit}" }
    val unitWord = when (s.unit) { "%" -> "Percent"; "°" -> "Degrees"; else -> "Number" }
    return EffectRuler(s.label, s.id, scale, values[s.id] ?: s.default, format, "$unitWord, ${trimNumber(s.min)} to ${trimNumber(s.max)}")
}

/** Colour swatches; the chosen one has a white ring. */
@Composable
private fun Swatches(fx: EffectActions, s: EffectSetting.Colour, values: Map<String, Double>) {
    val now = rgb(values["${s.id}.r"] ?: 1.0, values["${s.id}.g"] ?: 1.0, values["${s.id}.b"] ?: 1.0)
    // VID-11: a chroma key offers the usual screen colours first.
    val screens = if (s.id == com.vedit.core.model.color.ColorDefs.KEY_COLOUR) CHROMA_SCREENS else emptyList()
    val choices = (listOf(s.default and 0xFFFFFF) + screens + EFFECT_COLOURS).distinct()
    Text(s.label, Modifier.padding(start = 16.dp, top = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (c in choices) {
            val chosen = c == now
            Box(
                Modifier.size(48.dp).selectable(chosen, role = Role.RadioButton) {
                    fx.set(mapOf("${s.id}.r" to ((c shr 16) and 0xFF) / 255.0, "${s.id}.g" to ((c shr 8) and 0xFF) / 255.0, "${s.id}.b" to (c and 0xFF) / 255.0))
                }.testTag(effectColourTag(s.id, c)).semantics { contentDescription = "${s.label} #${"%06X".format(c)}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(34.dp).background(Color(0xFF000000.toInt() or c), CircleShape)
                        .border(if (chosen) 3.dp else 1.dp, if (chosen) Color.White else Color(0x66FFFFFF), CircleShape),
                )
            }
        }
    }
}

@Composable
private fun Options(label: String, options: List<String>, selected: Int, onClick: (Int) -> Unit) {
    Text(label, Modifier.padding(start = 16.dp, top = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> FilterChip(selected = i == selected, onClick = { onClick(i) }, label = { Text(o) }, modifier = Modifier.heightIn(min = 48.dp)) }
    }
}

/**
 * Apply to (FX-02), in place of the toolbar: All layers below (the default), Main track only, or One layer chosen
 * from the layers below the effects track. Layers above it are never changed. Each choice is one undo step.
 */
@Composable
internal fun EffectApplyPanel(vm: EditorViewModel) {
    val fx = vm.effects
    vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    vm.view.collectAsStateWithLifecycle().value
    if (fx.selectedEffect() == null) return
    val (target, trackId) = fx.target()
    val layers = fx.layersBelow()
    BackHandler { fx.close() }
    Column(Modifier.testTag(EFFECT_APPLY_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in EffectTarget.entries) {
                FilterChip(
                    selected = t == target, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp).testTag(effectTargetTag(t)),
                    onClick = {
                        if (t == EffectTarget.ONE_LAYER) {
                            val pick = layers.firstOrNull { it.id == trackId } ?: layers.firstOrNull()
                            if (pick == null) vm.showMessage("There is no layer below this effects track.") else fx.setTarget(t, pick.id)
                        } else fx.setTarget(t)
                    },
                )
            }
        }
        if (target == EffectTarget.ONE_LAYER) {
            Text("Layer", Modifier.padding(start = 16.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (layer in layers) {
                    FilterChip(
                        selected = layer.id == trackId, label = { Text(layer.name) }, onClick = { fx.setTarget(EffectTarget.ONE_LAYER, layer.id) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(effectLayerTag(layer.id)),
                    )
                }
            }
        }
        Text(
            "Layers above the effects track are never changed.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        PanelFooter("Apply to", EFFECT_APPLY_DONE, onReset = { fx.setTarget(EffectTarget.ALL_BELOW) }, onDone = fx::close)
    }
}

private fun rgb(r: Double, g: Double, b: Double): Int =
    ((r * 255).roundToInt().coerceIn(0, 255) shl 16) or ((g * 255).roundToInt().coerceIn(0, 255) shl 8) or (b * 255).roundToInt().coerceIn(0, 255)

private fun signed(v: Double, sign: Boolean): String = if (sign && v > 1e-9) "+${trimNumber(v)}" else trimNumber(v)
private fun percent(v: Double) = "${v.roundToLong()}%"
private fun degrees(v: Double) = "${v.roundToLong()}°"
private fun trimNumber(v: Double): String = if (abs(v - Math.rint(v)) < 1e-9) "${Math.rint(v).toLong()}" else "%.1f".format(java.util.Locale.ROOT, v)

private val ANGLE_SCALE = RulerScale(step = 5.0, majorEvery = 9, spacing = 8.dp, default = 0.0, range = EffectSetting.Angle.MIN..EffectSetting.Angle.MAX, quantum = 1.0)
private val POINT_SCALE = RulerScale(step = 1.0, majorEvery = 10, spacing = 6.dp, default = 50.0, range = 0.0..100.0, quantum = 1.0)
private val ADJUST_MAX_HEIGHT = RULER_HEIGHT * 3 + 40.dp

/** Green and blue screen colours (pure, and the common studio greens and blues) for a chroma key (VID-11). */
private val CHROMA_SCREENS = listOf(0x00FF00, 0x00B140, 0x3CB043, 0x0000FF, 0x0047BB, 0x2A5CAA)

/** Swatches offered for colour settings, after the setting's own default. */
private val EFFECT_COLOURS = listOf(0xFFFFFF, 0xFF4D4D, 0xFF9E3D, 0xFFE14D, 0x5DFF7A, 0x3DE0FF, 0x4D7BFF, 0xB45DFF, 0xFF5DC8, 0x000000)
