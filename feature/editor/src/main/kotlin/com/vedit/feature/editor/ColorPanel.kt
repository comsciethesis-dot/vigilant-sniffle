package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorGrade
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.ColorMath
import com.vedit.core.model.color.ColorPresets
import com.vedit.core.model.color.CurveChannel
import com.vedit.core.model.color.HueBand
import com.vedit.core.model.color.ToneCurve
import com.vedit.core.model.color.Wheel
import com.vedit.core.model.effect.EffectSetting
import com.vedit.core.model.timeline.PresetEdits
import com.vedit.core.ui.TextInputDialog
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val COLOR_PANEL_TAG = "color-panel"
const val COLOR_DONE = "Close colour"
const val COLOR_COMPARE = "Hold to compare before and after"
const val COLOR_IMPORT_LUT = "Import .cube"
fun colorTabTag(t: ColorTab) = "color-tab-${t.name}"
fun colorFilterTag(index: Int) = "color-filter-$index"
fun colorBandTag(b: HueBand) = "color-band-${b.key}"
fun colorChannelTag(c: CurveChannel) = "color-channel-${c.key}"
fun colorLutTag(id: String) = "color-lut-$id"

/** Sample colours the filter tiles show graded: skin, sky and foliage. */
private val TILE_SAMPLES = listOf(doubleArrayOf(0.85, 0.62, 0.5), doubleArrayOf(0.35, 0.6, 0.9), doubleArrayOf(0.3, 0.55, 0.25))

/**
 * The colour panel (COL-01..COL-07, PRV-09), in place of the timeline and toolbar while an Adjust clip is selected,
 * CapCut-style: Filters, Adjust (basic and tone sliders), HSL, Curves, Wheels and LUT tabs, the before/after button
 * (hold), Reset for the open tab and the check mark. Every value is the one at the playhead: with keyframes, a change goes
 * into the keyframe there; a drag shows live and is one undo step when released.
 */
@Composable
internal fun ColorPanel(vm: EditorViewModel, onImportLut: () -> Unit, modifier: Modifier = Modifier) {
    val fx = vm.effects
    val color = vm.color
    vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val view = vm.view.collectAsStateWithLifecycle().value
    fx.live.collectAsStateWithLifecycle().value
    val clip = color.selectedAdjust() ?: return
    val values = fx.values()
    val tab = view.colorTab
    BackHandler { color.close() }
    Column(modifier.testTag(COLOR_PANEL_TAG).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in ColorTab.entries) FilterChip(selected = t == tab, onClick = { color.showTab(t) }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp).testTag(colorTabTag(t)))
            }
            // PRV-09: hold to see the picture without grading.
            Box(
                Modifier.size(48.dp).semantics { contentDescription = COLOR_COMPARE }
                    .pointerInput(Unit) { detectTapGestures(onPress = { color.compare(true); try { tryAwaitRelease() } finally { color.compare(false) } }) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Compare, contentDescription = null) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            when (tab) {
                ColorTab.FILTERS -> FiltersTab(vm, values)
                ColorTab.ADJUST -> for (k in ColorKeys.BASIC + ColorKeys.TONE) ColorRuler(fx, k, values)
                ColorTab.HSL -> HslTab(fx, values)
                ColorTab.CURVES -> CurvesTab(fx, values)
                ColorTab.WHEELS -> WheelsTab(fx, values)
                ColorTab.LUT -> LutTab(vm, clip.videoEffect?.lutId, values, onImportLut)
            }
        }
        HorizontalDivider()
        PanelFooter(tab.label, COLOR_DONE, onReset = { color.resetTab(tab) }, onDone = color::close)
    }
}

