package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.Tonality
import androidx.compose.material.icons.outlined.Colorize
import com.vedit.core.model.color.ColorDefs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Crop169
import androidx.compose.material.icons.outlined.Crop54
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.CropPortrait
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Filter
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.FormatColorReset
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.LayerMove
import com.vedit.core.model.timeline.Speed
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.FitMode
import java.util.Locale
import kotlin.math.roundToInt
import com.vedit.core.model.CanvasColor
import androidx.compose.material.icons.outlined.Palette

/** Background colours offered in the Canvas level (VID-06), ARGB. */
/** PRJ-23: the colour clip tools: Colour on a selected colour clip, and the main bar's button that adds one. */
const val COLOUR_TOOL = "Colour"
const val COLOUR_CLIP_TOOL = "Colour clip"

val BACKGROUND_COLOURS: List<Pair<String, Long>> = listOf(
    "Black" to 0xFF000000, "White" to 0xFFFFFFFF, "Grey" to 0xFF808080, "Red" to 0xFFD32F2F,
    "Blue" to 0xFF1976D2, "Green" to 0xFF388E3C, "Yellow" to 0xFFFBC02D, "Purple" to 0xFF7B1FA2,
)

/** The look and speed tools on the clip level (M3 Part A); each group opens its sub-level in place. */
@Composable
internal fun VisualClipTools(vm: EditorViewModel, view: EditorView, timeline: Timeline, h: ToolbarHandlers) {
    val v = vm.visual
    val visual = v.selectedVisual()
    fun open(level: ClipLevel) = v.open(level)
    // FX-14: the clip's Style panel (Video effects).
    if (vm.style.picture() != null) Tool(Icons.Outlined.Style, STYLE_TOOL, onClick = vm.style::open)
    // A colour clip (PRJ-23) is one even colour: flipping it or giving it a canvas fill would change nothing.
    val colour = visual?.isColor == true
    if (colour) Tool(Icons.Outlined.Palette, COLOUR_TOOL) { open(ClipLevel.CLIP_COLOUR) }
    if (visual != null) {
        Tool(Icons.Outlined.OpenWith, "Transform") { open(ClipLevel.TRANSFORM) }
        // KF-11: Advanced (Position, Zoom, Rotate, each with its own keyframe diamond) right on the clip bar too,
        // so it isn't hidden one level down inside Transform (owner, 2026-12-14: "there's no advanced tab button").
        Tool(Icons.Outlined.Tune, "Advanced", onClick = v::openAdvanced)
        Tool(Icons.Outlined.OpenInFull, "Stretch") { open(ClipLevel.STRETCH) }
        Tool(Icons.Outlined.Crop, "Crop") { open(ClipLevel.CROP) }
        if (!colour) Tool(Icons.Outlined.Flip, "Flip") { open(ClipLevel.FLIP) }
        Tool(Icons.Outlined.Opacity, "Opacity") { open(ClipLevel.OPACITY) }
        if (!colour) Tool(Icons.Outlined.Wallpaper, "Canvas") { open(ClipLevel.CANVAS) }
    }
    if (v.selectedMoving() != null) Tool(Icons.Outlined.Speed, "Speed") { open(ClipLevel.SPEED) }
    if (view.selection.any { timeline.clip(it)?.let { c -> c.kind == ClipKind.VIDEO && !c.frozen } == true }) Tool(Icons.Outlined.PauseCircle, "Freeze", onClick = v::freeze)
    // VID-15: plays the clip (and its sound) backwards from a reversed copy; again, forwards.
    if (vm.ai.reversibleVideo() != null) Tool(Icons.Outlined.SettingsBackupRestore, REVERSE_TOOL) { vm.ai.reverse() }
    if (vm.ai.sceneClip() != null) Tool(Icons.Outlined.Theaters, SCENES_TOOL) { vm.ai.findScenes() }
    // VID-16, VID-18, AI-12: stabilize, track a spot, smart reframe.
    MotionClipTools(vm, timeline)
    // AI-13, AI-14: highlights and auto enhance (no model).
    AnalysisClipTools(vm)
    if (visual != null) {
        Tool(Icons.Outlined.FlipToFront, "Layer") { open(ClipLevel.LAYER) }
        Tool(Icons.Outlined.Layers, "Blend") { open(ClipLevel.BLEND) }
        if (maskable(visual)) Tool(MASK_ICON, MASK_TOOL) { open(ClipLevel.MASK) }
        Tool(Icons.Outlined.FindReplace, "Replace") { h.onReplace(visual.id) }
        // FX-01: an effect clip spanning this clip, applied to this clip's layer.
        Tool(Icons.Outlined.AutoAwesome, EFFECTS_TOOL) { vm.effects.open(EffectPanel.BROWSE) }
        // COL-01..COL-07, VID-11: this clip's own colour clips, on its layer only (not on a colour clip, PRJ-23).
        if (!colour) Tool(Icons.Outlined.Gradient, FILTERS_TOOL) { vm.color.openOnClip(ColorDefs.ADJUST_ID, ColorTab.FILTERS) }
        if (!colour) Tool(Icons.Outlined.Tonality, ADJUST_TOOL) { vm.color.openOnClip(ColorDefs.ADJUST_ID, ColorTab.ADJUST) }
        if (!colour) Tool(Icons.Outlined.Colorize, CHROMA_TOOL) { vm.color.openOnClip(ColorDefs.CHROMA_ID) }
    }
    // FX-08: the transition at this clip's end, shown only when a clip touches that end on its track.
    if (vm.transitions.selectedCutClip() != null) Tool(Icons.Outlined.Compare, TRANSITION_TOOL, onClick = vm.transitions::open)
}

