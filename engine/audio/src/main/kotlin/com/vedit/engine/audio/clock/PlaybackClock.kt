package com.vedit.engine.audio.clock

/**
 * The playback master clock (PRV-02): the timeline time that is being heard (or, with no sound, shown)
 * right now. Video frames follow it; it never runs backwards.
 */
interface PlaybackClock {
    fun positionUs(nowNanos: Long): Long

    /**
     * The timeline time heard at system time [nanos] (before or after now), without holding or clamping; null
     * while it isn't known yet (the output hasn't reported). Used to line a voiceover up with the picture (AUD-07).
     */
    fun timelineAt(nanos: Long): Long?
}

/** A position the audio output reported: [frames] had been played by the speaker at [nanoTime]. */
data class AudioPosition(val frames: Long, val nanoTime: Long)

/**
 * Timeline time from what the audio hardware has actually played (CLAUDE.md: the audio clock is the
 * master during preview). The output reports, now and then, how many frames it had played at some
 * system time; between reports the position is extrapolated at the nominal rate, for at most
 * [maxExtrapolationNanos], so a stalled output (an underrun) stops the clock instead of running ahead.
 *
 * Integer maths only. Thread-safe: the audio thread reports, the UI thread reads.
 */
class AudioMasterClock(
    /** Timeline time of the first frame written to the output. */
    private val startUs: Long,
    private val sampleRate: Int = 48_000,
    private val maxExtrapolationNanos: Long = 100_000_000,
) : PlaybackClock {
    private var anchor: AudioPosition? = null
    private var lastUs = startUs

    /**
     * A new report from the output. Reports that go backwards are ignored, and so are reports of 0
     * frames: the output hasn't started yet (it is still filling its latency), so there is nothing to
     * extrapolate from and the clock holds the start position.
     */
    @Synchronized
    fun onPosition(p: AudioPosition) {
        if (p.frames <= 0) return
        val a = anchor
        if (a == null || p.frames >= a.frames) anchor = p
    }

    @Synchronized
    override fun timelineAt(nanos: Long): Long? {
        val a = anchor ?: return null
        val frames = a.frames + Math.floorDiv(Math.multiplyExact(nanos - a.nanoTime, sampleRate.toLong()), NANOS_PER_SECOND)
        return startUs + Math.floorDiv(Math.multiplyExact(frames, 1_000_000L), sampleRate.toLong())
    }

    @Synchronized
    override fun positionUs(nowNanos: Long): Long {
        val a = anchor ?: return lastUs
        val elapsed = (nowNanos - a.nanoTime).coerceIn(0, maxExtrapolationNanos)
        val frames = a.frames + elapsed * sampleRate / NANOS_PER_SECOND
        val us = startUs + Math.floorDiv(Math.multiplyExact(frames, 1_000_000L), sampleRate.toLong())
        if (us > lastUs) lastUs = us
        return lastUs
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

/** With no sound on the timeline, playback follows the monotonic system clock from [startNanos]. */
class SystemPlaybackClock(private val startUs: Long, private val startNanos: Long) : PlaybackClock {
    override fun positionUs(nowNanos: Long): Long = startUs + (nowNanos - startNanos).coerceAtLeast(0) / 1_000
    override fun timelineAt(nanos: Long): Long = startUs + Math.floorDiv(nanos - startNanos, 1_000L)
}
