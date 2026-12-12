package com.vedit.core.model.ai

import com.vedit.core.model.PackedAlpha

/** The coded size of a packed-alpha video (AI-06): the picture's part and the whole frame. */
data class PackedSize(val layout: PackedAlpha, val pictureWidth: Int, val pictureHeight: Int) {
    val codedWidth: Int get() = if (layout == PackedAlpha.RIGHT) pictureWidth * 2 else pictureWidth
    val codedHeight: Int get() = if (layout == PackedAlpha.BELOW) pictureHeight * 2 else pictureHeight
}

/**
 * Pure maths of the video cut-out (AI-06): how a picture and its alpha share one coded frame, the sizes an encoder is
 * asked for, and the turn between a frame as stored and as shown. Unit-tested; the job in the AI engine uses it.
 */
object PackedAlphaMath {
    /**
     * The alpha goes along the picture's shorter coded side, so the frame stays as square as it can: a landscape
     * frame gets it below, a portrait one to its right.
     */
    fun layoutFor(width: Int, height: Int): PackedAlpha = if (width >= height) PackedAlpha.BELOW else PackedAlpha.RIGHT

    /**
     * The sizes to try, largest first: the picture at full size, then smaller in steps of 1/8, each side even, down to
     * [minShortSide] on the shorter side. The caller keeps the first one the encoder reports it supports
     * ([isSupported], which knows the encoder's own alignment); null when none is.
     */
    fun chooseSize(width: Int, height: Int, minShortSide: Int = 240, isSupported: (Int, Int) -> Boolean): PackedSize? {
        require(width > 0 && height > 0) { "Size must be positive: ${width}x$height" }
        val layout = layoutFor(width, height)
        for (eighths in 8 downTo 1) {
            val w = alignEven(width * eighths / 8)
            val h = alignEven(height * eighths / 8)
            if (minOf(w, h) < minOf(minShortSide, alignEven(minOf(width, height)))) break
            val s = PackedSize(layout, w, h)
            if (isSupported(s.codedWidth, s.codedHeight)) return s
        }
        return null
    }

    /** Rounded down to an even number, at least 2. */
    fun alignEven(v: Int): Int = maxOf(2, v / 2 * 2)

    /** The point of a stored frame (fractions, y down) shown at upright point ([ux], [uy]) after a clockwise turn of [rotation]. */
    fun uprightToCoded(ux: Double, uy: Double, rotation: Int): Pair<Double, Double> = when (norm(rotation)) {
        90 -> uy to 1 - ux
        180 -> 1 - ux to 1 - uy
        270 -> 1 - uy to ux
        else -> ux to uy
    }

    /** The inverse of [uprightToCoded]. */
    fun codedToUpright(cx: Double, cy: Double, rotation: Int): Pair<Double, Double> = when (norm(rotation)) {
        90 -> 1 - cy to cx
        180 -> 1 - cx to 1 - cy
        270 -> cy to 1 - cx
        else -> cx to cy
    }

    /**
     * Where the picture part of a packed frame shows once the frame is turned upright by [rotation] (as thumbnails are
     * extracted): left, top, right, bottom in fractions of the upright frame.
     */
    fun uprightPictureRect(layout: PackedAlpha, rotation: Int): DoubleArray {
        val (cr, cb) = if (layout == PackedAlpha.RIGHT) 0.5 to 1.0 else 1.0 to 0.5
        val a = codedToUpright(0.0, 0.0, rotation)
        val b = codedToUpright(cr, cb, rotation)
        return doubleArrayOf(minOf(a.first, b.first), minOf(a.second, b.second), maxOf(a.first, b.first), maxOf(a.second, b.second))
    }

    /** The upright size of a [width]×[height] stored frame turned by [rotation]. */
    fun uprightSize(width: Int, height: Int, rotation: Int): Pair<Int, Int> = if (norm(rotation) % 180 == 90) height to width else width to height

    /** The size a frame is given to the segmenter at: the upright frame with its longer side at most [maxSide]. */
    fun analysisSize(uprightWidth: Int, uprightHeight: Int, maxSide: Int = 512): Pair<Int, Int> {
        val longer = maxOf(uprightWidth, uprightHeight)
        if (longer <= maxSide) return uprightWidth to uprightHeight
        val f = maxSide.toDouble() / longer
        return maxOf(1, Math.round(uprightWidth * f).toInt()) to maxOf(1, Math.round(uprightHeight * f).toInt())
    }

    /** Bilinear sample of a row-major [w]×[h] [alpha] at fractional point ([fx], [fy]) (0..1, pixel centres at (i + 0.5) / w). */
    fun sample(alpha: FloatArray, w: Int, h: Int, fx: Double, fy: Double): Float {
        val x = (fx * w - 0.5).coerceIn(0.0, (w - 1).toDouble())
        val y = (fy * h - 0.5).coerceIn(0.0, (h - 1).toDouble())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = minOf(x0 + 1, w - 1)
        val y1 = minOf(y0 + 1, h - 1)
        val ax = (x - x0).toFloat()
        val ay = (y - y0).toFloat()
        val top = alpha[y0 * w + x0] * (1 - ax) + alpha[y0 * w + x1] * ax
        val bottom = alpha[y1 * w + x0] * (1 - ax) + alpha[y1 * w + x1] * ax
        return top * (1 - ay) + bottom * ay
    }

    /** Alpha 0..1 as limited-range luma (16..235), the grey the matte half stores. */
    fun lumaOf(alpha: Float): Int = 16 + Math.round(alpha.coerceIn(0f, 1f) * 219f)

    private fun norm(r: Int): Int = ((r % 360) + 360) % 360
}
