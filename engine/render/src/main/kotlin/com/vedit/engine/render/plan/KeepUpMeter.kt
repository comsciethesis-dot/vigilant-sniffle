package com.vedit.engine.render.plan

/**
 * Whether the preview keeps up during playback (PRV-01): over the last second, the frames the clock
 * asked for against the frames actually drawn. Frames that can't be drawn in time are dropped (the
 * newest request always wins), and when more than [maxDropShare] are dropped the owner sees a small
 * "preview can't keep up" indicator. Pure; times are any monotonic nanoseconds.
 */
class KeepUpMeter(private val windowNanos: Long = 1_000_000_000, private val maxDropShare: Double = 0.15, private val minRequests: Int = 10) {
    private val requested = ArrayDeque<Long>()
    private val drawn = ArrayDeque<Long>()

    fun onRequested(nowNanos: Long) { requested.addLast(nowNanos); trim(nowNanos) }
    fun onDrawn(nowNanos: Long) { drawn.addLast(nowNanos); trim(nowNanos) }

    fun reset() { requested.clear(); drawn.clear() }

    /** Frames drawn during playback in the last second: the preview speed Settings can show (FX-01). */
    fun framesPerSecond(nowNanos: Long): Int { trim(nowNanos); return drawn.size }

    /** Frames asked for but not drawn in the last second (PRV-10). */
    fun droppedPerSecond(nowNanos: Long): Int { trim(nowNanos); return (requested.size - drawn.size).coerceAtLeast(0) }

    fun behind(nowNanos: Long): Boolean {
        trim(nowNanos)
        if (requested.size < minRequests) return false
        val dropped = (requested.size - drawn.size).coerceAtLeast(0)
        return dropped > requested.size * maxDropShare
    }

    private fun trim(now: Long) {
        while (requested.isNotEmpty() && now - requested.first() > windowNanos) requested.removeFirst()
        while (drawn.isNotEmpty() && now - drawn.first() > windowNanos) drawn.removeFirst()
    }
}
