package com.vedit.core.model.visual

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stabilization of a video clip (VID-16, schema v18): for each analysed source frame, how far the visible window
 * moves inside the picture ([dx], [dy] in 1/100 000 of the picture's width and height) and how much the picture turns
 * ([angle] in 1/1000 degree) so the shake is cancelled and only the smoothed camera path remains. [margin] is the share
 * of each side given up to make room (the picture is zoomed by 1 / (1 − 2 × margin)). Applied in [Clip.shownAt] as a
 * crop and a turn of the picture inside the clip's unmoved box, so preview and export show exactly the same frames.
 * Times are source microseconds, ascending.
 */
@Serializable
data class Stabilization(
    val strength: Int,
    val margin: Double,
    val timesUs: List<Long>,
    val dx: List<Int>,
    val dy: List<Int>,
    val angle: List<Int>,
) {
    val isValid: Boolean
        get() = strength in 1..100 && margin in MIN_MARGIN..MAX_MARGIN && timesUs.isNotEmpty() &&
            dx.size == timesUs.size && dy.size == timesUs.size && angle.size == timesUs.size &&
            timesUs.zipWithNext().all { (a, b) -> a < b }

    /** The analysed frame shown at source time [sourceUs]: the last one at or before it (the first before them all). */
    fun indexAt(sourceUs: Long): Int {
        var lo = 0
        var hi = timesUs.size - 1
        if (sourceUs <= timesUs[0]) return 0
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (timesUs[mid] <= sourceUs) lo = mid else hi = mid - 1
        }
        return lo
    }

    /**
     * [v] with this stabilization at source time [sourceUs], for an upright picture [pictureAspect] wide over high:
     * the crop window shrunk by the margin and moved, and the picture turned inside it ([ClipVisual.pictureTurn]).
     * The clip's box on the canvas does not move or tilt; only what it shows does. The turned window always stays
     * inside the clip's crop, so no edge of the picture can show: when the turn and the shift together need more room
     * than the margin gives, the shift is held back first, then the window is zoomed a little further.
     */
    fun applyTo(v: ClipVisual, sourceUs: Long, pictureAspect: Double): ClipVisual {
        val i = indexAt(sourceUs)
        val c = v.crop.clamped()
        val a = if (pictureAspect.isFinite() && pictureAspect > 0) pictureAspect else 1.0
        // Work in picture pixels with the picture 1 high and [a] wide.
        val left = c.left * a
        val right = c.right * a
        val cw = right - left
        val ch = c.height
        val turn = angle[i] / ANGLE_UNIT
        val r = Math.toRadians(abs(turn))
        val cosT = cos(r)
        val sinT = sin(r)
        var w = cw * (1 - 2 * margin)
        var h = ch * (1 - 2 * margin)
        // Half the width and height of the turned window's bounding box; shrink the window until that fits the crop.
        var hx = (w * cosT + h * sinT) / 2
        var hy = (w * sinT + h * cosT) / 2
        val fit = minOf(1.0, cw / (2 * hx), ch / (2 * hy))
        w *= fit; h *= fit; hx *= fit; hy *= fit
        val cx = ((left + right) / 2 + (dx[i] / UNIT * c.width).coerceIn(-margin * c.width, margin * c.width) * a).let { within(it, left + hx, right - hx) }
        val cy = ((c.top + c.bottom) / 2 + (dy[i] / UNIT * ch).coerceIn(-margin * ch, margin * ch)).let { within(it, c.top + hy, c.bottom - hy) }
        val window = CropRect((cx - w / 2) / a, cy - h / 2, (cx + w / 2) / a, cy + h / 2)
        return v.copy(crop = window, pictureTurn = v.pictureTurn + turn)
    }

    /** [v] with only the window move of this stabilization (no turn), for when the picture's shape is not known. */
    fun shiftOnly(v: ClipVisual, sourceUs: Long): ClipVisual {
        val i = indexAt(sourceUs)
        val c = v.crop.clamped()
        val mx = margin * c.width
        val my = margin * c.height
        val sx = (dx[i] / UNIT * c.width).coerceIn(-mx, mx)
        val sy = (dy[i] / UNIT * c.height).coerceIn(-my, my)
        return v.copy(crop = CropRect(c.left + mx + sx, c.top + my + sy, c.right - mx + sx, c.bottom - my + sy))
    }

    companion object {
        const val UNIT = 100_000.0
        const val ANGLE_UNIT = 1000.0
        const val MIN_MARGIN = 0.02
        const val MAX_MARGIN = 0.2
        const val DEFAULT_MARGIN = 0.08
        const val DEFAULT_STRENGTH = 50

        /** [x] kept in [lo]..[hi]; the middle when rounding left no room at all. */
        private fun within(x: Double, lo: Double, hi: Double): Double = if (lo > hi) (lo + hi) / 2 else x.coerceIn(lo, hi)
    }
}
