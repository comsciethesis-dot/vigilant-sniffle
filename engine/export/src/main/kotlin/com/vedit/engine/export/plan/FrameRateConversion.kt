package com.vedit.engine.export.plan

import com.vedit.core.model.FrameMath

/**
 * Exporting at another frame rate than the project's (EXP-07). Output frame n is shown at
 * `out.timeOf(n)` and shows the timeline frame whose start is nearest to that frame's exact start
 * (ties to the earlier frame, [FrameMath.nearestFrameTo]), never one past the timeline's last frame.
 * No blending between frames yet. All integer maths through [FrameMath] (CLAUDE.md "Time").
 */
object FrameRateConversion {
    /** Output frames needed to cover [durationUs]: every frame that starts before the end. */
    fun outputFrameCount(durationUs: Long, out: FrameMath): Long =
        if (durationUs <= 0) 0 else out.frameOf(durationUs - 1) + 1

    /**
     * The timeline time drawn for output frame [n]: the start of the nearest timeline frame. An export of a range
     * (EXP-12) starts at timeline frame [startFrame]; [lastTimelineFrame] counts from there.
     */
    fun timelineTimeFor(n: Long, out: FrameMath, timeline: FrameMath, lastTimelineFrame: Long, startFrame: Long = 0): Long {
        val frame = timeline.nearestFrameTo(n, out.rate).coerceIn(0, lastTimelineFrame)
        return timeline.timeOf(startFrame + frame)
    }
}
