package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.TextAlign
import com.vedit.core.model.text.TextCase
import com.vedit.core.model.text.TextPresets
import com.vedit.core.model.text.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Quick looks: "None" (the plain style) and the built-in presets, as a row of "Aa" chips. */
private val QUICK_STYLES: List<Pair<String, TextStyle>> = TextPresets.ALL.filter { it.first != "Plain" }

/**
 * The Styles tab (M3 Part B2): quick "Aa" chips, then sub-tabs, each with its controls stacked
 * vertically (no long horizontal rows of controls; palettes wrap).
 */
@Composable
internal fun StylesTab(vm: EditorViewModel, view: EditorView, style: TextStyle) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickChip("Quick style None", selected = style == TextPresets.apply(style, TextStyle()), onClick = { vm.text.applyPreset(TextStyle()) }) {
                Icon(Icons.Outlined.Block, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for ((name, preset) in QUICK_STYLES) {
                QuickChip("Quick style $name", selected = style == TextPresets.apply(style, preset), onClick = { vm.text.applyPreset(preset) }) {
                    StylePreview(vm, preset, 36.dp)
                }
            }
        }
        ScrollableTabRow(selectedTabIndex = view.styleTab.ordinal, edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            for (tab in StyleTab.entries) {
                Tab(selected = view.styleTab == tab, onClick = { vm.text.openStyleTab(tab) }, modifier = Modifier.height(TOUCH)) {
                    Text(tab.label, fontSize = TAB_LABEL_SIZE)
                }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            StyleControls(vm, view.styleTab, style)
        }
    }
}

@Composable
private fun QuickChip(description: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(56.dp).background(Color(0xFF3A3A3A), RoundedCornerShape(10.dp))
            .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description; if (selected) stateDescription = "selected" },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The controls of one Styles sub-tab, top to bottom. */
