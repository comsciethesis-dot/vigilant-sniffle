package com.vedit.core.model

/**
 * The editor's time display (UI-05), CapCut-style: minutes and seconds ("00:06 / 22:39"), with hours
 * only for timelines of an hour or more ("0:00:06 / 1:02:03"). Frames are added ("00:06+12f") only while
 * the owner steps frame by frame or is zoomed in close. Times are truncated to the frame and second they
 * are in, so the playhead never reads more than the total.
 */
object TimeFormat {
    /** Zoomed in this close (dp per frame) or more, the display shows frames. */
    const val FRAMES_ZOOM_DP_PER_FRAME = 12.0

    /** "MM:SS", or "H:MM:SS" when [totalUs] is an hour or more; "+FFf" appended when [frames]. */
    fun clock(timeUs: Long, totalUs: Long, fm: FrameMath, frames: Boolean = false): String {
        val t = timeUs.coerceAtLeast(0)
        val frame = fm.frameOf(t)
        val second = fm.timeOf(frame) / 1_000_000
        val s = second % 60
        val withHours = totalUs >= HOUR_US
        val base = if (withHours) "${second / 3600}:${pad(second / 60 % 60)}:${pad(s)}" else "${pad(second / 60)}:${pad(s)}"
        if (!frames) return base
        val firstInSecond = fm.frameOf(second * 1_000_000 - 1) + 1
        return "$base+${pad(frame - firstInSecond)}f"
    }

    /** "00:06 / 22:39": the playhead and the total, in the same form. */
    fun playheadAndTotal(playheadUs: Long, totalUs: Long, fm: FrameMath, frames: Boolean): String =
        "${clock(playheadUs, totalUs, fm, frames)} / ${clock(totalUs, totalUs, fm)}"

    /** Frames are shown while stepping frame by frame, or zoomed in to [FRAMES_ZOOM_DP_PER_FRAME] or closer. */
    fun showFrames(stepping: Boolean, dpPerSecond: Double, fm: FrameMath): Boolean =
        stepping || dpPerSecond / fm.rate.approximateFps >= FRAMES_ZOOM_DP_PER_FRAME

    private const val HOUR_US = 3_600_000_000L
    private fun pad(v: Long) = v.toString().padStart(2, '0')
}