/** The tools of a selected effect clip (FX-01, FX-02): Replace, Adjust, Apply to, Split, Duplicate and Delete. */
@Composable
internal fun EffectClipTools(vm: EditorViewModel) {
    val a = vm.actions
    Tool(Icons.Outlined.FindReplace, "Replace") { vm.effects.open(EffectPanel.BROWSE) }
    Tool(Icons.Outlined.Tune, "Adjust") { vm.effects.open(EffectPanel.ADJUST) }
    Tool(Icons.Outlined.Layers, "Apply to") { vm.effects.open(EffectPanel.APPLY_TO) }
    Tool(Icons.Outlined.ContentCut, "Split", onClick = a::split)
    Tool(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
    Tool(Icons.Outlined.Delete, "Delete", onClick = a::delete)
}

/** The tools of a selected Adjust or Chroma key clip (COL, VID-11): Adjust, Apply to, Split, Duplicate and Delete. */
@Composable
internal fun ColorClipTools(vm: EditorViewModel) {
    val a = vm.actions
    if (vm.color.selectedAdjust() != null) Tool(Icons.Outlined.Tune, "Adjust") { vm.color.open() }
    else Tool(Icons.Outlined.Tune, "Adjust") { vm.effects.open(EffectPanel.ADJUST) }
    Tool(Icons.Outlined.Layers, "Apply to") { vm.effects.open(EffectPanel.APPLY_TO) }
    Tool(Icons.Outlined.ContentCut, "Split", onClick = a::split)
    Tool(Icons.Outlined.LibraryAdd, "Duplicate", onClick = a::duplicate)
    Tool(Icons.Outlined.Delete, "Delete", onClick = a::delete)
}

/** The controls of one clip sub-level. */
@Composable
internal fun ClipLevelTools(vm: EditorViewModel, view: EditorView, level: ClipLevel) {
    val v = vm.visual
    val clip = v.selectedVisual()
    when (level) {
        // M3 Part C2: Rotate, Mirror and Advanced, CapCut-style; X, Y, Scale and Rotate are on Advanced's rulers.
        ClipLevel.TRANSFORM -> if (clip != null) {
            Tool(Icons.Outlined.Rotate90DegreesCw, "Rotate", onClick = v::rotate90)
            Tool(Icons.Outlined.Flip, "Mirror", selected = clip.visual.flipH, onClick = v::mirror)
            Tool(Icons.Outlined.Tune, "Advanced", onClick = v::openAdvanced)
        }
        // Stretch of the width and height on top of Scale (KF-03), animatable; moved here from Transform.
        ClipLevel.STRETCH -> if (clip != null) {
            val look = v.lookOf(clip.id) ?: clip.visual
            NumberField("Scale X %", look.scaleX * 100) { v.setTransform(scaleX = it / 100) }
            NumberField("Scale Y %", look.scaleY * 100) { v.setTransform(scaleY = it / 100) }
            Tool(Icons.Outlined.RestartAlt, "Reset stretch") { v.setTransform(scaleX = 1.0, scaleY = 1.0) }
        }
        ClipLevel.CROP -> if (clip != null) {
            for (aspect in CropAspect.entries) {
                val icon = when (aspect) {
                    CropAspect.FREE -> Icons.Outlined.CropFree
                    CropAspect.P9_16 -> Icons.Outlined.CropPortrait
                    CropAspect.L16_9 -> Icons.Outlined.Crop169
                    CropAspect.S1_1 -> Icons.Outlined.CropSquare
                    CropAspect.P4_5 -> Icons.Outlined.Crop54
                }
                Tool(icon, aspect.label, selected = view.cropAspect == aspect) { v.chooseCropAspect(aspect) }
            }
            Tool(Icons.Outlined.AutoFixHigh, "Auto-crop", onClick = v::autoCrop)
            Tool(Icons.Outlined.RestartAlt, "Reset crop", onClick = v::resetCrop)
        }
        ClipLevel.FLIP -> if (clip != null) {
            Toggle(Icons.Outlined.Flip, "Horizontal", clip.visual.flipH, v::flipHorizontal)
            Toggle(Icons.Outlined.Flip, "Vertical", clip.visual.flipV, v::flipVertical)
        }
        ClipLevel.OPACITY -> if (clip != null) {
            LiveSlider("Opacity", (v.lookOf(clip.id) ?: clip.visual).opacity.toFloat(), 0f..1f, steps = 99, format = { "${(it * 100).roundToInt()}%" },
                onChange = { v.preview(clip.id, (v.lookOf(clip.id) ?: clip.visual).copy(opacity = it.toDouble())) },
                onDone = { v.commitLive() })
        }
        ClipLevel.CANVAS -> if (clip != null) {
            Tool(Icons.Outlined.FitScreen, "Fit", selected = clip.visual.fit == FitMode.FIT) { v.setFit(FitMode.FIT) }
            Tool(Icons.Outlined.Fullscreen, "Fill", selected = clip.visual.fit == FitMode.FILL) { v.setFit(FitMode.FILL) }
            Tool(Icons.Outlined.FormatColorReset, "None", selected = clip.visual.background == BackgroundKind.NONE) { v.setBackground(BackgroundKind.NONE) }
            Tool(Icons.Outlined.BlurOn, "Blur", selected = clip.visual.background == BackgroundKind.BLUR) { v.setBackground(BackgroundKind.BLUR) }
            for ((name, argb) in BACKGROUND_COLOURS) {
                val selected = clip.visual.background == BackgroundKind.COLOR && clip.visual.backgroundColor == argb
                Swatch(name, Color(argb.toInt()), selected) { v.setBackground(BackgroundKind.COLOR, argb) }
            }
        }
        ClipLevel.SPEED -> v.selectedMoving()?.let { moving ->
            LiveSlider("Speed", moving.speedPercent.toFloat(), Speed.MIN_PERCENT.toFloat()..Speed.MAX_PERCENT.toFloat(),
                steps = (Speed.MAX_PERCENT - Speed.MIN_PERCENT) / 5 - 1, format = { Speed.label(snapPercent(it)) },
                onChange = {}, onDone = { v.setSpeed(snapPercent(it)) })
            Toggle(Icons.Outlined.Speed, "Keep pitch", moving.keepPitch) { v.setKeepPitch(!moving.keepPitch) }
            Tool(Icons.Outlined.ShowChart, CURVE_TOOL, selected = moving.speedCurve != null) { v.open(ClipLevel.CURVE) }
        }
        ClipLevel.BLEND -> if (clip != null) {
            for (mode in BlendMode.entries) Tool(Icons.Outlined.Filter, mode.label, selected = clip.visual.blend == mode) { v.setBlend(mode) }
        }
        ClipLevel.LAYER -> if (clip != null) LayerTools(vm)
        // PRJ-23: a colour clip's colour, from the same swatches as the new-project sheet.
        ClipLevel.CLIP_COLOUR -> if (clip != null && clip.isColor) {
            for (sw in CanvasColor.SWATCHES) Swatch(sw.name, Color(sw.argb), clip.color == sw.argb) { v.setClipColour(sw.argb) }
        }
        else -> Unit // text levels: TextLevelTools
    }
}

/** The Layer sub-level (M3 Part B2), for video, photo and text clips. */
@Composable
internal fun LayerTools(vm: EditorViewModel) {
    for (move in LayerMove.entries) {
        val icon = when (move) {
            LayerMove.FORWARD -> Icons.Outlined.ArrowUpward
            LayerMove.BACKWARD -> Icons.Outlined.ArrowDownward
            LayerMove.TO_FRONT -> Icons.Outlined.VerticalAlignTop
            LayerMove.TO_BACK -> Icons.Outlined.VerticalAlignBottom
        }
        Tool(icon, move.label) { vm.visual.layer(move) }
    }
}


/** A slider that shows its value while dragging and reports the end once (one undo step). */
@Composable
internal fun LiveSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, format: (Float) -> String, onChange: (Float) -> Unit, onDone: (Float) -> Unit) {
    var current by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) current = value }
    Row(Modifier.width(320.dp).height(toolbarHeight()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FitText(format(current), Modifier.width(52.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        Slider(
            value = current, onValueChange = { dragging = true; current = it; onChange(it) },
            onValueChangeFinished = { dragging = false; onDone(current) },
            valueRange = range, steps = steps,
            modifier = Modifier.width(250.dp).semantics { contentDescription = label },
        )
    }
}

/** A number typed in place; applied with the keyboard's Done (one undo step). */
@Composable
internal fun NumberField(label: String, value: Double, onCommit: (Double) -> Unit) {
    val shown = String.format(Locale.ROOT, "%.1f", value)
    var text by remember(shown) { mutableStateOf(shown) }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, singleLine = true,
        label = { Text(label, fontSize = 10.sp) },
        textStyle = TextStyle(fontSize = 13.sp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { text.replace(',', '.').toDoubleOrNull()?.let(onCommit) }),
        modifier = Modifier.width(92.dp).padding(horizontal = 2.dp).semantics { contentDescription = label },
    )
}

@Composable
internal fun Swatch(name: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(TOOL_BUTTON_WIDTH, toolbarHeight()).clickable(onClickLabel = name, onClick = onClick).semantics { contentDescription = "Colour $name" }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(color)
                .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape),
        )
    }
}
