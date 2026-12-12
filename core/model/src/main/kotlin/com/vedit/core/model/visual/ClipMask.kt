package com.vedit.core.model.visual

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The shapes a clip mask can have (VID-12). */
@Serializable
enum class MaskShape(val label: String) {
    /** A straight edge through the centre: the side above it is kept. */
    LINEAR("Linear"),
    /** A band of [ClipMask.height] through the centre. */
    MIRROR("Mirror"),
    /** An ellipse of [ClipMask.width] × [ClipMask.height]. */
    CIRCLE("Circle"),
    /** A rectangle with corners rounded by [ClipMask.roundness]. */
    RECTANGLE("Rectangle"),
}

/**
 * A shape mask on a video or photo clip (VID-12, schema v14): only the part of the clip inside the shape is drawn,
 * with a soft edge of [feather]. The mask lives in the clip's own box (the cropped picture as it is placed, before its
 * rotation), so it moves, scales and turns with the clip.
 *
 * - [x], [y]: the shape's centre, offset from the box centre in box widths and heights.
 * - [width], [height]: the shape's size in the box's short side (1.0 = as long as the short side).
 * - [rotation]: degrees, clockwise, on top of the clip's own rotation.
 * - [feather]: the soft edge's width in the box's short side, 0..[MAX_FEATHER].
 * - [roundness]: rectangle corners, 0 (square) to 1 (half the shorter side).
 * - [invert]: keep the outside instead.
 */
@Serializable
data class ClipMask(
    val shape: MaskShape,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val width: Double = 0.6,
    val height: Double = 0.6,
    val rotation: Double = 0.0,
    val feather: Double = 0.0,
    val roundness: Double = 0.0,
    val invert: Boolean = false,
) {
    fun clamped(): ClipMask = copy(
        x = finite(x).coerceIn(-MAX_OFFSET, MAX_OFFSET),
        y = finite(y).coerceIn(-MAX_OFFSET, MAX_OFFSET),
        width = finite(width, 0.6).coerceIn(MIN_SIZE, MAX_SIZE),
        height = finite(height, 0.6).coerceIn(MIN_SIZE, MAX_SIZE),
        rotation = finite(rotation).coerceIn(-360.0, 360.0),
        feather = finite(feather).coerceIn(0.0, MAX_FEATHER),
        roundness = finite(roundness).coerceIn(0.0, 1.0),
    )

    companion object {
        const val MIN_SIZE = 0.02
        const val MAX_SIZE = 4.0
        const val MAX_OFFSET = 1.5
        const val MAX_FEATHER = 0.5

        /** A new mask of [shape] as the Mask tool adds it: centred, with a little feather. */
        fun default(shape: MaskShape): ClipMask = when (shape) {
            MaskShape.LINEAR -> ClipMask(shape, width = 1.0, height = 1.0, feather = 0.05)
            MaskShape.MIRROR -> ClipMask(shape, width = 1.0, height = 0.4, feather = 0.05)
            MaskShape.CIRCLE -> ClipMask(shape, width = 0.7, height = 0.7, feather = 0.05)
            MaskShape.RECTANGLE -> ClipMask(shape, width = 0.8, height = 0.6, feather = 0.02, roundness = 0.1)
        }

        private fun finite(d: Double, fallback: Double = 0.0) = if (d.isFinite()) d else fallback
    }
}

/**
 * Mask maths (VID-12), shared by the compositor's shader (the same formulas, see `MaskGlsl` in :engine:render) and
 * the unit tests. Everything is in canvas pixels of the clip's box, so a mask looks the same at any preview scale
 * and in export.
 */
object MaskMath {
    /**
     * The affine map from the box's quad coordinates (u, v: 0..1 across the box, y down) to the mask's own frame
     * (pixels from the shape's centre, along its rotated axes): `lx = a u + c v + e`, `ly = b u + d v + f`, returned
     * as [a, b, c, d, e, f].
     */
    fun quadToLocal(mask: ClipMask, boxWidth: Double, boxHeight: Double): DoubleArray {
        val r = Math.toRadians(mask.rotation)
        val cs = cos(r)
        val sn = sin(r)
        // Box pixels from the shape's centre: px = (u - 0.5 - x) W, py = (v - 0.5 - y) H; then rotate by -rotation.
        val ox = -(0.5 + mask.x) * boxWidth
        val oy = -(0.5 + mask.y) * boxHeight
        return doubleArrayOf(
            boxWidth * cs, -boxWidth * sn,
            boxHeight * sn, boxHeight * cs,
            ox * cs + oy * sn, -ox * sn + oy * cs,
        )
    }

    /** Half the shape's width and height in pixels. */
    fun halfSize(mask: ClipMask, boxWidth: Double, boxHeight: Double): Pair<Double, Double> {
        val short = min(boxWidth, boxHeight)
        return mask.width * short / 2 to mask.height * short / 2
    }

    /** Width of the soft edge in pixels, at least [pixel] so even a hard edge is smooth. */
    fun featherPx(mask: ClipMask, boxWidth: Double, boxHeight: Double, pixel: Double = 1.0): Double =
        max(mask.feather * min(boxWidth, boxHeight), pixel)

    /** Signed distance in pixels from the shape's edge at mask-frame point ([lx], [ly]): negative inside. */
    fun distance(shape: MaskShape, lx: Double, ly: Double, halfW: Double, halfH: Double, roundness: Double): Double = when (shape) {
        MaskShape.LINEAR -> ly
        MaskShape.MIRROR -> abs(ly) - halfH
        MaskShape.CIRCLE -> (hypot(lx / halfW, ly / halfH) - 1.0) * min(halfW, halfH)
        MaskShape.RECTANGLE -> {
            val rr = roundness * min(halfW, halfH)
            val qx = abs(lx) - halfW + rr
            val qy = abs(ly) - halfH + rr
            hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - rr
        }
    }

    /** How much of the clip shows at quad point ([u], [v]): 0..1, the shader's `maskCoverage`. */
    fun coverage(mask: ClipMask, u: Double, v: Double, boxWidth: Double, boxHeight: Double, pixel: Double = 1.0): Double {
        val m = quadToLocal(mask, boxWidth, boxHeight)
        val lx = m[0] * u + m[2] * v + m[4]
        val ly = m[1] * u + m[3] * v + m[5]
        val (hw, hh) = halfSize(mask, boxWidth, boxHeight)
        val d = distance(mask.shape, lx, ly, hw, hh, mask.roundness)
        val c = smoothstep(0.5 - d / featherPx(mask, boxWidth, boxHeight, pixel))
        return if (mask.invert) 1.0 - c else c
    }

    /** GLSL's smoothstep(0, 1, t). */
    fun smoothstep(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return x * x * (3 - 2 * x)
    }
}
