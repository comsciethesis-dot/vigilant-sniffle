package com.vedit.engine.render.plan

import com.vedit.core.model.visual.ClipMask
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.MaskMath
import com.vedit.core.model.visual.MaskShape

/**
 * A clip mask (VID-12) as the layer shaders take it (`uMask*` in Shaders): the shape's number, the quad-to-mask rows,
 * half size, corner radius and soft edge in canvas pixels of the clip's box. Pure, from [MaskMath].
 */
class MaskUniforms(
    val shape: Int,
    val row0: FloatArray,
    val row1: FloatArray,
    val halfWidth: Float,
    val halfHeight: Float,
    val round: Float,
    val feather: Float,
    val invert: Boolean,
) {
    companion object {
        /** The uniforms for [mask] on a clip placed at [g], or null for no mask. */
        fun of(mask: ClipMask?, g: LayerGeometry): MaskUniforms? {
            if (mask == null || g.width <= 0 || g.height <= 0) return null
            val m = MaskMath.quadToLocal(mask, g.width, g.height)
            val (hw, hh) = MaskMath.halfSize(mask, g.width, g.height)
            return MaskUniforms(
                shape = mask.shape.ordinal + 1,
                row0 = floatArrayOf(m[0].toFloat(), m[2].toFloat(), m[4].toFloat()),
                row1 = floatArrayOf(m[1].toFloat(), m[3].toFloat(), m[5].toFloat()),
                halfWidth = hw.toFloat(),
                halfHeight = hh.toFloat(),
                round = if (mask.shape == MaskShape.RECTANGLE) (mask.roundness * minOf(hw, hh)).toFloat() else 0f,
                feather = MaskMath.featherPx(mask, g.width, g.height).toFloat(),
                invert = mask.invert,
            )
        }
    }
}