@Composable
private fun StyleControls(vm: EditorViewModel, tab: StyleTab, style: TextStyle) {
    val t = vm.text
    fun preview(change: (TextStyle) -> TextStyle) = t.previewStyle(change)
    val done = t::commitStyle
    when (tab) {
        StyleTab.TEXT -> {
            Palette(vm, style, "Colour", { it.color }) { s, c -> s.copy(color = c) }
            SheetSlider("Size", "Text size", style.size.toFloat(), TextStyle.MIN_SIZE.toFloat()..TextStyle.MAX_SIZE.toFloat(), { "${it.roundToInt()}" },
                onChange = { v -> preview { it.copy(size = v.toDouble()) } }, onDone = done)
            SheetSlider("Opacity", "Text opacity", style.textOpacity.toFloat(), 0f..1f, ::percent,
                onChange = { v -> preview { it.copy(textOpacity = v.toDouble()) } }, onDone = done)
        }
        StyleTab.STROKE -> {
            Palette(vm, style, "Colour", { it.strokeColor }) { s, c -> s.copy(strokeColor = c, strokeWidth = if (s.strokeWidth > 0) s.strokeWidth else DEFAULT_STROKE) }
            SheetSlider("Width", "Stroke width", style.strokeWidth.toFloat(), 0f..TextStyle.MAX_STROKE.toFloat(), ::percent,
                onChange = { v -> preview { it.copy(strokeWidth = v.toDouble()) } }, onDone = done)
            StrokeLevels(vm, style)
        }
        StyleTab.GRADIENT -> GradientControls(vm, style)
        StyleTab.GLOW -> {
            SwitchRow("Glow", style.glow) { t.changeStyle { it.copy(glow = !it.glow) } }
            Palette(vm, style, "Colour", { it.glowColor }) { s, c -> s.copy(glow = true, glowColor = c) }
            SheetSlider("Intensity", "Glow intensity", style.glowIntensity.toFloat(), 0f..1f, ::percent,
                onChange = { v -> preview { it.copy(glow = true, glowIntensity = v.toDouble()) } }, onDone = done)
            SheetSlider("Size", "Glow size", style.glowSize.toFloat(), 0f..TextStyle.MAX_GLOW_SIZE.toFloat(), ::percent,
                onChange = { v -> preview { it.copy(glow = true, glowSize = v.toDouble()) } }, onDone = done)
        }
        StyleTab.BACKGROUND -> {
            SwitchRow("Background", style.box) { t.changeStyle { it.copy(box = !it.box) } }
            Palette(vm, style, "Colour", { it.boxColor }) { s, c -> s.copy(box = true, boxColor = c) }
            SheetSlider("Opacity", "Background opacity", style.boxOpacity.toFloat(), 0f..1f, ::percent,
                onChange = { v -> preview { it.copy(box = true, boxOpacity = v.toDouble()) } }, onDone = done)
            SheetSlider("Corner radius", "Corner radius", style.boxRadius.toFloat(), 0f..1f, ::percent,
                onChange = { v -> preview { it.copy(box = true, boxRadius = v.toDouble()) } }, onDone = done)
            SheetSlider("Padding", "Background padding", style.boxPadding.toFloat(), 0f..TextStyle.MAX_BOX_PADDING.toFloat(), ::percent,
                onChange = { v -> preview { it.copy(box = true, boxPadding = v.toDouble()) } }, onDone = done)
        }
        StyleTab.SHADOW -> {
            SwitchRow("Shadow", style.shadow) { t.changeStyle { it.copy(shadow = !it.shadow) } }
            Palette(vm, style, "Colour", { it.shadowColor }) { s, c -> s.copy(shadow = true, shadowColor = (c and 0xFFFFFF) or 0xFF000000) }
            SheetSlider("Opacity", "Shadow opacity", style.shadowOpacity.toFloat(), 0f..1f, ::percent,
                onChange = { v -> preview { it.copy(shadow = true, shadowOpacity = v.toDouble()) } }, onDone = done)
            SheetSlider("Blur", "Shadow blur", style.shadowBlur.toFloat(), 0f..0.5f, ::percent,
                onChange = { v -> preview { it.copy(shadow = true, shadowBlur = v.toDouble()) } }, onDone = done)
            SheetSlider("Distance", "Shadow distance", style.shadowOffset.toFloat(), 0f..TextStyle.MAX_SHADOW_DISTANCE.toFloat(), ::percent,
                onChange = { v -> preview { it.copy(shadow = true, shadowOffset = v.toDouble()) } }, onDone = done)
            SheetSlider("Angle", "Shadow angle", style.shadowAngle.toFloat(), 0f..360f, { "${it.roundToInt()}°" },
                onChange = { v -> preview { it.copy(shadow = true, shadowAngle = v.toDouble()) } }, onDone = done)
        }
        StyleTab.SPACING -> {
            SheetSlider("Letter spacing", "Letter spacing", style.letterSpacing.toFloat(), -0.2f..1f, { String.format(Locale.ROOT, "%.2f", it) },
                onChange = { v -> preview { it.copy(letterSpacing = v.toDouble()) } }, onDone = done)
            SheetSlider("Line spacing", "Line spacing", style.lineSpacing.toFloat(), 0.5f..3f, { String.format(Locale.ROOT, "%.2f×", it) },
                onChange = { v -> preview { it.copy(lineSpacing = v.toDouble()) } }, onDone = done)
            Text("Alignment", Modifier.padding(start = 16.dp, top = 8.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in TextAlign.entries) {
                    val icon = when (a) { TextAlign.LEFT -> Icons.Outlined.FormatAlignLeft; TextAlign.CENTER -> Icons.Outlined.FormatAlignCenter; TextAlign.RIGHT -> Icons.Outlined.FormatAlignRight }
                    ToggleIcon(icon, "Align ${a.label}", style.align == a) { t.changeStyle { it.copy(align = a) } }
                }
            }
            DirectionChoices(vm, style)
        }
        StyleTab.BOLD_ITALIC -> {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleIcon(Icons.Outlined.FormatBold, "Bold", style.bold) { t.changeStyle { it.copy(bold = !it.bold) } }
                ToggleIcon(Icons.Outlined.FormatItalic, "Italic", style.italic) { t.changeStyle { it.copy(italic = !it.italic) } }
                ToggleIcon(Icons.Outlined.FormatUnderlined, "Underline", style.underline) { t.changeStyle { it.copy(underline = !it.underline) } }
                ToggleIcon(Icons.Outlined.FormatStrikethrough, "Strikethrough", style.strikethrough) { t.changeStyle { it.copy(strikethrough = !it.strikethrough) } }
            }
            WeightControls(vm, style)
        }
        StyleTab.CASE -> CaseChoices(style.textCase) { c -> t.changeStyle { it.copy(textCase = c) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaseChoices(current: TextCase, onPick: (TextCase) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in TextCase.entries) {
            FilterChip(
                selected = current == c, onClick = { onPick(c) },
                label = { Text(c.label, fontSize = 14.sp) },
                modifier = Modifier.semantics { contentDescription = "Case ${c.label}" },
            )
        }
    }
}

@Composable
private fun ToggleIcon(icon: ImageVector, label: String, on: Boolean, onToggle: () -> Unit) {
    FilledTonalIconToggleButton(
        checked = on, onCheckedChange = { onToggle() },
        modifier = Modifier.size(56.dp).semantics { contentDescription = label; stateDescription = if (on) "on" else "off" },
    ) { Icon(icon, contentDescription = null) }
}

private const val DEFAULT_STROKE = 0.08
