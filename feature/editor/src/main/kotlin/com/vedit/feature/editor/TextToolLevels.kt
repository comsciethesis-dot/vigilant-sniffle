package com.vedit.feature.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.WbShade
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.TextAlign
import com.vedit.core.model.text.TextPresets
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.ClipKind
import com.vedit.engine.render.text.FontUnavailable
import java.util.Locale
import kotlin.math.roundToInt

/** Colours offered for text, outlines, shadows and boxes (ARGB). */
val TEXT_COLOURS: List<Pair<String, Long>> = listOf(
    "White" to 0xFFFFFFFF, "Black" to 0xFF000000, "Yellow" to 0xFFFFEB3B, "Red" to 0xFFE53935, "Pink" to 0xFFFF4FD8,
    "Orange" to 0xFFFB8C00, "Green" to 0xFF43A047, "Cyan" to 0xFF00BCD4, "Blue" to 0xFF1E88E5, "Purple" to 0xFF8E24AA, "Grey" to 0xFF9E9E9E,
)

const val TEXT_INPUT_DESCRIPTION = "Text"

/** The clip tools for a selected text clip or subtitle cue (TXT-01..TXT-09); each group opens in place. */
@Composable
internal fun TextClipTools(vm: EditorViewModel, h: ToolbarHandlers) {
    val clip = vm.text.selected() ?: return
    fun open(level: ClipLevel) = vm.visual.open(level)
    Tool(Icons.Outlined.Edit, "Edit text") { open(ClipLevel.TEXT_EDIT) }
    Tool(Icons.Outlined.FontDownload, "Font") { open(ClipLevel.FONT) }
    Tool(Icons.Outlined.Palette, if (clip.kind == ClipKind.SUBTITLE) "Track style" else "Style") { open(ClipLevel.STYLE) }
    Tool(Icons.Outlined.FormatAlignCenter, "Alignment") { open(ClipLevel.ALIGN) }
    if (clip.kind == ClipKind.TEXT) {
        Tool(Icons.Outlined.AutoAwesome, "Presets") { open(ClipLevel.PRESETS) }
        Tool(Icons.Outlined.OpenWith, "Transform") { open(ClipLevel.TRANSFORM) }
        Tool(Icons.Outlined.FlipToFront, "Layer") { open(ClipLevel.LAYER) }
        Tool(Icons.Outlined.Opacity, "Opacity") { open(ClipLevel.OPACITY) }
        Tool(Icons.Outlined.Layers, "Blend") { open(ClipLevel.BLEND) }
    } else {
        Tool(Icons.Outlined.Schedule, "Timing") { open(ClipLevel.TIMING) }
        Tool(Icons.Outlined.VerticalAlignBottom, "Position") { open(ClipLevel.POSITION) }
        Tool(Icons.Outlined.AddComment, "Add cue", onClick = vm.text::addCue)
        vm.text.trackOf(clip)?.let { track -> Tool(Icons.Outlined.FileDownload, "Export SRT") { h.onExportSrt(track.id, track.name) } }
    }
}