/** A tick ruler for colour setting [key] of the Adjust clip (tap the value to type it). */
@Composable
internal fun ColorRuler(fx: EffectActions, key: String, values: Map<String, Double>, label: String? = null) {
    val s = ColorDefs.ADJUST.setting(key) as? EffectSetting.Number ?: return
    var drag by remember(key) { mutableStateOf<Double?>(null) }
    var typing by remember(key) { mutableStateOf(false) }
    val v = drag ?: values[key] ?: s.default
    val name = label ?: s.label
    val scale = RulerScale(step = 1.0, majorEvery = 10, spacing = 6.dp, default = s.default, range = s.min..s.max, quantum = 1.0)
    TickRuler(
        name, v, if (s.min < 0 && v > 0.5) "+${v.roundToLong()}" else "${v.roundToLong()}", scale,
        onDrag = { drag = it; fx.drag(mapOf(key to it)) },
        onRelease = { drag?.let { fx.set(mapOf(key to it)) }; drag = null },
        onType = { typing = true },
    )
    if (typing) {
        TextInputDialog(
            title = name, label = "${s.min.roundToInt()} to ${s.max.roundToInt()}", initial = "${v.roundToLong()}", confirmLabel = "Set",
            onConfirm = { text -> typing = false; text.trim().toDoubleOrNull()?.let { fx.set(mapOf(key to Math.rint(it))) } },
            onDismiss = { typing = false },
            validate = { text -> val n = text.trim().toDoubleOrNull(); if (n == null || n < s.min || n > s.max) "Between ${s.min.roundToInt()} and ${s.max.roundToInt()}" else null },
        )
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, Modifier.padding(start = 16.dp, top = 6.dp, bottom = 2.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

private fun argb(c: DoubleArray): Color = Color(c[0].toFloat().coerceIn(0f, 1f), c[1].toFloat().coerceIn(0f, 1f), c[2].toFloat().coerceIn(0f, 1f))

/** Filters (COL-07): None and the built-in looks, each tile showing its look on skin, sky and foliage; strength; the owner's saved looks. */
@Composable
private fun FiltersTab(vm: EditorViewModel, values: Map<String, Double>) {
    val chosen = (values[ColorKeys.PRESET_KEY] ?: 0.0).roundToInt()
    val presets = vm.transitions.presets.presets.collectAsStateWithLifecycle().value
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0..ColorPresets.BUILT_IN.size) {
            val name = if (i == 0) "None" else ColorPresets.BUILT_IN[i - 1].name
            val g = ColorGrade.of(ColorDefs.ADJUST.defaults + (ColorKeys.PRESET_KEY to i.toDouble()))
            val tables = g.curves.map { ToneCurve.table(it) }
            val selected = i == chosen
            Column(
                Modifier.selectable(selected, role = Role.RadioButton) { vm.color.setFilter(i) }.testTag(colorFilterTag(i))
                    .border(if (selected) 2.dp else 0.dp, if (selected) RULER_TEAL else Color.Transparent, RoundedCornerShape(8.dp)).padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.size(width = 60.dp, height = 40.dp)) {
                    for (s in TILE_SAMPLES) Box(Modifier.weight(1f).heightIn(min = 40.dp).background(argb(ColorMath.apply(s, g, tables))))
                }
                Text(name, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
    if (chosen != 0) ColorRuler(vm.effects, ColorKeys.PRESET_AMOUNT, values, "Strength")
    SectionLabel("Mine")
    val mine = presets.effects.filter { it.effectId == ColorDefs.ADJUST_ID && it.usable }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = vm.color::savePreset, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, Modifier.size(20.dp))
            Text(EFFECT_SAVE_PRESET, Modifier.padding(start = 4.dp), fontSize = 13.sp)
        }
        for (p in mine) {
            FilterChip(selected = false, label = { Text(p.name) }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                val clip = vm.color.selectedAdjust() ?: return@FilterChip
                val at = vm.view.value.playheadUs
                vm.edit { t, fm -> PresetEdits.applyEffect(t, fm, p, at, clip.id, null) }
            })
        }
    }
}

/** HSL (COL-03): one hue range at a time, with its hue, saturation and lightness. */
@Composable
private fun HslTab(fx: EffectActions, values: Map<String, Double>) {
    var band by remember { mutableStateOf(HueBand.RED) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (b in HueBand.entries) {
            val chosen = b == band
            Box(
                Modifier.size(48.dp).selectable(chosen, role = Role.RadioButton) { band = b }.testTag(colorBandTag(b)).semantics { contentDescription = b.label },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(32.dp).background(argb(ColorMath.hue(b.centre / 360)), CircleShape).border(if (chosen) 3.dp else 1.dp, if (chosen) Color.White else Color(0x66FFFFFF), CircleShape))
            }
        }
    }
    ColorRuler(fx, ColorKeys.hue(band), values, "Hue")
    ColorRuler(fx, ColorKeys.sat(band), values, "Saturation")
    ColorRuler(fx, ColorKeys.light(band), values, "Lightness")
}

/** Curves (COL-04): master, red, green and blue. */
@Composable
private fun CurvesTab(fx: EffectActions, values: Map<String, Double>) {
    var channel by remember { mutableStateOf(CurveChannel.MASTER) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in CurveChannel.entries) FilterChip(selected = c == channel, onClick = { channel = c }, label = { Text(c.label) }, modifier = Modifier.heightIn(min = 48.dp).testTag(colorChannelTag(c)))
    }
    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
        CurveEditor(values, channel, 200.dp, onDrag = fx::drag, onRelease = fx::set)
    }
}

/** Wheels (COL-05): lift, gamma and gain, each with its colour and brightness. */
@Composable
private fun WheelsTab(fx: EffectActions, values: Map<String, Double>) {
    var wheel by remember { mutableStateOf(Wheel.GAMMA) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (w in Wheel.entries) FilterChip(selected = w == wheel, onClick = { wheel = w }, label = { Text(w.label) }, modifier = Modifier.heightIn(min = 48.dp))
    }
    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
        ColorWheel(values, wheel, 180.dp, onDrag = fx::drag, onRelease = fx::set)
    }
    ColorRuler(fx, ColorKeys.wheelLuma(wheel), values, "Brightness")
}

/** LUT (COL-06): import a `.cube` file, choose one from the library, its intensity, or remove it. */
@Composable
private fun LutTab(vm: EditorViewModel, current: String?, values: Map<String, Double>, onImportLut: () -> Unit) {
    val entries = vm.color.luts.entries.collectAsStateWithLifecycle().value
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onImportLut, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.UploadFile, contentDescription = null, Modifier.size(20.dp))
            Text(COLOR_IMPORT_LUT, Modifier.padding(start = 4.dp), fontSize = 13.sp)
        }
        if (current != null) TextButton(onClick = vm.color::removeLut, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Delete, contentDescription = null, Modifier.size(20.dp))
            Text("Remove LUT", Modifier.padding(start = 4.dp), fontSize = 13.sp)
        }
    }
    if (current != null && entries.none { it.id == current }) SectionLabel("This clip's LUT is missing from the library. Import the .cube file again.")
    if (entries.isEmpty()) SectionLabel("No LUTs yet. Import a 3D .cube file; it is copied into the app and offered in every project.")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (e in entries) FilterChip(selected = e.id == current, onClick = { vm.color.useLut(e) }, label = { Text(e.name.removeSuffix(".cube")) }, modifier = Modifier.heightIn(min = 48.dp).testTag(colorLutTag(e.id)))
    }
    if (current != null) ColorRuler(vm.effects, ColorKeys.LUT_AMOUNT, values, "Intensity")
}
