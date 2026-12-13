package com.vedit.core.model.visual

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** How the cropped picture is sized on the canvas before the clip's own scale (VID-06). */
@Serializable
enum class FitMode { FIT, FILL }

/** What is drawn across the whole canvas behind a clip (VID-06). NONE leaves what is below (black at the bottom). */
@Serializable
enum class BackgroundKind { NONE, COLOR, BLUR }

/** Blend modes (VID-08). Separable W3C compositing formulas on the 8-bit SDR values ([BlendMath]). */
@Serializable
enum class BlendMode(val label: String) {
    NORMAL("Normal"), MULTIPLY("Multiply"), SCREEN("Screen"), OVERLAY("Overlay"), LIGHTEN("Lighten"), DARKEN("Darken"),
}

/**
 * Crop (VID-03) in fractions of the upright picture (after the file's rotation): 0,0 is the top-left
 * corner, 1,1 the bottom-right.
 */
@Serializable
data class CropRect(val left: Double = 0.0, val top: Double = 0.0, val right: Double = 1.0, val bottom: Double = 1.0) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top
    val isFull: Boolean get() = left == 0.0 && top == 0.0 && right == 1.0 && bottom == 1.0

    /** Kept inside the picture and at least [MIN_SIZE] wide and high. */
    fun clamped(): CropRect {
        val l = left.coerceIn(0.0, 1.0 - MIN_SIZE)
        val t = top.coerceIn(0.0, 1.0 - MIN_SIZE)
        return CropRect(l, t, right.coerceIn(l + MIN_SIZE, 1.0), bottom.coerceIn(t + MIN_SIZE, 1.0))
    }

    companion object {
        val FULL = CropRect()
        const val MIN_SIZE = 0.05
    }
}

/**
 * How a visual clip is drawn (VID-02..VID-08). Stored in the manifest with each clip (schema v3).
 * Floating point is fine here: these are picture positions, never timeline times.
 *
 * - [x], [y]: the clip's centre, offset from the canvas centre in fractions of the canvas width and
 *   height (0, 0 = centred; 0.5 puts the centre on the right or bottom edge).
 * - [scale]: 1.0 is the size given by [fit] (the cropped picture fitted into, or filling, the canvas).
 * - [scaleX], [scaleY]: extra stretch of the width and height on top of [scale] (KF-03, schema v6); 1.0 = none.
 * - [rotation]: degrees, clockwise on screen, unbounded like CapCut (M3 Part C2): 450 is one full turn
 *   and 90°, -720 two turns the other way. Never wrapped, so keyframes at 0 and 1080 spin three times.
 * - [flipH], [flipV]: mirror the picture inside its box.
 * - [opacity]: 0..1.
 * - [background], [backgroundColor] (ARGB): drawn over the whole canvas under this clip.
 * - [mask]: a shape mask (VID-12) in the clip's own box.
 * - [pictureTurn]: stabilization's turn of the picture inside its box, never stored.
 */
@Serializable
data class ClipVisual(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val scale: Double = 1.0,
    val scaleX: Double = 1.0,
    val scaleY: Double = 1.0,
    val rotation: Double = 0.0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val crop: CropRect = CropRect.FULL,
    val opacity: Double = 1.0,
    val fit: FitMode = FitMode.FIT,
    val background: BackgroundKind = BackgroundKind.NONE,
    val backgroundColor: Long = 0xFF000000,
    val blend: BlendMode = BlendMode.NORMAL,
    /** A shape mask (VID-12, schema v14), or null for none. Not animated by keyframes. */
    val mask: ClipMask? = null,
    /**
     * Stabilization's turn of the picture inside its own box (VID-16), degrees clockwise. Set only by
     * [Stabilization.applyTo] for the frame being drawn, never stored: the box stays where the clip's look puts it and
     * the picture turns inside it, so the tilt never shows as tilted edges.
     */
    @Transient val pictureTurn: Double = 0.0,
) {
    /** True if the transform part (position, scale, rotation) is the default. */
    val isIdentityTransform: Boolean get() = x == 0.0 && y == 0.0 && scale == 1.0 && scaleX == 1.0 && scaleY == 1.0 && normalizedRotation(rotation) == 0.0

    /** Values kept in their valid ranges. */
    fun clamped(): ClipVisual = copy(
        x = x.coerceIn(-MAX_OFFSET, MAX_OFFSET),
        y = y.coerceIn(-MAX_OFFSET, MAX_OFFSET),
        scale = scale.coerceIn(MIN_SCALE, MAX_SCALE),
        scaleX = scaleX.coerceIn(MIN_SCALE, MAX_SCALE),
        scaleY = scaleY.coerceIn(MIN_SCALE, MAX_SCALE),
        rotation = if (rotation.isFinite()) rotation.coerceIn(-MAX_ROTATION, MAX_ROTATION) else 0.0,
        crop = crop.clamped(),
        opacity = opacity.coerceIn(0.0, 1.0),
        mask = mask?.clamped(),
    )

    companion object {
        val DEFAULT = ClipVisual()
        const val MIN_SCALE = 0.05
        const val MAX_SCALE = 20.0
        /** The centre may go this far past the canvas edge (in canvas widths or heights from the centre). */
        const val MAX_OFFSET = 2.0
        /** Rotation is unbounded in use; this only keeps typed nonsense (1e300) out of the manifest. */
        const val MAX_ROTATION = 360.0 * 10_000

        /** [deg] rotated by one Rotate tap: +90, never wrapped, so four taps from 0 give 360 (M3 Part C2). */
        fun rotatedQuarter(deg: Double): Double = deg + 90.0

        /** Any angle to (-180, 180], for comparing how a clip looks (never stored: rotation stays unbounded). */
        fun normalizedRotation(deg: Double): Double {
            var d = deg % 360.0
            if (d <= -180.0) d += 360.0
            if (d > 180.0) d -= 360.0
            return if (d == -0.0) 0.0 else d
        }
    }
}
