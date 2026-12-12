package com.vedit.feature.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BlurLinear
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Deblur
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.InvertColors
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.RoundedCorner
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Height
import androidx.compose.material.icons.outlined.WidthNormal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.visual.ClipMask
import com.vedit.core.model.visual.MaskShape
import kotlin.math.roundToInt

/** The value the Mask level's slider changes (VID-12). */
enum class MaskParam(val label: String, val range: ClosedFloatingPointRange<Float>) {
    SIZE("Size", ClipMask.MIN_SIZE.toFloat()..2f),
    FEATHER("Feather", 0f..ClipMask.MAX_FEATHER.toFloat()),
    X("Move X", -1f..1f),
    Y("Move Y", -1f..1f),
    WIDTH("Width", ClipMask.MIN_SIZE.toFloat()..2f),
    HEIGHT("Height", ClipMask.MIN_SIZE.toFloat()..2f),
    ROTATE("Rotate", -180f..180f),
    ROUND("Round", 0f..1f);

    fun get(m: ClipMask): Float = when (this) {
        SIZE -> maxOf(m.width, m.height).toFloat()
        FEATHER -> m.feather.toFloat()
        X -> m.x.toFloat()
        Y -> m.y.toFloat()
        WIDTH -> m.width.toFloat()
        HEIGHT -> m.height.toFloat()
        ROTATE -> m.rotation.toFloat()
        ROUND -> m.roundness.toFloat()
    }

    /** [m] with this value set to [f]; Size keeps the shape's proportions. */
    fun set(m: ClipMask, f: Float): ClipMask = when (this) {
        SIZE -> {
            val k = f / maxOf(m.width, m.height)
            m.copy(width = m.width * k, height = m.height * k)
        }
        FEATHER -> m.copy(feather = f.toDouble())
        X -> m.copy(x = f.toDouble())
        Y -> m.copy(y = f.toDouble())
        WIDTH -> m.copy(width = f.toDouble())
        HEIGHT -> m.copy(height = f.toDouble())
        ROTATE -> m.copy(rotation = f.toDouble())
        ROUND -> m.copy(roundness = f.toDouble())
    }.clamped()

    fun format(f: Float): String = when (this) {
        ROTATE -> "${f.roundToInt()}°"
        else -> "${(f * 100).roundToInt()}%"
    }

    /** The values that change the look of [shape]. */
    fun appliesTo(shape: MaskShape): Boolean = when (this) {
        SIZE, WIDTH -> shape == MaskShape.CIRCLE || shape == MaskShape.RECTANGLE
        HEIGHT -> shape != MaskShape.LINEAR
        ROUND -> shape == MaskShape.RECTANGLE
        else -> true
    }

    val icon: ImageVector
        get() = when (this) {
            SIZE -> Icons.Outlined.OpenInFull
            FEATHER -> Icons.Outlined.Deblur
            X -> Icons.Outlined.SwapHoriz
            Y -> Icons.Outlined.SwapVert
            WIDTH -> Icons.Outlined.WidthNormal
            HEIGHT -> Icons.Outlined.Height
            ROTATE -> Icons.Outlined.Rotate90DegreesCw
            ROUND -> Icons.Outlined.RoundedCorner
        }
}

/** Only video and photo clips take masks (VID-12). */
internal fun maskable(c: Clip?): Boolean = c != null && (c.kind == ClipKind.VIDEO || c.kind == ClipKind.IMAGE)

internal fun MaskShape.icon(): ImageVector = when (this) {
    MaskShape.LINEAR -> Icons.Outlined.HorizontalRule
    MaskShape.MIRROR -> Icons.Outlined.ViewDay
    MaskShape.CIRCLE -> Icons.Outlined.Circle
    MaskShape.RECTANGLE -> Icons.Outlined.CropSquare
}

/**
 * The Mask level (VID-12): with no mask, the shapes; with one, a slider for the chosen value first, then the values,
 * Invert, and the shapes (None removes it). Slider moves show live and commit as one undo step.
 */
@Composable
internal fun MaskLevelTools(vm: EditorViewModel, clip: Clip) {
    val v = vm.visual
    // [clip] comes from the timeline the toolbar draws, so this level redraws after every edit.
    val look = v.lookOf(clip.id) ?: clip.visual
    val mask = look.mask
    var param by remember(clip.id) { mutableStateOf(MaskParam.SIZE) }
    fun commit(m: ClipMask?) = vm.edit { t, fm -> KeyframeEdits.setVisualAt(t, fm, listOf(clip.id), vm.view.value.playheadUs) { it.copy(mask = m) } }
    if (mask != null) {
        val p = param.takeIf { it.appliesTo(mask.shape) } ?: MaskParam.FEATHER
        LiveSlider("Mask ${p.label}", p.get(mask), p.range, steps = 0, format = p::format,
            onChange = { f -> v.preview(clip.id, look.copy(mask = p.set(mask, f))) },
            onDone = { v.commitLive() })
        for (each in MaskParam.entries) if (each.appliesTo(mask.shape)) Tool(each.icon, each.label, selected = each == p) { param = each }
        Toggle(Icons.Outlined.InvertColors, "Invert", mask.invert) { commit(mask.copy(invert = !mask.invert)) }
    }
    Tool(Icons.Outlined.Block, "None", selected = mask == null) { if (mask != null) commit(null) }
    for (shape in MaskShape.entries) {
        Tool(shape.icon(), shape.label, selected = mask?.shape == shape) {
            if (mask?.shape != shape) commit(ClipMask.default(shape))
        }
    }
}

internal const val MASK_TOOL = "Mask"

/** The Mask tool's icon on the clip level. */
internal val MASK_ICON: ImageVector get() = Icons.Outlined.BlurLinear