/** The controls of the text sub-levels; returns false if [level] isn't one of them. */
@Composable
internal fun TextLevelTools(vm: EditorViewModel, view: EditorView, level: ClipLevel, h: ToolbarHandlers): Boolean {
    val t = vm.text
    val clip = t.selected() ?: return level in TEXT_LEVELS
    val style = t.style() ?: return level in TEXT_LEVELS
    when (level) {
        ClipLevel.TEXT_EDIT -> TextInput(clip.id, clip.text.orEmpty(), t::setText) { vm.visual.open(null) }
        ClipLevel.FONT -> {
            Tool(Icons.Outlined.UploadFile, "Import font", onClick = h.onImportFont)
            for ((id, name) in t.fontChoices()) FontChoice(vm, id, name, style.fontId == id) { t.chooseFont(id) }
        }
        ClipLevel.STYLE -> {
            fun open(l: ClipLevel) = vm.visual.open(l)
            Tool(Icons.Outlined.Palette, "Colour") { open(ClipLevel.COLOR) }
            Tool(Icons.Outlined.FormatSize, "Size") { open(ClipLevel.SIZE) }
            Toggle(Icons.Outlined.FormatBold, "Bold", style.bold) { t.changeStyle { it.copy(bold = !it.bold) } }
            Toggle(Icons.Outlined.FormatItalic, "Italic", style.italic) { t.changeStyle { it.copy(italic = !it.italic) } }
            Tool(Icons.Outlined.BorderColor, "Stroke") { open(ClipLevel.STROKE) }
            Tool(Icons.Outlined.WbShade, "Shadow") { open(ClipLevel.SHADOW) }
            Tool(Icons.Outlined.CropSquare, "Box") { open(ClipLevel.BOX) }
        }
        ClipLevel.COLOR -> Colours(style.color) { c -> t.changeStyle { it.copy(color = c) } }
        ClipLevel.SIZE -> LiveSlider("Size", style.size.toFloat(), TextStyle.MIN_SIZE.toFloat()..TextStyle.MAX_SIZE.toFloat(), 0, { "${it.roundToInt()}" },
            onChange = { v -> t.previewStyle { it.copy(size = v.toDouble()) } }, onDone = { t.commitStyle() })
        ClipLevel.STROKE -> {
            LiveSlider("Stroke width", style.strokeWidth.toFloat(), 0f..TextStyle.MAX_STROKE.toFloat(), 0, { "${(it * 100).roundToInt()}%" },
                onChange = { v -> t.previewStyle { it.copy(strokeWidth = v.toDouble()) } }, onDone = { t.commitStyle() })
            Colours(style.strokeColor) { c -> t.changeStyle { it.copy(strokeColor = c, strokeWidth = if (it.strokeWidth > 0) it.strokeWidth else 0.08) } }
        }
        ClipLevel.SHADOW -> {
            Toggle(Icons.Outlined.WbShade, "Shadow", style.shadow) { t.changeStyle { it.copy(shadow = !it.shadow) } }
            LiveSlider("Shadow blur", style.shadowBlur.toFloat(), 0f..0.5f, 0, { "${(it * 100).roundToInt()}%" },
                onChange = { v -> t.previewStyle { it.copy(shadow = true, shadowBlur = v.toDouble()) } }, onDone = { t.commitStyle() })
            Colours(style.shadowColor or 0xFF000000) { c -> t.changeStyle { it.copy(shadow = true, shadowColor = (c and 0xFFFFFF) or 0xB0000000) } }
        }
        ClipLevel.BOX -> {
            Toggle(Icons.Outlined.CropSquare, "Box", style.box) { t.changeStyle { it.copy(box = !it.box) } }
            Colours(style.boxColor) { c -> t.changeStyle { it.copy(box = true, boxColor = c) } }
            LiveSlider("Box opacity", style.boxOpacity.toFloat(), 0f..1f, 0, { "${(it * 100).roundToInt()}%" },
                onChange = { v -> t.previewStyle { it.copy(box = true, boxOpacity = v.toDouble()) } }, onDone = { t.commitStyle() })
            LiveSlider("Corner radius", style.boxRadius.toFloat(), 0f..1f, 0, { "${(it * 100).roundToInt()}%" },
                onChange = { v -> t.previewStyle { it.copy(box = true, boxRadius = v.toDouble()) } }, onDone = { t.commitStyle() })
        }
        ClipLevel.ALIGN -> {
            for (a in TextAlign.entries) {
                val icon = when (a) { TextAlign.LEFT -> Icons.Outlined.FormatAlignLeft; TextAlign.CENTER -> Icons.Outlined.FormatAlignCenter; TextAlign.RIGHT -> Icons.Outlined.FormatAlignRight }
                Tool(icon, a.label, selected = style.align == a) { t.changeStyle { it.copy(align = a) } }
            }
            LiveSlider("Letter spacing", style.letterSpacing.toFloat(), -0.2f..1f, 0, { String.format(Locale.ROOT, "%.2f", it) },
                onChange = { v -> t.previewStyle { it.copy(letterSpacing = v.toDouble()) } }, onDone = { t.commitStyle() })
            LiveSlider("Line spacing", style.lineSpacing.toFloat(), 0.5f..3f, 0, { String.format(Locale.ROOT, "%.2f×", it) },
                onChange = { v -> t.previewStyle { it.copy(lineSpacing = v.toDouble()) } }, onDone = { t.commitStyle() })
        }
        ClipLevel.PRESETS -> for ((name, preset) in TextPresets.ALL) Tool(Icons.Outlined.TextFields, name) { t.applyPreset(preset) }
        ClipLevel.TIMING -> {
            NumberField("Start s", clip.startUs / 1e6) { s -> t.setTiming((s * 1e6).roundToLong(), clip.endUs) }
            NumberField("End s", clip.endUs / 1e6) { s -> t.setTiming(clip.startUs, (s * 1e6).roundToLong()) }
            Tool(Icons.Outlined.Schedule, "Start at playhead") { t.setTiming(view.playheadUs, clip.endUs) }
            Tool(Icons.Outlined.Schedule, "End at playhead") { t.setTiming(clip.startUs, view.playheadUs) }
        }
        ClipLevel.POSITION -> {
            val y = vm.text.trackOf(clip)?.subtitleY ?: 0.0
            LiveSlider("Height", (-y).toFloat(), -0.5f..0.5f, 0, { "${((0.5 - it) * 100).roundToInt()}% down" },
                onChange = {}, onDone = { v -> t.setSubtitleY(-v.toDouble()) })
        }
        else -> return false
    }
    return true
}

