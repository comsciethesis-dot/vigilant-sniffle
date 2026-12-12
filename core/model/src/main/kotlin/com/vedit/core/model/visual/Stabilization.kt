package com.vedit.core.model.visual

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stabilization of a video clip (VID-16, schema v18): for each analysed source frame, how far the visible window
 * moves inside the picture ([dx], [dy] in 1/100 000 of the picture's width and height) and how much the picture turns
 * ([angle] in 1/1000 degree) so the shake is cancelled and only the smoothed camera path remains. [margin] is the share
 * of each side given up to make room (the picture is zoomed by 1 / (1 − 2 × margin)). Applied in [Clip.visualAt] as a
 * crop, turn and zoom, so preview and export show exactly the same frames. Times are source microseconds, ascending.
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

    /** [v] with this stabilization at source time [sourceUs]: crop window shrunk and moved, turned and zoomed to cover. */
    fun applyTo(v: ClipVisual, sourceUs: Long): ClipVisual {
        val i = indexAt(sourceUs)
        val c = v.crop.clamped()
        val mx = margin * c.width
        val my = margin * c.height
        val sx = (dx[i] / UNIT * c.width).coerceIn(-mx, mx)
        val sy = (dy[i] / UNIT * c.height).coerceIn(-my, my)
        val window = CropRect(c.left + mx + sx, c.top + my + sy, c.right - mx + sx, c.bottom - my + sy)
        val turn = angle[i] / ANGLE_UNIT
        return v.copy(crop = window, rotation = v.rotation + turn, scale = v.scale * cover(turn))
    }

    companion object {
        const val UNIT = 100_000.0
        const val ANGLE_UNIT = 1000.0
        const val MIN_MARGIN = 0.02
        const val MAX_MARGIN = 0.2
        const val DEFAULT_MARGIN = 0.08
        const val DEFAULT_STRENGTH = 50
        /** The widest picture the cover zoom allows for (16:9 either way). */
        private const val ASPECT = 16.0 / 9.0

        /** Zoom that keeps a picture turned by [degrees] covering its own unturned box. */
        fun cover(degrees: Double): Double {
            val r = Math.toRadians(abs(degrees))
            return cos(r) + sin(r) * ASPECT
        }
    }
}
