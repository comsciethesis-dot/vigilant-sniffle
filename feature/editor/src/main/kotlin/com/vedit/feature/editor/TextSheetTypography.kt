package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextDirection
import com.vedit.core.model.text.TextStyle
import kotlin.math.roundToInt

/** Names of the CSS-like weights, for the Weight slider's value (TXT-15). */
internal fun weightName(w: Int): String = when ((w + 50) / 100 * 100) {
    100 -> "Thin"; 200 -> "Extra light"; 300 -> "Light"; 400 -> "Regular"; 500 -> "Medium"
    600 -> "Semi bold"; 700 -> "Bold"; 800 -> "Extra bold"; else -> "Black"
} + " ${(w + 50) / 100 * 100}"

/** What weights the font in [style] really has, shown under the Weight slider. */
internal fun weightNote(style: TextStyle): String {
    if (BundledFonts.isImported(style.fontId)) return "Imported fonts are drawn as they are; 600 and above adds a drawn bold."
    val f = BundledFonts.byId(style.fontId) ?: return ""
    val r = f.weights
    return when {
        r != null -> "${f.name} has every weight from ${r.first} to ${r.last}."
        f.bold != null -> "${f.name} has Regular and Bold: below 600 is Regular, 600 and above is Bold."
        else -> "${f.name} has one weight: 600 and above adds a drawn bold."
    }
}

/** Outline thickness levels (TXT-15), as fractions of the size, next to the Width slider. */
internal val STROKE_LEVELS: List<Pair<String, Double>> = listOf("Off" to 0.0, "Thin" to 0.04, "Medium" to 0.08, "Thick" to 0.14, "Extra thick" to 0.22)

/** Ready-made gradients for the Gradient sub-tab (TXT-15). */
internal val GRADIENTS: List<Pair<String, List<Long>>> = listOf(
    "Sunset" to listOf(0xFFFFEB3B, 0xFFFF4081),
    "Ocean" to listOf(0xFF00E5FF, 0xFF2962FF),
    "Fire" to listOf(0xFFFFEA00, 0xFFFF6D00, 0xFFD50000),
    "Mint" to listOf(0xFFB9F6CA, 0xFF00BFA5),
    "Gold" to listOf(0xFFFFF59D, 0xFFFFC107, 0xFFFF8F00),
    "Neon" to listOf(0xFFFF00E5, 0xFF7C4DFF, 0xFF00E5FF),
    "Rainbow" to listOf(0xFFFF1744, 0xFFFFEA00, 0xFF00E676, 0xFF2979FF, 0xFFD500F9),
    "Silver" to listOf(0xFFFFFFFF, 0xFF9E9E9E, 0xFFFFFFFF),
)

/** The Bold italic sub-tab's extra controls: weight and strikethrough (TXT-15). */
@Composable
internal fun WeightControls(vm: EditorViewModel, style: TextStyle) {
    SheetSlider("Weight", "Font weight", style.weight.toFloat(), TextStyle.MIN_WEIGHT.toFloat()..TextStyle.MAX_WEIGHT.toFloat(), { weightName(it.roundToInt()) },
        onChange = { v -> vm.text.previewStyle { it.copy(weight = (v / 50f).roundToInt() * 50) } }, onDone = vm.text::commitStyle)
    Text(weightNote(style), Modifier.padding(horizontal = 16.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Direction chips for the Spacing sub-tab (TXT-15). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectionChoices(vm: EditorViewModel, style: TextStyle) {
    Text("Direction", Modifier.padding(start = 16.dp, top = 8.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (d in TextDirection.entries) {
            FilterChip(selected = style.direction == d, onClick = { vm.text.changeStyle { it.copy(direction = d) } },
                label = { Text(d.label, fontSize = 14.sp) }, modifier = Modifier.semantics { contentDescription = "Direction ${d.label}" })
        }
    }
}

/** Outline thickness level chips for the Stroke sub-tab (TXT-15). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StrokeLevels(vm: EditorViewModel, style: TextStyle) {
    Text("Thickness", Modifier.padding(start = 16.dp, top = 8.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, w) in STROKE_LEVELS) {
            FilterChip(selected = kotlin.math.abs(style.strokeWidth - w) < 1e-6, onClick = { vm.text.changeStyle { it.copy(strokeWidth = w) } },
                label = { Text(name, fontSize = 14.sp) }, modifier = Modifier.semantics { contentDescription = "Outline $name" })
        }
    }
}

/**
 * The Gradient sub-tab (TXT-15): on/off, ready-made gradients, the colour of each stop (two to five), add or remove a
 * stop, and the angle. The renderer fills the letters with it in preview and export alike.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GradientControls(vm: EditorViewModel, style: TextStyle) {
    val t = vm.text
    SwitchRow("Gradient", style.gradient) { t.changeStyle { it.copy(gradient = !it.gradient) } }
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, colours) in GRADIENTS) {
            val on = style.gradient && style.gradientColors == colours
            Box(
                Modifier.size(48.dp).background(Brush.linearGradient(colours.map { Color(it.toInt()) }), RoundedCornerShape(10.dp))
                    .border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = "Gradient $name") { t.changeStyle { it.copy(gradient = true, gradientColors = colours) } }
                    .semantics { contentDescription = "Gradient $name"; if (on) stateDescription = "selected" },
            )
        }
    }
    var picked by remember { mutableIntStateOf(0) }
    val count = style.gradientColors.size
    val slot = picked.coerceIn(0, count - 1)
    Text("Colours", Modifier.padding(start = 16.dp, top = 8.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0 until count) {
            FilterChip(selected = slot == i, onClick = { picked = i }, label = { Text("${i + 1}", fontSize = 14.sp) },
                leadingIcon = { Box(Modifier.size(16.dp).background(Color(style.gradientColors[i].toInt()), RoundedCornerShape(4.dp))) },
                modifier = Modifier.semantics { contentDescription = "Gradient colour ${i + 1}" })
        }
        if (count < TextStyle.MAX_GRADIENT_COLORS) {
            FilterChip(selected = false, onClick = { t.changeStyle { it.copy(gradient = true, gradientColors = it.gradientColors + it.gradientColors.last()) }; picked = count },
                label = { Text("Add", fontSize = 14.sp) }, modifier = Modifier.semantics { contentDescription = "Add gradient colour" })
        }
        if (count > 2) {
            FilterChip(selected = false, onClick = { val at = slot; t.changeStyle { s -> s.copy(gradientColors = s.gradientColors.filterIndexed { i, _ -> i != at }) } },
                label = { Text("Remove", fontSize = 14.sp) }, modifier = Modifier.semantics { contentDescription = "Remove gradient colour" })
        }
    }
    val at = slot
    Palette(vm, style, "Colour ${at + 1}", { s -> s.gradientColors.getOrElse(at) { s.gradientColors.last() } }) { s, c ->
        s.copy(gradient = true, gradientColors = s.gradientColors.mapIndexed { i, old -> if (i == at) c else old })
    }
    SheetSlider("Angle", "Gradient angle", style.gradientAngle.toFloat(), 0f..360f, { "${it.roundToInt()}°" },
        onChange = { v -> t.previewStyle { it.copy(gradient = true, gradientAngle = v.toDouble()) } }, onDone = t::commitStyle)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("The text colour and opacity are kept; opacity still applies to the gradient.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