private fun Double.roundToLong(): Long = Math.round(this)

/** Levels drawn by [TextLevelTools]. */
private val TEXT_LEVELS = setOf(
    ClipLevel.TEXT_EDIT, ClipLevel.FONT, ClipLevel.STYLE, ClipLevel.ALIGN, ClipLevel.PRESETS, ClipLevel.COLOR, ClipLevel.SIZE,
    ClipLevel.STROKE, ClipLevel.SHADOW, ClipLevel.BOX, ClipLevel.TIMING, ClipLevel.POSITION,
)

@Composable
private fun Colours(current: Long, onPick: (Long) -> Unit) {
    for ((name, argb) in TEXT_COLOURS) Swatch(name, Color(argb.toInt()), (current and 0xFFFFFF) == (argb and 0xFFFFFF)) { onPick(argb) }
}

/**
 * The text field (TXT-01): opens with the keyboard up; the text is applied as one undo step with Done,
 * or when the level closes.
 */
@Composable
private fun TextInput(clipId: String, initial: String, onCommit: (String) -> Unit, onDone: () -> Unit) {
    var text by remember(clipId) { mutableStateOf(initial) }
    val latest by rememberUpdatedState(text)
    val commit by rememberUpdatedState(onCommit)
    val focus = remember { FocusRequester() }
    val width = LocalConfiguration.current.screenWidthDp.dp - 52.dp - TOOL_BUTTON_WIDTH - 12.dp
    LaunchedEffect(clipId) { runCatching { focus.requestFocus() } }
    DisposableEffect(clipId) { onDispose { if (latest.isNotBlank()) commit(latest) } }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, maxLines = 3,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.width(width).padding(horizontal = 4.dp).focusRequester(focus)
            .semantics { contentDescription = TEXT_INPUT_DESCRIPTION },
    )
    Tool(Icons.Outlined.Check, "Done") { onCommit(text); onDone() }
}

/** A font choice: its name drawn in the font itself. */
@Composable
private fun FontChoice(vm: EditorViewModel, id: String, name: String, selected: Boolean, onClick: () -> Unit) {
    val family = remember(id) {
        try {
            FontFamily(androidx.compose.ui.text.font.Typeface(vm.text.renderer.fonts.choose(id, false).typeface))
        } catch (e: FontUnavailable) {
            null
        }
    }
    TextButton(
        onClick = onClick,
        modifier = Modifier.width(toolWidth(name).coerceAtLeast(84.dp)).height(toolbarHeight())
            .semantics { contentDescription = "Font $name"; if (selected) stateDescription = "selected" },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(2.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Aa", fontFamily = family, fontSize = 20.sp, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(name, Modifier.testTag(TOOL_LABEL_TAG), fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}
