package com.vedit.engine.render.plan

/**
 * Where a picture lands on the project canvas: a rectangle in canvas pixels (origin top-left, y down),
 * and the clockwise rotation applied to the picture to draw it upright inside that rectangle.
 *
 * Floating point is fine here: these are pixel positions, not timeline times.
 */
data class Placement(
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
    /** 0, 90, 180 or 270. */
    val rotationDegrees: Int,
) {
    val right: Double get() = left + width
    val bottom: Double get() = top + height

    /** True if this rectangle covers the whole [canvasWidth]×[canvasHeight] canvas (to within half a pixel). */
    fun coversCanvas(canvasWidth: Int, canvasHeight: Int): Boolean =
        left <= EDGE_SLOP && top <= EDGE_SLOP && right >= canvasWidth - EDGE_SLOP && bottom >= canvasHeight - EDGE_SLOP

    private companion object {
        const val EDGE_SLOP = 0.5
    }
}

/**
 * The placement every visual clip uses until Milestone 3 brings transforms: fit (contain) the upright
 * picture inside the canvas, keeping its shape, and centre it. The rest of the canvas stays black.
 * A portrait screen recording in a 16:9 project is therefore small with black bars: that is correct.
 */
object Fit {
    /**
     * [sourceWidth]×[sourceHeight] are the stored (coded) picture size; [rotationDegrees] is the clockwise
     * rotation the file asks the player to apply (90 and 270 swap the displayed width and height).
     */
    fun place(sourceWidth: Int, sourceHeight: Int, rotationDegrees: Int, canvasWidth: Int, canvasHeight: Int): Placement {
        require(sourceWidth > 0 && sourceHeight > 0) { "Source size must be positive: ${sourceWidth}x$sourceHeight" }
        require(canvasWidth > 0 && canvasHeight > 0) { "Canvas size must be positive: ${canvasWidth}x$canvasHeight" }
        val rotation = normalizeRotation(rotationDegrees)
        val sideways = rotation == 90 || rotation == 270
        val shownW = (if (sideways) sourceHeight else sourceWidth).toDouble()
        val shownH = (if (sideways) sourceWidth else sourceHeight).toDouble()
        val scale = minOf(canvasWidth / shownW, canvasHeight / shownH)
        val w = shownW * scale
        val h = shownH * scale
        return Placement((canvasWidth - w) / 2.0, (canvasHeight - h) / 2.0, w, h, rotation)
    }

    /** Any angle to the nearest of 0, 90, 180 and 270. */
    fun normalizeRotation(degrees: Int): Int {
        val d = ((degrees % 360) + 360) % 360
        return ((d + 45) / 90 % 4) * 90
    }
}
