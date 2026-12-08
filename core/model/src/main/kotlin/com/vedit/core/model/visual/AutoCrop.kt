package com.vedit.core.model.visual

/** One sampled frame as 8-bit luma, row by row. */
class LumaFrame(val width: Int, val height: Int, val luma: ByteArray) {
    init { require(luma.size == width * height) { "luma has ${luma.size} values for ${width}x$height" } }
    fun at(x: Int, y: Int): Int = luma[y * width + x].toInt() and 0xFF
}

/**
 * Auto-crop of black bars (VID-19). A border row or column is a bar when, in every sampled frame, it is
 * dark (mean luma ≤ [DARK_MEAN]) and uniform (nearly every pixel ≤ [DARK_PIXEL]). Bars are found from
 * each edge inwards and must be the same on every frame, so one dark scene doesn't crop the picture.
 * Returns the crop in fractions of the upright picture, or null when there are no bars.
 */
object AutoCrop {
    const val DARK_MEAN = 24
    const val DARK_PIXEL = 40
    /** Fraction of a line's pixels that may be brighter (noise, a logo in the corner). */
    const val BRIGHT_ALLOWED = 0.02
    /** Bars thinner than this fraction of the side are ignored (encoder edge noise). */
    const val MIN_BAR = 0.01

    fun detect(frames: List<LumaFrame>): CropRect? {
        if (frames.isEmpty()) return null
        val w = frames[0].width
        val h = frames[0].height
        require(frames.all { it.width == w && it.height == h }) { "frames differ in size" }
        val top = (0 until h / 2).takeWhile { y -> frames.all { darkLine(it, y, horizontal = true) } }.count()
        val bottom = (h - 1 downTo h / 2).takeWhile { y -> frames.all { darkLine(it, y, horizontal = true) } }.count()
        val left = (0 until w / 2).takeWhile { x -> frames.all { darkLine(it, x, horizontal = false) } }.count()
        val right = (w - 1 downTo w / 2).takeWhile { x -> frames.all { darkLine(it, x, horizontal = false) } }.count()
        fun keep(n: Int, side: Int) = if (n < side * MIN_BAR) 0 else n
        val t = keep(top, h)
        val b = keep(bottom, h)
        val l = keep(left, w)
        val r = keep(right, w)
        if (t + b + l + r == 0) return null
        if (t + b >= h * 0.9 || l + r >= w * 0.9) return null // all dark: nothing to keep
        return CropRect(l.toDouble() / w, t.toDouble() / h, (w - r).toDouble() / w, (h - b).toDouble() / h)
    }

    private fun darkLine(f: LumaFrame, index: Int, horizontal: Boolean): Boolean {
        val n = if (horizontal) f.width else f.height
        var sum = 0L
        var bright = 0
        for (i in 0 until n) {
            val v = if (horizontal) f.at(i, index) else f.at(index, i)
            sum += v
            if (v > DARK_PIXEL) bright++
        }
        return sum / n <= DARK_MEAN && bright <= n * BRIGHT_ALLOWED
    }
}
