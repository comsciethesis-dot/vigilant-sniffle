package com.vedit.engine.audio.clock

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * PRV-02: video follows the audio clock. A simulated audio output plays for 10 simulated minutes, and at
 * every 60 Hz display refresh the frame picked from the clock is compared with the frame matching what
 * the speaker is really playing at that instant.
 *
 * The simulated output is deliberately imperfect, like real hardware: it starts after 50 ms of output
 * latency and plays 80 ppm fast against the system clock. Like AudioTrack.getTimestamp, it publishes a
 * (frames played, system time) pair once per mixer period (5–15 ms, varying), where the time is the
 * moment that frame was played, with ±0.3 ms of timing error. Until the first frame is played it
 * publishes 0 frames.
 */
class PlaybackClockTest {
    private class SimulatedOutput(seed: Int, private val startNanos: Long) {
        private val random = Random(seed)
        private val latencyNanos = 50_000_000L
        private val framesPerNano = 48_000.0 * (1 + 80e-6) / 1e9
        var nextReportNanos = startNanos

        /** Frames really played by [nanos] (continuous, no bursts): what is being heard. */
        fun heardFrames(nanos: Long): Double = ((nanos - startNanos - latencyNanos) * framesPerNano).coerceAtLeast(0.0)

        /** The pair published at the mixer period ending at [nanos]: the frames played by then, and when. */
        fun report(nanos: Long): AudioPosition {
            val frames = heardFrames(nanos).toLong()
            nextReportNanos = nanos + random.nextLong(5_000_000, 15_000_000)
            return AudioPosition(frames, nanos + random.nextLong(-300_000, 300_000))
        }
    }

    private fun run(rate: FrameRate, seed: Int): Int {
        val fm = FrameMath(rate)
        val startUs = 12_345_678L // playback starts mid-timeline
        val t0 = 1_000_000_000_000L
        val output = SimulatedOutput(seed, t0)
        val clock = AudioMasterClock(startUs)
        val vsync = 16_666_667L
        val end = t0 + 10L * 60 * 1_000_000_000
        var now = t0
        var worst = 0L
        var lastPicked = Long.MIN_VALUE
        while (now < end) {
            if (now >= output.nextReportNanos) clock.onPosition(output.report(now))
            val picked = fm.frameOf(clock.positionUs(now))
            val heardUs = startUs + (output.heardFrames(now) * 1_000_000 / 48_000).toLong()
            val correct = fm.frameOf(heardUs)
            worst = maxOf(worst, abs(picked - correct))
            assertTrue("the clock went backwards at ${now - t0} ns", picked >= lastPicked)
            lastPicked = picked
            now += vsync
        }
        // Ten minutes later the picture is still on the sound's frame.
        val finalUs = startUs + (output.heardFrames(end) * 1_000_000 / 48_000).toLong()
        assertTrue(abs(fm.frameOf(clock.positionUs(end)) - fm.frameOf(finalUs)) <= 1)
        return worst.toInt()
    }

    @Test fun tenMinutesAt24fpsNeverMoreThanOneFrameOff() {
        for (seed in 1..3) assertTrue("seed $seed", run(FrameRate.FPS_24, seed) <= 1)
    }

    @Test fun tenMinutesAt30fpsNeverMoreThanOneFrameOff() {
        for (seed in 1..3) assertTrue("seed $seed", run(FrameRate.FPS_30, seed) <= 1)
    }

    @Test fun tenMinutesAt60fpsNeverMoreThanOneFrameOff() {
        for (seed in 1..3) assertTrue("seed $seed", run(FrameRate.FPS_60, seed) <= 1)
    }

    @Test fun aStalledOutputStopsTheClockInsteadOfRunningAhead() {
        val clock = AudioMasterClock(0)
        clock.onPosition(AudioPosition(48_000, 1_000_000_000))
        assertEquals(1_000_000L, clock.positionUs(1_000_000_000))
        // Reports stop (an underrun): the clock extrapolates at most 100 ms, then waits.
        assertEquals(1_100_000L, clock.positionUs(1_500_000_000))
        assertEquals(1_100_000L, clock.positionUs(3_000_000_000))
        // A report that goes backwards is ignored, and the clock never moves back.
        clock.onPosition(AudioPosition(24_000, 3_000_000_000))
        assertEquals(1_100_000L, clock.positionUs(3_000_000_000))
        // Before the first report, the clock holds the start position.
        assertEquals(5_000_000L, AudioMasterClock(5_000_000).positionUs(123))
    }

    @Test fun withNoSoundTheSystemClockIsUsed() {
        val clock = SystemPlaybackClock(2_000_000, 10_000_000_000)
        assertEquals(2_000_000L, clock.positionUs(10_000_000_000))
        assertEquals(2_000_000L, clock.positionUs(9_000_000_000))
        assertEquals(602_000_000L, clock.positionUs(610_000_000_000))
    }
}
