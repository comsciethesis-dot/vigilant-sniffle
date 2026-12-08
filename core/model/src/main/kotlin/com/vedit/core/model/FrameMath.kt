package com.vedit.core.model

/**
 * The one helper for every frame ↔ time conversion (CLAUDE.md, "Time"). Integer maths only.
 *
 * Frame `n` starts at `timeOf(n) = floor(n × 1 000 000 × den / num)` microseconds, so frame
 * boundaries are whole microseconds even for rates such as 30000/1001. Because a frame lasts a
 * non-integer number of microseconds at most rates, `n` frames span either [minSpanUs] or
 * [maxSpanUs] depending on where they start; the two differ by at most 1 µs.
 */
class FrameMath(val rate: FrameRate) {
    /** Microseconds in one "cycle" of [framesPerCycle] frames. */
    private val usPerCycle: Long = rate.denominator.toLong() * 1_000_000L
    private val framesPerCycle: Long = rate.numerator.toLong()

    /** Start time of frame [frame]. */
    fun timeOf(frame: Long): Long = Math.floorDiv(Math.multiplyExact(frame, usPerCycle), framesPerCycle)

    /** The frame that contains [timeUs]: the largest `n` with `timeOf(n) <= timeUs`. */
    fun frameOf(timeUs: Long): Long =
        Math.floorDiv(Math.multiplyExact(timeUs + 1, framesPerCycle) - 1, usPerCycle)

    /** The frame whose start is nearest to [timeUs]; ties go to the earlier frame. */
    fun nearestFrame(timeUs: Long): Long {
        val f = frameOf(timeUs)
        val before = timeUs - timeOf(f)
        val after = timeOf(f + 1) - timeUs
        return if (before <= after) f else f + 1
    }

    /**
     * The frame of this rate nearest to the exact start of [frame] at [other]'s rate (ties go to the
     * earlier frame). Exact rational maths, not rounded microseconds: used to show one frame rate's
     * frames at another (export frame-rate conversion, EXP-07).
     */
    fun nearestFrameTo(frame: Long, other: FrameRate): Long {
        // Exact position in this rate's frames: frame × other.den × num / (other.num × den).
        val num = Math.multiplyExact(Math.multiplyExact(frame, other.denominator.toLong()), rate.numerator.toLong())
        val den = other.numerator.toLong() * rate.denominator
        return Math.floorDiv(Math.addExact(Math.multiplyExact(2, num), den - 1), 2 * den)
    }

    /** [timeUs] moved to the nearest frame boundary. */
    fun snap(timeUs: Long): Long = timeOf(nearestFrame(timeUs))

    /** True if [timeUs] is exactly the start of a frame. */
    fun isBoundary(timeUs: Long): Boolean = timeOf(frameOf(timeUs)) == timeUs

    /** The shortest time [frames] consecutive frames can span. */
    fun minSpanUs(frames: Long): Long = Math.floorDiv(Math.multiplyExact(frames, usPerCycle), framesPerCycle)

    /** The longest time [frames] consecutive frames can span. */
    fun maxSpanUs(frames: Long): Long = -Math.floorDiv(-Math.multiplyExact(frames, usPerCycle), framesPerCycle)

    /** The most frames whose span can never exceed [us], wherever they start: largest `n` with `maxSpanUs(n) <= us`. */
    fun framesWithin(us: Long): Long = Math.floorDiv(Math.multiplyExact(us, framesPerCycle), usPerCycle)

    /** Number of whole frames between two frame boundaries. */
    fun framesBetween(startUs: Long, endUs: Long): Long = frameOf(endUs) - frameOf(startUs)

    /**
     * Timecode `H:MM:SS:FF`, where FF counts frames since the start of the current second.
     * Non-drop-frame; for display only.
     */
    fun timecode(timeUs: Long): String {
        val frame = frameOf(timeUs.coerceAtLeast(0))
        val second = timeOf(frame) / 1_000_000
        val firstInSecond = firstFrameAtOrAfter(second * 1_000_000)
        val ff = frame - firstInSecond
        val s = second % 60
        val m = (second / 60) % 60
        val h = second / 3600
        val digits = if (rate.numerator / rate.denominator >= 100) 3 else 2
        return "$h:${pad(m)}:${pad(s)}:${ff.toString().padStart(digits, '0')}"
    }

    private fun firstFrameAtOrAfter(timeUs: Long): Long {
        val f = frameOf(timeUs)
        return if (timeOf(f) == timeUs) f else f + 1
    }

    private fun pad(v: Long) = v.toString().padStart(2, '0')

    override fun equals(other: Any?): Boolean = other is FrameMath && other.rate == rate
    override fun hashCode(): Int = rate.hashCode()
    override fun toString(): String = "FrameMath(${rate.numerator}/${rate.denominator})"
}
