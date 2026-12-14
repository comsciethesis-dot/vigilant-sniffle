package com.vedit.feature.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.runtime.Composable
import com.vedit.core.model.timeline.ClipKind
import kotlin.math.roundToInt

/** Colours offered for text, outlines, shadows and boxes (ARGB). */
val TEXT_COLOURS: List<Pair<String, Long>> = listOf(
    "White" to 0xFFFFFFFF, "Black" to 0xFF000000, "Yellow" to 0xFFFFEB3B, "Red" to 0xFFE53935, "Pink" to 0xFFFF4FD8,
    "Orange" to 0xFFFB8C00, "Green" to 0xFF43A047, "Cyan" to 0xFF00BCD4, "Blue" to 0xFF1E88E5, "Purple" to 0xFF8E24AA, "Grey" to 0xFF9E9E9E,
)

const val TEXT_INPUT_DESCRIPTION = "Text"

/** The text clip tool that shows a text for the whole video (TXT-14). */
const val LASTING_TEXT = "Lasting text"

/**
 * The clip tools for a selected text clip or subtitle cue (TXT-01..TXT-09). Edit text and Style open the
 * text sheet on the tab used last, Presets on its tab (M3 Part B2, Part C); the rest open in place.
 */
@Composable
internal fun TextClipTools(vm: EditorViewModel, h: ToolbarHandlers) {
    val clip = vm.text.selected() ?: return
    val t = vm.text
    fun open(level: ClipLevel) = vm.visual.open(level)
    Tool(Icons.Outlined.Edit, "Edit text") { t.openSheet(keyboard = true) }
    // Style reopens the sheet on the tab used last (Fonts, Styles or Presets); the Fonts tab replaced the Font button.
    Tool(Icons.Outlined.Palette, if (clip.kind == ClipKind.SUBTITLE) "Track style" else "Style") { t.openSheet() }
    Tool(Icons.Outlined.Animation, if (clip.kind == ClipKind.SUBTITLE) "Track animation" else "Animation") { t.openSheet(TextTab.ANIMATIONS) }
    Tool(Icons.Outlined.AutoAwesome, "Presets") { t.openSheet(TextTab.PRESETS) }
    if (clip.kind == ClipKind.TEXT) {
        // TXT-14: shows the text for the whole video, start to end, and keeps it so when the video changes.
        Toggle(Icons.Outlined.AllInclusive, LASTING_TEXT, clip.lasting) { t.setLasting(!clip.lasting) }
        Tool(Icons.Outlined.OpenWith, "Transform") { open(ClipLevel.TRANSFORM) }
        Tool(Icons.Outlined.Tune, "Advanced", onClick = vm.visual::openAdvanced) // KF-11, as on video and photo clips
        Tool(Icons.Outlined.OpenInFull, "Stretch") { open(ClipLevel.STRETCH) }
        Tool(Icons.Outlined.FlipToFront, "Layer") { open(ClipLevel.LAYER) }
        Tool(Icons.Outlined.Opacity, "Opacity") { open(ClipLevel.OPACITY) }
        Tool(Icons.Outlined.Layers, "Blend") { open(ClipLevel.BLEND) }
    } else {
        Tool(Icons.Outlined.Schedule, "Timing") { open(ClipLevel.TIMING) }
        Tool(Icons.Outlined.VerticalAlignBottom, "Position") { open(ClipLevel.POSITION) }
        Tool(Icons.Outlined.AddComment, "Add cue", onClick = t::addCue)
        t.trackOf(clip)?.let { track -> Tool(Icons.Outlined.FileDownload, "Export SRT") { h.onExportSrt(track.id, track.name) } }
    }
}

/** The subtitle cue sub-levels (Timing, Position); returns false if [level] isn't one of them. */
@Composable
internal fun TextLevelTools(vm: EditorViewModel, view: EditorView, level: ClipLevel): Boolean {
    if (level !in TEXT_LEVELS) return false
    val t = vm.text
    val clip = t.selected() ?: return true
    when (level) {
        ClipLevel.TIMING -> {
            NumberField("Start s", clip.startUs / 1e6) { s -> t.setTiming((s * 1e6).roundToLong(), clip.endUs) }
            NumberField("End s", clip.endUs / 1e6) { s -> t.setTiming(clip.startUs, (s * 1e6).roundToLong()) }
            Tool(Icons.Outlined.Schedule, "Start at playhead") { t.setTiming(view.playheadUs, clip.endUs) }
            Tool(Icons.Outlined.Schedule, "End at playhead") { t.setTiming(clip.startUs, view.playheadUs) }
        }
        ClipLevel.POSITION -> {
            val y = t.trackOf(clip)?.subtitleY ?: 0.0
            LiveSlider("Height", (-y).toFloat(), -0.5f..0.5f, 0, { "${((0.5 - it) * 100).roundToInt()}% down" },
                onChange = {}, onDone = { v -> t.setSubtitleY(-v.toDouble()) })
        }
        else -> Unit
    }
    return true
}

private fun Double.roundToLong(): Long = Math.round(this)

/** Levels drawn by [TextLevelTools]; the text sheet (TEXT_EDIT) replaces the toolbar instead. */
private val TEXT_LEVELS = setOf(ClipLevel.TEXT_EDIT, ClipLevel.TIMING, ClipLevel.POSITION)
