package com.vedit.engine.render.plan

/** A rectangle in whole pixels, origin top-left, y down. */
data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/**
 * Where the project canvas sits inside the preview area (PRV-01, UI-05): as large as the area allows
 * at the canvas's shape, and centred, with black bars on the two other sides. Used by the preview's
 * GL viewport and by the editor layout, so both always agree, at every size the divider, a rotation
 * or full screen produces.
 */
object CanvasPlacement {
    fun fit(areaWidth: Int, areaHeight: Int, canvasWidth: Int, canvasHeight: Int): PixelRect {
        if (areaWidth <= 0 || areaHeight <= 0) return PixelRect(0, 0, 0, 0)
        require(canvasWidth > 0 && canvasHeight > 0) { "Canvas size must be positive: ${canvasWidth}x$canvasHeight" }
        // Integer maths: the limiting side fills the area exactly; the other is rounded to the nearest pixel.
        val widthLimited = areaWidth.toLong() * canvasHeight <= areaHeight.toLong() * canvasWidth
        val w: Int
        val h: Int
        if (widthLimited) {
            w = areaWidth
            h = ((areaWidth.toLong() * canvasHeight * 2 + canvasWidth) / (canvasWidth * 2L)).toInt().coerceIn(1, areaHeight)
        } else {
            h = areaHeight
            w = ((areaHeight.toLong() * canvasWidth * 2 + canvasHeight) / (canvasHeight * 2L)).toInt().coerceIn(1, areaWidth)
        }
        return PixelRect((areaWidth - w) / 2, (areaHeight - h) / 2, w, h)
    }
}
