package com.vedit.feature.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.TextStyle
import com.vedit.engine.render.text.FontUnavailable
import com.vedit.engine.render.text.TextSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A labelled slider in a stacked list: the name and value above, the slider full width below. Moving it
 * previews the change live; letting go records it as one undo step.
 */
@Composable
internal fun SheetSlider(
    label: String, description: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
    onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    var current by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) current = value }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(format(current), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = current, onValueChange = { dragging = true; current = it; onChange(it) },
            onValueChangeFinished = { dragging = false; onDone() }, valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        )
    }
}

internal fun percent(v: Float) = "${(v * 100).roundToInt()}%"

/** A switch row (48 dp high, the whole row toggles). */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TOUCH).toggleable(checked, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp).semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * A colour palette that wraps onto as many lines as it needs, plus a custom colour: hue, saturation and
 * brightness sliders shown in place under it. [get] reads the colour from a style and [set] writes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Palette(vm: EditorViewModel, style: TextStyle, title: String, get: (TextStyle) -> Long, set: (TextStyle, Long) -> TextStyle) {
    val current = get(style)
    var custom by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(title, Modifier.padding(horizontal = 16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            val known = TEXT_COLOURS.any { (_, c) -> (c and 0xFFFFFF) == (current and 0xFFFFFF) }
            for ((name, argb) in TEXT_COLOURS) {
                ColourDot("Colour $name", Color(argb.toInt()), (current and 0xFFFFFF) == (argb and 0xFFFFFF)) {
                    vm.text.changeStyle { s -> set(s, argb) }
                }
            }
            Box(
                Modifier.size(TOUCH).clickable(onClickLabel = "Custom colour") { custom = !custom }
                    .semantics { contentDescription = "Custom colour"; stateDescription = if (custom) "open" else "closed" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Brush.sweepGradient(RAINBOW))
                        .border(if (!known) 3.dp else 1.dp, if (!known) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Colorize, contentDescription = null, Modifier.size(16.dp), tint = Color.White) }
            }
        }
        if (custom) CustomColour(current, onChange = { c -> vm.text.previewStyle { s -> set(s, c) } }, onDone = vm.text::commitStyle)
    }
}

@Composable
internal fun ColourDot(description: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(TOUCH).clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description; if (selected) stateDescription = "selected" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(color).border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape))
    }
}

/** Hue, saturation and brightness, stacked; the colour's own alpha is kept. */
@Composable
private fun CustomColour(argb: Long, onChange: (Long) -> Unit, onDone: () -> Unit) {
    val start = remember { Hsv.of(argb) }
    var h by remember { mutableFloatStateOf(start[0]) }
    var s by remember { mutableFloatStateOf(start[1]) }
    var v by remember { mutableFloatStateOf(start[2]) }
    // Follow a colour picked elsewhere (a palette dot), but not the picker's own changes, so a grey
    // doesn't lose the hue being dialled in.
    LaunchedEffect(argb) {
        if (Hsv.toRgb(h, s, v) != (argb and 0xFFFFFF)) Hsv.of(argb).let { h = it[0]; s = it[1]; v = it[2] }
    }
    val alpha = argb and 0xFF000000
    fun emit() = onChange(alpha or (Hsv.toRgb(h, s, v) and 0xFFFFFF))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Custom", Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color((0xFF000000 or Hsv.toRgb(h, s, v)).toInt())).border(1.dp, Color.Gray, CircleShape))
    }
    SheetSlider("Hue", "Custom hue", h, 0f..360f, { "${it.roundToInt()}°" }, onChange = { h = it; emit() }, onDone = onDone)
    SheetSlider("Saturation", "Custom saturation", s, 0f..1f, ::percent, onChange = { s = it; emit() }, onDone = onDone)
    SheetSlider("Brightness", "Custom brightness", v, 0f..1f, ::percent, onChange = { v = it; emit() }, onDone = onDone)
}

/** HSV ↔ RGB on 0xRRGGBB values; pure, so the picker behaves the same everywhere. */
internal object Hsv {
    fun of(argb: Long): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val hue = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0) it + 360f else it }
        return floatArrayOf(hue, if (max == 0f) 0f else d / max, max)
    }

    fun toRgb(h: Float, s: Float, v: Float): Long {
        val c = v * s
        val x = c * (1 - abs((h / 60f) % 2f - 1))
        val m = v - c
        val (r, g, b) = when ((h.coerceIn(0f, 359.999f) / 60f).toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun ch(f: Float) = ((f + m) * 255f).roundToInt().coerceIn(0, 255).toLong()
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}

private val RAINBOW = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/**
 * "Aa" (or [text]) drawn by the real text renderer with [style], the same pixels the preview and the export
 * draw, fitted to [height]. Rendered off the main thread; empty until ready or if the font is missing.
 */
@Composable
internal fun StylePreview(vm: EditorViewModel, style: TextStyle, height: Dp, text: String = "Aa") {
    val px = with(LocalDensity.current) { height.toPx() }
    val image by produceState<ImageBitmap?>(null, style, px) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val spec = TextSpec(text, style.copy(size = PREVIEW_SIZE).clamped(), PREVIEW_WRAP)
                val renderer = vm.text.renderer
                val block = renderer.block(spec)
                renderer.render(spec, px / block.height).asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.height(height), contentAlignment = Alignment.Center) {
        image?.let { Image(it, contentDescription = null) }
    }
}

private const val PREVIEW_SIZE = 96.0
private const val PREVIEW_WRAP = 2000

/** A font's own family for drawing its name in the Fonts tab; null if it can't be loaded. */
internal fun fontFamilyOf(vm: EditorViewModel, id: String): FontFamily? = try {
    FontFamily(androidx.compose.ui.text.font.Typeface(vm.text.renderer.fonts.choose(id, false).typeface))
} catch (e: FontUnavailable) {
    null
}
