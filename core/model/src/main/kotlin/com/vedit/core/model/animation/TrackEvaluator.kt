package com.vedit.core.model.animation

/**
 * Evaluates a [PropertyTrack] at a time (KF-09): binary search for the segment, time normalized to 0..1 inside it, the
 * left keyframe's easing applied, then a straight blend of the two values. Exact at keyframes, held before the first and
 * after the last. With an overshooting easing the value leaves the range of its two keyframes ([LayerAnimator] keeps
 * opacity and scale valid).
 */
object TrackEvaluator {

    /** The value at [timeUs], or null for an empty track. */
    fun valueAt(track: PropertyTrack, timeUs: Long): Double? {
        val k = track.keyframes
        if (k.isEmpty()) return null
        val i = segmentStart(k.size, timeUs) { k[it].timeUs }
        if (i < 0) return k.first().value
        val a = k[i]
        if (i == k.lastIndex || timeUs == a.timeUs) return a.value
        val b = k[i + 1]
        val p = a.easing.progress(fraction(a.timeUs, b.timeUs, timeUs))
        return a.value + (b.value - a.value) * p
    }

    /**
     * The index of the last of [size] sorted times (read by [timeAt]) at or before [timeUs], or -1 when [timeUs] is
     * before the first. Binary search: O(log n) per frame however many keyframes a layer has.
     */
    inline fun segmentStart(size: Int, timeUs: Long, timeAt: (Int) -> Long): Int {
        var lo = 0
        var hi = size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (timeAt(mid) <= timeUs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** How far [timeUs] is from [fromUs] to [toUs], 0..1. */
    fun fraction(fromUs: Long, toUs: Long, timeUs: Long): Double = (timeUs - fromUs).toDouble() / (toUs - fromUs)
}
